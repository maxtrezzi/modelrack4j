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
package io.github.maxtrezzi.modelrack4j.provider.anthropic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import io.github.maxtrezzi.modelrack4j.ConfigValidationException;
import io.github.maxtrezzi.modelrack4j.LlmConfig;
import io.github.maxtrezzi.modelrack4j.LlmRegistry;
import io.github.maxtrezzi.modelrack4j.spi.KeyRequirement;
import io.github.maxtrezzi.modelrack4j.spi.ModelContext;
import io.github.maxtrezzi.modelrack4j.spi.ProviderFactory;
import io.github.maxtrezzi.modelrack4j.spi.TokenEstimation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Offline tests. The two facts that make Anthropic differ from OpenAI — no moderation
 * model, and remote token counting — are asserted here rather than trusted. Most tests only
 * build; the one that checks {@code base-url} makes calls, all to a port on this machine.
 */
class AnthropicProviderFactoryTest {

    @TempDir
    Path dir;

    private final AnthropicProviderFactory factory = new AnthropicProviderFactory();

    @Test
    @DisplayName("is discovered through ServiceLoader under its provider id")
    void isDiscoverable() {
        assertThat(ServiceLoader.load(ProviderFactory.class))
                .extracting(ProviderFactory::providerId)
                .contains("anthropic");
    }

    @Test
    @DisplayName("counts tokens over the network, which is what makes the opt-in rule apply")
    void countsTokensRemotely() {
        assertThat(factory.tokenEstimation()).isEqualTo(TokenEstimation.REMOTE);
    }

    @Test
    @DisplayName("requires api-key and permits base-url")
    void declaresItsKeyRequirements() {
        assertThat(factory.apiKeyRequirement()).isEqualTo(KeyRequirement.MANDATORY);
        assertThat(factory.baseUrlRequirement()).isEqualTo(KeyRequirement.OPTIONAL);
    }

    @Test
    @DisplayName("base-url reaches every model this factory builds, so none calls the vendor")
    void baseUrlReachesEveryModel() throws Exception {
        // All three, not the chat model alone: a block behind a proxy that counted its tokens
        // at the vendor's own address would reach two servers from one configuration.
        try (CountingPort port = new CountingPort()) {
            LlmConfig config = config(Optional.empty(), false, Optional.of(port.url()));

            port.assertReachedBy("the chat model",
                    () -> factory.createChatModel(config).chat("hi"));
            port.assertReachedBy("the streaming chat model", () -> CountingPort.streamOnce(
                    factory.createStreamingChatModel(config).orElseThrow()));
            port.assertReachedBy("the token count estimator", () -> factory
                    .createTokenCountEstimator(config).orElseThrow()
                    .estimateTokenCountInText("hi"));
        }
    }

    @Test
    @DisplayName("listeners from the context reach the chat and the streaming model")
    void listenersReachEveryModel() throws Exception {
        // ADR-0063. Against the local port, so each call is real and fails there: a listener
        // sees the request before it is sent, whatever happens to it afterwards.
        List<String> seen = new CopyOnWriteArrayList<>();
        ChatModelListener listener = new ChatModelListener() {
            @Override
            public void onRequest(ChatModelRequestContext context) {
                seen.add("request");
            }
        };
        ModelContext context = ModelContext.of(List.of(listener), List.of());

        try (CountingPort port = new CountingPort()) {
            LlmConfig config = config(Optional.empty(), false, Optional.of(port.url()));
            ChatModel chat = factory.createChatModel(config, context);
            StreamingChatModel streaming =
                    factory.createStreamingChatModel(config, context).orElseThrow();

            assertThat(chat.listeners()).containsExactly(listener);
            assertThat(streaming.listeners()).containsExactly(listener);
            assertThat(factory.createChatModel(config).listeners()).isEmpty();
            port.assertReachedBy("the chat model", () -> chat.chat("hi"));
            port.assertReachedBy("the streaming chat model",
                    () -> CountingPort.streamOnce(streaming));
        }

        assertThat(seen).containsExactly("request", "request");
    }

