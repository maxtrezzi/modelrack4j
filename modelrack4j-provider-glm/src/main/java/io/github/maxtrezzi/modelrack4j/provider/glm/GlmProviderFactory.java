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
package io.github.maxtrezzi.modelrack4j.provider.glm;

import dev.langchain4j.community.model.zhipu.ZhipuAiChatModel;
import dev.langchain4j.community.model.zhipu.ZhipuAiStreamingChatModel;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.moderation.ModerationModel;
import io.github.maxtrezzi.modelrack4j.ConfigValidationException;
import io.github.maxtrezzi.modelrack4j.LlmConfig;
import io.github.maxtrezzi.modelrack4j.spi.KeyRequirement;
import io.github.maxtrezzi.modelrack4j.spi.ModelContext;
import io.github.maxtrezzi.modelrack4j.spi.ProviderFactory;
import io.github.maxtrezzi.modelrack4j.spi.TokenEstimation;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Builds Zhipu GLM models from configuration, on the community
 * {@code langchain4j-community-zhipu-ai} module.
 *
 * <p>This is the narrowest provider in v1: a chat model and a streaming chat model, and
 * nothing else. The module ships no {@code ModerationModel} and no
 * {@code TokenCountEstimator} of any kind, so token-window memory is unavailable here rather
 * than merely expensive.
 *
 * <p>It is also the one provider with a rule about the {@code api-key} itself. A GLM key has
 * the form {@code id.secret}, and the provider signs a token with the second part instead of
 * sending the key. {@link #validate(LlmConfig)} therefore rejects a key of another shape when
 * the configuration loads, rather than letting it fail on the first request.
 *
 * @implNote Two shape differences from the other five modules are handled here rather than
 *     leaking into the configuration schema: the builder names the model {@code model}
 *     instead of {@code modelName}, and it has no single request timeout.
 */
public final class GlmProviderFactory implements ProviderFactory {

    /** The value that selects this factory in a block's {@code provider} key. */
    public static final String PROVIDER_ID = "glm";

    /**
     * The shortest secret the provider can sign a request with, in bytes. The limit is the
     * provider's own: its client declares its HS256 algorithm with a minimum key of 128 bits,
     * and the JWT library refuses anything shorter. RFC 7518 section 3.2 asks for more, 256
     * bits, so this is not the standard's number.
     */
    private static final int MIN_SECRET_BYTES = 16;

    /** Creates a GLM provider factory. Used by {@link java.util.ServiceLoader}. */
    public GlmProviderFactory() {
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public KeyRequirement apiKeyRequirement() {
        // The vendor's API refuses a request without one, so a block that forgot its key
        // should fail when it loads rather than on its first request (ADR-0062).
        return KeyRequirement.MANDATORY;
    }

    @Override
    public KeyRequirement baseUrlRequirement() {
        // The client calls the vendor's own address when none is given, and every builder
        // this factory uses accepts another one, for a proxy or a gateway.
        return KeyRequirement.OPTIONAL;
    }

    @Override
    public TokenEstimation tokenEstimation() {
        // Read from the artifact, not assumed: the module contains no TokenCountEstimator
        // implementation at all. Core turns ABSENT into a rejection that points at
        // message-window memory, which every provider can do.
        return TokenEstimation.ABSENT;
    }

    @Override
    public boolean supportsModeration() {
        // Read from the artifact, not assumed: the module ships no ModerationModel. Core
        // turns this into the rejection, so the message is the same for every provider that
        // cannot moderate.
        return false;
    }

    @Override
    public void validate(LlmConfig config) {
        // The rule core cannot see (ADR-0048). This provider does not send the key: it
        // splits it on '.' and signs a JWT with the second half, so a key of the wrong
        // shape fails while the first request is assembled. Those failures are JDK and JWT
        // exceptions, outside the LangChain4jException family applications are told to
        // catch, and none of them names a key. Rejecting the shape here turns all three
        // into one ConfigValidationException at load time.
        String[] parts = apiKey(config).split("\\.");
        if (parts.length < 2) {
            // Not "it has no '.'": split() drops trailing empty parts, so a key of nothing
            // but dots also lands here and does have them. What is true of every key in
            // this branch is that no second part came out.
            throw rejected(config, "it has no secret part");
        }
        // Byte length, not character count: the provider signs with the UTF-8 bytes.
        int secretBytes = parts[1].getBytes(StandardCharsets.UTF_8).length;
        if (secretBytes < MIN_SECRET_BYTES) {
            // The length of a secret that is already invalid is safe to print, and it
            // separates a truncated key from a placeholder. The key itself never is
            // (ADR-0047).
            throw rejected(config, "its secret part is " + secretBytes + " bytes, and signing"
                    + " a request needs at least " + MIN_SECRET_BYTES);
        }
    }

    @Override
    public ChatModel createChatModel(LlmConfig config) {
        return createChatModel(config, ModelContext.empty());
    }

    @Override
    public ChatModel createChatModel(LlmConfig config, ModelContext context) {
        ZhipuAiChatModel.ZhipuAiChatModelBuilder builder = ZhipuAiChatModel.builder()
                .apiKey(apiKey(config))
                .model(config.modelName())
                .connectTimeout(config.timeout())
                .readTimeout(config.timeout())
                .logRequests(config.logRequests())
                .logResponses(config.logResponses());
        builder.listeners(context.chatModelListeners());
        config.temperature().ifPresent(builder::temperature);
        config.baseUrl().ifPresent(builder::baseUrl);
        return builder.build();
    }

    @Override
    public Optional<StreamingChatModel> createStreamingChatModel(LlmConfig config) {
        return createStreamingChatModel(config, ModelContext.empty());
    }

    @Override
    public Optional<StreamingChatModel> createStreamingChatModel(
            LlmConfig config, ModelContext context) {
        ZhipuAiStreamingChatModel.ZhipuAiStreamingChatModelBuilder builder =
                ZhipuAiStreamingChatModel.builder()
                        .apiKey(apiKey(config))
                        .model(config.modelName())
                        .connectTimeout(config.timeout())
                        .readTimeout(config.timeout())
                        .logRequests(config.logRequests())
                        .logResponses(config.logResponses());
        builder.listeners(context.chatModelListeners());
        config.temperature().ifPresent(builder::temperature);
        config.baseUrl().ifPresent(builder::baseUrl);
        return Optional.of(builder.build());
    }

    @Override
    public Optional<ModerationModel> createModerationModel(LlmConfig config) {
        // Unreachable through the registry, which refuses moderation for this provider first.
        // Empty rather than an exception, so the SPI contract holds if it is called directly.
        return Optional.empty();
    }

    @Override
    public Optional<TokenCountEstimator> createTokenCountEstimator(LlmConfig config) {
        // Nothing to build. Core never calls this for an ABSENT provider, and returning
        // empty keeps that consistent if it is called directly.
        return Optional.empty();
    }

    /**
     * Builds the one rejection message, so the two shape failures read alike and neither can
     * drift. The message names the block and the requirement, never the key.
     */
    private static ConfigValidationException rejected(LlmConfig config, String because) {
        return new ConfigValidationException("llm." + config.name()
                + ".api-key is not shaped like a GLM key: " + because + ". A GLM key has the"
                + " form id.secret, and provider 'glm' builds its authorisation token from"
                + " both parts, so a key of another shape fails while a request is"
                + " assembled, before any call is made.");
    }

    /**
     * Returns the block's key.
     *
     * @throws IllegalArgumentException if the block has none, which only a caller that
     *     bypasses the registry can arrange
     * @implNote Never throws through the registry: {@link #apiKeyRequirement()} is
     *     {@code MANDATORY}, so core has refused a block without a key before any method here
     *     is called.
     */
    private static String apiKey(LlmConfig config) {
        return config.apiKey().orElseThrow(() -> new IllegalArgumentException("llm."
                + config.name() + " has no api-key, and provider '" + PROVIDER_ID
                + "' requires one"));
    }
}
