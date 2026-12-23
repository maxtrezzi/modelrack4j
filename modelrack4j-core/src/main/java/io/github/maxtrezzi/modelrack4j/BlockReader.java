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
import com.typesafe.config.ConfigValue;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Reads one named configuration block and remembers which paths it was asked for.
 *
 * <p>The set of keys this library's schema knows is whatever {@link LlmConfig#fromBlock} asks
 * this reader for. Nothing declares it separately, which is the point: a declared list is a
 * second copy of the same truth, and the day someone adds a key to the parse and forgets the
 * list, every file using that key is rejected (ADR-0056).
 *
 * @implNote A value that is missing or has the wrong type is remembered rather than thrown on,
 *     so the pass always reaches the end and the recorded set is complete. Otherwise a block
 *     whose {@code model-name} is misspelled would stop the parse at {@code model-name}, and
 *     either hide the misspelling or report every key after it — {@code timeout},
 *     {@code streaming}, all of them present from the defaults — as unknown. A read that fails
 *     returns a placeholder, which nobody sees: {@link #rethrowFirstFailure()} throws before
 *     the values are used, with the exception Typesafe Config raised.
 */
final class BlockReader {

    private final Config block;
    private final String prefix;
    private final Set<String> asked;
    private final List<RuntimeException> failures;

    BlockReader(Config block) {
        this(Objects.requireNonNull(block, "block"), "", new HashSet<>(), new ArrayList<>());
    }

    private BlockReader(
            Config block, String prefix, Set<String> asked, List<RuntimeException> failures) {
        this.block = block;
        this.prefix = prefix;
        this.asked = asked;
        this.failures = failures;
    }

    /**
     * A reader over a sub-block, recording into the same set under a longer prefix.
     *
     * @param path the sub-block, which is itself recorded as known
     * @return a reader over it
     * @implNote It keeps the whole block and spells every path from there, so a failure names
     *     {@code memory.max-messages} as the file does, and not {@code max-messages}.
     */
    BlockReader scoped(String path) {
        record(path);
        return new BlockReader(block, prefix + path + ".", asked, failures);
    }

    /** @return whether the path is present, recording it as one the schema knows */
    boolean has(String path) {
        record(path);
        return block.hasPath(prefix + path);
    }

    /** @return the value, or {@code ""} when it is missing or is not text */
    String string(String path) {
        return read(path, block::getString, "");
    }

    /** @return the value, or {@code 0} when it is missing or is not a whole number */
    int integer(String path) {
        return read(path, block::getInt, 0);
    }

    /** @return the value, or {@code false} when it is missing or is not a boolean */
    boolean bool(String path) {
        return read(path, block::getBoolean, false);
    }

    /** @return the value, or {@code 0} when it is missing or is not a number */
    double dbl(String path) {
        return read(path, block::getDouble, 0.0);
    }

    /** @return the value, or zero when it is missing or is not a duration */
    Duration duration(String path) {
        return read(path, block::getDuration, Duration.ZERO);
    }

    /** @return the raw value of a path that {@link #has(String)} found */
    ConfigValue value(String path) {
        record(path);
        return block.getValue(prefix + path);
    }

    /**
     * Remembers a value the caller refuses, to be thrown by {@link #rethrowFirstFailure()}.
     *
     * @param message what is wrong, naming the block and the key
     */
    void refuse(String message) {
        failures.add(new ConfigValidationException(message));
    }

    private <V> V read(String path, Function<String, V> getter, V placeholder) {
        record(path);
        try {
            return getter.apply(prefix + path);
        } catch (ConfigException e) {
            failures.add(e);
            return placeholder;
        }
    }

    /**
     * Rejects every key in the block that the parse never asked for.
     *
     * @param name the configuration name, for the message
     * @throws ConfigValidationException naming every offending key with its layer and line
     * @implNote Enumerated with {@code entrySet()}, which yields leaf paths — so a misspelling
     *     inside {@code memory} is reported as {@code memory.max-mesages} rather than as
     *     {@code memory} — and which leaves out a key a higher layer cleared with
     *     {@code = null}, so ADR-0032's clearing idiom is not mistaken for a stray key.
     *     Everything under {@code custom-properties} is known by prefix: that block is the
     *     declared home for what this library does not interpret (ADR-0055).
     */
    void requireNoUnknownKeys(String name) {
        Map<String, ConfigValue> unknown = new TreeMap<>();
        for (Map.Entry<String, ConfigValue> entry : block.entrySet()) {
            String path = entry.getKey();
            if (!asked.contains(path) && !isUnderAKnownBlock(path)) {
                unknown.put(path, entry.getValue());
            }
        }
        if (unknown.isEmpty()) {
            return;
        }
        StringBuilder message = new StringBuilder("llm." + name + " has "
                + (unknown.size() == 1 ? "a key" : unknown.size() + " keys")
                + " this library does not know:");
        for (Map.Entry<String, ConfigValue> entry : unknown.entrySet()) {
            message.append("\n  ").append(entry.getKey())
                    .append(" (").append(entry.getValue().origin().description()).append(')');
        }
        message.append("\nCheck the spelling. Values your own application reads belong in the")
                .append(" block's ").append(LlmConfig.CUSTOM_PROPERTIES).append(" section,")
                .append(" which this library carries without reading.");
        throw new ConfigValidationException(message.toString());
    }

    /**
     * Throws the first failure the parse met, if it met any.
     *
     * @throws ConfigException if a value was missing or had the wrong type
     * @throws ConfigValidationException if the first failure was a value the caller refused
     */
    void rethrowFirstFailure() {
        if (!failures.isEmpty()) {
            throw failures.get(0);
        }
    }

    private boolean isUnderAKnownBlock(String path) {
        return path.equals(LlmConfig.CUSTOM_PROPERTIES)
                || path.startsWith(LlmConfig.CUSTOM_PROPERTIES + ".")
                || path.startsWith("\"" + LlmConfig.CUSTOM_PROPERTIES + "\".");
    }

    private void record(String path) {
        asked.add(prefix + path);
    }
}