    @Test
    @DisplayName("a block with no api-key is refused through the registry, naming the key")
    void aMissingKeyIsRefused() {
        assertThatThrownBy(() -> registryFrom("""
                llm { SL { provider = anthropic, model-name = "m" } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("has no api-key, but provider 'anthropic' requires one");
    }

    @Test
    @DisplayName("direct calls without an api-key fail with IllegalArgumentException")
    void directCallWithoutApiKeyThrows() {
        LlmConfig withoutKey = new LlmConfig("SL", Optional.empty(), "anthropic", Optional.empty(),
                Optional.empty(), "claude-sonnet-4-5", Optional.empty(), Duration.ofSeconds(60),
                false, false, false, Optional.empty(), false, "{}");

        assertThatThrownBy(() -> factory.createChatModel(withoutKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("llm.SL has no api-key, and provider 'anthropic' requires one");
        assertThatThrownBy(() -> factory.createStreamingChatModel(withoutKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("llm.SL has no api-key, and provider 'anthropic' requires one");
        assertThatThrownBy(() -> factory.createTokenCountEstimator(withoutKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("llm.SL has no api-key, and provider 'anthropic' requires one");
    }

    @Test
    @DisplayName("the chat model carries the configured model name and temperature")
    void chatModelIsParameterised() {
        var model = factory.createChatModel(config(Optional.of(0.9), false));

        assertThat(model.provider()).isEqualTo(ModelProvider.ANTHROPIC);
        assertThat(model.defaultRequestParameters().modelName()).isEqualTo("claude-sonnet-4-5");
        assertThat(model.defaultRequestParameters().temperature()).isEqualTo(0.9);
    }

    @Test
    @DisplayName("an omitted temperature is left to the provider rather than defaulted here")
    void omittedTemperatureIsNotInvented() {
        LlmConfig config = config(Optional.empty(), false);

        assertThat(factory.createChatModel(config).defaultRequestParameters().temperature())
                .isNull();
        assertThat(factory.createStreamingChatModel(config).orElseThrow()
                .defaultRequestParameters().temperature()).isNull();
    }

    @Test
    @DisplayName("the factory reports that it cannot moderate")
    void moderationIsNotSupported() {
        // The module owns the capability; core owns the rule and the message. Asserting it
        // here rather than on validate() is what keeps the two from drifting apart.
        assertThat(factory.supportsModeration()).isFalse();
    }

    @Test
    @DisplayName("enabling moderation is refused through the registry, and the message says "
            + "where moderation lives")
    void moderationIsRejected() {
        assertThatThrownBy(() -> registryFrom("""
                llm { SL { provider = anthropic, api-key = "k", model-name = "claude-sonnet-4-5"
                           moderation { enabled = true } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("ships no moderation model")
                .hasMessageContaining("such as openai or mistral");
    }

    @Test
    @DisplayName("a configuration without moderation passes validation")
    void ordinaryConfigurationValidates() {
        factory.validate(config(Optional.of(0.2), false));
    }

    @Test
    @DisplayName("streaming and a token estimator are available; moderation is not")
    void capabilitiesMatchTheMatrix() {
        LlmConfig config = config(Optional.of(0.2), false);

        assertThat(factory.createStreamingChatModel(config)).isPresent();
        assertThat(factory.createTokenCountEstimator(config)).isPresent();
        assertThat(factory.createModerationModel(config)).isEmpty();
    }

    @Test
    @DisplayName("token-window memory is refused through the registry until the config opts in")
    void tokenWindowNeedsTheOptIn() throws IOException {
        assertThatThrownBy(() -> registryFrom("""
                llm { SL { provider = anthropic, api-key = "k", model-name = "claude-sonnet-4-5"
                           memory { type = token-window, max-tokens = 500 } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("allow-remote-token-counting");

        try (var registry = registryFrom("""
                llm { SL { provider = anthropic, api-key = "k", model-name = "claude-sonnet-4-5"
                           memory { type = token-window, max-tokens = 500
                                    allow-remote-token-counting = true } } }
                """)) {
            assertThat(registry.get("SL").chatMemoryProvider()).isPresent();
        }
    }

    @Test
    @DisplayName("a registry builds an Anthropic bundle end to end, offline")
    void registryBuildsThroughServiceLoader() throws IOException {
        try (var registry = registryFrom("""
                llm {
                  SL {
                    provider    = anthropic
                    api-key     = "test-key-not-used"
                    model-name  = "claude-sonnet-4-5"
                    temperature = 0.2
                    streaming   = true
                    memory { type = message-window, max-messages = 20 }
                  }
                }
                """)) {
            var bundle = registry.get("SL");

            assertThat(bundle.chatModel().provider()).isEqualTo(ModelProvider.ANTHROPIC);
            assertThat(bundle.streamingChatModel()).isPresent();
            assertThat(bundle.moderationModel()).isEmpty();
            assertThat(bundle.chatMemoryProvider()).isPresent();
        }
    }

    private LlmRegistry<?> registryFrom(String hocon) throws IOException {
        Path file = Files.createTempFile(dir, "anthropic", ".conf");
        Files.writeString(file, hocon, StandardCharsets.UTF_8);
        return LlmRegistry.builder().configFiles(List.of(file)).build();
    }

    private static LlmConfig config(Optional<Double> temperature, boolean moderation) {
        return config(temperature, moderation, Optional.empty());
    }

    private static LlmConfig config(
            Optional<Double> temperature, boolean moderation, Optional<String> baseUrl) {
        return new LlmConfig("SL", Optional.empty(), "anthropic", Optional.of("test-key-not-used"),
                baseUrl, "claude-sonnet-4-5", temperature, Duration.ofSeconds(60), false, false,
                false, Optional.empty(), moderation, "{}");
    }
}
