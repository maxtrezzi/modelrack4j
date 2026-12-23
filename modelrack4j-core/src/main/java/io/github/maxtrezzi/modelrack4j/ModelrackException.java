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
 * Common sealed base for the unchecked exceptions this library defines (ADR-0071).
 *
 * <p>Permits exactly four subclasses:
 * <ul>
 *   <li>{@link ConfigValidationException} — the configuration text or a rule cannot be accepted</li>
 *   <li>{@link ConfigAccessException} — a configuration layer could not be read or written</li>
 *   <li>{@link StaleLayerException} — a conditional store lost a race with another writer</li>
 *   <li>{@link UnknownConfigurationException} — a requested configuration name is not present</li>
 * </ul>
 *
 * <p>Catching this type handles every library-defined exception in one place. An application
 * compiled for Java 21 or later can also switch over the four types without a {@code default}
 * branch, because the compiler knows there is no fifth; Java 17, which this library is built for,
 * has no such {@code switch}. {@link ConfigValidationException} and
 * {@link ConfigAccessException} remain unrelated siblings beneath it: catching one never catches
 * the other (ADR-0053).
 *
 * <p>Two kinds of failure do not extend this class: an {@link java.io.UncheckedIOException}
 * thrown when a watched directory cannot be registered, and any exception thrown by a provider
 * when a model is called (ADR-0033).
 */
public abstract sealed class ModelrackException extends RuntimeException
        permits ConfigAccessException, ConfigValidationException, StaleLayerException,
                UnknownConfigurationException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with the given detail message.
     *
     * @param message what went wrong
     */
    ModelrackException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the given detail message and cause.
     *
     * @param message what went wrong
     * @param cause the underlying failure, or {@code null}
     */
    ModelrackException(String message, Throwable cause) {
        super(message, cause);
    }
}
