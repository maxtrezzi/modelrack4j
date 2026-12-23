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

import com.typesafe.config.ConfigValue;
import com.typesafe.config.ConfigValueFactory;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;

/**
 * A configuration key that a {@link KeyPolicy} rule may act on, with the Java type of its
 * value.
 *
 * <p>The set is closed: a rule can name only the constants of this class. {@code provider}
 * and {@code model-name} are absent because a rule's scope is decided on them;
 * {@code description} changes nothing in the model; {@code custom-properties} belongs to the
 * application through {@link CustomPropertiesHandler} (ADR-0069, point 3).
 *
 * @param <V> the type of a value a {@link KeyRule#force(Object)} or
 *     {@link KeyRule#defaultTo(Object)} gives this key
 */
public final class ConfigKey<V> {

    /** {@code temperature}. Without it, the provider's own default applies. */
    public static final ConfigKey<Double> TEMPERATURE =
            new ConfigKey<>("temperature", Double.class, false, ConfigValueFactory::fromAnyRef);

    /**
     * {@code timeout}. A rule value is written to HOCON as a duration in nanoseconds, because
     * the {@code java.time} text {@code PT30S} is not a HOCON duration.
     */
    public static final ConfigKey<Duration> TIMEOUT =
            new ConfigKey<>("timeout", Duration.class, false, ConfigKey::durationValue);

    /** {@code log-requests}. */
    public static final ConfigKey<Boolean> LOG_REQUESTS =
            new ConfigKey<>("log-requests", Boolean.class, false, ConfigValueFactory::fromAnyRef);

    /** {@code log-responses}. */
    public static final ConfigKey<Boolean> LOG_RESPONSES =
            new ConfigKey<>("log-responses", Boolean.class, false, ConfigValueFactory::fromAnyRef);

    /** {@code streaming}. */
    public static final ConfigKey<Boolean> STREAMING =
            new ConfigKey<>("streaming", Boolean.class, false, ConfigValueFactory::fromAnyRef);

    /** {@code moderation.enabled}. */
    public static final ConfigKey<Boolean> MODERATION_ENABLED = new ConfigKey<>(
            "moderation.enabled", Boolean.class, false, ConfigValueFactory::fromAnyRef);

    /**
     * {@code base-url}. Any user-info part (such as {@code user:password@}) is hidden from
     * log lines, as in {@link LlmConfig#toString()}.
     */
    public static final ConfigKey<String> BASE_URL =
            new ConfigKey<>("base-url", String.class, false, ConfigValueFactory::fromAnyRef);

    /** {@code api-key}. Its value is never printed, in a log line or in an error. */
    public static final ConfigKey<String> API_KEY =
            new ConfigKey<>("api-key", String.class, true, ConfigValueFactory::fromAnyRef);

    /**
     * {@code memory}, the whole block. A {@code force} replaces the file's block entirely; it
     * does not merge with it. Its value is never printed, in a log line or in an error.
     */
    public static final ConfigKey<MemoryConfig> MEMORY =
            new ConfigKey<>("memory", MemoryConfig.class, true, ConfigKey::memoryBlock);

    private static final List<ConfigKey<?>> ALL = List.of(TEMPERATURE, TIMEOUT, LOG_REQUESTS,
            LOG_RESPONSES, STREAMING, MODERATION_ENABLED, BASE_URL, API_KEY, MEMORY);

    private final String path;
    private final Class<V> type;
    private final boolean secret;
    private final ToHocon<V> toHocon;

    @FunctionalInterface
    private interface ToHocon<V> {
        ConfigValue convert(String where, V value, String origin);
    }

    private ConfigKey(String path, Class<V> type, boolean secret,
            BiFunction<V, String, ConfigValue> toHocon) {
        this(path, type, secret, (where, value, origin) -> toHocon.apply(value, origin));
    }

    private ConfigKey(String path, Class<V> type, boolean secret, ToHocon<V> toHocon) {
        this.path = path;
        this.type = type;
        this.secret = secret;
        this.toHocon = toHocon;
    }

    /**
     * Returns every key a rule may act on.
     *
     * @return the keys, in a fixed order
     */
    public static List<ConfigKey<?>> all() {
        return ALL;
    }

    /**
     * Returns the key as the configuration file spells it, relative to the block.
     *
     * @return the path, for example {@code moderation.enabled}
     */
    public String path() {
        return path;
    }

    /**
     * Returns the Java type of this key's rule values.
     *
     * @return the type
     */
    public Class<V> type() {
        return type;
    }

    /**
     * Tells whether this key's value is hidden from every message.
     *
     * @return true for {@code api-key} and {@code memory}
     */
    public boolean secret() {
        return secret;
    }

    /**
     * Converts a rule value to the HOCON value the configuration file would hold.
     *
     * @param where the block-qualified path, such as {@code llm.SL.timeout}, for overflow errors
     * @param value the rule value
     * @param origin where the value comes from, for the messages of a later validation
     * @return the HOCON value
     */
    ConfigValue toHocon(String where, V value, String origin) {
        return toHocon.convert(where, Objects.requireNonNull(value, "value"), origin);
    }

    private static ConfigValue durationValue(String where, Duration value, String origin) {
        try {
            return ConfigValueFactory.fromAnyRef(value.toNanos() + "ns", origin);
        } catch (ArithmeticException overflow) {
            // Typesafe Config's getDuration() returns Duration.ofNanos(long), so a duration
            // that overflows long nanoseconds cannot be represented as a HOCON duration.
            throw new ConfigValidationException(where + " is out of range (" + origin + "): "
                    + value, overflow);
        }
    }

    private static ConfigValue memoryBlock(MemoryConfig memory, String origin) {
        Map<String, Object> block = new LinkedHashMap<>();
        if (memory instanceof MemoryConfig.MessageWindow window) {
            block.put("type", "message-window");
            block.put("max-messages", window.maxMessages());
        } else if (memory instanceof MemoryConfig.TokenWindow window) {
            block.put("type", "token-window");
            block.put("max-tokens", window.maxTokens());
            block.put("allow-remote-token-counting", window.allowRemoteTokenCounting());
        } else {
            // MemoryConfig is sealed, but Java 17 has no pattern switch to check this chain.
            throw new IllegalStateException(
                    "Unhandled memory variant: " + memory.getClass().getName());
        }
        return ConfigValueFactory.fromMap(block, origin);
    }

    /**
     * Returns the path, so that a message reads as the configuration file does.
     *
     * @return the path
     */
    @Override
    public String toString() {
        return path;
    }
}
