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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import io.github.maxtrezzi.modelrack4j.spi.ProviderFactory;
import io.github.maxtrezzi.modelrack4j.spi.TokenEstimation;
import io.github.maxtrezzi.modelrack4j.testing.FakeProviderFactory;
import io.github.maxtrezzi.modelrack4j.testing.FakeStrictProviderFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Building the registry: defaults, lookup, provider discovery and the capability rules. */
class LlmRegistryTest {

    /** The tail of the unknown-provider message is the sorted list of provider ids. */
    private static final String AVAILABLE = "Available providers: ";

    @TempDir
    Path dir;

    /** Every registry a test built, so none is left open when it ends. */
    private final List<LlmRegistry<?>> built = new ArrayList<>();

    @Test
    @DisplayName("omitted keys take the documented defaults")
    void defaultsAreApplied() throws IOException {
        var registry = registryOf("""
                llm { SL { provider = fake-local, api-key = "k", model-name = "m" } }
                """);
        LlmConfig config = registry.get("SL").config();

        assertThat(config.streaming()).isFalse();
        assertThat(config.logRequests()).isFalse();
        assertThat(config.logResponses()).isFalse();
        assertThat(config.timeout()).isEqualTo(Duration.ofSeconds(60));
        assertThat(config.temperature()).isEmpty();
        assertThat(config.memory()).isEmpty();
        assertThat(config.moderationEnabled()).isFalse();
    }

    @Test
    @DisplayName("an unknown name throws and names what was asked for")
    void unknownNameThrows() throws IOException {
        var registry = registryOf("""
                llm { SL { provider = fake-local, api-key = "k", model-name = "m" } }
                """);

        UnknownConfigurationException thrown = catchThrowableOfType(
                UnknownConfigurationException.class, () -> registry.get("NOPE"));

        // The name is on the exception as well as in its message, so a caller can branch on
        // it without parsing prose.
        assertThat(thrown).hasMessageContaining("NOPE");
        assertThat(thrown.configurationName()).isEqualTo("NOPE");
        assertThat(registry.names()).containsExactly("SL");
    }

    @Test
    @DisplayName("every configured name is built")
    void allNamesAreBuilt() throws IOException {
        var registry = registryOf("""
                llm {
                  SL { provider = fake-local,  api-key = "k", model-name = "m" }
                  SH { provider = fake-remote, api-key = "k", model-name = "m" }
                  CR { provider = fake-absent, api-key = "k", model-name = "m" }
                }
                """);

        assertThat(registry.names()).containsExactly("CR", "SH", "SL");
    }

    @Test
    @DisplayName("streaming is built only when asked for")
    void streamingIsOptional() throws IOException {
        var registry = registryOf("""
                llm {
                  ON  { provider = fake-local, api-key = "k", model-name = "m", streaming = true }
                  OFF { provider = fake-local, api-key = "k", model-name = "m" }
                }
                """);

        assertThat(registry.get("ON").streamingChatModel()).isPresent();
        assertThat(registry.get("OFF").streamingChatModel()).isEmpty();
        assertThat(registry.get("OFF").chatModel()).isNotNull();
    }

