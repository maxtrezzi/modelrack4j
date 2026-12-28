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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import io.github.maxtrezzi.modelrack4j.ConfigSource;
import io.github.maxtrezzi.modelrack4j.ConfigValidationException;
import io.github.maxtrezzi.modelrack4j.LlmBundle;
import io.github.maxtrezzi.modelrack4j.LlmConfig;
import io.github.maxtrezzi.modelrack4j.LlmRegistry;
import io.github.maxtrezzi.modelrack4j.ReloadChange;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The tests that {@code docs/manual/testing.md} shows. No request is sent.
 *
 * <p>{@link TestingGuideTest} checks that the page and these sources hold the same code, so a
 * change here has to be made on the page too.
 */
class SupportDeskTest {

    /** The file the application ships. Surefire runs in the module's directory. */
    private static final Path SHIPPED = Path.of("src/test/resources/support.conf");

    @Test
    @DisplayName("the shipped file is valid for its real provider")
    void theShippedFileIsValid() {
        var keys = ConfigSource.of("placeholder keys", "OPENAI_API_KEY = not-a-real-key");

        try (var registry = LlmRegistry.builder()
                .sources(ConfigSource.ofFile(SHIPPED), keys)
                .build()) {
            assertThat(registry.names()).containsExactly("SUPPORT");
        }
    }

    @Test
    @DisplayName("the question reaches the configured model")
    void theQuestionReachesTheConfiguredModel() {
        var testLayer = ConfigSource.of("test layer", """
                llm.SUPPORT { provider = fake, api-key = null, model-name = model-a }
                """);

        try (var registry = LlmRegistry.builder()
                .sources(ConfigSource.ofFile(SHIPPED), testLayer)   // the last one wins
                .build()) {
            var desk = new SupportDesk(registry::get);

            assertThat(desk.reply("Where is my order?"))
                    .isEqualTo("model-a was asked: Where is my order?");
        }
    }

    @Test
    @DisplayName("an edit reaches the application, and a bad edit does not")
    void anEditReachesTheApplication(@TempDir Path dir) throws IOException {
        Path layer = dir.resolve("test.conf");
        Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-a }");

        try (var registry = LlmRegistry.builder().configFiles(layer).build()) {
            var desk = new SupportDesk(registry::get);

            Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-b }");
            registry.reload();
            assertThat(desk.reply("Hello")).isEqualTo("model-b was asked: Hello");

            Files.writeString(layer, "llm.SUPPORT { provider = fake, model-nam = model-c }");
            assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
            assertThat(desk.reply("Hello")).isEqualTo("model-b was asked: Hello");
        }
    }

    @Test
    @DisplayName("the watcher notices an edit")
    void theWatcherNoticesAnEdit(@TempDir Path dir) throws Exception {
        Path layer = dir.resolve("test.conf");
        Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-a }");

        try (var registry = LlmRegistry.builder().configFiles(layer).watch(true).build()) {
            var desk = new SupportDesk(registry::get);
            var reloaded = new CompletableFuture<ReloadChange>();
            registry.onReload(reloaded::complete);

            Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-b }");

            assertThat(reloaded.get(30, TimeUnit.SECONDS).updated()).containsExactly("SUPPORT");
            assertThat(desk.reply("Hello")).isEqualTo("model-b was asked: Hello");
        }
    }

    private static LlmBundle<Void> bundleWith(ChatModel model) {
        var config = LlmConfig.builder()
                .name("SUPPORT").provider("none").modelName("none").build();
        return new LlmBundle<>(config, model,
                Optional.empty(), Optional.empty(), Optional.empty(), null);
    }

    @Test
    @DisplayName("a model that fails gives an apology")
    void aModelThatFailsGivesAnApology() {
        var failing = new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                throw new RuntimeException("connection refused");
            }
        };

        var desk = new SupportDesk(name -> bundleWith(failing));

        assertThat(desk.reply("Hello")).isEqualTo("Sorry, please try again later.");
    }

    @Test
    @DisplayName("the answer is returned as the model wrote it")
    void theAnswerIsReturned() {
        var scripted = new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                return ChatResponse.builder().aiMessage(AiMessage.from("It is on its way.")).build();
            }
        };

        var desk = new SupportDesk(name -> bundleWith(scripted));

        assertThat(desk.reply("Where is my order?")).isEqualTo("It is on its way.");
    }
}
