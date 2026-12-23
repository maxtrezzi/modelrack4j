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

import java.util.Objects;

/**
 * What a {@link KeyPolicy} rule changed in one bundle's configuration (ADR-0069, point 8).
 *
 * <p>An effect never carries a value: the value may be a secret, and two bundles whose only
 * difference is the value of an ignored key are the same bundle.
 *
 * @param key the key the rule changed
 * @param effect what it did
 */
public record PolicyEffect(ConfigKey<?> key, Effect effect) {

    /** What a rule did to a key. */
    public enum Effect {
        /** The file set the key, and an {@code ignore} rule removed it. */
        IGNORED,
        /** A {@code force} rule set the key, whatever the file said. */
        FORCED,
        /** The file did not set the key, and a {@code defaultTo} rule set it. */
        DEFAULTED
    }

    /**
     * Checks that both parts are there.
     *
     * @throws NullPointerException if either is null
     */
    public PolicyEffect {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(effect, "effect");
    }
}