    @Test
    @DisplayName("an unknown provider lists the providers actually on the classpath")
    void unknownProviderListsAvailable() {
        assertThatThrownBy(() -> registryOf("""
                llm { SL { provider = nope, api-key = "k", model-name = "m" } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("'nope'")
                .hasMessageContaining("fake-absent")
                .hasMessageContaining("fake-local")
                .hasMessageContaining("fake-remote")
                .hasMessageContaining("fake-incomplete");
    }

    @Test
    @DisplayName("the providers are listed in a fixed order, so the message does not vary by run")
    void availableProvidersAreListedInOrder() {
        // ServiceLoader does not specify its order, so without sorting the same mistake
        // produces a differently ordered message on another machine or another JVM.
        Throwable thrown = catchThrowable(() -> registryOf("""
                llm { SL { provider = nope, api-key = "k", model-name = "m" } }
                """));

        String message = thrown.getMessage();
        String listed = message.substring(message.indexOf(AVAILABLE) + AVAILABLE.length());
        assertThat(listed.split(", ")).hasSizeGreaterThan(1).isSorted();
    }

    @Test
    @DisplayName("a factory that never heard of supportsModeration still refuses moderation, "
            + "from the build step")
    void moderationOnALegacyFactoryIsCaughtDownstream() {
        // ADR-0048's compatibility claim, which is the whole reason the SPI default is `true`
        // rather than `false`. FakeLegacyProviderFactory does not override the method, so core
        // lets the configuration past the capability check — and the missing model is caught a
        // moment later instead. "produced no", not "ships no": the two messages name different
        // failures, and this is the one a factory written before the method existed produces.
        assertThatThrownBy(() -> registryOf("""
                llm { SL { provider = fake-legacy, api-key = "k", model-name = "m"
                           moderation { enabled = true } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("produced no moderation model");
    }

    @Test
    @DisplayName("a provider without moderation rejects a config that enables it")
    void moderationRejectedByProvider() {
        // "ships no" rather than just "moderation". The looser version passed either way:
        // when the config reaches the build step anyway, the missing model is reported
        // downstream as "produced no moderation model", which also contains the word, so the
        // test could not tell the two failures apart. Those two words are the whole
        // difference between the capability check refusing this up front and the build step
        // catching it afterwards, and only the first is what this test is about.
        assertThatThrownBy(() -> registryOf("""
                llm { SL { provider = fake-remote, api-key = "k", model-name = "m"
                           moderation { enabled = true } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                // The whole message, because part-1-tutorial.md step 6 prints it word for word.
                .hasMessage("llm.SL sets moderation.enabled = true, but provider 'fake-remote'"
                        + " ships no moderation model. Remove the moderation block, or route"
                        + " moderation through a configuration on a provider that has one,"
                        + " such as openai or mistral.");
    }

    @Test
    @DisplayName("an objection only the factory can raise reaches the caller")
    void factoryValidationIsApplied() {
        // Which model names exist is provider knowledge, so this rejection can come from
        // nowhere but ProviderFactory.validate. It is what pins the SPI contract: no
        // capability rule in core covers this case, so if the call went away nothing else
        // would fail.
        assertThatThrownBy(() -> registryOf("""
                llm { SL { provider = fake-strict, api-key = "k", model-name = "made-up" } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("fake-strict")
                .hasMessageContaining("does not offer model")
                .hasMessageContaining("made-up");
    }

    @Test
    @DisplayName("a configuration the factory accepts is built")
    void factoryValidationAcceptsWhatItAllows() throws IOException {
        var registry = registryOf("llm { SL { provider = fake-strict, api-key = \"k\""
                + ", model-name = \"" + FakeStrictProviderFactory.SUPPORTED_MODEL + "\" } }");

        assertThat(registry.get("SL").chatModel()).isNotNull();
    }

    @Test
    @DisplayName("nothing is built when any single block is invalid")
    void buildIsAllOrNothing() {
        assertThatThrownBy(() -> registryOf("""
                llm {
                  GOOD { provider = fake-local, api-key = "k", model-name = "m" }
                  BAD  { provider = fake-local, api-key = "k" }
                }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("BAD");
    }

    /** The rules from ADR-0027, which is where the token-window policy was settled. */
    @Nested
    @DisplayName("token-window memory")
    class TokenWindowRules {

        @Test
        @DisplayName("is built without ceremony when the provider counts locally")
        void localNeedsNoOptIn() throws IOException {
            var registry = registryOf("""
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m"
                               memory { type = token-window, max-tokens = 500 } } }
                    """);

            assertThat(registry.get("SL").chatMemoryProvider()).isPresent();
        }

        @Test
        @DisplayName("is rejected on a remote counter, and the message names the flag that permits it")
        void remoteWithoutOptInIsRejectedAndSignpostsTheFlag() {
            // ADR-0027: the message is part of the contract. A shorter message that omits the
            // flag turns opt-in into outright rejection, because nothing else documents the
            // escape hatch at the point of failure.
            assertThatThrownBy(() -> registryOf("""
                    llm { SL { provider = fake-remote, api-key = "k", model-name = "m"
                               memory { type = token-window, max-tokens = 500 } } }
                    """))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("allow-remote-token-counting")
                    .hasMessageContaining("billed")
                    .hasMessageContaining("fake-remote");
        }

        @Test
        @DisplayName("is built on a remote counter once the configuration opts in")
        void remoteWithOptInIsBuilt() throws IOException {
            var registry = registryOf("""
                    llm { SL { provider = fake-remote, api-key = "k", model-name = "m"
                               memory { type = token-window, max-tokens = 500
                                        allow-remote-token-counting = true } } }
                    """);

            assertThat(registry.get("SL").chatMemoryProvider()).isPresent();
        }

        @Test
        @DisplayName("cannot be opted into when the provider has no estimator at all")
        void absentIsNotEscapable() {
            assertThatThrownBy(() -> registryOf("""
                    llm { SL { provider = fake-absent, api-key = "k", model-name = "m"
                               memory { type = token-window, max-tokens = 500
                                        allow-remote-token-counting = true } } }
                    """))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("no token count estimator")
                    .hasMessageContaining("message-window");
        }

        @Test
        @DisplayName("the opt-in flag is inert rather than an error on a local counter")
        void flagIsInertOnLocalProviders() throws IOException {
            // One config layer commonly spans several providers; making the key
            // provider-conditional would force users to split layers to satisfy a validator.
            var registry = registryOf("""
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m"
                               memory { type = token-window, max-tokens = 500
                                        allow-remote-token-counting = true } } }
                    """);

            assertThat(registry.get("SL").chatMemoryProvider()).isPresent();
        }

        @Test
        @DisplayName("is rejected when the provider reports no token estimation capability")
        void nullTokenEstimationIsRefused() throws IOException {
            assertThatThrownBy(() -> registryOf("""
                    llm { SL { provider = fake-null-token-estimation, api-key = "k", model-name = "m"
                               memory { type = token-window, max-tokens = 500 } } }
                    """))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL")
                    .hasMessageContaining("fake-null-token-estimation")
                    .hasMessageContaining("reported no token estimation capability");

            // Without token-window memory the capability is not consulted.
            var withoutTokenWindow = registryOf("""
                    llm { SL { provider = fake-null-token-estimation, api-key = "k", model-name = "m" } }
                    """);
            assertThat(withoutTokenWindow.get("SL").chatModel()).isNotNull();
        }
    }

    @Nested
    @DisplayName("factory discovery")
    class FactoryDiscovery {

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = {"", "   "})
        @DisplayName("a factory returning a null or blank providerId is rejected")
        void blankProviderIdIsRefused(String badId) {
            ProviderFactory bad = factoryWithId(badId);

            assertThatThrownBy(() -> SnapshotLoader.indexFactories(List.of(bad)))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining(bad.getClass().getName())
                    .hasMessageContaining("blank providerId");
        }

        @Test
        @DisplayName("two factories claiming the same providerId are rejected, naming both")
        void duplicateProviderIdIsRefused() {
            ProviderFactory first = factoryWithId("dup");
            ProviderFactory second = new FakeProviderFactory() {
                @Override
                public String providerId() {
                    return "dup";
                }

                @Override
                public TokenEstimation tokenEstimation() {
                    return TokenEstimation.LOCAL;
                }

                @Override
                public boolean supportsModeration() {
                    return false;
                }
            };

            assertThatThrownBy(() -> SnapshotLoader.indexFactories(List.of(first, second)))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("providerId 'dup'")
                    .hasMessageContaining(first.getClass().getName())
                    .hasMessageContaining(second.getClass().getName());
        }

        @Test
        @DisplayName("distinct factories are indexed by their providerId")
        void distinctFactoriesAreIndexed() {
            ProviderFactory alpha = factoryWithId("alpha");
            ProviderFactory beta = factoryWithId("beta");

            assertThat(SnapshotLoader.indexFactories(List.of(alpha, beta)))
                    .containsEntry("alpha", alpha)
                    .containsEntry("beta", beta);
        }

        private ProviderFactory factoryWithId(String id) {
            return new FakeProviderFactory() {
                @Override
                public String providerId() {
                    return id;
                }

                @Override
                public TokenEstimation tokenEstimation() {
                    return TokenEstimation.LOCAL;
                }

                @Override
                public boolean supportsModeration() {
                    return false;
                }
            };
        }
    }

    @Test
    @DisplayName("message-window memory works on every provider")
    void messageWindowNeedsNoCapability() throws IOException {
        var registry = registryOf("""
                llm { SL { provider = fake-absent, api-key = "k", model-name = "m"
                           memory { type = message-window, max-messages = 10 } } }
                """);

        assertThat(registry.get("SL").chatMemoryProvider()).isPresent();
    }

    @Test
    @DisplayName("a requested capability the provider does not produce fails instead of vanishing")
    void requestedCapabilityMustBeProduced() {
        assertThatThrownBy(() -> registryOf("llm { SL { provider = fake-incomplete"
                + ", api-key = \"k\", model-name = \"m\", streaming = true } }"))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("streaming = true")
                .hasMessageContaining("produced no streaming chat model");

        assertThatThrownBy(() -> registryOf("llm { SL { provider = fake-incomplete"
                + ", api-key = \"k\", model-name = \"m\", moderation { enabled = true } } }"))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("produced no moderation model");

        // The estimator is the same bug one layer down: the capability rules in core pass,
        // because the factory reports LOCAL, and the memory then cannot be built.
        assertThatThrownBy(() -> registryOf("""
                llm { SL { provider = fake-incomplete, api-key = "k", model-name = "m"
                           memory { type = token-window, max-tokens = 500 } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("fake-incomplete")
                .hasMessageContaining("produced no token count estimator");
    }

    @Test
    @DisplayName("a null Optional from any of the three optional capabilities is a config error")
    void nullOptionalFromAnyCapabilityIsReportedAsAConfigError() {
        // The SPI declares these three as Optional, so null breaks it. All three go through
        // requireProduced, which checks for null before empty — the estimator did not, and a
        // factory returning null there produced a NullPointerException naming
        // Optional.orElseThrow instead of a message naming the block and the provider.
        assertThatThrownBy(() -> registryOf("llm { SL { provider = fake-null-optional"
                + ", api-key = \"k\", model-name = \"m\", streaming = true } }"))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("llm.SL")
                .hasMessageContaining("fake-null-optional")
                .hasMessageContaining("produced no streaming chat model");

        assertThatThrownBy(() -> registryOf("llm { SL { provider = fake-null-optional"
                + ", api-key = \"k\", model-name = \"m\", moderation { enabled = true } } }"))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("llm.SL")
                .hasMessageContaining("fake-null-optional")
                .hasMessageContaining("produced no moderation model");

        assertThatThrownBy(() -> registryOf("""
                llm { SL { provider = fake-null-optional, api-key = "k", model-name = "m"
                           memory { type = token-window, max-tokens = 500 } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("llm.SL")
                .hasMessageContaining("fake-null-optional")
                .hasMessageContaining("produced no token count estimator");
    }

    @Test
    @DisplayName("a factory returning null reports a config error, not a bare NullPointerException")
    void factoryReturningNullIsReportedAsAConfigError() {
        assertThatThrownBy(() -> registryOf(
                "llm { SL { provider = fake-null, api-key = \"k\", model-name = \"m\" } }"))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("llm.SL")
                .hasMessageContaining("fake-null")
                .hasMessageContaining("produced no chat model");
    }

    @Test
    @DisplayName("a named block that is not an object fails as a config error, not a parser error")
    void nonObjectBlockIsRejected() {
        assertThatThrownBy(() -> registryOf("llm { SL = 5 }"))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("llm.SL")
                .hasMessageContaining("NUMBER");
    }

    @Test
    @DisplayName("a name containing a quote is handled, not built into a broken path expression")
    void awkwardNamesAreHandled() throws IOException {
        // Concatenated rather than a text block: the point of the test is the exact escaping.
        String hocon = "llm {\n"
                + "  \"we\\\"ird\" { provider = fake-local, api-key = \"k\", model-name = \"m\" }\n"
                + "  \"SL.EU\"     { provider = fake-local, api-key = \"k\", model-name = \"m\" }\n"
                + "}\n";

        var registry = registryOf(hocon);

        assertThat(registry.names()).containsExactly("SL.EU", "we\"ird");
        assertThat(registry.get("we\"ird").chatModel()).isNotNull();
        // The convenience accessor has to agree with the key the bundle was found under.
        assertThat(registry.get("we\"ird").name()).isEqualTo("we\"ird");
    }

    @Test
    @DisplayName("an unknown memory type names its block and file, and lists the supported ones")
    void unknownMemoryTypeIsRejected() {
        // Every other validation message names the block and where the value was set; this
        // one used to say only "Unknown memory.type".
        assertThatThrownBy(() -> registryOf("""
                llm { SL { provider = fake-local, api-key = "k", model-name = "m"
                           memory { type = sliding-window, max-messages = 10 } } }
                """))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageStartingWith("llm.SL.memory.type is 'sliding-window' (")
                .hasMessageContaining(lastFile.getFileName().toString())
                .hasMessageEndingWith("Supported values are message-window and token-window");
    }

    /**
     * A provider is built from configuration and then handed out. Only calling it shows that
     * the configured bound reached the memory it produces: asserting that the provider is
     * present leaves the bound itself unverified.
     */
    @Nested
    @DisplayName("the memory a bundle hands out")
    class MemoryIsUsable {

        @Test
        @DisplayName("message-window memory keeps the configured number of messages")
        void messageWindowHonoursItsBound() throws IOException {
            var registry = registryOf("""
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m"
                               memory { type = message-window, max-messages = 3 } } }
                    """);

            ChatMemory memory = memoryOf(registry, "conversation-1");
            addMessages(memory, 10);

            assertThat(memory.id()).isEqualTo("conversation-1");
            assertThat(memory.messages()).hasSize(3);
        }

        @Test
        @DisplayName("token-window memory stays inside the configured token budget")
        void tokenWindowHonoursItsBound() throws IOException {
            // FakeTokenCountEstimator charges one token per message, so a budget of three
            // tokens cannot hold more than three of these messages.
            var registry = registryOf("""
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m"
                               memory { type = token-window, max-tokens = 3 } } }
                    """);

            ChatMemory memory = memoryOf(registry, "conversation-2");
            addMessages(memory, 10);

            assertThat(memory.id()).isEqualTo("conversation-2");
            assertThat(memory.messages()).isNotEmpty().hasSizeLessThanOrEqualTo(3);
        }

        private ChatMemory memoryOf(LlmRegistry<Void> registry, Object memoryId) {
            return registry.get("SL").chatMemoryProvider()
                    .orElseThrow(() -> new AssertionError("SL has no chat memory provider"))
                    .get(memoryId);
        }

        private void addMessages(ChatMemory memory, int count) {
            for (int i = 1; i <= count; i++) {
                memory.add(UserMessage.from("message " + i));
            }
        }
    }

    @Nested
    @DisplayName("an empty configuration, and null where a block is expected")
    class EmptyAndNull {

        private static final String SL =
                "llm.SL { provider = fake-local, api-key = \"k\", model-name = \"m\" }\n";

        @Test
        @DisplayName("a file with nothing in it builds a registry with no configurations")
        void anEmptyFileBuilds() throws IOException {
            try (LlmRegistry<Void> registry = registryOf("")) {
                assertThat(registry.names()).isEmpty();
                assertThatThrownBy(() -> registry.get("SL"))
                        .isInstanceOf(UnknownConfigurationException.class);
            }
        }

        @Test
        @DisplayName("a file holding only comments builds one too")
        void onlyCommentsBuilds() throws IOException {
            try (LlmRegistry<Void> registry = registryOf("# nothing here\n")) {
                assertThat(registry.names()).isEmpty();
            }
        }

        @Test
        @DisplayName("an llm block that defines no names builds one too")
        void anEmptyLlmBlockBuilds() throws IOException {
            try (LlmRegistry<Void> registry = registryOf("llm {}\n")) {
                assertThat(registry.names()).isEmpty();
            }
        }

        @Test
        @DisplayName("a reload may remove the last configuration")
        void reloadMayEmptyTheRegistry() throws Exception {
            Path file = dir.resolve("empties.conf");
            Files.writeString(file, SL, StandardCharsets.UTF_8);
            try (LlmRegistry<Void> registry =
                    LlmRegistry.builder().configFiles(List.of(file)).build()) {
                assertThat(registry.names()).containsExactly("SL");

                Files.writeString(file, "llm {}\n", StandardCharsets.UTF_8);
                Optional<ReloadChange> change = registry.reload();

                // ADR-0014 says removed names are honoured. Before ADR-0057 the last one was
                // not: the reload was rejected and the registry went on serving SL.
                assertThat(registry.names()).isEmpty();
                assertThat(change).isPresent();
                assertThat(change.orElseThrow().removed()).containsExactly("SL");
            }
        }

        @Test
        @DisplayName("a higher layer cannot remove a configuration with null")
        void nullOnABlockIsRefused() throws IOException {
            Path base = dir.resolve("base.conf");
            Path higher = dir.resolve("higher.conf");
            Files.writeString(base, SL, StandardCharsets.UTF_8);
            Files.writeString(higher, "llm.SL = null\n", StandardCharsets.UTF_8);

            assertThatThrownBy(() -> LlmRegistry.builder()
                    .configFiles(List.of(base, higher))
                    .build())
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL is set to null")
                    .hasMessageContaining("higher.conf")
                    .hasMessageContaining("cannot be removed from a higher layer");
        }

        @Test
        @DisplayName("nulling the whole llm block is refused in the same terms")
        void nullOnTheRootIsRefused() throws IOException {
            Path base = dir.resolve("root-base.conf");
            Path higher = dir.resolve("root-higher.conf");
            Files.writeString(base, SL, StandardCharsets.UTF_8);
            Files.writeString(higher, "llm = null\n", StandardCharsets.UTF_8);

            // Without this the empty registry ADR-0057 allows would be a working back door
            // to the removal the test above refuses.
            assertThatThrownBy(() -> LlmRegistry.builder()
                    .configFiles(List.of(base, higher))
                    .build())
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm is set to null")
                    .hasMessageContaining("cannot be removed from a higher layer");
        }

        @Test
        @DisplayName("an empty object in a higher layer clears nothing")
        void anEmptyObjectClearsNothing() throws IOException {
            Path base = dir.resolve("obj-base.conf");
            Path higher = dir.resolve("obj-higher.conf");
            Files.writeString(base, SL, StandardCharsets.UTF_8);
            Files.writeString(higher, "llm = {}\n", StandardCharsets.UTF_8);

            // HOCON merges objects, which is also what makes an empty layer harmless.
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .configFiles(List.of(base, higher))
                    .build()) {
                assertThat(registry.names()).containsExactly("SL");
            }
        }

        @Test
        @DisplayName("a block that is not an object is still refused, naming its type")
        void aNonObjectBlockIsStillRefused() {
            assertThatThrownBy(() -> registryOf("llm.SL = \"a string\"\n"))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("must be a configuration block")
                    .hasMessageContaining("STRING");
        }

        @Test
        @DisplayName("an llm that is not a block at all is refused by this library")
        void aNonObjectRootIsRefused() {
            // Without its own check this reaches Typesafe Config's getObject and escapes as
            // that library's WrongType, from a method documented to throw ours.
            assertThatThrownBy(() -> registryOf("llm = 5\n"))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("must be a block of named configurations")
                    .hasMessageContaining("NUMBER");
        }

        @Test
        @DisplayName("a registry with no sources at all is still refused")
        void noSourcesIsStillRefused() {
            // Having nowhere to read from is not the same as reading and finding nothing.
            assertThatThrownBy(() -> LlmRegistry.builder().sources(List.of()).build())
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("At least one configuration source");
        }
    }

    /**
     * What a provider permits and requires of {@code api-key} and {@code base-url} (ADR-0062).
     *
     * <p>Three fakes cover every value for both keys: {@code fake-local} is {@code OPTIONAL}
     * for both, {@code fake-keyless} forbids a key and requires an address, and
     * {@code fake-fixed-address} the reverse. So the other key of each row is set, or left
     * out, to satisfy that fake, and only the key the row is about can be what fails.
     */
    @Nested
    @DisplayName("key requirements")
    class KeyRequirements {

        @ParameterizedTest(name = "{0}: {1} set = {2} -> {3}")
        @CsvSource({
            // provider          key       set    outcome
            "fake-keyless,       api-key,  true,  forbidden",
            "fake-keyless,       api-key,  false, builds",
            "fake-local,         api-key,  true,  builds",
            "fake-local,         api-key,  false, builds",
            "fake-fixed-address, api-key,  true,  builds",
            "fake-fixed-address, api-key,  false, missing",
            "fake-fixed-address, base-url, true,  forbidden",
            "fake-fixed-address, base-url, false, builds",
            "fake-local,         base-url, true,  builds",
            "fake-local,         base-url, false, builds",
            "fake-keyless,       base-url, true,  builds",
            "fake-keyless,       base-url, false, missing",
        })
        @DisplayName("each value of each key permits and refuses what it says")
        void eachRequirementIsApplied(String provider, String key, boolean set, String outcome)
                throws IOException {
            String hocon = "llm { LOCAL { provider = " + provider + ", model-name = \"m\"\n"
                    + keys(provider, key, set) + " } }";

            if (outcome.equals("builds")) {
                assertThat(registryOf(hocon).get("LOCAL").chatModel()).isNotNull();
                return;
            }
            // The whole message: it has to name the block, the provider and the key, and a
            // fragment would not show that all three are there.
            String expected = outcome.equals("forbidden")
                    ? "llm.LOCAL sets " + key + ", but provider '" + provider
                            + "' does not use one. Remove " + key + " from this block."
                    : "llm.LOCAL has no " + key + ", but provider '" + provider
                            + "' requires one. Set " + key + " in this block.";
            assertThatThrownBy(() -> registryOf(hocon))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessage(expected);
        }

        /**
         * The block's keys: the one under test set or not, the other one as the fake needs.
         */
        private String keys(String provider, String key, boolean set) {
            boolean keylessProvider = provider.equals("fake-keyless");
            boolean fixedAddress = provider.equals("fake-fixed-address");
            boolean apiKey = key.equals("api-key") ? set : !keylessProvider;
            boolean baseUrl = key.equals("base-url") ? set : !fixedAddress;
            return (apiKey ? "api-key = \"k\"\n" : "")
                    + (baseUrl ? "base-url = \"http://127.0.0.1:1\"\n" : "");
        }

        @Test
        @DisplayName("a factory that reports no requirement is refused, naming the provider")
        void aNullRequirementIsRefused() {
            assertThatThrownBy(() -> registryOf("""
                    llm { SL { provider = fake-null-requirement, api-key = "k", model-name = "m" } }
                    """))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("fake-null-requirement")
                    .hasMessageContaining("reported no api-key requirement");
        }

        @Test
        @DisplayName("a factory built for 0.2.0 is a rejected reload, not a dead watcher")
        void anOutdatedFactoryIsARejectedReload() throws IOException {
            // The factory is added by a reload, after a build it had no part in: that is the
            // case where an AbstractMethodError used to escape reload() with no log and no
            // listener, and on the watcher thread ended the thread. It now takes the path of
            // any other invalid configuration, and the previous one stays live.
            LlmRegistry<Void> registry = registryOf("llm { }");
            List<ReloadFailure> failures = new ArrayList<>();
            registry.onReloadFailure(failures::add);
            Files.writeString(lastFile, """
                    llm { SL { provider = fake-outdated, api-key = "k", model-name = "m" } }
                    """, StandardCharsets.UTF_8);

            assertThatThrownBy(registry::reload)
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessage("llm.SL: provider 'fake-outdated' does not implement the"
                            + " api-key requirement, so it was built for an older"
                            + " modelrack4j. Rebuild it against this version.")
                    .hasCauseInstanceOf(AbstractMethodError.class);
            assertThat(failures).hasSize(1);
            assertThat(registry.names()).isEmpty();
        }

        @Test
        @DisplayName("a provider jar that does not match the classpath is a rejected reload")
        void aMismatchedProviderIsARejectedReload() throws IOException {
            // The general case of the one above: any LinkageError from a factory, here a
            // NoSuchMethodError while building the chat model, rather than a missing SPI
            // method. It used to take the same path out of reload() and the watcher.
            LlmRegistry<Void> registry = registryOf("llm { }");
            List<ReloadFailure> failures = new ArrayList<>();
            registry.onReloadFailure(failures::add);
            Files.writeString(lastFile, """
                    llm { SL { provider = fake-mismatched, api-key = "k", model-name = "m" } }
                    """, StandardCharsets.UTF_8);

            assertThatThrownBy(registry::reload)
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageStartingWith("llm.SL: provider 'fake-mismatched' cannot run"
                            + " against the classes on the classpath")
                    .hasMessageContaining("NoSuchMethodError")
                    .hasCauseInstanceOf(NoSuchMethodError.class);
            assertThat(failures).hasSize(1);
            assertThat(registry.names()).isEmpty();
        }

        @Test
        @DisplayName("a change to base-url alone rebuilds that bundle and reports it as updated")
        void changingOnlyTheBaseUrlReloads() throws IOException {
            LlmRegistry<Void> registry = registryOf("""
                    llm {
                      SL { provider = fake-local, api-key = "k", model-name = "m",
                           base-url = "http://127.0.0.1:1" }
                      SH { provider = fake-local, api-key = "k", model-name = "m" }
                    }
                    """);
            LlmBundle<Void> before = registry.get("SL");
            Files.writeString(lastFile, """
                    llm {
                      SL { provider = fake-local, api-key = "k", model-name = "m",
                           base-url = "http://127.0.0.1:2" }
                      SH { provider = fake-local, api-key = "k", model-name = "m" }
                    }
                    """, StandardCharsets.UTF_8);

            Optional<ReloadChange> change = registry.reload();

            assertThat(change).isPresent();
            assertThat(change.get().updated()).containsExactly("SL");
            assertThat(registry.get("SL")).isNotSameAs(before);
            assertThat(registry.get("SL").config().baseUrl()).contains("http://127.0.0.1:2");
        }
    }

    @Nested
    @DisplayName("non-throwing lookup and snapshot symmetry")
    class NonThrowingLookup {

        @Test
        @DisplayName("find() and contains() agree for present and absent names on registry and snapshot")
        void findAndContainsForPresentAndAbsent() throws IOException {
            var registry = registryOf("""
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m" } }
                    """);
            LlmSnapshot<Void> snapshot = registry.snapshot();

            assertThat(registry.contains("SL")).isTrue();
            assertThat(registry.find("SL")).containsSame(registry.get("SL"));
            assertThat(registry.contains("NOPE")).isFalse();
            assertThat(registry.find("NOPE")).isEmpty();

            assertThat(snapshot.contains("SL")).isTrue();
            assertThat(snapshot.find("SL")).containsSame(snapshot.get("SL"));
            assertThat(snapshot.contains("NOPE")).isFalse();
            assertThat(snapshot.find("NOPE")).isEmpty();
        }

        @Test
        @DisplayName("find(null) and contains(null) throw NullPointerException on registry and snapshot")
        void nullNameThrowsNullPointerException() throws IOException {
            var registry = registryOf("""
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m" } }
                    """);
            LlmSnapshot<Void> snapshot = registry.snapshot();

            assertThatThrownBy(() -> registry.find(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> registry.contains(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> snapshot.find(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> snapshot.contains(null)).isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("find() and contains() track additions and removals across reloads while a held snapshot stays frozen")
        void findAndContainsReflectReloadsWhileSnapshotStaysFrozen() throws IOException {
            var registry = registryOf("""
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m1" } }
                    """);
            LlmSnapshot<Void> beforeAdd = registry.snapshot();

            Files.writeString(lastFile, """
                    llm {
                      SL { provider = fake-local, api-key = "k", model-name = "m1" }
                      SH { provider = fake-local, api-key = "k", model-name = "m2" }
                    }
                    """, StandardCharsets.UTF_8);
            assertThat(registry.reload()).isPresent();

            assertThat(registry.contains("SH")).isTrue();
            assertThat(registry.find("SH")).isPresent()
                    .get().extracting(b -> b.config().modelName()).isEqualTo("m2");
            assertThat(beforeAdd.contains("SH")).isFalse();
            assertThat(beforeAdd.find("SH")).isEmpty();

            LlmSnapshot<Void> beforeRemove = registry.snapshot();

            Files.writeString(lastFile, """
                    llm { SL { provider = fake-local, api-key = "k", model-name = "m1" } }
                    """, StandardCharsets.UTF_8);
            assertThat(registry.reload()).isPresent();

            assertThat(registry.contains("SH")).isFalse();
            assertThat(registry.find("SH")).isEmpty();
            assertThat(beforeRemove.contains("SH")).isTrue();
            assertThat(beforeRemove.find("SH")).isPresent()
                    .get().extracting(b -> b.config().modelName()).isEqualTo("m2");
        }
    }

    @Nested
    @DisplayName("sealed ModelrackException hierarchy (ADR-0071)")
    class ExceptionHierarchy {

        @Test
        @DisplayName("ModelrackException is sealed over the four library exceptions")
        void sealedOverExactlyFourExceptions() {
            assertThat(ModelrackException.class.isSealed()).isTrue();
            assertThat(ModelrackException.class.getPermittedSubclasses())
                    .containsExactlyInAnyOrder(
                            ConfigAccessException.class,
                            ConfigValidationException.class,
                            StaleLayerException.class,
                            UnknownConfigurationException.class);

            assertThat(new ConfigAccessException("io")).isInstanceOf(ModelrackException.class);
            assertThat(new ConfigValidationException("bad")).isInstanceOf(ModelrackException.class);
            assertThat(new StaleLayerException("layer", "cur")).isInstanceOf(ModelrackException.class);
            assertThat(new UnknownConfigurationException("SL")).isInstanceOf(ModelrackException.class);
        }

        @Test
        @DisplayName("ConfigAccessException and ConfigValidationException remain unrelated siblings (ADR-0053)")
        void accessAndValidationRemainDisjointSiblings() {
            assertThat(ConfigValidationException.class.isAssignableFrom(ConfigAccessException.class))
                    .isFalse();
            assertThat(ConfigAccessException.class.isAssignableFrom(ConfigValidationException.class))
                    .isFalse();
            assertThat(new ConfigAccessException("io"))
                    .isInstanceOf(ModelrackException.class)
                    .isNotInstanceOf(ConfigValidationException.class);
            assertThat(new ConfigValidationException("bad"))
                    .isInstanceOf(ModelrackException.class)
                    .isNotInstanceOf(ConfigAccessException.class);
        }

        @Test
        @DisplayName("catching ModelrackException handles all four library failures from real operations")
        void realFailuresAreCaughtAsModelrackException() throws IOException {
            Path file = dir.resolve("ex-hierarchy.conf");
            String initial = "llm { SL { provider = fake-local, api-key = \"k\", model-name = \"m\" } }\n";
            Files.writeString(file, initial, StandardCharsets.UTF_8);
            WritableConfigSource writable = ConfigSource.ofWritableFile(file);

            assertThatThrownBy(() -> LlmRegistry.builder()
                    .configFiles(dir.resolve("does-not-exist.conf"))
                    .build())
                    .isInstanceOf(ModelrackException.class)
                    .isInstanceOf(ConfigAccessException.class);

            assertThatThrownBy(() -> registryOf("llm { SL { provider = nope } }"))
                    .isInstanceOf(ModelrackException.class)
                    .isInstanceOf(ConfigValidationException.class);

            try (var registry = LlmRegistry.builder().sources(writable).build()) {
                assertThatThrownBy(() -> registry.get("NOPE"))
                        .isInstanceOf(ModelrackException.class)
                        .isInstanceOf(UnknownConfigurationException.class);

                assertThatThrownBy(() -> registry.storeIfUnchanged(writable, "stale", initial))
                        .isInstanceOf(ModelrackException.class)
                        .isInstanceOf(StaleLayerException.class);
            }
        }
    }

    private int fileCounter;

    /** The file {@link #registryOf} wrote last, for a test that edits it and reloads. */
    private Path lastFile;

    private LlmRegistry<Void> registryOf(String hocon) throws IOException {
        // A counter, not a hash: Math.abs(Integer.MIN_VALUE) is still negative, and a hash
        // collision between two cases in one test would silently reuse a file.
        Path file = dir.resolve("test-" + (++fileCounter) + ".conf");
        Files.writeString(file, hocon, StandardCharsets.UTF_8);
        lastFile = file;
        LlmRegistry<Void> registry = LlmRegistry.builder().configFiles(List.of(file)).build();
        built.add(registry);
        return registry;
    }

    @AfterEach
    void closeRegistries() {
        built.forEach(LlmRegistry::close);
    }
}
