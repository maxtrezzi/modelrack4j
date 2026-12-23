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
import com.typesafe.config.ConfigObject;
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
import java.util.function.Predicate;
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
 * different value, are logged at {@code WARN}; a {@code defaultTo} that fills a key in is
 * logged at {@code DEBUG}. The lines are written when the bundle is built, and also when a
 * reload keeps the bundle but finds a new value that a rule overrides (ADR-0070). The values of
 * {@code api-key} and {@code memory} are never printed, and user-info in {@code base-url} is
 * hidden as in {@link LlmConfig#toString()}.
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

    /** Severity of a log line. */
    enum Level { WARN, DEBUG }

    /**
     * A log line about one key.
     *
     * @param level its severity
     * @param key the key the rule acted on
     * @param overridden the file's value that the rule ignored or replaced, or null when the
     *     file set none. It may be a secret: it is only compared, never printed
     * @param text the line
     */
    record Message(Level level, ConfigKey<?> key, ConfigValue overridden, String text) {

        /**
         * Tells whether another load said the same thing about the same value.
         *
         * @implNote Not {@code equals}: the text names a line, which moves when something
         *     above it is edited. {@link ConfigValue} compares without its origin.
         */
        boolean repeats(Message other) {
            return key == other.key && Objects.equals(overridden, other.overridden);
        }

        void log() {
            if (level == Level.WARN) {
                log.warn(text);
            } else {
                log.debug(text);
            }
        }

        /** Leaves the overridden value out, because it may be a secret. */
        @Override
        public String toString() {
            return level + " " + text;
        }
    }

    /**
     * One block as the layers wrote it.
     *
     * @param name the block name
     * @param raw the block after the layers are merged and resolved, without the library's
     *     defaults
     * @param written the root of the merged layers before they are resolved, which says where a
     *     key is written
     */
    private record Source(String name, Config raw, ConfigObject written) {

        String path(String key) {
            return SnapshotLoader.ROOT_PATH + "." + name + "." + key;
        }

        /**
         * Says where a key is written.
         *
         * @param key the key's path inside the block, which the block sets
         * @return the file and line, or where the value comes from when that is all there is
         * @implNote Resolving replaces the origin of a value written as {@code ${VAR}} with the
         *     origin of what it stands for: {@code env variables}, or the line that defines
         *     another key. A message that says to remove the key would then point at a line that
         *     must stay, so the origin is read before resolving. A block that is itself written
         *     as a substitution cannot be read then. For its keys the message says that the
         *     place is the value's.
         */
        String originOf(String key) {
            ConfigValue value = member(member(written, SnapshotLoader.ROOT_PATH), name);
            for (String step : key.split("\\.")) {
                value = member(value, step);
            }
            return value != null
                    ? value.origin().description()
                    : "value from " + raw.getValue(key).origin().description();
        }

        private static ConfigValue member(ConfigValue parent, String key) {
            try {
                return parent instanceof ConfigObject object ? object.get(key) : null;
            } catch (ConfigException.NotResolved substituted) {
                return null;
            }
        }
    }

    /**
     * What applying the policy to one block produced.
     *
     * @param block the block the library's parse reads next
     * @param effects what the rules changed, in declaration order
     * @param messages the log lines that go with them
     * @param appliedRules the rules that changed or removed a key in this block, used to
     *     name the rule when later validation rejects that key (ADR-0069, point 7)
     */
    record Applied(Config block, List<PolicyEffect> effects, List<Message> messages,
            List<PolicyRule<?>> appliedRules) {

        /**
         * Returns the log lines that an earlier load of the same block did not have.
         *
         * @param earlier the lines of that load
         * @return the lines about a value it did not find (ADR-0070)
         */
        List<Message> messagesNotIn(List<Message> earlier) {
            return messages.stream()
                    .filter(message -> earlier.stream().noneMatch(message::repeats))
                    .toList();
        }

        /**
         * Names the rule that supplied or removed the key this library refused.
         *
         * @param error a failure raised by this library for this block
         * @return an exception that also names the rule, or {@code error} itself when it is
         *     about no key, or about one that no rule changed
         */
        ConfigValidationException attribute(ConfigValidationException error) {
            return naming(error, rule -> rule.key().path().equals(error.key()));
        }

        /**
         * Names the rules behind the keys that a provider's refusal mentions.
         *
         * @param blockName the configuration block name
         * @param error a failure raised by the provider's factory for this block
         * @return an exception that also names the rules, or {@code error} itself when it
         *     mentions no key that a rule changed
         * @implNote A factory can only say in words which key it refuses, so here the message
         *     is searched. That is safe for a provider and not for this library's own
         *     messages: a factory receives an {@link LlmConfig}, which has no file or line, so
         *     its message holds no path that could look like a key.
         */
        ConfigValidationException attributeProviderRefusal(
                String blockName, ConfigValidationException error) {
            String message = Objects.requireNonNullElse(error.getMessage(), "");
            String prefix = SnapshotLoader.ROOT_PATH + "." + blockName;
            // Without the leading "llm.<name>", so that a block called "temperature" does not
            // match a rule on that key when the provider refuses another one.
            String body = message.startsWith(prefix)
                    ? message.substring(prefix.length())
                    : message;
            return naming(error, rule -> mentionsKey(body, rule.key().path()));
        }

        private ConfigValidationException naming(
                ConfigValidationException error, Predicate<PolicyRule<?>> concerned) {
            List<String> notes = new ArrayList<>();
            for (PolicyRule<?> rule : appliedRules) {
                if (concerned.test(rule)) {
                    String verb = rule.rule().action() == KeyRule.Action.IGNORE
                            ? "removed by "
                            : "set by ";
                    notes.add(verb + rule.origin());
                }
            }
            if (notes.isEmpty()) {
                return error;
            }
            ConfigValidationException named = new ConfigValidationException(
                    error.getMessage() + " (" + String.join("; ", notes) + ")",
                    error.getCause(), error.key());
            // The place that refused the value, which is more use than this line.
            named.setStackTrace(error.getStackTrace());
            return named;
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
     * @param raw the block after the layers are merged and resolved, without the library's
     *     defaults
     * @param written the root of the same merged layers before they are resolved, used only to
     *     say where a key is written
     * @return the block to parse, the effects, and the messages to log
     * @throws ConfigValidationException if a {@code reject} rule covers a key the block sets,
     *     or a rule cannot be applied to the block as written
     */
    Applied apply(String name, Config raw, ConfigObject written) {
        if (rules.isEmpty()) {
            return new Applied(raw, List.of(), List.of(), List.of());
        }
        Source source = new Source(name, raw, written);
        Config block = raw;
        List<PolicyEffect> effects = new ArrayList<>();
        List<Message> messages = new ArrayList<>();
        List<PolicyRule<?>> appliedRules = new ArrayList<>();
        Set<ConfigKey<?>> decided = new HashSet<>();
        for (PolicyRule<?> rule : rules) {
            if (!decided.contains(rule.key()) && rule.scope().matches(name, raw)) {
                decided.add(rule.key());
                block = applyOne(source, block, rule, effects, messages, appliedRules);
            }
        }
        return new Applied(block, List.copyOf(effects), List.copyOf(messages),
                List.copyOf(appliedRules));
    }

    private static <V> Config applyOne(Source source, Config block, PolicyRule<V> rule,
            List<PolicyEffect> effects, List<Message> messages, List<PolicyRule<?>> appliedRules) {
        ConfigKey<V> key = rule.key();
        Config raw = source.raw();
        String where = source.path(key.path());
        // Typesafe Config's hasPath("a.b") returns false rather than throwing when "a" is
        // not an object, and withValue("a.b", ...) would silently replace "a = true" with a
        // block. Refuse a malformed parent explicitly so the rule never hides a typo.
        int dot = key.path().indexOf('.');
        if (dot != -1) {
            String parent = key.path().substring(0, dot);
            if (raw.hasPath(parent)
                    && raw.getValue(parent).valueType() != ConfigValueType.OBJECT) {
                throw new ConfigValidationException(source.path(parent)
                        + " must be a block, but is of type " + raw.getValue(parent).valueType()
                        + " (" + source.originOf(parent) + "), so " + where
                        + " cannot be checked by " + rule.origin() + ".");
            }
        }
        ConfigValue set = raw.hasPath(key.path()) ? raw.getValue(key.path()) : null;
        switch (rule.rule().action()) {
            case REJECT -> {
                if (set != null) {
                    throw new ConfigValidationException(where + " is set ("
                            + source.originOf(key.path()) + "), but " + rule.origin()
                            + " forbids it. Remove it from the file.");
                }
                return block;
            }
            case IGNORE -> {
                if (set != null) {
                    effects.add(new PolicyEffect(key, PolicyEffect.Effect.IGNORED));
                    messages.add(new Message(Level.WARN, key, set, where + " is set ("
                            + source.originOf(key.path()) + ") and is ignored by "
                            + rule.origin() + "."));
                    appliedRules.add(rule);
                }
                // Always remove from the raw block so an explicit `= null` cleared in a
                // higher layer does not shadow the library's own defaults afterwards.
                return block.withoutPath(key.path());
            }
            case FORCE -> {
                V value = rule.rule().value().orElseThrow();
                ConfigValue forced = key.toHocon(where, value, rule.origin());
                effects.add(new PolicyEffect(key, PolicyEffect.Effect.FORCED));
                appliedRules.add(rule);
                if (set != null && !sameValue(source.name(), raw, key, value)) {
                    messages.add(new Message(Level.WARN, key, set, where
                            + replaced(source.originOf(key.path()), key, set, value, forced)
                            + " by " + rule.origin() + "."));
                }
                return block.withValue(key.path(), forced);
            }
            case DEFAULT -> {
                if (set != null) {
                    return block;
                }
                V value = rule.rule().value().orElseThrow();
                effects.add(new PolicyEffect(key, PolicyEffect.Effect.DEFAULTED));
                appliedRules.add(rule);
                messages.add(new Message(Level.DEBUG, key, null, where + " is not set, and is"
                        + " given a value by " + rule.origin() + "."));
                return block.withValue(key.path(), key.toHocon(where, value, rule.origin()));
            }
        }
        throw new IllegalStateException("Unhandled action: " + rule.rule().action());
    }

    private static String replaced(String origin, ConfigKey<?> key, ConfigValue set,
            Object forcedValue, ConfigValue forced) {
        if (key.secret()) {
            return " is set (" + origin + ") and is replaced";
        }
        String replacement = forcedValue instanceof Duration duration
                ? ConfigValueFactory.fromAnyRef(inHoconUnits(duration)).render()
                : renderValue(key, forced);
        return " = " + renderValue(key, set) + " (" + origin + ") is replaced with "
                + replacement;
    }

    /**
     * Writes a duration as a person would write it in the file.
     *
     * @implNote Not {@code Duration.toString()}: whoever reads the log may copy the value into
     *     the file, and HOCON refuses {@code PT1M}. The value given to the parse stays in
     *     nanoseconds (ADR-0069, point 7); that is exact but hard to read. It was built before
     *     this is called, so {@code toNanos()} cannot overflow here.
     */
    private static String inHoconUnits(Duration duration) {
        long nanos = duration.toNanos();
        if (nanos % 1_000_000_000 == 0) {
            return nanos / 1_000_000_000 + "s";
        }
        if (nanos % 1_000_000 == 0) {
            return nanos / 1_000_000 + "ms";
        }
        return nanos + "ns";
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
