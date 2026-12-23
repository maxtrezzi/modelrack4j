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

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigObject;
import com.typesafe.config.ConfigParseOptions;
import dev.langchain4j.model.chat.ChatModel;
import io.github.maxtrezzi.modelrack4j.KeyPolicy.Level;
import io.github.maxtrezzi.modelrack4j.PolicyEffect.Effect;
import io.github.maxtrezzi.modelrack4j.testing.RecordingLogs;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Key rules an application declares in code on what its files may set (ADR-0069). */
class KeyPolicyTest {

    /** The merged layers before resolving, for a test that does not look at origins. */
    private static final ConfigObject NOT_KNOWN = ConfigFactory.empty().root();

    @TempDir
    Path dir;

    private int files;

    private Path file(String hocon) throws IOException {
        Path f = dir.resolve("c" + (files++) + ".conf");
        Files.writeString(f, hocon, StandardCharsets.UTF_8);
        return f;
    }

    private static String block(String name, String model, String extra) {
        return blockForProvider(name, "fake-local", model, extra);
    }

    private static String blockForProvider(
            String name, String provider, String model, String extra) {
        return "llm." + name + " { provider = " + provider + ", api-key = \"secret-value-42\","
                + " model-name = \"" + model + "\"" + (extra.isEmpty() ? "" : ", " + extra)
                + " }\n";
    }

    private LlmRegistry<Void> registry(KeyPolicy policy, String... blocks) throws IOException {
        return LlmRegistry.builder()
                .configFiles(List.of(file(String.join("", blocks))))
                .keyPolicy(policy)
                .build();
    }

    private static PolicyEffect effect(ConfigKey<?> key, Effect effect) {
        return new PolicyEffect(key, effect);
    }

    @Test
    @DisplayName("with no policy the blocks are read as before, and no bundle has an effect")
    void noPolicyChangesNothing() throws IOException {
        try (LlmRegistry<Void> registry = registry(KeyPolicy.none(),
                block("SL", "m", "temperature = 0.7"))) {
            assertThat(registry.get("SL").config().temperature()).contains(0.7);
            assertThat(registry.get("SL").policyEffects()).isEmpty();
        }
        assertThat(KeyPolicy.builder().build()).isSameAs(KeyPolicy.none());
    }

    @Nested
    @DisplayName("reject")
    class Reject {

