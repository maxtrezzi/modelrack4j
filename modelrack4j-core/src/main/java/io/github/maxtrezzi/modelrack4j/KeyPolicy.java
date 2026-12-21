/*
 * Copyright 2026 maxtrezzi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.maxtrezzi.modelrack4j;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigRenderOptions;
import com.typesafe.config.ConfigValue;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Rules that an application declares, in code, on what its configuration files may set
 * (ADR-0069).
 *
 * <pre>{@code
 * KeyPolicy policy = KeyPolicy.builder()
 *         .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
 *         .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
 *         .forBlock("SUPPORT", ConfigKey.TEMPERATURE, KeyRule.ignore())
 *         .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30)))
 *         .build();
 *
 * LlmRegistry<Void> registry = LlmRegistry.builder()
 *         .configFiles(List.of(base))
 *         .keyPolicy(policy)
 *         .build();
 * }</pre>
 *
 * <p>The rules run on each block as the layers wrote it, before the library's defaults are
 * added, because {@code reject} and {@code defaultTo} need to know whether the file set the
 * key. For each key, the first rule in declaration order whose scope covers the block decides.
 * A configuration file cannot declare, change or remove a rule: that is what protects the
 * application from its file.
 *
 * <p>What the rules changed is recorded on the bundle, in {@link LlmBundle#policyEffects()}.
 * An {@code ignore} that removes a value the file set, and a {@code force} that replaces a
 * different value, are logged at {@code WARN} when the bundle is built; a {@code defaultTo}
 * that fills a key in is logged at {@code DEBUG}. The values of {@code api-key} and
 * {@code memory} are never printed.
 */
public final class KeyPolicy {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(KeyPolicy.class);

    private static final KeyPolicy NONE = new KeyPolicy(List.of());

    /** One rule, with its position in the declaration, which messages report from 1. */
    record PolicyRule<V>(int position, BlockScope scope, ConfigKey<V> key, KeyRule<V> rule) {

        String origin() {
            return "key rule #" + position + " of the registry's KeyPolicy (" + this + ")";
        }

        @Override
        public String toString() {
            return scope + " " + key + ": " + rule;
        }
    }

    /**
     * What applying the policy to one block produced.
     *
     * @param block the block the library's parse reads next
     * @param effects what the rules changed, in declaration order
     * @param messages the log lines to write if the bundle is built
     */
    record Applied(Config block, List<PolicyEffect> effects, List<Message> messages) {

        /** Writes the messages. Called only for a bundle that is built, not one carried over. */
        void log() {
            for (Message message : messages) {
                if (message.warn()) {
                    log.warn(message.text());
                } else {
                    log.debug(message.text());
                }
            }
        }
    }

    /** A log line, at WARN or at DEBUG. */
    record Message(boolean warn, String text) {
    }

    private final List<PolicyRule<?>> rules;

    private KeyPolicy(List<PolicyRule<?>> rules) {
        this.rules = List.copyOf(rules);
    }

    /**
     * Returns the policy with no rules, which leaves every block as the file wrote it.
     *
     * @return the empty policy
     */
    public static KeyPolicy none() {
        return NONE;
    }

    /**
     * Starts a policy.
     *
     * @return a builder with no rules
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Applies the rules to one block.
     *
     * @param name the block name
     * @param raw the block after the layers are merged, without the library's defaults
     * @return the block to parse, the effects, and the messages to log
     * @throws ConfigValidationException if a {@code reject} rule covers a key the block sets,
     *     or a rule cannot be applied to the block as written
     */
    Applied apply(String name, Config raw) {
        if (rules.isEmpty()) {
            return new Applied(raw, List.of(), List.of());
        }
        Config block = raw;
        List<PolicyEffect> effects = new ArrayList<>();
        List<Message> messages = new ArrayList<>();
        Set<ConfigKey<?>> decided = new HashSet<>();
        for (PolicyRule<?> rule : rules) {
            if (!decided.contains(rule.key()) && rule.scope().matches(name, raw)) {
                decided.add(rule.key());
                block = applyOne(name, raw, block, rule, effects, messages);
            }
        }
        return new Applied(block, List.copyOf(effects), List.copyOf(messages));
    }

    private static <V> Config applyOne(String name, Config raw, Config block, PolicyRule<V> rule,
            List<PolicyEffect> effects, List<Message> messages) {
        ConfigKey<V> key = rule.key();
        String where = "llm." + name + "." + key.path();
        try {
            boolean set = raw.hasPath(key.path());
            switch (rule.rule().action()) {
                case REJECT -> {
                    if (set) {
                        throw new ConfigValidationException(where + " is set ("
                                + originOf(raw, key) + "), but " + rule.origin()
                                + " forbids it. Remove it from the file.");
                    }
                    return block;
                }
                case IGNORE -> {
                    if (!set) {
                        return block;
                    }
                    effects.add(new PolicyEffect(key, PolicyEffect.Effect.IGNORED));
                    messages.add(new Message(true, where + " is set (" + originOf(raw, key)
                            + ") and is ignored by " + rule.origin() + "."));
                    return block.withoutPath(key.path());
                }
                case FORCE -> {
                    V value = rule.rule().value().orElseThrow();
                    ConfigValue forced = key.toHocon(value, rule.origin());
                    effects.add(new PolicyEffect(key, PolicyEffect.Effect.FORCED));
                    if (set && !sameValue(raw, key, forced)) {
                        messages.add(new Message(true, where + replaced(raw, key, forced)
                                + " by " + rule.origin() + "."));
                    }
                    return block.withValue(key.path(), forced);
                }
                case DEFAULT -> {
                    if (set) {
                        return block;
                    }
                    V value = rule.rule().value().orElseThrow();
                    effects.add(new PolicyEffect(key, PolicyEffect.Effect.DEFAULTED));
                    messages.add(new Message(false, where + " is not set, and is given a value"
                            + " by " + rule.origin() + "."));
                    return block.withValue(key.path(), key.toHocon(value, rule.origin()));
                }
            }
            throw new IllegalStateException("Unhandled action: " + rule.rule().action());
        } catch (ConfigException malformed) {
            // For example moderation.enabled when moderation is not a block. The parse would
            // report the same problem; reporting it here names the rule that met it.
            throw new ConfigValidationException(where + " cannot be checked by " + rule.origin()
                    + ": " + malformed.getMessage(), malformed);
        }
    }

