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

/**
 * Thrown when configuration is syntactically valid but semantically wrong — a missing
 * mandatory value, a value out of range, an unknown provider, or a capability the chosen
 * provider does not have.
 *
 * <p>Validation is fail-fast: this is thrown while the registry is being built, before any
 * model object exists, so an invalid configuration never becomes a live bundle.
 *
 * <p><strong>It always says something about the text.</strong> A layer that cannot be reached
 * at all — a missing file, an unwritable directory, a database that is down — throws
 * {@link ConfigAccessException} instead, which is not a subclass of this one. The two are
 * separate because the answer differs: invalid text has to be changed, and an unreachable
 * layer has to be retried.
 *
 * <p>There is one exception: the cause can be a {@link KeyPolicy} rule that gives an invalid
 * value, or removes a key the provider needs, although the text is correct. The message then
 * says {@code set by key rule} or {@code removed by key rule}, and the rule in the
 * application's code is what has to change.
 */
public final class ConfigValidationException extends ModelrackException {

    private static final long serialVersionUID = 1L;

    /**
     * The path of the block's key this failure is about, such as {@code timeout}, or null when
     * it is not about one key.
     */
    private final transient String key;

    /**
     * Creates an exception describing what is wrong with the configuration.
     *
     * @param message what failed validation, and where
     */
    public ConfigValidationException(String message) {
        super(message);
        this.key = null;
    }

    /**
     * Creates an exception describing what is wrong with the configuration, preserving the
     * underlying failure.
     *
     * @param message what failed validation, and where
     * @param cause the underlying failure, typically from the config parser
     */
    public ConfigValidationException(String message, Throwable cause) {
        this(message, cause, null);
    }

    /**
     * Creates an exception about one key of a block.
     *
     * @param message what failed validation, and where
     * @param cause the underlying failure, or null
     * @param key the key's path inside the block, or null when the failure is not about one key
     * @implNote Lets {@link KeyPolicy} name the rule that set the key without searching the
     *     message for it. A message also holds file paths, so searching blamed a rule on
     *     {@code timeout} for any failure in a file called {@code timeout.conf}.
     */
    ConfigValidationException(String message, Throwable cause, String key) {
        super(message, cause);
        this.key = key;
    }

    /**
     * Returns the key this failure is about.
     *
     * @return the key's path inside the block, or null when the failure is not about one key
     */
    String key() {
        return key;
    }
}
