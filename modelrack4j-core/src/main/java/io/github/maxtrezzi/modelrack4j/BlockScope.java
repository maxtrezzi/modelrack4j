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
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Which blocks a {@link KeyPolicy} rule applies to (ADR-0069, point 2).
 *
 * <p>The scope is decided on the block as written, before any rule runs: its name, its
 * {@code provider} and its {@code model-name}. A rule cannot change those keys, so the scope of
 * a block does not depend on the order of the rules.
 *
 * <p>A scope that covers no block is not an error, because a reload may add the block later. A
 * misspelled provider id or block name therefore makes a rule that does nothing, in silence.
 */
public final class BlockScope {

    private enum Kind { ALL, PROVIDER, BLOCK_NAME, MODEL_NAME }

    private static final BlockScope ALL = new BlockScope(Kind.ALL, "");

    private final Kind kind;
    private final String text;
    private final Pattern glob;

    private BlockScope(Kind kind, String text) {
        this.kind = kind;
        this.text = text;
        this.glob = kind == Kind.MODEL_NAME ? compile(text) : null;
    }

    /**
     * Every block.
     *
     * @return the scope
     */
    public static BlockScope allBlocks() {
        return ALL;
    }

    /**
     * The blocks whose {@code provider} is this id.
     *
     * @param providerId the provider id, for example {@code openai}
     * @return the scope
     * @throws IllegalArgumentException if the id is blank
     */
    public static BlockScope provider(String providerId) {
        return new BlockScope(Kind.PROVIDER, nonBlank(providerId, "providerId"));
    }

    /**
     * The block with this name.
     *
     * @param name the block name, as under {@code llm}
     * @return the scope
     * @throws IllegalArgumentException if the name is blank
     */
    public static BlockScope blockName(String name) {
        return new BlockScope(Kind.BLOCK_NAME, nonBlank(name, "name"));
    }

    /**
     * The blocks whose {@code model-name} matches this glob. {@code *} matches any sequence of
     * characters, including none; every other character matches itself. A block without a
     * {@code model-name} does not match.
     *
     * @param glob the glob, for example {@code claude-sonnet-5*}
     * @return the scope
     * @throws IllegalArgumentException if the glob is blank
     */
    public static BlockScope modelName(String glob) {
        return new BlockScope(Kind.MODEL_NAME, nonBlank(glob, "glob"));
    }

    /**
     * Tells whether this scope covers every block.
     *
     * @return true for {@link #allBlocks()}
     */
    boolean coversAll() {
        return kind == Kind.ALL;
    }

    /**
     * Tells whether this scope covers a block.
     *
     * @param name the block name
     * @param raw the block as written, without the library's defaults
     * @return whether a rule with this scope applies to the block
     */
    boolean matches(String name, Config raw) {
        return switch (kind) {
            case ALL -> true;
            case BLOCK_NAME -> text.equals(name);
            case PROVIDER -> text.equals(stringAt(raw, "provider"));
            case MODEL_NAME -> {
                String model = stringAt(raw, "model-name");
                yield model != null && glob.matcher(model).matches();
            }
        };
    }

    private static String stringAt(Config raw, String path) {
        try {
            return raw.hasPath(path) ? raw.getString(path) : null;
        } catch (ConfigException notAString) {
            // The block itself is invalid; LlmConfig.fromBlock reports it in its own words.
            return null;
        }
    }

    private static Pattern compile(String glob) {
        StringBuilder regex = new StringBuilder();
        int start = 0;
        for (int star = glob.indexOf('*'); star >= 0; star = glob.indexOf('*', start)) {
            regex.append(Pattern.quote(glob.substring(start, star))).append(".*");
            start = star + 1;
        }
        return Pattern.compile(regex.append(Pattern.quote(glob.substring(start))).toString(),
                Pattern.DOTALL);
    }

    private static String nonBlank(String value, String what) {
        Objects.requireNonNull(value, what);
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be blank");
        }
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof BlockScope that && kind == that.kind && text.equals(that.text);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, text);
    }

    /**
     * Describes the scope as the builder method that makes it.
     *
     * @return for example {@code provider("openai")}
     */
    @Override
    public String toString() {
        return switch (kind) {
            case ALL -> "allBlocks()";
            case PROVIDER -> "provider(\"" + text + "\")";
            case BLOCK_NAME -> "blockName(\"" + text + "\")";
            case MODEL_NAME -> "modelName(\"" + text + "\")";
        };
    }
}
