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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.langchain4j.community.model.zhipu.ZhipuAiChatModel;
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
 * Offline tests. GLM is the narrowest provider in v1, and the two capabilities it does
 * <em>not</em> have are asserted here, because both change what configuration is legal. Most
 * tests only build; the one that checks {@code base-url} makes calls, all to a port on this
 * machine.
 */
class GlmProviderFactoryTest {

    /** From the module's own {@code ChatCompletionModel} enum, not from recollection. */
    private static final String MODEL = "glm-4.6";

    /**
     * A key of the shape the provider requires: an id, a dot, and a secret of at least 16
     * bytes. Not a credential — it never leaves the machine: the one test that makes a call
     * sends it to a local port.
     */
    private static final String KEY = "e7c1a2b3.0123456789abcdef0123456789abcdef";

    @TempDir
    Path dir;

    private final GlmProviderFactory factory = new GlmProviderFactory();

    @Test
    @DisplayName("is discovered through ServiceLoader under its provider id")
    void isDiscoverable() {
        assertThat(ServiceLoader.load(ProviderFactory.class))
                .extracting(ProviderFactory::providerId)
                .contains("glm");
    }

    @Test
    @DisplayName("reports no token estimation at all, which is stricter than remote counting")
    void reportsNoTokenEstimation() {
        assertThat(factory.tokenEstimation()).isEqualTo(TokenEstimation.ABSENT);
    }

    @Test
    @DisplayName("requires api-key and permits base-url")
    void declaresItsKeyRequirements() {
        assertThat(factory.apiKeyRequirement()).isEqualTo(KeyRequirement.MANDATORY);
        assertThat(factory.baseUrlRequirement()).isEqualTo(KeyRequirement.OPTIONAL);
    }

