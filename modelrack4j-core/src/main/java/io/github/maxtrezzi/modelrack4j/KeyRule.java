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
import java.util.Optional;

/**
 * What a {@link KeyPolicy} rule does to one key (ADR-0069, point 6).
 *
 * <ul>
 *   <li>{@link #reject()}: a block that sets the key fails to load.</li>
 *   <li>{@link #ignore()}: the key is removed, and the default applies.</li>
 *   <li>{@link #force(Object)}: the key always has this value, whatever the file says.</li>
 *   <li>{@link #defaultTo(Object)}: the key has this value when the file does not set it.</li>
 * </ul>
 *
 * <p>A forced or default value goes through the same validation as a value written in the
 * file: a rule cannot make an invalid value valid.
 *
 * @param <V> the type of the key's value
 */
public final class KeyRule<V> {

    /** The four actions. */
    public enum Action {
        /** The file must not set the key. */
        REJECT,
        /** The key is removed. */
        IGNORE,
        /** The key always has the rule's value. */
        FORCE,
        /** The key has the rule's value when the file does not set it. */
        DEFAULT
    }

    private final Action action;
    private final V value;

    private KeyRule(Action action, V value) {
        this.action = action;
        this.value = value;
    }

    /**
     * A block that sets the key fails to load.
     *
     * @param <V> the type of the key's value
     * @return the rule
     */
    public static <V> KeyRule<V> reject() {
        return new KeyRule<>(Action.REJECT, null);
    }

    /**
     * The key is removed from the block, so the library's default or the provider's own value
     * applies.
     *
     * @param <V> the type of the key's value
     * @return the rule
     */
    public static <V> KeyRule<V> ignore() {
        return new KeyRule<>(Action.IGNORE, null);
    }

    /**
     * The key always has this value, whatever the file says.
     *
     * @param <V> the type of the key's value
     * @param value the value, not null
     * @return the rule
     */
    public static <V> KeyRule<V> force(V value) {
        return new KeyRule<>(Action.FORCE, Objects.requireNonNull(value, "value"));
    }

    /**
     * The key has this value when the file does not set it.
     *
     * @param <V> the type of the key's value
     * @param value the value, not null
     * @return the rule
     */
    public static <V> KeyRule<V> defaultTo(V value) {
        return new KeyRule<>(Action.DEFAULT, Objects.requireNonNull(value, "value"));
    }

    /**
     * Returns what this rule does.
     *
     * @return the action
     */
    public Action action() {
        return action;
    }

    /**
     * Returns the value of a {@code force} or {@code defaultTo} rule.
     *
     * @return the value, or empty for {@code reject} and {@code ignore}
     */
    public Optional<V> value() {
        return Optional.ofNullable(value);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof KeyRule<?> that
                && action == that.action
                && Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(action, value);
    }

    /**
     * Describes the rule without its value, which may be a secret.
     *
     * @return for example {@code force}
     */
    @Override
    public String toString() {
        return switch (action) {
            case REJECT -> "reject";
            case IGNORE -> "ignore";
            case FORCE -> "force";
            case DEFAULT -> "defaultTo";
        };
    }
}
