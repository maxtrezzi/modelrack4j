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
 * Handle for a reload listener registered on an {@link LlmRegistry} (ADR-0072).
 *
 * <p>Returned by {@link LlmRegistry#onReload(java.util.function.Consumer)} and
 * {@link LlmRegistry#onReloadFailure(java.util.function.Consumer)}. Call {@link #close()} — or
 * use it in a {@code try}-with-resources block — when the listener should stop receiving
 * notifications:
 *
 * <pre>{@code
 * ListenerRegistration registration = registry.onReload(change -> ...);
 * // later, when the component shuts down:
 * registration.close();
 * }</pre>
 *
 * <p>If a listener should stay active for the lifetime of the registry, you may ignore the
 * returned handle.
 */
public interface ListenerRegistration extends AutoCloseable {

    /**
     * Unregisters this listener so it receives no further reload notifications.
     *
     * <p>Calling this more than once has no effect. If the same listener instance was registered
     * twice, closing one handle removes only that registration and leaves the other active.
     *
     * <p>Safe to call from any thread, including from inside a reload or failure listener while a
     * reload is running. A reload already delivering callbacks on another thread may still invoke
     * a listener whose registration is closed concurrently; no later reload will call it.
     */
    @Override
    void close();
}
