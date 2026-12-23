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
import com.typesafe.config.ConfigObject;
import com.typesafe.config.ConfigRenderOptions;
import com.typesafe.config.ConfigValue;
import com.typesafe.config.ConfigValueType;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * One named configuration block, parsed and validated.
 *
 * <p>This is an immutable record, and that is load-bearing rather than stylistic: reload
 * detects per-name changes by record equality on this type and on
 * {@link LlmBundle#policyEffects()}, so two blocks that parse to equal values with the same
 * key-rule effects keep their bundle rather than rebuilding it. Every component therefore has
 * value equality.
 *
 * <p>Validation happens in the compact constructor, so an instance that exists is valid.
 * Capability checks that depend on the provider — whether it can moderate, how it counts
 * tokens, whether it takes a key or needs an address — are not here, because this type does
 * not know which provider it names; those run during registry build against the provider's
 * own factory.
 *
 * @param name the configuration name, as written in the config file, e.g. {@code SL}
 * @param description a short human-readable note on what this configuration is for, or
 *     empty when the file does not say
 * @param provider the provider id, matched against the factories on the classpath
 * @param apiKey the credential, or empty when the block sets none. Whether a block may or
 *     must set one depends on the provider (ADR-0062)
 * @param baseUrl the address of the server to call, or empty to use the provider's own
 *     default. Whether a block may or must set one depends on the provider (ADR-0062)
 * @param modelName the provider's model identifier
 * @param temperature sampling temperature, or empty to accept the provider's default
 * @param timeout request timeout, always positive
 * @param logRequests whether the provider should log requests
 * @param logResponses whether the provider should log responses
 * @param streaming whether a {@code StreamingChatModel} is built alongside the chat model
 * @param memory how conversation memory is bounded, or empty for no memory provider
 * @param moderationEnabled whether a {@code ModerationModel} is built
 * @param customPropertiesText the block's {@code custom-properties} section rendered as JSON,
 *     or {@code "{}"} when it has none. The library carries it and never reads inside it
 */
public record LlmConfig(
        String name,
        Optional<String> description,
        String provider,
        Optional<String> apiKey,
        Optional<String> baseUrl,
        String modelName,
        Optional<Double> temperature,
        Duration timeout,
        boolean logRequests,
        boolean logResponses,
        boolean streaming,
        Optional<MemoryConfig> memory,
        boolean moderationEnabled,
        String customPropertiesText) {

    /** The optional sub-block whose contents this library carries but never interprets. */
    static final String CUSTOM_PROPERTIES = "custom-properties";

    /** What {@link #customPropertiesText()} holds when the file has no such block. */
    static final String EMPTY_CUSTOM_PROPERTIES = "{}";

    /**
     * Validates every component.
     *
     * @throws NullPointerException if {@code name}, {@code timeout},
     *     {@code customPropertiesText}, or any {@link Optional} wrapper is null
     * @throws ConfigValidationException if {@code provider} or {@code modelName} is null or
     *     blank, if {@code name} or a present optional string is blank, or if {@code timeout}
     *     or {@code temperature} is out of range
     */
    public LlmConfig {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(apiKey, "apiKey");
        Objects.requireNonNull(baseUrl, "baseUrl");
        Objects.requireNonNull(temperature, "temperature");
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(customPropertiesText, "customPropertiesText");
        requireText(name, name, "name");
        requireText(name, provider, "provider");
        requireText(name, modelName, "model-name");
        Objects.requireNonNull(timeout, "timeout");

        requireNotBlankIfPresent(name, description, "description");
        requireNotBlankIfPresent(name, apiKey, "api-key");
        requireNotBlankIfPresent(name, baseUrl, "base-url");
        if (timeout.isZero() || timeout.isNegative()) {
            throw refused(name, "timeout", "must be positive, was " + timeout);
        }
        // Providers disagree on the upper bound, so this only rejects values no provider
        // accepts rather than pretending to know each provider's ceiling. NaN is checked
        // explicitly because it compares false to both bounds, and it can arrive from a file
        // as well as from a key rule: Typesafe Config reads the text NaN as that number.
        if (temperature.isPresent()) {
            double value = temperature.get();
            if (Double.isNaN(value) || value < 0.0 || value > 2.0) {
                throw refused(name, "temperature",
                        "must be between 0.0 and 2.0, was " + value);
            }
        }
    }

    /**
     * Refuses an optional value that is present but blank.
     *
     * @implNote Present-but-blank is a mistake rather than a way to say "none": HOCON
     *     already has one, and {@code key = null} removes the key outright. For
     *     {@code api-key} a blank value would otherwise reach the provider as an empty
     *     credential, and for {@code base-url} as an address with no host.
     */
    private static void requireNotBlankIfPresent(
            String name, Optional<String> value, String key) {
        if (value.isPresent() && value.get().isBlank()) {
            throw refused(name, key, "is present but blank. Remove the key, or set it to null"
                    + " to clear one set by a lower layer");
        }
    }

    /** A failure about one key, which carries the key so that a rule on it can be named. */
    private static ConfigValidationException refused(String name, String key, String what) {
        return new ConfigValidationException("llm." + name + "." + key + " " + what, null, key);
    }

    private static void requireText(String name, String value, String key) {
        if (value == null || value.isBlank()) {
            throw new ConfigValidationException(
                    "llm." + name + "." + key + " is required and must not be blank");
        }
    }

    /**
     * Returns every component, with the three that may hold a credential redacted:
     * {@link #apiKey()} whenever it is present, the user-info part of {@link #baseUrl()}
     * whenever it has one, and {@link #customPropertiesText()} whenever it is not empty.
     *
     * @return a description safe to log
     * @implNote The generated {@code toString()} of a record prints every component, and
     *     {@link #apiKey()} holds the credential after substitution — the real key, not the
     *     {@code ${VAR}} the file was written with. This record is public and reachable as
     *     {@code registry.get(name).config()}, so one {@code log.info("{}", config)} in an
     *     application would put the key in a log file. The same reasoning already applies to
     *     {@link ConfigSource#id()}, which the library itself prints.
     *     <p>A {@code base-url} is printed, because which server a block calls is what a
     *     reader of a log line needs to know. Only its user-info is replaced: a URL of the form
     *     {@code https://user:secret@host} carries a credential in the address itself.
     *     <p>A custom property is redacted for the same reason and one step further: a
     *     substitution resolves inside that block too, so the library has to assume a property
     *     may be a credential. Not even the key names are printed, because a block with one
     *     key is identified by that key alone. {@code {}} is printed as itself, since an empty
     *     block hides nothing.
     *     <p>Only {@code toString()} changes. {@code equals} and {@code hashCode} stay as the
     *     record generates them, because the per-name reload diff is record equality on this
     *     type (ADR-0006) and it has to keep seeing a changed key as a changed configuration.
     */
    @Override
    public String toString() {
        return "LlmConfig[name=" + name
                + ", description=" + description
                + ", provider=" + provider
                + ", apiKey=" + (apiKey.isPresent() ? "***" : apiKey)
                + ", baseUrl=" + baseUrl.map(LlmConfig::withoutUserInfo)
                + ", modelName=" + modelName
                + ", temperature=" + temperature
                + ", timeout=" + timeout
                + ", logRequests=" + logRequests
                + ", logResponses=" + logResponses
                + ", streaming=" + streaming
                + ", memory=" + memory
                + ", moderationEnabled=" + moderationEnabled
                + ", customPropertiesText=" + (EMPTY_CUSTOM_PROPERTIES.equals(customPropertiesText)
                        ? EMPTY_CUSTOM_PROPERTIES
                        : "***")
                + ']';
    }

    /**
     * Replaces the user-info part of a URL with {@code ***}.
     *
     * @param url the configured address, which may not be a valid URL
     * @return the same text with everything between the scheme and the last {@code @}
     *     replaced, or unchanged when there is no {@code @}
     * @implNote Done on the text rather than through {@link java.net.URI}, because the value
     *     has not been checked to be a URL and a parse failure here would make a
     *     configuration's {@code toString()} throw. The last {@code @} of the whole text is
     *     used rather than the last one inside the authority: a password written with an
     *     unencoded {@code /}, {@code ?} or {@code #} ends the authority early by the rules,
     *     and a parse by the rules then printed the rest of the password. The cost is that an
     *     {@code @} in a path or a query hides the host as well, which only makes a log line
     *     less informative. Hiding too much is the side this record already errs on — it hides
     *     the whole custom-properties block for the same reason (ADR-0047).
     */
    static String withoutUserInfo(String url) {
        int scheme = url.indexOf("://");
        int start = scheme < 0 ? 0 : scheme + 3;
        int at = url.lastIndexOf('@');
        return at < start ? url : url.substring(0, start) + "***" + url.substring(at);
    }

    /**
     * Parses one named block. The block is expected to already carry the library's defaults
     * as a fallback layer, so every optional key is present by the time this reads it.
     *
     * @param name the configuration name
     * @param block the merged, resolved config for that name
     * @return the validated configuration
     * @throws NullPointerException if either argument is null
     * @throws ConfigValidationException if the block is malformed or a value is invalid
     */
    public static LlmConfig fromBlock(String name, Config block) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(block, "block");
        BlockReader reader = new BlockReader(block);
        try {
            Optional<String> description = optionalString(reader, "description");
            String provider = reader.string("provider");
            Optional<String> apiKey = optionalString(reader, "api-key");
            Optional<String> baseUrl = optionalString(reader, "base-url");
            String modelName = reader.string("model-name");
            Optional<Double> temperature = reader.has("temperature")
                    ? Optional.of(reader.dbl("temperature"))
                    : Optional.<Double>empty();
            Duration timeout = reader.duration("timeout");
            boolean logRequests = reader.bool("log-requests");
            boolean logResponses = reader.bool("log-responses");
            boolean streaming = reader.bool("streaming");
            Supplier<Optional<MemoryConfig>> memory = readMemory(name, reader);
            boolean moderation = readModeration(name, reader);
            String customProperties = readCustomProperties(name, reader);

            // Before any validating record is built, so that a key the schema does not know
            // is named rather than reported as whatever the missing real key or range check
            // would have been. A block that is invalid in both ways is told about the unknown
            // key first, because that is usually what caused the other (ADR-0056).
            reader.requireNoUnknownKeys(name);
            reader.rethrowFirstFailure();

            return new LlmConfig(name, description, provider, apiKey, baseUrl, modelName,
                    temperature, timeout, logRequests, logResponses, streaming, memory.get(),
                    moderation, customProperties);
        } catch (ConfigException e) {
            throw new ConfigValidationException(
                    "llm." + name + " is not a valid configuration block: " + e.getMessage(), e);
        }
    }

    private static Optional<String> optionalString(BlockReader reader, String key) {
        return reader.has(key) ? Optional.of(reader.string(key)) : Optional.empty();
    }

    /**
     * Reads {@code moderation.enabled}, refusing a non-object {@code moderation} entry.
     *
     * @param name the configuration name, for the message
     * @param reader the block reader
     * @return whether moderation is enabled
     * @implNote Asking only for {@code moderation.enabled} lets Typesafe Config's
     *     {@code hasPath} return {@code false} when {@code moderation = true}, which then
     *     falls through to {@code requireNoUnknownKeys} and reports {@code moderation} as a
     *     key this library does not know instead of a malformed block.
     */
    private static boolean readModeration(String name, BlockReader reader) {
        if (!reader.has("moderation")) {
            return false;
        }
        ConfigValue value = reader.value("moderation");
        if (!(value instanceof ConfigObject)) {
            reader.refuse("llm." + name + ".moderation"
                    + " must be a block, but is of type " + value.valueType()
                    + " (" + value.origin().description() + ")");
            return false;
        }
        BlockReader moderation = reader.scoped("moderation");
        return moderation.has("enabled") && moderation.bool("enabled");
    }

    /**
     * Renders the {@code custom-properties} block as the text a handler receives.
     *
     * @param name the configuration name, for the message
     * @param reader the block reader
     * @return the block as JSON, or {@code "{}"} when the file has none
     * @implNote The library carries this as text and interprets none of it (ADR-0055).
     *     Rendering happens here, beside the parse, so that the recording of which paths the
     *     schema knows sees this one asked for like any other.
     */
    private static String readCustomProperties(String name, BlockReader reader) {
        if (!reader.has(CUSTOM_PROPERTIES)) {
            return EMPTY_CUSTOM_PROPERTIES;
        }
        ConfigValue value = reader.value(CUSTOM_PROPERTIES);
        if (!(value instanceof ConfigObject properties)) {
            reader.refuse("llm." + name + "." + CUSTOM_PROPERTIES
                    + " must be a block of values, but is of type " + value.valueType()
                    + " (" + value.origin().description() + ")");
            return EMPTY_CUSTOM_PROPERTIES;
        }
        return withoutClearedKeys(properties).render(ConfigRenderOptions.concise());
    }

    /**
     * Drops the keys a higher layer cleared with {@code = null}, at every depth.
     *
     * @param object the merged sub-block
     * @return the same block with cleared keys gone
     * @implNote Rendering the merged object keeps them, as {@code "max-retries":null}, so
     *     without this a cleared key would reach the application as an explicit null rather
     *     than as absent — which is not what clearing means, and disagrees with
     *     {@code hasPath}, which already answers false for it. ADR-0032 established the idiom
     *     for a value inside a block, and this is that same block one level down.
     */
    private static ConfigObject withoutClearedKeys(ConfigObject object) {
        ConfigObject kept = object;
        for (Map.Entry<String, ConfigValue> entry : object.entrySet()) {
            ConfigValue value = entry.getValue();
            if (value.valueType() == ConfigValueType.NULL) {
                kept = kept.withoutKey(entry.getKey());
            } else if (value instanceof ConfigObject nested) {
                kept = kept.withValue(entry.getKey(), withoutClearedKeys(nested));
            }
        }
        return kept;
    }

    /**
     * Parses a block holding only a {@code memory} entry, with the same schema checks as
     * {@link #fromBlock(String, Config)}.
     *
     * @param name the configuration name, for error messages
     * @param memoryOnly a config containing only the {@code memory} entry
     * @return the parsed memory configuration
     * @throws ConfigValidationException if the block is malformed, incomplete, or carries
     *     unknown keys
     */
    static MemoryConfig parseMemory(String name, Config memoryOnly) {
        BlockReader reader = new BlockReader(memoryOnly);
        try {
            Supplier<Optional<MemoryConfig>> memory = readMemory(name, reader);
            reader.requireNoUnknownKeys(name);
            reader.rethrowFirstFailure();
            return memory.get().orElseThrow();
        } catch (ConfigException e) {
            throw new ConfigValidationException(
                    "llm." + name + ".memory is not valid: " + e.getMessage(), e);
        }
    }

    /**
     * Reads the {@code memory} block, leaving the variant to be built once the whole block is
     * known to be readable.
     *
     * @param name the configuration name, for the messages
     * @param block the block reader, which also collects what is refused here
     * @return what builds the memory configuration, called only when nothing was refused
     */
    private static Supplier<Optional<MemoryConfig>> readMemory(String name, BlockReader block) {
        if (!block.has("memory")) {
            return Optional::empty;
        }
        ConfigValue value = block.value("memory");
        if (!(value instanceof ConfigObject)) {
            block.refuse("llm." + name + ".memory must be a block, but is of type "
                    + value.valueType() + " (" + value.origin().description() + ")");
            return Optional::empty;
        }
        BlockReader memory = block.scoped("memory");
        if (!memory.has("type")) {
            askForTheKeysOfEveryType(memory);
            memory.refuse("llm." + name + ".memory is present but memory.type is missing."
                    + " Supported values are message-window and token-window");
            return Optional::empty;
        }
        String type = memory.string("type");
        switch (type) {
            case "message-window" -> {
                refuseIfSetForType(name, memory, type, "max-tokens",
                        "allow-remote-token-counting");
                int maxMessages = memory.integer("max-messages");
                return () -> Optional.of(buildMemory(name, memory, "max-messages",
                        () -> new MemoryConfig.MessageWindow(maxMessages)));
            }
            case "token-window" -> {
                refuseIfSetForType(name, memory, type, "max-messages");
                int maxTokens = memory.integer("max-tokens");
                boolean remote = memory.has("allow-remote-token-counting")
                        && memory.bool("allow-remote-token-counting");
                return () -> Optional.of(buildMemory(name, memory, "max-tokens",
                        () -> new MemoryConfig.TokenWindow(maxTokens, remote)));
            }
            default -> {
                askForTheKeysOfEveryType(memory);
                memory.refuse("llm." + name + ".memory.type is '" + type + "' ("
                        + memory.value("type").origin().description() + ")."
                        + " Supported values are message-window and token-window");
                return Optional::empty;
            }
        }
    }

    /**
     * Records the keys of both memory types as known, for a block whose type says neither.
     *
     * @param memory a reader over the {@code memory} sub-block
     * @implNote Without it {@code memory { tpye = message-window, max-messages = 20 }} would
     *     report {@code max-messages} as unknown beside {@code tpye}. This is not the declared
     *     list ADR-0056 refuses: it is read only when the block is refused anyway, so a key
     *     missing here makes that message longer and never rejects a valid file.
     */
    private static void askForTheKeysOfEveryType(BlockReader memory) {
        memory.has("max-messages");
        memory.has("max-tokens");
        memory.has("allow-remote-token-counting");
    }

    /**
     * Builds the memory variant after unknown-key and missing-key checks have run, adding
     * the block name and value origin to any range failure.
     *
     * @param name the configuration name, for the message
     * @param memory a reader over the {@code memory} sub-block, for the value's origin
     * @param key the bound key ({@code max-messages} or {@code max-tokens})
     * @param variant how to build the variant from the values read
     * @return the validated memory variant
     * @throws ConfigValidationException naming {@code llm.<name>} and the value's origin
     * @implNote Deferring construction until after {@code requireNoUnknownKeys} and
     *     {@code rethrowFirstFailure} keeps a misspelling or missing key from being masked by
     *     a range failure (ADR-0056), and adds the block name and origin that
     *     {@link MemoryConfig}'s own constructors do not carry.
     */
    private static MemoryConfig buildMemory(
            String name, BlockReader memory, String key, Supplier<MemoryConfig> variant) {
        try {
            return variant.get();
        } catch (ConfigValidationException invalid) {
            throw new ConfigValidationException("llm." + name + "." + invalid.getMessage()
                    + " (" + memory.value(key).origin().description() + ")", invalid);
        }
    }

    /**
     * Refuses a memory key that belongs to the other variant.
     *
     * @param name the configuration name, for the message
     * @param memory a reader over the {@code memory} sub-block
     * @param type the configured memory type
     * @param inapplicable the keys the other variant uses
     * @implNote Asking for the key is what keeps it out of the closed-schema check, which
     *     would otherwise report it as a key this library does not know and tell the reader to
     *     check the spelling or move it to {@code custom-properties} — all three untrue of a
     *     key the reference lists (ADR-0056). It is still refused, because a block that sets
     *     {@code max-messages} beside {@code type = token-window} says two different things,
     *     and the one it does not mean is the one that would be ignored.
     */
    private static void refuseIfSetForType(
            String name, BlockReader memory, String type, String... inapplicable) {
        for (String key : inapplicable) {
            if (memory.has(key)) {
                memory.refuse("llm." + name + ".memory." + key
                        + " does not apply to memory.type = " + type + " ("
                        + memory.value(key).origin().description() + "). Remove it, or change"
                        + " the memory type.");
            }
        }
    }

    /**
     * Returns a builder initialised with the defaults from {@code modelrack4j-reference.conf}.
     *
     * <p>Handy for {@link io.github.maxtrezzi.modelrack4j.spi.ProviderFactory} tests and
     * programmatic construction without calling the 14-argument record constructor directly.
     * {@link Builder#name(String)}, {@link Builder#provider(String)} and
     * {@link Builder#modelName(String)} are required; every other field defaults to the same
     * value an omitted key gets in configuration.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns a builder initialised with this configuration's values.
     *
     * <p>Use this to derive a modified copy without repeating every component of the record.
     * Passing {@code null} to any optional setter ({@link Builder#description(String)},
     * {@link Builder#apiKey(String)}, {@link Builder#baseUrl(String)},
     * {@link Builder#temperature(Double)}, {@link Builder#memory(MemoryConfig)}) clears that
     * value back to empty.
     *
     * @return a new builder populated from this configuration
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Builds an {@link LlmConfig} with the library's documented defaults.
     *
     * <p>Defaults match {@code modelrack4j-reference.conf}: {@code timeout = 60s},
     * {@code logRequests = false}, {@code logResponses = false}, {@code streaming = false},
     * {@code moderationEnabled = false}, {@code customPropertiesText = "{}"}, and every
     * optional value empty. {@link #build()} delegates directly to the canonical record
     * constructor, so every validation rule runs identically.
     */
    public static final class Builder {

        private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

        private String name;
        private Optional<String> description = Optional.empty();
        private String provider;
        private Optional<String> apiKey = Optional.empty();
        private Optional<String> baseUrl = Optional.empty();
        private String modelName;
        private Optional<Double> temperature = Optional.empty();
        private Duration timeout = DEFAULT_TIMEOUT;
        private boolean logRequests;
        private boolean logResponses;
        private boolean streaming;
        private Optional<MemoryConfig> memory = Optional.empty();
        private boolean moderationEnabled;
        private String customPropertiesText = EMPTY_CUSTOM_PROPERTIES;

        private Builder() {
        }

        private Builder(LlmConfig config) {
            this.name = config.name;
            this.description = config.description;
            this.provider = config.provider;
            this.apiKey = config.apiKey;
            this.baseUrl = config.baseUrl;
            this.modelName = config.modelName;
            this.temperature = config.temperature;
            this.timeout = config.timeout;
            this.logRequests = config.logRequests;
            this.logResponses = config.logResponses;
            this.streaming = config.streaming;
            this.memory = config.memory;
            this.moderationEnabled = config.moderationEnabled;
            this.customPropertiesText = config.customPropertiesText;
        }

        /**
         * Sets the configuration name, e.g. {@code "SL"}. Required.
         *
         * @param name the configuration name, must not be null or blank
         * @return this builder
         */
        public Builder name(String name) {
            this.name = name;
            return this;
        }

        /**
         * Sets the human-readable description, or clears it when {@code null}.
         *
         * @param description the description, or {@code null} for empty
         * @return this builder
         */
        public Builder description(String description) {
            this.description = Optional.ofNullable(description);
            return this;
        }

        /**
         * Sets the provider id, matched against the factories on the classpath. Required.
         *
         * @param provider the provider id, must not be null or blank
         * @return this builder
         */
        public Builder provider(String provider) {
            this.provider = provider;
            return this;
        }

        /**
         * Sets the credential, or clears it when {@code null}.
         *
         * @param apiKey the API key, or {@code null} for empty
         * @return this builder
         */
        public Builder apiKey(String apiKey) {
            this.apiKey = Optional.ofNullable(apiKey);
            return this;
        }

        /**
         * Sets the address of the server to call, or clears it when {@code null}.
         *
         * @param baseUrl the server address, or {@code null} for empty
         * @return this builder
         */
        public Builder baseUrl(String baseUrl) {
            this.baseUrl = Optional.ofNullable(baseUrl);
            return this;
        }

        /**
         * Sets the provider's model identifier. Required.
         *
         * @param modelName the model identifier, must not be null or blank
         * @return this builder
         */
        public Builder modelName(String modelName) {
            this.modelName = modelName;
            return this;
        }

        /**
         * Sets the sampling temperature (0.0 to 2.0 inclusive), or clears it when {@code null}.
         *
         * @param temperature the sampling temperature, or {@code null} to accept the provider's
         *     default
         * @return this builder
         */
        public Builder temperature(Double temperature) {
            this.temperature = Optional.ofNullable(temperature);
            return this;
        }

        /**
         * Sets the request timeout. Defaults to 60 seconds.
         *
         * @param timeout the request timeout, must be positive and non-null
         * @return this builder
         */
        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        /**
         * Sets whether the provider should log requests. Defaults to {@code false}.
         *
         * @param logRequests whether to log requests
         * @return this builder
         */
        public Builder logRequests(boolean logRequests) {
            this.logRequests = logRequests;
            return this;
        }

        /**
         * Sets whether the provider should log responses. Defaults to {@code false}.
         *
         * @param logResponses whether to log responses
         * @return this builder
         */
        public Builder logResponses(boolean logResponses) {
            this.logResponses = logResponses;
            return this;
        }

        /**
         * Sets whether a {@code StreamingChatModel} should be built alongside the chat model.
         * Defaults to {@code false}.
         *
         * @param streaming whether streaming is enabled
         * @return this builder
         */
        public Builder streaming(boolean streaming) {
            this.streaming = streaming;
            return this;
        }

        /**
         * Sets how conversation memory is bounded, or clears it when {@code null}.
         *
         * @param memory the memory configuration, or {@code null} for no memory provider
         * @return this builder
         */
        public Builder memory(MemoryConfig memory) {
            this.memory = Optional.ofNullable(memory);
            return this;
        }

        /**
         * Sets whether a {@code ModerationModel} should be built. Defaults to {@code false}.
         *
         * @param moderationEnabled whether moderation is enabled
         * @return this builder
         */
        public Builder moderationEnabled(boolean moderationEnabled) {
            this.moderationEnabled = moderationEnabled;
            return this;
        }

        /**
         * Sets the block's {@code custom-properties} section rendered as JSON. Defaults to
         * {@code "{}"}.
         *
         * @param customPropertiesText the rendered JSON text, must not be null
         * @return this builder
         */
        public Builder customPropertiesText(String customPropertiesText) {
            this.customPropertiesText = customPropertiesText;
            return this;
        }

        /**
         * Validates every component and builds the configuration.
         *
         * @return the validated {@link LlmConfig}
         * @throws NullPointerException if {@code name}, {@code timeout}, or
         *     {@code customPropertiesText} is null
         * @throws ConfigValidationException if any required text is null or blank, if a present
         *     optional string is blank, or if {@code timeout} or {@code temperature} is out of
         *     range
         */
        public LlmConfig build() {
            return new LlmConfig(name, description, provider, apiKey, baseUrl, modelName,
                    temperature, timeout, logRequests, logResponses, streaming, memory,
                    moderationEnabled, customPropertiesText);
        }
    }
}