    @Test
    @DisplayName("base-url reaches both models this factory builds, so neither calls the vendor")
    void baseUrlReachesEveryModel() throws Exception {
        try (CountingPort port = new CountingPort()) {
            LlmConfig config = config(Optional.empty(), false, Optional.of(port.url()));

            port.assertReachedBy("the chat model",
                    () -> factory.createChatModel(config).chat("hi"));
            port.assertReachedBy("the streaming chat model", () -> CountingPort.streamOnce(
                    factory.createStreamingChatModel(config).orElseThrow()));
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
    @DisplayName("a block with no api-key is refused by core, before the shape check runs")
    void aMissingKeyIsRefused() {
        // Core's message rather than this factory's: validate() would otherwise split a key
        // that is not there. That ordering is what lets it call orElseThrow().
        assertThatThrownBy(() -> registryFrom("""
                llm { SL { provider = glm, model-name = "m" } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("has no api-key, but provider 'glm' requires one");
    }

    @Test
    @DisplayName("direct calls without an api-key fail with IllegalArgumentException")
    void directCallWithoutApiKeyThrows() {
        LlmConfig withoutKey = new LlmConfig("SL", Optional.empty(), "glm", Optional.empty(),
                Optional.empty(), MODEL, Optional.empty(), Duration.ofSeconds(60), false, false,
                false, Optional.empty(), false, "{}");

        assertThatThrownBy(() -> factory.validate(withoutKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("llm.SL has no api-key, and provider 'glm' requires one");
        assertThatThrownBy(() -> factory.createChatModel(withoutKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("llm.SL has no api-key, and provider 'glm' requires one");
        assertThatThrownBy(() -> factory.createStreamingChatModel(withoutKey))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("llm.SL has no api-key, and provider 'glm' requires one");
    }

    @Test
    @DisplayName("the chat model carries the configured model name and temperature")
    void chatModelIsParameterised() {
        var model = factory.createChatModel(config(Optional.of(0.9), false));

        // The builder key is `model`, not `modelName` as in the other five modules; this
        // asserts the mapping from the schema's model-name actually arrived.
        assertThat(model).isInstanceOf(ZhipuAiChatModel.class);
        assertThat(model.defaultRequestParameters().modelName()).isEqualTo(MODEL);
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
    @DisplayName("reports itself as OTHER, so provider() cannot identify a GLM model")
    void providerIsOther() {
        // Not a defect to fix here, but a fact worth pinning: an application routing on
        // ChatModel.provider() cannot tell GLM from any other community module.
        assertThat(factory.createChatModel(config(Optional.empty(), false)).provider())
                .isEqualTo(ModelProvider.OTHER);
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
                llm { SL { provider = glm, model-name = "glm-4.6"
                           api-key = "e7c1a2b3.0123456789abcdef0123456789abcdef"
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
    @DisplayName("a key with no '.' is rejected when the configuration loads, not on the "
            + "first call")
    void keyWithoutASecretIsRejectedAtLoad() {
        // Through the registry rather than through validate(), because the point of the
        // check is when it fires: building the registry is the last moment before an
        // application would hand the bundle to a caller.
        assertThatThrownBy(() -> registryFrom("""
                llm { SL { provider = glm, model-name = "glm-4.6"
                           api-key = "no-dot-in-here-at-all" } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("llm.SL.api-key")
                .hasMessageContaining("id.secret")
                .hasMessageContaining("no secret part");
    }

    @Test
    @DisplayName("a key ending in '.' is rejected too, because split() drops the empty tail")
    void keyEndingInADotIsRejected() {
        // Not the same case as a key with no dot at all, though it fails identically:
        // "id.".split("\\.") is one element, so there is no second part to reach for.
        assertThatThrownBy(() -> factory.validate(withKey("e7c1a2b3.")))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("no secret part");
    }

    @Test
    @DisplayName("a key of nothing but dots is rejected, and the message does not claim it "
            + "has no dot")
    void keyOfNothingButDotsIsRejected() {
        // split() drops trailing empty parts, so "." and "..." come back as a zero-length
        // array and land in the same branch as a key with no dot at all. The message has to
        // be true of both.
        assertThatThrownBy(() -> factory.validate(withKey("...")))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("no secret part")
                .hasMessageNotContaining("no '.'");
    }

    @Test
    @DisplayName("a secret shorter than 16 bytes is rejected, and the message gives its size")
    void shortSecretIsRejected() {
        assertThatThrownBy(() -> factory.validate(withKey("e7c1a2b3.short")))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("secret part is 5 bytes")
                .hasMessageContaining("at least 16");
    }

    @Test
    @DisplayName("16 bytes is the boundary: 15 is refused, 16 passes")
    void sixteenBytesIsTheBoundary() {
        // Measured against the provider, not chosen: at 15 bytes its JWT library refuses to
        // sign, at 16 the request reaches the network. The limit is the one the provider's
        // client declares for its algorithm, 128 bits; RFC 7518 section 3.2 asks for 256.
        assertThatThrownBy(() -> factory.validate(withKey("e7c1a2b3.0123456789abcde")))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("secret part is 15 bytes");

        factory.validate(withKey("e7c1a2b3.0123456789abcdef"));
    }

    @Test
    @DisplayName("the 16 are bytes, not characters, so a short non-ASCII secret still passes")
    void theLimitCountsBytesRatherThanCharacters() {
        // Eight two-byte characters: 16 bytes, and a check written on String.length() would
        // reject this key even though the provider signs with it happily.
        factory.validate(withKey("e7c1a2b3.\u00fb\u00fb\u00fb\u00fb\u00fb\u00fb\u00fb\u00fb"));
    }

    @Test
    @DisplayName("an empty id half is left to the provider, which answers it over the network")
    void anEmptyIdIsNotRejectedHere() {
        // Deliberate boundary. A key like ".<secret>" signs and sends fine, and the server
        // rejects it as a real ZhipuAiException. Refusing it here would be this library
        // guessing about credentials rather than about a shape the provider's code needs.
        factory.validate(withKey(".0123456789abcdef"));
    }

    @Test
    @DisplayName("the rejection message never contains the key")
    void theMessageDoesNotLeakTheKey() {
        // ADR-0047: the component holds the credential after substitution. A message quoting
        // the key would put it wherever the application logs its configuration errors.
        String secret = "0123456789abcde";
        assertThatThrownBy(() -> factory.validate(withKey("e7c1a2b3." + secret)))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageNotContaining(secret)
                .hasMessageNotContaining("e7c1a2b3");
    }

    @Test
    @DisplayName("streaming is available; moderation and token counting are not")
    void capabilitiesMatchTheMatrix() {
        LlmConfig config = config(Optional.of(0.2), false);

        assertThat(factory.createStreamingChatModel(config)).isPresent();
        assertThat(factory.createModerationModel(config)).isEmpty();
        assertThat(factory.createTokenCountEstimator(config)).isEmpty();
    }

    @Test
    @DisplayName("token-window memory cannot be opted into, and the message names the way out")
    void tokenWindowIsRefusedOutright() {
        // The opt-in flag from ADR-0027 covers a cost, not an absence. Setting it here must
        // not smuggle a configuration through that has no estimator to run.
        assertThatThrownBy(() -> registryFrom("""
                llm { SL { provider = glm, model-name = "glm-4.6"
                           api-key = "e7c1a2b3.0123456789abcdef0123456789abcdef"
                           memory { type = token-window, max-tokens = 500
                                    allow-remote-token-counting = true } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("no token count estimator")
                .hasMessageContaining("message-window");
    }

    @Test
    @DisplayName("message-window memory, the documented alternative, does build")
    void messageWindowMemoryIsAvailable() throws IOException {
        try (var registry = registryFrom("""
                llm { SL { provider = glm, model-name = "glm-4.6"
                           api-key = "e7c1a2b3.0123456789abcdef0123456789abcdef"
                           memory { type = message-window, max-messages = 20 } } }
                """)) {
            assertThat(registry.get("SL").chatMemoryProvider()).isPresent();
        }
    }

    @Test
    @DisplayName("a registry builds a GLM bundle end to end, offline")
    void registryBuildsThroughServiceLoader() throws IOException {
        try (var registry = registryFrom("""
                llm {
                  SL {
                    provider    = glm
                    api-key     = "e7c1a2b3.0123456789abcdef0123456789abcdef"
                    model-name  = "glm-4.6"
                    temperature = 0.2
                    streaming   = true
                  }
                }
                """)) {
            var bundle = registry.get("SL");

            assertThat(bundle.chatModel()).isInstanceOf(ZhipuAiChatModel.class);
            assertThat(bundle.streamingChatModel()).isPresent();
            assertThat(bundle.moderationModel()).isEmpty();
            assertThat(bundle.chatMemoryProvider()).isEmpty();
        }
    }

    private LlmRegistry<?> registryFrom(String hocon) throws IOException {
        Path file = Files.createTempFile(dir, "glm", ".conf");
        Files.writeString(file, hocon, StandardCharsets.UTF_8);
        return LlmRegistry.builder().configFiles(List.of(file)).build();
    }

    private static LlmConfig withKey(String apiKey) {
        return new LlmConfig("SL", Optional.empty(), "glm", Optional.of(apiKey), Optional.empty(),
                MODEL, Optional.empty(), Duration.ofSeconds(60), false, false, false,
                Optional.empty(), false, "{}");
    }

    private static LlmConfig config(Optional<Double> temperature, boolean moderation) {
        return config(temperature, moderation, Optional.empty());
    }

    private static LlmConfig config(
            Optional<Double> temperature, boolean moderation, Optional<String> baseUrl) {
        return new LlmConfig("SL", Optional.empty(), "glm", Optional.of(KEY), baseUrl, MODEL,
                temperature, Duration.ofSeconds(60), false, false, false, Optional.empty(),
                moderation, "{}");
    }
}
