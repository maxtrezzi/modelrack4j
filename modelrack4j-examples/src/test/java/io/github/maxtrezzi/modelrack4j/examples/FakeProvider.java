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
package io.github.maxtrezzi.modelrack4j.examples;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.moderation.ModerationModel;
import io.github.maxtrezzi.modelrack4j.LlmConfig;
import io.github.maxtrezzi.modelrack4j.spi.KeyRequirement;
import io.github.maxtrezzi.modelrack4j.spi.ModelContext;
import io.github.maxtrezzi.modelrack4j.spi.ProviderFactory;
import io.github.maxtrezzi.modelrack4j.spi.TokenEstimation;
import java.util.List;
import java.util.Optional;

/** A provider for tests. Its model sends nothing: it answers with its name and the question. */
public final class FakeProvider implements ProviderFactory {

    private record EchoModel(String modelName, List<ChatModelListener> listeners)
            implements ChatModel {

        @Override
        public ChatResponse doChat(ChatRequest request) {
            var last = (UserMessage) request.messages().get(request.messages().size() - 1);
            return ChatResponse.builder()
                    .aiMessage(AiMessage.from(modelName + " was asked: " + last.singleText()))
                    .build();
        }
    }

    @Override
    public String providerId() {
        return "fake";
    }

    @Override
    public ChatModel createChatModel(LlmConfig config, ModelContext context) {
        return new EchoModel(config.modelName(), context.chatModelListeners());
    }

    @Override
    public ChatModel createChatModel(LlmConfig config) {
        return createChatModel(config, ModelContext.empty());
    }

    @Override
    public KeyRequirement apiKeyRequirement() {
        return KeyRequirement.OPTIONAL;
    }

    @Override
    public KeyRequirement baseUrlRequirement() {
        return KeyRequirement.OPTIONAL;
    }

    @Override
    public void validate(LlmConfig config) {
        // Nothing to check.
    }

    // What this fake does not have. A block that asks for one of them is refused.

    @Override
    public Optional<StreamingChatModel> createStreamingChatModel(LlmConfig config) {
        return Optional.empty();
    }

    @Override
    public boolean supportsModeration() {
        return false;
    }

    @Override
    public Optional<ModerationModel> createModerationModel(LlmConfig config) {
        return Optional.empty();
    }

    @Override
    public TokenEstimation tokenEstimation() {
        return TokenEstimation.ABSENT;
    }

    @Override
    public Optional<TokenCountEstimator> createTokenCountEstimator(LlmConfig config) {
        return Optional.empty();
    }
}