    private static String originOf(Config raw, ConfigKey<?> key) {
        return raw.getValue(key.path()).origin().description();
    }

    private static String replaced(Config raw, ConfigKey<?> key, ConfigValue forced) {
        if (key.secret()) {
            return " is set (" + originOf(raw, key) + ") and is replaced";
        }
        ConfigRenderOptions concise = ConfigRenderOptions.concise();
        return " = " + raw.getValue(key.path()).render(concise) + " (" + originOf(raw, key)
                + ") is replaced with " + forced.render(concise);
    }

    /**
     * Tells whether the file's value is the forced value, read as the key's type.
     *
     * @implNote Read through the typed getters rather than compared as text, so that
     *     {@code 60s} equals a forced {@code Duration.ofSeconds(60)} and {@code 0} equals a
     *     forced {@code 0.0}. A file value of the wrong type is a different value; the parse
     *     reports it if it is still there.
     */
    private static boolean sameValue(Config raw, ConfigKey<?> key, ConfigValue forced) {
        String path = key.path();
        Config rule = ConfigFactory.empty().withValue(path, forced);
        try {
            Class<?> type = key.type();
            if (type == Double.class) {
                return raw.getDouble(path) == rule.getDouble(path);
            } else if (type == Duration.class) {
                return raw.getDuration(path).equals(rule.getDuration(path));
            } else if (type == Boolean.class) {
                return raw.getBoolean(path) == rule.getBoolean(path);
            } else if (type == String.class) {
                return raw.getString(path).equals(rule.getString(path));
            }
            return raw.getValue(path).unwrapped().equals(forced.unwrapped());
        } catch (ConfigException differentType) {
            return false;
        }
    }

    @Override
    public String toString() {
        return "KeyPolicy" + rules;
    }

    /** Collects rules in declaration order. */
    public static final class Builder {

        private final List<PolicyRule<?>> rules = new ArrayList<>();

        private Builder() {
        }

        /**
         * Adds a rule for every block.
         *
         * @param <V> the type of the key's value
         * @param key the key
         * @param rule what to do with it
         * @return this builder
         */
        public <V> Builder forAll(ConfigKey<V> key, KeyRule<V> rule) {
            return rule(BlockScope.allBlocks(), key, rule);
        }

        /**
         * Adds a rule for the blocks of one provider.
         *
         * @param <V> the type of the key's value
         * @param providerId the provider id, for example {@code openai}
         * @param key the key
         * @param rule what to do with it
         * @return this builder
         */
        public <V> Builder forProvider(String providerId, ConfigKey<V> key, KeyRule<V> rule) {
            return rule(BlockScope.provider(providerId), key, rule);
        }

        /**
         * Adds a rule for one block, by name.
         *
         * @param <V> the type of the key's value
         * @param name the block name
         * @param key the key
         * @param rule what to do with it
         * @return this builder
         */
        public <V> Builder forBlock(String name, ConfigKey<V> key, KeyRule<V> rule) {
            return rule(BlockScope.blockName(name), key, rule);
        }

        /**
         * Adds a rule for the blocks whose {@code model-name} matches a glob.
         *
         * @param <V> the type of the key's value
         * @param glob the glob, where {@code *} matches any sequence of characters
         * @param key the key
         * @param rule what to do with it
         * @return this builder
         */
        public <V> Builder forModel(String glob, ConfigKey<V> key, KeyRule<V> rule) {
            return rule(BlockScope.modelName(glob), key, rule);
        }

        /**
         * Adds a rule with any scope.
         *
         * @param <V> the type of the key's value
         * @param scope the blocks it applies to
         * @param key the key
         * @param rule what to do with it
         * @return this builder
         * @throws IllegalArgumentException if an earlier rule on the same key covers every
         *     block, or has the same scope, so that this rule could never apply
         */
        public <V> Builder rule(BlockScope scope, ConfigKey<V> key, KeyRule<V> rule) {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(rule, "rule");
            PolicyRule<V> added = new PolicyRule<>(rules.size() + 1, scope, key, rule);
            for (PolicyRule<?> earlier : rules) {
                if (earlier.key() == key
                        && (earlier.scope().coversAll() || earlier.scope().equals(scope))) {
                    // ADR-0069, point 5: an unreachable rule is a mistake in the code that
                    // declares it, and silently skipping it would hide that mistake.
                    throw new IllegalArgumentException("Key rule #" + added.position() + " ("
                            + added + ") can never apply: rule #" + earlier.position() + " ("
                            + earlier + ") comes first and covers the same blocks.");
                }
            }
            rules.add(added);
            return this;
        }

        /**
         * Returns the policy.
         *
         * @return the policy, with the rules in the order they were added
         */
        public KeyPolicy build() {
            return rules.isEmpty() ? NONE : new KeyPolicy(rules);
        }
    }
}
