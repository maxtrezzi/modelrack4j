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
package io.github.maxtrezzi.modelrack4j.testing;

import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.moderation.ModerationModel;
import io.github.maxtrezzi.modelrack4j.ConfigValidationException;
import io.github.maxtrezzi.modelrack4j.LlmConfig;
import io.github.maxtrezzi.modelrack4j.spi.ModelContext;
import io.github.maxtrezzi.modelrack4j.spi.TokenEstimation;
import java.util.Optional;

/**
 * A provider that accepts every configuration in {@code validate} and refuses it later, in the
 * {@code create} method that {@code model-name} names. OpenAI's factory does this for
 * token-window memory on a model its tokenizer does not know.
 */
public final class FakeLateRefusalProviderFactory extends FakeProviderFactory {

    @Override
    public String providerId() {
        return "fake-late-refusal";
    }

    @Override
    public TokenEstimation tokenEstimation() {
        return TokenEstimation.LOCAL;
    }

    @Override
    public boolean supportsModeration() {
        return true;
    }

    @Override
    public ChatModel createChatModel(LlmConfig config, ModelContext context) {
        refuseIfNamed(config, "chat", "temperature");
        return super.createChatModel(config, context);
    }

    @Override
    public Optional<StreamingChatModel> createStreamingChatModel(
            LlmConfig config, ModelContext context) {
        refuseIfNamed(config, "stream", "streaming = true");
        return super.createStreamingChatModel(config, context);
    }

    @Override
    public Optional<ModerationModel> createModerationModel(
            LlmConfig config, ModelContext context) {
        refuseIfNamed(config, "moderate", "moderation.enabled = true");
        return super.createModerationModel(config, context);
    }

    @Override
    public Optional<TokenCountEstimator> createTokenCountEstimator(LlmConfig config) {
        refuseIfNamed(config, "count", "memory.type = token-window");
        return super.createTokenCountEstimator(config);
    }

    private static void refuseIfNamed(LlmConfig config, String step, String setting) {
        if (config.modelName().equals(step)) {
            throw new ConfigValidationException("llm." + config.name() + " uses " + setting
                    + ", which this provider refuses only when it builds the object.");
        }
    }
}
