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

import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.moderation.ModerationModel;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The set of LangChain4j objects built from one named configuration block.
 *
 * <p>A bundle is a value: it holds the objects and the configuration they came from, and
 * nothing else. It is never mutated — a reload produces a new bundle and swaps it into the
 * registry.
 *
 * <p><strong>Do not cache a bundle for the lifetime of your application.</strong> Call
 * {@link LlmRegistry#get(String)} each time you need one. A cached bundle keeps working, but
 * it is the configuration from whenever you fetched it, and it will never see a reload — the
 * classic trap with reloadable configuration.
 *
 * @param config the configuration this bundle was built from
 * @param chatModel the chat model, always present
 * @param streamingChatModel the streaming model, present when {@code streaming = true}
 * @param moderationModel the moderation model, present when moderation is enabled and the
 *     provider supports it
 * @param chatMemoryProvider the memory provider, present when a {@code memory} block was
 *     configured
 * @param customProperties whatever a registered {@link CustomPropertiesHandler} made of this
 *     configuration's {@code custom-properties} block, or {@code null} when none was
 *     registered — which is then the only value its type has
 * @param policyEffects what the registry's {@link KeyPolicy} changed in this configuration,
 *     in the order of its rules; empty when no rule changed anything (ADR-0069)
 * @param <T> what the registry's handler turns a {@code custom-properties} block into, or
 *     {@link Void} when no handler was registered
 */
public record LlmBundle<T>(
        LlmConfig config,
        ChatModel chatModel,
        Optional<StreamingChatModel> streamingChatModel,
        Optional<ModerationModel> moderationModel,
        Optional<ChatMemoryProvider> chatMemoryProvider,
        T customProperties,
        List<PolicyEffect> policyEffects) {

    /**
     * Checks that every model and provider this bundle hands out is really there.
     *
     * @throws NullPointerException if any component other than {@code customProperties} is
     *     null
     * @implNote {@code customProperties} is the one component that may be null, and only in
     *     the case where that is the sole value its type has: a registry built without a
     *     {@link CustomPropertiesHandler} is an {@code LlmRegistry<Void>}, and {@code null} is
     *     the only {@code Void}. With a handler registered the object is always there, because
     *     the handler is called even for a configuration that has no such block, and one that
     *     returns {@code null} is refused rather than believed.
     */
    public LlmBundle {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(chatModel, "chatModel");
        Objects.requireNonNull(streamingChatModel, "streamingChatModel");
        Objects.requireNonNull(moderationModel, "moderationModel");
        Objects.requireNonNull(chatMemoryProvider, "chatMemoryProvider");
        policyEffects = List.copyOf(Objects.requireNonNull(policyEffects, "policyEffects"));
    }

    /**
     * Builds a bundle that no key rule changed.
     *
     * @param config the configuration this bundle was built from
     * @param chatModel the chat model
     * @param streamingChatModel the streaming model, if any
     * @param moderationModel the moderation model, if any
     * @param chatMemoryProvider the memory provider, if any
     * @param customProperties the handler's object, or {@code null} when there is no handler
     * @implNote Kept so that a caller who built a bundle by hand before {@code 0.6.0} still
     *     compiles. {@code policyEffects} was added as the last component for the same reason.
     */
    public LlmBundle(LlmConfig config, ChatModel chatModel,
            Optional<StreamingChatModel> streamingChatModel,
            Optional<ModerationModel> moderationModel,
            Optional<ChatMemoryProvider> chatMemoryProvider, T customProperties) {
        this(config, chatModel, streamingChatModel, moderationModel, chatMemoryProvider,
                customProperties, List.of());
    }

    /**
     * Returns the name of the configuration this bundle was built from.
     *
     * @return the configuration name
     */
    public String name() {
        return config.name();
    }

    /**
     * Returns this configuration's {@code custom-properties} block, as text.
     *
     * <p>Always available, whether or not a {@link CustomPropertiesHandler} was registered.
     * A configuration whose file has no such block gives {@code "{}"}, so the result is
     * always a JSON object you can hand straight to a parser.
     *
     * @return the block as JSON
     */
    public String customPropertiesText() {
        return config.customPropertiesText();
    }
}
