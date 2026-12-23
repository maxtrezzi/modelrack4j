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
import com.typesafe.config.ConfigValueFactory;
import com.typesafe.config.ConfigValueType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * {@code memory} are never printed, and user-info in {@code base-url} is hidden as in
 * {@link LlmConfig#toString()}.
 */
public final class KeyPolicy {

    private static final Logger log = LoggerFactory.getLogger(KeyPolicy.class);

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

    /** Severity of a log line emitted when a bundle is built. */
    enum Level { WARN, DEBUG }

    /** A log line, at WARN or at DEBUG. */
    record Message(Level level, String text) {
    }

    /**
     * What applying the policy to one block produced.
     *
     * @param block the block the library's parse reads next
     * @param effects what the rules changed, in declaration order
     * @param messages the log lines to write if the bundle is built
     * @param appliedRules the rules that changed or removed a key in this block, used to
     *     name the rule when later validation rejects that key (ADR-0069, point 7)
     */
    record Applied(Config block, List<PolicyEffect> effects, List<Message> messages,
            List<PolicyRule<?>> appliedRules) {

        /** Writes the messages. Called only for a bundle that is built, not one carried over. */
        void log() {
            for (Message message : messages) {
                if (message.level() == Level.WARN) {
                    log.warn(message.text());
                } else {
                    log.debug(message.text());
                }
            }
        }

        /**
         * Names the rule(s) that supplied or removed the offending key when validation
         * rejects a block (ADR-0069, point 7).
         *
         * <p>Typesafe Config preserves a value's {@code ConfigOrigin} only in its own parse
         * errors; {@link LlmConfig}'s constructor and provider capability checks operate on
         * plain Java values and would otherwise lose the rule origin.
         *
         * @param blockName the configuration block name
         * @param error the validation failure raised for this block
         * @return an exception naming the rule(s) that touched the rejected key, or
         *     {@code error} unchanged when no applied rule matches or the origin is already
         *     present
         */
        ConfigValidationException attribute(String blockName, ConfigValidationException error) {
            if (appliedRules.isEmpty()) {
                return error;
            }
            String message = Objects.requireNonNullElse(error.getMessage(), "");
            String prefix = SnapshotLoader.ROOT_PATH + "." + blockName;
            // Strip the leading "llm.<name>" so a block named e.g. "temperature" cannot
            // match a rule on ConfigKey.TEMPERATURE when another key of that block failed.
            String body = message.startsWith(prefix)
                    ? message.substring(prefix.length())
                    : message;
            List<String> notes = new ArrayList<>();
            for (PolicyRule<?> rule : appliedRules) {
                if (mentionsKey(body, rule.key().path()) && !message.contains(rule.origin())) {
                    String verb = rule.rule().action() == KeyRule.Action.IGNORE
                            ? "removed by "
                            : "set by ";
                    notes.add(verb + rule.origin());
                }
            }
            if (notes.isEmpty()) {
                return error;
            }
            return new ConfigValidationException(
                    message + " (" + String.join("; ", notes) + ")", error.getCause());
        }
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
            return new Applied(raw, List.of(), List.of(), List.of());
        }
        Config block = raw;
        List<PolicyEffect> effects = new ArrayList<>();
        List<Message> messages = new ArrayList<>();
        List<PolicyRule<?>> appliedRules = new ArrayList<>();
        Set<ConfigKey<?>> decided = new HashSet<>();
        for (PolicyRule<?> rule : rules) {
            if (!decided.contains(rule.key()) && rule.scope().matches(name, raw)) {
                decided.add(rule.key());
                block = applyOne(name, raw, block, rule, effects, messages, appliedRules);
            }
        }
        return new Applied(block, List.copyOf(effects), List.copyOf(messages),
                List.copyOf(appliedRules));
    }

    private static <V> Config applyOne(String name, Config raw, Config block, PolicyRule<V> rule,
            List<PolicyEffect> effects, List<Message> messages, List<PolicyRule<?>> appliedRules) {
        ConfigKey<V> key = rule.key();
        String where = "llm." + name + "." + key.path();
        // Typesafe Config's hasPath("a.b") returns false rather than throwing when "a" is
        // not an object, and withValue("a.b", ...) would silently replace "a = true" with a
        // block. Refuse a malformed parent explicitly so the rule never hides a typo.
        int dot = key.path().indexOf('.');
        if (dot != -1) {
            String parent = key.path().substring(0, dot);
            if (raw.hasPath(parent)
                    && raw.getValue(parent).valueType() != ConfigValueType.OBJECT) {
                ConfigValue bad = raw.getValue(parent);
                throw new ConfigValidationException("llm." + name + "." + parent
                        + " must be a block, but is of type " + bad.valueType() + " ("
                        + bad.origin().description() + "), so " + where + " cannot be checked"
                        + " by " + rule.origin() + ".");
            }
        }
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
                if (set) {
                    effects.add(new PolicyEffect(key, PolicyEffect.Effect.IGNORED));
                    messages.add(new Message(Level.WARN, where + " is set ("
                            + originOf(raw, key) + ") and is ignored by "
                            + rule.origin() + "."));
                    appliedRules.add(rule);
                }
                // Always remove from the raw block so an explicit `= null` cleared in a
                // higher layer does not shadow the library's own defaults afterwards.
                return block.withoutPath(key.path());
            }
            case FORCE -> {
                V value = rule.rule().value().orElseThrow();
                ConfigValue forced = key.toHocon(value, rule.origin());
                effects.add(new PolicyEffect(key, PolicyEffect.Effect.FORCED));
                appliedRules.add(rule);
                if (set && !sameValue(name, raw, key, value)) {
                    messages.add(new Message(Level.WARN, where + replaced(raw, key, forced)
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
                appliedRules.add(rule);
                messages.add(new Message(Level.DEBUG, where + " is not set, and is given a"
                        + " value by " + rule.origin() + "."));
                return block.withValue(key.path(), key.toHocon(value, rule.origin()));
            }
        }
        throw new IllegalStateException("Unhandled action: " + rule.rule().action());
    }

    private static String originOf(Config raw, ConfigKey<?> key) {
        return raw.getValue(key.path()).origin().description();
    }

    private static String replaced(Config raw, ConfigKey<?> key, ConfigValue forced) {
        if (key.secret()) {
            return " is set (" + originOf(raw, key) + ") and is replaced";
        }
        return " = " + renderValue(key, raw.getValue(key.path())) + " (" + originOf(raw, key)
                + ") is replaced with " + renderValue(key, forced);
    }

    private static String renderValue(ConfigKey<?> key, ConfigValue value) {
        ConfigRenderOptions concise = ConfigRenderOptions.concise();
        if (key == ConfigKey.BASE_URL) {
            if (value.valueType() == ConfigValueType.STRING) {
                return ConfigValueFactory
                        .fromAnyRef(LlmConfig.withoutUserInfo((String) value.unwrapped()))
                        .render(concise);
            }
            // A malformed non-string base-url may still contain credentials inside a list or
            // object, so print only its type rather than its raw contents.
            return value.valueType().name();
        }
        return value.render(concise);
    }

    /**
     * Tells whether the file's value is the forced value, read as the key's type.
     *
     * @implNote Read through the typed getters — and for {@code memory}, through
     *     {@link LlmConfig#parseMemory(String, Config)} — rather than compared as text or raw
     *     maps, so that {@code 60s} equals {@code Duration.ofSeconds(60)}, {@code 0} equals
     *     {@code 0.0}, and a {@code token-window} block omitting
     *     {@code allow-remote-token-counting} equals {@code new TokenWindow(..., false)}. A
     *     file value of the wrong type or a malformed memory block counts as different.
     */
    private static boolean sameValue(
            String name, Config raw, ConfigKey<?> key, Object forcedValue) {
        String path = key.path();
        try {
            if (forcedValue instanceof Double d) {
                return Double.compare(raw.getDouble(path), d) == 0;
            }
            if (forcedValue instanceof Duration d) {
                return raw.getDuration(path).equals(d);
            }
            if (forcedValue instanceof Boolean b) {
                return raw.getBoolean(path) == b;
            }
            if (forcedValue instanceof String s) {
                return raw.getString(path).equals(s);
            }
            if (forcedValue instanceof MemoryConfig memory) {
                Config memoryOnly = ConfigFactory.empty().withValue(path, raw.getValue(path));
                return memory.equals(LlmConfig.parseMemory(name, memoryOnly));
            }
            throw new IllegalStateException("Unhandled key type: " + key.type().getName());
        } catch (ConfigException | ConfigValidationException differentOrMalformed) {
            return false;
        }
    }

    private static boolean mentionsKey(String text, String keyPath) {
        return Pattern.compile("(?<![\\p{Alnum}_-])" + Pattern.quote(keyPath)
                + "(?![\\p{Alnum}_-])").matcher(text).find();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof KeyPolicy that && rules.equals(that.rules);
    }

    @Override
    public int hashCode() {
        return rules.hashCode();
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
         *     block, or has the same scope, so that this rule could never apply, or if a
         *     rule value does not match the key's type (via raw types)
         */
        public <V> Builder rule(BlockScope scope, ConfigKey<V> key, KeyRule<V> rule) {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(rule, "rule");
            if (rule.value().isPresent() && !key.type().isInstance(rule.value().get())) {
                throw new IllegalArgumentException("Key " + key + " expects a "
                        + key.type().getSimpleName() + " value, but got "
                        + rule.value().get().getClass().getSimpleName());
            }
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