        @Test
        @DisplayName("a block that sets the key fails, naming the key, the file and the rule")
        void aSetKeyFails() {
            KeyPolicy policy = KeyPolicy.builder()
                    .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
                    .build();
            assertThatThrownBy(() -> registry(policy,
                    block("SL", "claude-sonnet-5.1", "temperature = 0.7")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL.temperature is set")
                    .hasMessageContaining(".conf")
                    .hasMessageContaining("key rule #1")
                    .hasMessageContaining("modelName(\"claude-sonnet-5*\") temperature: reject");
        }

        @Test
        @DisplayName("a block that does not set the key loads, with no effect")
        void anUnsetKeyLoads() throws IOException {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.reject())
                    .build();
            try (LlmRegistry<Void> registry = registry(policy, block("SL", "m", ""))) {
                assertThat(registry.get("SL").policyEffects()).isEmpty();
            }
        }

        @Test
        @DisplayName("each scope covers its own blocks and no others")
        void eachScopeCoversItsOwnBlocks() throws IOException {
            String sl = block("SL", "claude-sonnet-5.1", "temperature = 0.7");
            String sh = block("SH", "gpt-6", "temperature = 0.7");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forBlock("SH", ConfigKey.TEMPERATURE, KeyRule.reject()).build(), sl, sh))
                    .hasMessageContaining("llm.SH.temperature");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forProvider("fake-local", ConfigKey.TEMPERATURE, KeyRule.reject()).build(),
                    sl, sh))
                    .hasMessageContaining("provider(\"fake-local\")");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forModel("*-sonnet-*", ConfigKey.TEMPERATURE, KeyRule.reject()).build(),
                    sl, sh))
                    .hasMessageContaining("llm.SL.temperature");
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forBlock("XX", ConfigKey.TEMPERATURE, KeyRule.reject())
                    .forProvider("openai", ConfigKey.TEMPERATURE, KeyRule.reject())
                    .forModel("claude-opus*", ConfigKey.TEMPERATURE, KeyRule.reject())
                    .build(), sl, sh)) {
                assertThat(registry.get("SL").config().temperature()).contains(0.7);
            }
        }

        @Test
        @DisplayName("the value of a secret key is never in the message")
        void aSecretIsNotPrinted() {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.API_KEY, KeyRule.reject())
                    .build();
            assertThatThrownBy(() -> registry(policy, block("SL", "m", "")))
                    .hasMessageContaining("llm.SL.api-key is set")
                    .hasMessageNotContaining("secret-value-42");
        }

        @Test
        @DisplayName("a reload that violates it is refused, notifies failure listeners, and keeps the previous snapshot live")
        void aReloadThatViolatesItIsRefused() throws IOException {
            Path f = file(block("SL", "m", ""));
            AtomicReference<ReloadFailure> reported = new AtomicReference<>();
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .configFiles(List.of(f))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.reject()).build())
                    .build()) {
                registry.onReloadFailure(reported::set);
                LlmBundle<Void> before = registry.get("SL");
                Files.writeString(f, block("SL", "m", "temperature = 0.7"),
                        StandardCharsets.UTF_8);
                assertThatThrownBy(registry::reload)
                        .isInstanceOf(ConfigValidationException.class)
                        .hasMessageContaining("key rule #1");
                assertThat(registry.get("SL")).isSameAs(before);
                assertThat(reported.get()).isNotNull();
                assertThat(reported.get().cause())
                        .isInstanceOf(ConfigValidationException.class)
                        .hasMessageContaining("key rule #1");
            }
        }

        @Test
        @DisplayName("a store and storeIfUnchanged of a text that violates it are refused")
        void aStoreThatViolatesItIsRefused() throws IOException {
            String initial = block("SL", "m", "");
            Path f = file(initial);
            WritableConfigSource own = ConfigSource.ofWritableFile(f);
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .sources(List.of(own))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.reject()).build())
                    .build()) {
                assertThatThrownBy(() -> registry.store(own,
                        block("SL", "m", "temperature = 0.7")))
                        .isInstanceOf(ConfigValidationException.class)
                        .hasMessageContaining("key rule #1");
                assertThatThrownBy(() -> registry.storeIfUnchanged(own, initial,
                        block("SL", "m", "temperature = 0.7")))
                        .isInstanceOf(ConfigValidationException.class)
                        .hasMessageContaining("key rule #1");
                assertThat(Files.readString(f)).doesNotContain("temperature");
            }
        }

        @Test
        @DisplayName("memory and moderation.enabled can also be rejected")
        void memoryAndModerationCanBeRejected() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MEMORY, KeyRule.reject()).build(),
                    block("SL", "m", "memory { type = message-window, max-messages = 5 }")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL.memory is set")
                    .hasMessageNotContaining("max-messages");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.reject()).build(),
                    block("SL", "m", "moderation { enabled = true }")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL.moderation.enabled is set");
        }
    }

    @Nested
    @DisplayName("ignore")
    class Ignore {

        @Test
        @DisplayName("a key the file set is removed, and the bundle reports IGNORED")
        void aSetKeyIsRemoved() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forBlock("SL", ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forAll(ConfigKey.TIMEOUT, KeyRule.ignore())
                    .forAll(ConfigKey.MEMORY, KeyRule.ignore())
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.ignore())
                    .build(),
                    block("SL", "m", "temperature = 0.7, timeout = 5s,"
                            + " memory { type = message-window, max-messages = 4 },"
                            + " moderation { enabled = true }"))) {
                LlmBundle<Void> bundle = registry.get("SL");
                assertThat(bundle.config().temperature()).isEmpty();
                // The library's own default applies once the file's value is gone.
                assertThat(bundle.config().timeout()).isEqualTo(Duration.ofSeconds(60));
                assertThat(bundle.config().memory()).isEmpty();
                assertThat(bundle.config().moderationEnabled()).isFalse();
                assertThat(bundle.moderationModel()).isEmpty();
                assertThat(bundle.chatMemoryProvider()).isEmpty();
                assertThat(bundle.policyEffects()).containsExactly(
                        effect(ConfigKey.TEMPERATURE, Effect.IGNORED),
                        effect(ConfigKey.TIMEOUT, Effect.IGNORED),
                        effect(ConfigKey.MEMORY, Effect.IGNORED),
                        effect(ConfigKey.MODERATION_ENABLED, Effect.IGNORED));
            }
        }

        @Test
        @DisplayName("a key the file did not set records nothing")
        void anUnsetKeyRecordsNothing() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore()).build(),
                    block("SL", "m", ""))) {
                assertThat(registry.get("SL").policyEffects()).isEmpty();
            }
        }

        @Test
        @DisplayName("a reload or store that changes only an effect rebuilds the bundle in both directions")
        void aReloadThatChangesOnlyAnEffectRebuilds() throws IOException {
            Path f = file(block("SL", "m", "temperature = 0.7"));
            WritableConfigSource own = ConfigSource.ofWritableFile(f);
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .sources(List.of(own))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore()).build())
                    .build()) {
                LlmBundle<Void> first = registry.get("SL");
                assertThat(first.policyEffects()).hasSize(1);

                // Removing the ignored key: config is unchanged, effects go [IGNORED] -> [].
                Files.writeString(f, block("SL", "m", ""), StandardCharsets.UTF_8);
                Optional<ReloadChange> removedEffect = registry.reload();

                assertThat(removedEffect).hasValueSatisfying(
                        c -> assertThat(c.updated()).containsExactly("SL"));
                LlmBundle<Void> second = registry.get("SL");
                assertThat(second).isNotSameAs(first);
                assertThat(second.config()).isEqualTo(first.config());
                assertThat(second.policyEffects()).isEmpty();

                // Reverse direction via store(): effects go [] -> [IGNORED].
                Optional<ReloadChange> addedEffect =
                        registry.store(own, block("SL", "m", "temperature = 0.4"));
                assertThat(addedEffect).hasValueSatisfying(
                        c -> assertThat(c.updated()).containsExactly("SL"));
                assertThat(registry.get("SL")).isNotSameAs(second);
                assertThat(registry.get("SL").policyEffects())
                        .containsExactly(effect(ConfigKey.TEMPERATURE, Effect.IGNORED));
            }
        }

        @Test
        @DisplayName("a reload that changes only the value of an ignored key rebuilds nothing")
        void aReloadOfAnIgnoredValueRebuildsNothing() throws IOException {
            Path f = file(block("SL", "m", "temperature = 0.7"));
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .configFiles(List.of(f))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore()).build())
                    .build()) {
                LlmBundle<Void> before = registry.get("SL");
                Files.writeString(f, block("SL", "m", "temperature = 0.3"),
                        StandardCharsets.UTF_8);
                assertThat(registry.reload()).isEmpty();
                assertThat(registry.get("SL")).isSameAs(before);
            }
        }

        @Test
        @DisplayName("ignoring a mandatory key names the ignore rule in the provider failure")
        void ignoringAMandatoryKeyNamesTheRule() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.API_KEY, KeyRule.ignore()).build(),
                    blockForProvider("SL", "fake-fixed-address", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("has no api-key")
                    .hasMessageContaining("removed by key rule #1");
        }
    }

    @Nested
    @DisplayName("force")
    class Force {

        @Test
        @DisplayName("the value replaces the file's, and FORCED is recorded whether or not it was set")
        void theValueReplacesTheFiles() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.2))
                    .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
                    .forAll(ConfigKey.LOG_RESPONSES, KeyRule.force(true))
                    .forAll(ConfigKey.STREAMING, KeyRule.force(true))
                    .forAll(ConfigKey.BASE_URL, KeyRule.force("http://localhost:11434"))
                    .forAll(ConfigKey.API_KEY, KeyRule.force("forced-secret-key"))
                    .build(),
                    block("SL", "m", "temperature = 0.7, log-requests = true"),
                    "llm.SH { provider = fake-local, model-name = \"m\" }\n")) {
                for (String name : List.of("SL", "SH")) {
                    LlmBundle<Void> bundle = registry.get(name);
                    assertThat(bundle.config().temperature()).contains(0.2);
                    assertThat(bundle.config().logRequests()).isFalse();
                    assertThat(bundle.config().logResponses()).isTrue();
                    assertThat(bundle.config().streaming()).isTrue();
                    assertThat(bundle.streamingChatModel()).isPresent();
                    assertThat(bundle.config().baseUrl()).contains("http://localhost:11434");
                    assertThat(bundle.config().apiKey()).contains("forced-secret-key");
                    assertThat(bundle.policyEffects()).containsExactly(
                            effect(ConfigKey.TEMPERATURE, Effect.FORCED),
                            effect(ConfigKey.LOG_REQUESTS, Effect.FORCED),
                            effect(ConfigKey.LOG_RESPONSES, Effect.FORCED),
                            effect(ConfigKey.STREAMING, Effect.FORCED),
                            effect(ConfigKey.BASE_URL, Effect.FORCED),
                            effect(ConfigKey.API_KEY, Effect.FORCED));
                }
            }
        }

        @Test
        @DisplayName("a forced value goes through the same validation as a written one and names the rule")
        void aForcedValueIsValidated() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(3.0)).build(),
                    block("SL", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("temperature must be between 0.0 and 2.0")
                    .hasMessageContaining("set by key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(Double.NaN)).build(),
                    block("SL", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("temperature must be between 0.0 and 2.0")
                    .hasMessageContaining("set by key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.force(Duration.ZERO)).build(),
                    block("SL", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("timeout must be positive")
                    .hasMessageContaining("set by key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.force(Duration.ofSeconds(-5))).build(),
                    block("SL", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("timeout")
                    .hasMessageContaining("key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.force(Duration.ofDays(365_000))).build(),
                    block("SL", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL.timeout is out of range, was PT8760000H")
                    .hasMessageContaining("(set by key rule #1 of");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.BASE_URL, KeyRule.force("   ")).build(),
                    block("SL", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("base-url is present but blank")
                    .hasMessageContaining("set by key rule #1");
        }

        @Test
        @DisplayName("a provider capability rejection caused by a rule names that rule, and unrelated failures do not")
        void providerValidationNamesOnlyTheOffendingRule() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.force(true)).build(),
                    blockForProvider("SL", "fake-absent", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("ships no moderation model")
                    .hasMessageContaining("set by key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MEMORY,
                            KeyRule.defaultTo(new MemoryConfig.TokenWindow(500, false)))
                    .build(),
                    blockForProvider("SL", "fake-absent", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("ships no token count estimator")
                    .hasMessageContaining("set by key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.BASE_URL, KeyRule.force("http://localhost:11434")).build(),
                    blockForProvider("SL", "fake-fixed-address", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("does not use one")
                    .hasMessageContaining("set by key rule #1");

            // Unrelated file error under a valid rule must not blame the rule.
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false)).build(),
                    block("SL", "m", "temperature = 3.0")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("temperature must be between 0.0 and 2.0")
                    .hasMessageNotContaining("key rule #1");

            // A block named after a key, or an unknown key containing a key name as a
            // substring, must not cause false attribution on another key's error.
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.5)).build(),
                    block("temperature", "m", "timeout = 0s")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("timeout must be positive")
                    .hasMessageNotContaining("key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.5)).build(),
                    block("SL", "m", "my-temperature = 0.5")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("my-temperature")
                    .hasMessageNotContaining("key rule #1");
        }

        @Test
        @DisplayName("a forced memory replaces the file's whole block")
        void aForcedMemoryReplacesTheWholeBlock() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MEMORY, KeyRule.force(new MemoryConfig.MessageWindow(10)))
                    .build(),
                    block("SL", "m", "memory { type = token-window, max-tokens = 500 }"))) {
                assertThat(registry.get("SL").config().memory())
                        .contains(new MemoryConfig.MessageWindow(10));
                assertThat(registry.get("SL").chatMemoryProvider()).isPresent();
            }
        }

        @Test
        @DisplayName("moderation.enabled can be forced off or on")
        void moderationCanBeForcedOffOrOn() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forBlock("OFF", ConfigKey.MODERATION_ENABLED, KeyRule.force(false))
                    .forBlock("ON", ConfigKey.MODERATION_ENABLED, KeyRule.force(true))
                    .build(),
                    block("OFF", "m", "moderation { enabled = true }"),
                    block("ON", "m", ""))) {
                assertThat(registry.get("OFF").config().moderationEnabled()).isFalse();
                assertThat(registry.get("OFF").moderationModel()).isEmpty();
                assertThat(registry.get("ON").config().moderationEnabled()).isTrue();
                assertThat(registry.get("ON").moderationModel()).isPresent();
            }
        }
    }

    @Nested
    @DisplayName("defaultTo")
    class DefaultTo {

        @Test
        @DisplayName("an unset key gets the value, and the bundle reports DEFAULTED")
        void anUnsetKeyGetsTheValue() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofMillis(1500)))
                    .forAll(ConfigKey.MEMORY, KeyRule.defaultTo(
                            new MemoryConfig.TokenWindow(800, false)))
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.defaultTo(true))
                    .forAll(ConfigKey.API_KEY, KeyRule.defaultTo("default-secret"))
                    .build(), "llm.SL { provider = fake-local, model-name = \"m\" }\n")) {
                LlmBundle<Void> bundle = registry.get("SL");
                assertThat(bundle.config().timeout()).isEqualTo(Duration.ofMillis(1500));
                assertThat(bundle.config().memory())
                        .contains(new MemoryConfig.TokenWindow(800, false));
                assertThat(bundle.config().moderationEnabled()).isTrue();
                assertThat(bundle.config().apiKey()).contains("default-secret");
                assertThat(bundle.policyEffects()).containsExactly(
                        effect(ConfigKey.TIMEOUT, Effect.DEFAULTED),
                        effect(ConfigKey.MEMORY, Effect.DEFAULTED),
                        effect(ConfigKey.MODERATION_ENABLED, Effect.DEFAULTED),
                        effect(ConfigKey.API_KEY, Effect.DEFAULTED));
            }
        }

        @Test
        @DisplayName("a key the file set keeps the file's value, with no effect")
        void aSetKeyKeepsTheFilesValue() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30))).build(),
                    block("SL", "m", "timeout = 5s"))) {
                assertThat(registry.get("SL").config().timeout()).isEqualTo(Duration.ofSeconds(5));
                assertThat(registry.get("SL").policyEffects()).isEmpty();
            }
        }

        @Test
        @DisplayName("the library's own defaults do not count as 'set by the file'")
        void theLibraryDefaultsAreNotSetByTheFile() throws IOException {
            // timeout, streaming, log-requests and log-responses all have library defaults,
            // merged after the rules run, so reject accepts and defaultTo overrides them.
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30)))
                    .forAll(ConfigKey.STREAMING, KeyRule.reject())
                    .forAll(ConfigKey.LOG_REQUESTS, KeyRule.reject())
                    .forAll(ConfigKey.LOG_RESPONSES, KeyRule.defaultTo(true))
                    .build(), block("SL", "m", ""))) {
                assertThat(registry.get("SL").config().timeout())
                        .isEqualTo(Duration.ofSeconds(30));
                assertThat(registry.get("SL").config().logResponses()).isTrue();
            }
        }
    }

    @Nested
    @DisplayName("layering and malformed paths")
    class LayeringAndMalformed {

        @Test
        @DisplayName("a key cleared with = null in a higher layer is not set by the file")
        void clearedKeyInHigherLayerCountsAsUnset() throws IOException {
            Path base = file(block("SL", "m", "temperature = 0.7, timeout = 10s"));
            Path override = file("llm.SL { temperature = null, timeout = null }\n");

            try (LlmRegistry<Void> rejected = LlmRegistry.builder()
                    .configFiles(List.of(base, override))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.reject())
                            .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(25)))
                            .build())
                    .build()) {
                assertThat(rejected.get("SL").config().temperature()).isEmpty();
                assertThat(rejected.get("SL").config().timeout())
                        .isEqualTo(Duration.ofSeconds(25));
                assertThat(rejected.get("SL").policyEffects())
                        .containsExactly(effect(ConfigKey.TIMEOUT, Effect.DEFAULTED));
            }

            // Under ignore(), a cleared key records no effect and does not shadow defaults.
            try (LlmRegistry<Void> ignored = LlmRegistry.builder()
                    .configFiles(List.of(base, override))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                            .forAll(ConfigKey.TIMEOUT, KeyRule.ignore())
                            .build())
                    .build()) {
                assertThat(ignored.get("SL").config().temperature()).isEmpty();
                assertThat(ignored.get("SL").config().timeout())
                        .isEqualTo(Duration.ofSeconds(60));
                assertThat(ignored.get("SL").policyEffects()).isEmpty();
            }
        }

        @Test
        @DisplayName("a non-object parent for moderation.enabled fails naming the rule")
        void malformedModerationParentNamesTheRule() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.reject()).build(),
                    block("SL", "m", "moderation = true")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL.moderation must be a block")
                    .hasMessageContaining("llm.SL.moderation.enabled cannot be checked by")
                    .hasMessageContaining("key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.force(true)).build(),
                    block("SL", "m", "moderation = true")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL.moderation must be a block")
                    .hasMessageContaining("key rule #1");
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore()).build(),
                    block("SL", "m", "moderation = true")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.SL.moderation must be a block, but is of type BOOLEAN")
                    .hasMessageNotContaining("does not know");
        }

        @Test
        @DisplayName("moderation = null allows ignore, force and defaultTo on moderation.enabled")
        void nullModerationParentWorksWithRules() throws IOException {
            try (LlmRegistry<Void> forced = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.force(true)).build(),
                    block("SL", "m", "moderation = null"))) {
                assertThat(forced.get("SL").config().moderationEnabled()).isTrue();
            }
            try (LlmRegistry<Void> ignored = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.ignore()).build(),
                    block("SL", "m", "moderation = null"))) {
                assertThat(ignored.get("SL").config().moderationEnabled()).isFalse();
                assertThat(ignored.get("SL").policyEffects()).isEmpty();
            }
        }
    }

    @Nested
    @DisplayName("order")
    class Order {

        @Test
        @DisplayName("for each key the first matching rule decides")
        void theFirstMatchingRuleDecides() throws IOException {
            KeyPolicy policy = KeyPolicy.builder()
                    .forBlock("SL", ConfigKey.TEMPERATURE, KeyRule.force(0.1))
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.reject())
                    .build();
            try (LlmRegistry<Void> registry = registry(policy,
                    block("SL", "m", "temperature = 0.7"), block("SH", "m", ""))) {
                assertThat(registry.get("SL").config().temperature()).contains(0.1);
            }
            assertThatThrownBy(() -> registry(policy, block("SH", "m", "temperature = 0.7")))
                    .hasMessageContaining("key rule #2");
        }

        @Test
        @DisplayName("a rule that can never apply is refused while the policy is built")
        void anUnreachableRuleIsRefused() {
            assertThatThrownBy(() -> KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forBlock("SL", ConfigKey.TEMPERATURE, KeyRule.reject()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Key rule #2")
                    .hasMessageContaining("rule #1");
            assertThatThrownBy(() -> KeyPolicy.builder()
                    .forProvider("openai", ConfigKey.TIMEOUT, KeyRule.ignore())
                    .forProvider("openai", ConfigKey.TIMEOUT, KeyRule.reject()))
                    .isInstanceOf(IllegalArgumentException.class);
            // Another key, or another provider, is reachable.
            KeyPolicy.builder()
                    .rule(BlockScope.allBlocks(), ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forBlock("SL", ConfigKey.TIMEOUT, KeyRule.reject())
                    .forProvider("openai", ConfigKey.TIMEOUT, KeyRule.ignore())
                    .forProvider("mistral", ConfigKey.TIMEOUT, KeyRule.ignore())
                    .build();
        }

        @Test
        @DisplayName("a glob matches only with *, including newlines, and other characters stand for themselves")
        void theGlobIsLiteralExceptForStar() throws IOException {
            KeyPolicy policy = KeyPolicy.builder()
                    .forModel("gpt-6.1*", ConfigKey.TEMPERATURE, KeyRule.reject())
                    .build();
            // '.' is not a regex wildcard here, so gpt-6x1 does not match.
            try (LlmRegistry<Void> registry = registry(policy,
                    block("SL", "gpt-6x1-terra", "temperature = 0.7"))) {
                assertThat(registry.get("SL").config().temperature()).contains(0.7);
            }
            assertThatThrownBy(() -> registry(policy,
                    block("SL", "gpt-6.1-terra", "temperature = 0.7")))
                    .isInstanceOf(ConfigValidationException.class);
            // '*' matches any character, including line terminators (Pattern.DOTALL).
            Config multilineModel = ConfigFactory.parseString(
                    "provider = p, model-name = \"gpt-6.1\\nterra\", temperature = 0.7");
            assertThatThrownBy(() -> policy.apply("SL", multilineModel, NOT_KNOWN))
                    .isInstanceOf(ConfigValidationException.class);
        }

        @Test
        @DisplayName("a raw-type value mismatch is rejected when the rule is declared")
        @SuppressWarnings({"rawtypes", "unchecked"})
        void rawTypeValueMismatchIsRejected() {
            ConfigKey rawKey = ConfigKey.TIMEOUT;
            KeyRule rawRule = KeyRule.force("not-a-duration");
            assertThatThrownBy(() -> KeyPolicy.builder().forAll(rawKey, rawRule))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("timeout")
                    .hasMessageContaining("Duration");
        }
    }

    @Nested
    @DisplayName("messages")
    class Messages {

        private KeyPolicy.Applied apply(KeyPolicy policy, String block) {
            Config raw = ConfigFactory.parseString(block,
                    ConfigParseOptions.defaults().setOriginDescription("test layer"));
            return policy.apply("SL", raw, raw.atPath("llm.SL").root());
        }

        private List<String> warnings(KeyPolicy.Applied applied) {
            return applied.messages().stream()
                    .filter(m -> m.level() == Level.WARN)
                    .map(KeyPolicy.Message::text)
                    .toList();
        }

        @Test
        @DisplayName("a force over a different value warns with both values")
        void aForceOverADifferentValueWarns() {
            KeyPolicy.Applied applied = apply(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.2)).build(),
                    "provider = p, model-name = m, temperature = 0.7");
            assertThat(warnings(applied)).singleElement().asString()
                    .contains("llm.SL.temperature = 0.7")
                    .contains("is replaced with 0.2")
                    .contains("key rule #1");
        }

        @Test
        @DisplayName("a force over the same value, read as the key's type, does not warn")
        void aForceOverTheSameValueDoesNotWarn() {
            // 0 equals 0.0, 60s equals 60 seconds, "on" equals true: compared as typed values.
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.0))
                    .forAll(ConfigKey.TIMEOUT, KeyRule.force(Duration.ofSeconds(60)))
                    .forAll(ConfigKey.STREAMING, KeyRule.force(true))
                    .forAll(ConfigKey.BASE_URL, KeyRule.force("http://x"))
                    .forAll(ConfigKey.MEMORY, KeyRule.force(new MemoryConfig.MessageWindow(5)))
                    .build();
            KeyPolicy.Applied applied = apply(policy, "provider = p, model-name = m,"
                    + " temperature = 0, timeout = 60s, streaming = on, base-url = \"http://x\","
                    + " memory { type = message-window, max-messages = 5 }");
            assertThat(warnings(applied)).isEmpty();
            assertThat(applied.effects()).hasSize(5)
                    .allMatch(e -> e.effect() == Effect.FORCED);
        }

        @Test
        @DisplayName("memory comparison is semantic: omitted defaults, cleared nulls and coercions match, unknown keys warn")
        void memoryComparisonIsSemantic() {
            // TokenWindow omitting allow-remote-token-counting equals TokenWindow(..., false).
            KeyPolicy tokenPolicy = KeyPolicy.builder()
                    .forAll(ConfigKey.MEMORY,
                            KeyRule.force(new MemoryConfig.TokenWindow(800, false)))
                    .build();
            assertThat(warnings(apply(tokenPolicy, "provider = p, model-name = m,"
                    + " memory { type = token-window, max-tokens = 800 }"))).isEmpty();
            assertThat(warnings(apply(tokenPolicy, "provider = p, model-name = m,"
                    + " memory { type = token-window, max-tokens = 800,"
                    + " allow-remote-token-counting = true }"))).hasSize(1);

            // Cleared key from a lower layer and HOCON string-to-int coercion match the variant.
            KeyPolicy msgPolicy = KeyPolicy.builder()
                    .forAll(ConfigKey.MEMORY, KeyRule.force(new MemoryConfig.MessageWindow(5)))
                    .build();
            assertThat(warnings(apply(msgPolicy, "provider = p, model-name = m,"
                    + " memory { type = message-window, max-messages = \"5\", max-tokens = null }")))
                    .isEmpty();

            // Unknown key, missing required field, or wrong type inside memory counts as different.
            assertThat(warnings(apply(msgPolicy, "provider = p, model-name = m,"
                    + " memory { type = message-window, max-messages = 5, extra = 1 }")))
                    .hasSize(1);
            assertThat(warnings(apply(msgPolicy, "provider = p, model-name = m,"
                    + " memory { type = message-window }")))
                    .hasSize(1);
            assertThat(warnings(apply(msgPolicy, "provider = p, model-name = m, memory = bogus")))
                    .hasSize(1);
        }

        @Test
        @DisplayName("each typed comparison notices a different value")
        void eachTypedComparisonNoticesADifference() {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.0))
                    .forAll(ConfigKey.TIMEOUT, KeyRule.force(Duration.ofSeconds(60)))
                    .forAll(ConfigKey.STREAMING, KeyRule.force(true))
                    .forAll(ConfigKey.BASE_URL, KeyRule.force("http://x"))
                    .forAll(ConfigKey.MEMORY, KeyRule.force(new MemoryConfig.MessageWindow(5)))
                    .build();
            KeyPolicy.Applied applied = apply(policy, "provider = p, model-name = m,"
                    + " temperature = 0.5, timeout = 61s, streaming = false,"
                    + " base-url = \"http://y\","
                    + " memory { type = message-window, max-messages = 6 }");
            List<String> lines = warnings(applied);
            assertThat(lines).hasSize(5);
            assertThat(lines.get(1))
                    .contains("llm.SL.timeout = \"61s\"")
                    .contains("is replaced with \"60s\" by");
        }

        @ParameterizedTest
        @CsvSource({"PT1M, 60s", "PT1H, 3600s", "PT1.5S, 1500ms", "PT0.0000015S, 1500ns"})
        @DisplayName("a forced timeout is printed as a value the file accepts")
        void aForcedTimeoutIsPrintedAsTheFileWouldWriteIt(Duration forced, String printed) {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.force(forced)).build();
            assertThat(warnings(apply(policy, "provider = p, timeout = 7s"))).singleElement()
                    .asString()
                    .contains("llm.SL.timeout = \"7s\"")
                    .contains("is replaced with \"" + printed + "\" by");
            // Copied into the file, it is the same value, so there is nothing left to say.
            assertThat(warnings(apply(policy, "provider = p, timeout = " + printed))).isEmpty();
        }

        @Test
        @DisplayName("a file value of the wrong type counts as different")
        void aWrongTypeCountsAsDifferent() {
            KeyPolicy.Applied applied = apply(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.2)).build(),
                    "provider = p, model-name = m, temperature = warm");
            assertThat(warnings(applied)).hasSize(1);
        }

        @Test
        @DisplayName("a forced secret is reported without either value, and base-url hides user-info")
        void aForcedSecretIsNotPrinted() {
            KeyPolicy.Applied applied = apply(KeyPolicy.builder()
                    .forAll(ConfigKey.API_KEY, KeyRule.force("new-secret-1"))
                    .forAll(ConfigKey.MEMORY, KeyRule.force(new MemoryConfig.MessageWindow(9)))
                    .forAll(ConfigKey.BASE_URL,
                            KeyRule.force("https://prod:new-pass@proxy.internal/v1"))
                    .build(),
                    "provider = p, model-name = m, api-key = \"old-secret-2\","
                    + " base-url = \"https://dev:old-pass@staging.internal/v1\","
                    + " memory { type = message-window, max-messages = 3 }");
            List<String> lines = warnings(applied);
            assertThat(lines).hasSize(3);
            assertThat(lines.subList(0, 2)).allSatisfy(text -> assertThat(text)
                    .contains("is replaced by key rule")
                    .doesNotContain("secret-1").doesNotContain("secret-2")
                    .doesNotContain("max-messages").doesNotContain("9"));
            assertThat(lines.get(2))
                    .contains("https://***@staging.internal/v1")
                    .contains("https://***@proxy.internal/v1")
                    .doesNotContain("dev").doesNotContain("old-pass")
                    .doesNotContain("prod").doesNotContain("new-pass");

            // A malformed non-string base-url never prints its raw contents either.
            KeyPolicy.Applied malformedUrl = apply(KeyPolicy.builder()
                    .forAll(ConfigKey.BASE_URL, KeyRule.force("https://clean.example")).build(),
                    "provider = p, model-name = m,"
                    + " base-url = [\"https://user:s3cret@leak.example\"]");
            assertThat(warnings(malformedUrl)).singleElement().asString()
                    .contains("LIST")
                    .contains("https://clean.example")
                    .doesNotContain("s3cret").doesNotContain("user");
        }

        @Test
        @DisplayName("an ignore warns, and a default is logged at DEBUG only")
        void ignoreWarnsAndDefaultIsDebug() {
            KeyPolicy.Applied applied = apply(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(9)))
                    .build(), "provider = p, model-name = m, temperature = 0.7");
            assertThat(applied.messages()).extracting(KeyPolicy.Message::level)
                    .containsExactly(Level.WARN, Level.DEBUG);
            assertThat(applied.messages().get(0).text()).contains("is ignored by key rule #1");
            assertThat(applied.messages().get(1).text()).contains("llm.SL.timeout is not set");
        }

        @Test
        @DisplayName("a provider or model-name that is missing or not text matches no scope, including modelName(\"*\")")
        void missingOrNonTextIdentityMatchesNothing() {
            KeyPolicy.Applied nonTextProvider = apply(KeyPolicy.builder()
                    .forProvider("p", ConfigKey.TEMPERATURE, KeyRule.ignore()).build(),
                    "provider = [p], model-name = m, temperature = 0.7");
            assertThat(nonTextProvider.effects()).isEmpty();

            KeyPolicy starModel = KeyPolicy.builder()
                    .forModel("*", ConfigKey.TEMPERATURE, KeyRule.reject()).build();
            assertThat(apply(starModel, "provider = p, temperature = 0.7").effects()).isEmpty();
            assertThat(apply(starModel, "provider = p, model-name = [m], temperature = 0.7")
                    .effects()).isEmpty();
        }

        @Test
        @DisplayName("SnapshotLoader collects log lines only for built bundles, never for carried or failed snapshots")
        void snapshotLoaderDefersAndSkipsCarriedLogs() throws IOException {
            Path f = file(block("A", "m", "temperature = 0.7") + block("B", "m", ""));
            SnapshotLoader<Void> loader = new SnapshotLoader<>(
                    Layer.of(List.of(ConfigSource.ofFile(f))), null, null, null,
                    KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                            .forBlock("B", ConfigKey.TIMEOUT, KeyRule.reject())
                            .build());
            SnapshotLoader.Loaded<Void> first = loader.load(SnapshotLoader.Loaded.nothing());
            assertThat(first.toLog()).singleElement().asString()
                    .contains("llm.A.temperature").contains("WARN");

            // Second load with nothing changed: every bundle is carried over, nothing to log.
            SnapshotLoader.Loaded<Void> unchanged = loader.load(first);
            assertThat(unchanged.toLog()).isEmpty();

            // A failing later block throws before returning any log lines for A.
            Files.writeString(f, block("A", "m", "temperature = 0.9")
                    + block("B", "m", "timeout = 5s"), StandardCharsets.UTF_8);
            assertThatThrownBy(() -> loader.load(first))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.B.timeout");
        }
    }

    /** The lines are really written, and only when the load they belong to is accepted. */
    @Nested
    @DisplayName("the log")
    class TheLog {

        private final KeyPolicy forced = KeyPolicy.builder()
                .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
                .forAll(ConfigKey.TIMEOUT, KeyRule.reject())
                .build();

        private List<RecordingLogs.Line> lines() {
            return RecordingLogs.of(KeyPolicy.class);
        }

        private void write(Path f, String hocon) throws IOException {
            Files.writeString(f, hocon, StandardCharsets.UTF_8);
            RecordingLogs.clear();
        }

        private LlmRegistry<Void> over(KeyPolicy policy, Path f) {
            RecordingLogs.clear();
            return LlmRegistry.builder().configFiles(List.of(f)).keyPolicy(policy).build();
        }

        @Test
        @DisplayName("build() writes an override at WARN and a default at DEBUG")
        void buildWritesTheLines() throws IOException {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(9)))
                    .build();
            try (LlmRegistry<Void> registry =
                    over(policy, file(block("SL", "m", "temperature = 0.7")))) {
                assertThat(registry.names()).containsExactly("SL");
                assertThat(lines()).extracting(RecordingLogs.Line::level).containsExactly(
                        org.slf4j.event.Level.WARN, org.slf4j.event.Level.DEBUG);
                assertThat(lines().get(0).text()).contains("llm.SL.temperature is set");
                assertThat(lines().get(1).text()).contains("llm.SL.timeout is not set");
            }
        }

        @Test
        @DisplayName("a reload that rebuilds the bundle writes them, one that is refused does not")
        void aReloadWritesTheLinesOnlyIfAccepted() throws IOException {
            Path f = file(block("SL", "m", ""));
            try (LlmRegistry<Void> registry = over(forced, f)) {
                assertThat(lines()).isEmpty();

                write(f, block("SL", "m", "log-requests = true, timeout = 5s"));
                assertThatThrownBy(registry::reload).hasMessageContaining("llm.SL.timeout");
                assertThat(lines()).isEmpty();

                write(f, block("SL", "m2", "log-requests = true"));
                assertThat(registry.reload()).isPresent();
                assertThat(lines()).singleElement().extracting(RecordingLogs.Line::text)
                        .asString().contains("llm.SL.log-requests = true");
            }
        }

        @Test
        @DisplayName("a store writes them once the layer is written, and not when writing fails")
        void aStoreWritesTheLinesOnlyAfterTheCommit() throws IOException {
            AtomicReference<String> text = new AtomicReference<>(block("SL", "m", ""));
            AtomicReference<Boolean> full = new AtomicReference<>(true);
            WritableConfigSource own = new WritableConfigSource() {
                @Override
                public String id() {
                    return "row";
                }

                @Override
                public String text() {
                    return text.get();
                }

                @Override
                public void write(String next) {
                    assertThat(lines()).as("nothing is logged before the write").isEmpty();
                    if (full.get()) {
                        throw new UncheckedIOException(new IOException("disk full"));
                    }
                    text.set(next);
                }
            };
            String edited = block("SL", "m", "log-requests = true");
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .sources(List.of(own)).keyPolicy(forced).build()) {
                RecordingLogs.clear();
                assertThatThrownBy(() -> registry.store(own, edited))
                        .hasStackTraceContaining("disk full");
                assertThat(lines()).isEmpty();

                // The failed store left nothing behind, so the same text still warns.
                full.set(false);
                assertThat(registry.store(own, edited)).isEmpty();
                assertThat(lines()).hasSize(1);

                // And what the store reported, a later reload does not report again.
                registry.reload();
                assertThat(lines()).hasSize(1);
            }
        }

        @Test
        @DisplayName("an edit that a force overrides warns, although the bundle is kept and nothing changed")
        void anOverriddenEditWarnsAlthoughNothingChanged() throws IOException {
            Path f = file(block("SL", "m", ""));
            try (LlmRegistry<Void> registry = over(forced, f)) {
                LlmBundle<Void> before = registry.get("SL");

                write(f, block("SL", "m", "log-requests = true"));
                assertThat(registry.reload()).isEmpty();
                assertThat(registry.get("SL")).isSameAs(before);
                assertThat(lines()).singleElement().satisfies(line -> {
                    assertThat(line.level()).isEqualTo(org.slf4j.event.Level.WARN);
                    assertThat(line.text())
                            .contains("llm.SL.log-requests = true").contains("key rule #1");
                });

                // The same value again, on another line and beside another edit: said already.
                write(f, "\n\n# a comment\n" + block("SL", "m", "log-requests = true")
                        + block("SH", "m", ""));
                assertThat(registry.reload()).isPresent();
                assertThat(lines()).isEmpty();

                // Gone and back: it is new again.
                write(f, block("SL", "m", "log-requests = false"));
                registry.reload();
                assertThat(lines()).isEmpty();
                write(f, block("SL", "m", "log-requests = true"));
                registry.reload();
                assertThat(lines()).hasSize(1);
            }
        }

        @Test
        @DisplayName("a new value of an ignored key warns, and only for that key")
        void aNewValueOfAnIgnoredKeyWarns() throws IOException {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forAll(ConfigKey.STREAMING, KeyRule.force(false))
                    .build();
            Path f = file(block("SL", "m", "temperature = 0.7, streaming = true"));
            try (LlmRegistry<Void> registry = over(policy, f)) {
                assertThat(lines()).hasSize(2);

                write(f, block("SL", "m", "temperature = 0.3, streaming = true"));
                assertThat(registry.reload()).isEmpty();
                assertThat(lines()).singleElement().extracting(RecordingLogs.Line::text)
                        .asString().contains("llm.SL.temperature");
            }
        }
    }

    @Nested
    @DisplayName("naming the rule behind a refusal")
    class NamingTheRule {

        @ParameterizedTest
        @ValueSource(strings = {"timeout.conf", "memory/app.conf", "streaming/temperature.conf"})
        @DisplayName("a key's name in the file's path does not blame the rule on that key")
        void aPathDoesNotBlameARule(String name) throws IOException {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.force(Duration.ofSeconds(5)))
                    .forAll(ConfigKey.STREAMING, KeyRule.force(true))
                    .forAll(ConfigKey.MEMORY, KeyRule.force(new MemoryConfig.MessageWindow(5)))
                    .build();
            Path f = dir.resolve(name);
            Files.createDirectories(f.getParent());
            for (String mistake : List.of("temperature = hot", "temprature = 0.3")) {
                Files.writeString(f, block("SL", "m", mistake), StandardCharsets.UTF_8);
                assertThatThrownBy(() -> LlmRegistry.builder()
                        .configFiles(List.of(f)).keyPolicy(policy).build())
                        .isInstanceOf(ConfigValidationException.class)
                        .hasMessageContaining(f.toString())
                        .hasMessageNotContaining("key rule");
            }
        }

        @ParameterizedTest
        @CsvSource({"chat, 1", "stream, 2", "moderate, 3", "count, 4"})
        @DisplayName("a value the provider refuses only while it builds the object names the rule")
        void aLateRefusalNamesTheRule(String step, int position) {
            KeyPolicy policy = KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.5))
                    .forAll(ConfigKey.STREAMING, KeyRule.force(true))
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.force(true))
                    .forAll(ConfigKey.MEMORY,
                            KeyRule.defaultTo(new MemoryConfig.TokenWindow(800, false)))
                    .build();
            assertThatThrownBy(() -> registry(policy,
                    blockForProvider("SL", "fake-late-refusal", step, "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("refuses only when it builds the object")
                    .hasMessageContaining("(set by key rule #" + position + " of")
                    .satisfies(refused -> {
                        assertThat(refused.getMessage().split("key rule #")).hasSize(2);
                        assertThat(refused.getStackTrace()[0].getClassName())
                                .contains("FakeLateRefusalProviderFactory");
                    });
        }

        @Test
        @DisplayName("a block named like a key does not blame the rule on that key for a provider's refusal")
        void aBlockNamedLikeAKeyDoesNotBlameItsRule() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.5))
                    .forAll(ConfigKey.STREAMING, KeyRule.force(true)).build(),
                    blockForProvider("temperature", "fake-late-refusal", "stream", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("llm.temperature uses streaming = true")
                    .hasMessageContaining("(set by key rule #2 of")
                    .hasMessageNotContaining("key rule #1");
        }

        @Test
        @DisplayName("a provider that produces nothing for a forced capability names the rule")
        void aMissingModelNamesTheRule() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.5))
                    .forAll(ConfigKey.STREAMING, KeyRule.force(true)).build(),
                    blockForProvider("SL", "fake-incomplete", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("produced no streaming chat model")
                    .hasMessageContaining("(set by key rule #2 of")
                    .hasMessageNotContaining("key rule #1");
        }
    }

    @Nested
    @DisplayName("where a key is written")
    class WhereAKeyIsWritten {

        private String refusal(KeyPolicy policy, Path... layers) {
            try (LlmRegistry<Void> accepted = LlmRegistry.builder()
                    .configFiles(List.of(layers)).keyPolicy(policy).build()) {
                throw new AssertionError("the policy accepted " + accepted.names());
            } catch (ConfigValidationException refused) {
                return refused.getMessage();
            }
        }

        private final KeyPolicy noTemperature = KeyPolicy.builder()
                .forAll(ConfigKey.TEMPERATURE, KeyRule.reject()).build();

        @Test
        @DisplayName("a value written as a substitution is reported at its own line")
        void aSubstitutionIsReportedAtItsOwnLine() throws IOException {
            Path f = file("""
                    shared.t = 0.4
                    llm.SL {
                      provider = fake-local
                      model-name = m
                      temperature = ${shared.t}
                    }
                    """);
            assertThat(refusal(noTemperature, f)).contains("is set (" + f + ": 5)");
            // PATH stands for any variable: the origin after resolving is "env variables".
            Path g = file("""
                    llm.SL {
                      provider = fake-local
                      model-name = m
                      api-key = ${PATH}
                    }
                    """);
            assertThat(refusal(KeyPolicy.builder()
                    .forAll(ConfigKey.API_KEY, KeyRule.reject()).build(), g))
                    .contains("is set (" + g + ": 4)")
                    .doesNotContain("env variables");
        }

        @Test
        @DisplayName("a key inside a block, and the line of a warning, are found the same way")
        void aNestedKeyAndAWarningAreFoundTheSameWay() throws IOException {
            Path f = file("""
                    on = true
                    llm.SL {
                      provider = fake-local
                      model-name = m
                      moderation {
                        enabled = ${on}
                      }
                    }
                    """);
            assertThat(refusal(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.reject()).build(), f))
                    .contains("is set (" + f + ": 6)");
            RecordingLogs.clear();
            try (LlmRegistry<Void> registry = LlmRegistry.builder().configFiles(List.of(f))
                    .keyPolicy(KeyPolicy.builder().forAll(
                            ConfigKey.MODERATION_ENABLED, KeyRule.ignore()).build())
                    .build()) {
                assertThat(registry.names()).containsExactly("SL");
                assertThat(RecordingLogs.of(KeyPolicy.class)).singleElement()
                        .extracting(RecordingLogs.Line::text).asString()
                        .contains("is set (" + f + ": 6)");
            }
        }

        @Test
        @DisplayName("a block that is itself a substitution says that the place is the value's")
        void aSubstitutedBlockNamesTheValuesPlace() throws IOException {
            Path f = file("""
                    base {
                      provider = fake-local
                      model-name = m
                      temperature = 0.4
                    }
                    llm.SL = ${base}
                    """);
            assertThat(refusal(noTemperature, f)).contains("is set (value from " + f + ": 4)");
            // Merged with another layer, where asking the unresolved block throws instead.
            Path over = file("llm.SL { timeout = 5s }\n");
            assertThat(refusal(noTemperature, f, over))
                    .contains("is set (value from " + f + ": 4)");
        }
    }

    @Test
    @DisplayName("a log line never shows the value it is about, even when printed as an object")
    void aMessageDoesNotPrintTheOverriddenValue() {
        Config raw = ConfigFactory.parseString("provider = p, api-key = \"file-secret\"");
        KeyPolicy.Applied applied = KeyPolicy.builder()
                .forAll(ConfigKey.API_KEY, KeyRule.ignore()).build()
                .apply("SL", raw, NOT_KNOWN);
        assertThat(applied.messages()).singleElement().asString()
                .contains("llm.SL.api-key").doesNotContain("file-secret");
    }

    @Test
    @DisplayName("the keys, their types and which of them are secret")
    void theKeys() {
        assertThat(ConfigKey.all()).hasSize(9).extracting(ConfigKey::path).containsExactly(
                "temperature", "timeout", "log-requests", "log-responses", "streaming",
                "moderation.enabled", "base-url", "api-key", "memory");
        assertThat(ConfigKey.all()).filteredOn(ConfigKey::secret)
                .containsExactly(ConfigKey.API_KEY, ConfigKey.MEMORY);
        assertThat(ConfigKey.TIMEOUT.type()).isEqualTo(Duration.class);
        assertThat(ConfigKey.MEMORY.type()).isEqualTo(MemoryConfig.class);
    }

    @Test
    @DisplayName("scopes, rules, policies and bundles enforce value semantics and null checks")
    void valueSemanticsAndNullChecks() throws IOException {
        assertThat(BlockScope.provider("a")).isEqualTo(BlockScope.provider("a"))
                .hasSameHashCodeAs(BlockScope.provider("a"))
                .isNotEqualTo(BlockScope.blockName("a"))
                .isNotEqualTo(BlockScope.provider("b"));
        assertThat(BlockScope.provider("a").hashCode())
                .isNotEqualTo(BlockScope.provider("b").hashCode());
        assertThatThrownBy(() -> BlockScope.modelName(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BlockScope.provider(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BlockScope.blockName(" "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(KeyRule.reject().action()).isEqualTo(KeyRule.Action.REJECT);
        assertThat(KeyRule.reject().value()).isEmpty();
        assertThat(KeyRule.ignore().value()).isEmpty();
        assertThat(KeyRule.force(0.5)).isEqualTo(KeyRule.force(0.5))
                .hasSameHashCodeAs(KeyRule.force(0.5))
                .isNotEqualTo(KeyRule.force(0.6))
                .isNotEqualTo(KeyRule.defaultTo(0.5));
        assertThat(KeyRule.force(0.5).hashCode()).isNotEqualTo(KeyRule.force(0.6).hashCode());
        assertThatThrownBy(() -> KeyRule.force(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KeyRule.defaultTo(null)).isInstanceOf(NullPointerException.class);

        KeyPolicy first = KeyPolicy.builder()
                .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.5)).build();
        KeyPolicy same = KeyPolicy.builder()
                .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.5)).build();
        KeyPolicy other = KeyPolicy.builder()
                .forAll(ConfigKey.TEMPERATURE, KeyRule.force(0.6)).build();
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(other);
        assertThat(first.hashCode()).isNotEqualTo(other.hashCode());

        assertThatThrownBy(() -> new PolicyEffect(null, Effect.FORCED))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PolicyEffect(ConfigKey.TEMPERATURE, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> LlmRegistry.builder().keyPolicy(null))
                .isInstanceOf(NullPointerException.class);

        // LlmBundle keeps its 6-arg constructor, defensively copies policyEffects, and compares it.
        try (LlmRegistry<Void> reg = registry(KeyPolicy.none(), block("SL", "m", ""))) {
            LlmBundle<Void> built = reg.get("SL");
            LlmConfig cfg = built.config();
            ChatModel chat = built.chatModel();
            LlmBundle<Void> sixArg = new LlmBundle<>(
                    cfg, chat, Optional.empty(), Optional.empty(), Optional.empty(), null);
            assertThat(sixArg.policyEffects()).isEmpty();
            assertThat(sixArg).isEqualTo(built);

            List<PolicyEffect> mutable = new ArrayList<>();
            mutable.add(effect(ConfigKey.TEMPERATURE, Effect.IGNORED));
            LlmBundle<Void> withEffect = new LlmBundle<>(
                    cfg, chat, Optional.empty(), Optional.empty(), Optional.empty(), null, mutable);
            mutable.clear();
            assertThat(withEffect.policyEffects())
                    .containsExactly(effect(ConfigKey.TEMPERATURE, Effect.IGNORED));
            assertThat(withEffect).isNotEqualTo(sixArg);
            assertThatThrownBy(() -> new LlmBundle<>(
                    cfg, chat, Optional.empty(), Optional.empty(), Optional.empty(), null, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }
}
