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
import com.typesafe.config.ConfigParseOptions;
import io.github.maxtrezzi.modelrack4j.PolicyEffect.Effect;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Key rules an application declares in code on what its files may set (ADR-0069). */
class KeyPolicyTest {

    @TempDir
    Path dir;

    private int files;

    private Path file(String hocon) throws IOException {
        Path f = dir.resolve("c" + (files++) + ".conf");
        Files.writeString(f, hocon, StandardCharsets.UTF_8);
        return f;
    }

    private static String block(String name, String model, String extra) {
        return "llm." + name + " { provider = fake-local, api-key = \"secret-value-42\","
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
        @DisplayName("a reload that violates it is refused, and the previous snapshot stays live")
        void aReloadThatViolatesItIsRefused() throws IOException {
            Path f = file(block("SL", "m", ""));
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .configFiles(List.of(f))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.reject()).build())
                    .build()) {
                LlmBundle<Void> before = registry.get("SL");
                Files.writeString(f, block("SL", "m", "temperature = 0.7"),
                        StandardCharsets.UTF_8);
                assertThatThrownBy(registry::reload)
                        .isInstanceOf(ConfigValidationException.class)
                        .hasMessageContaining("key rule #1");
                assertThat(registry.get("SL")).isSameAs(before);
            }
        }

        @Test
        @DisplayName("a store of a text that violates it is refused")
        void aStoreThatViolatesItIsRefused() throws IOException {
            Path f = file(block("SL", "m", ""));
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
                assertThat(Files.readString(f)).doesNotContain("temperature");
            }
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
                    .build(), block("SL", "m", "temperature = 0.7, timeout = 5s"))) {
                LlmBundle<Void> bundle = registry.get("SL");
                assertThat(bundle.config().temperature()).isEmpty();
                // The library's own default applies once the file's value is gone.
                assertThat(bundle.config().timeout()).isEqualTo(Duration.ofSeconds(60));
                assertThat(bundle.policyEffects()).containsExactly(
                        effect(ConfigKey.TEMPERATURE, Effect.IGNORED),
                        effect(ConfigKey.TIMEOUT, Effect.IGNORED));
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
        @DisplayName("a reload that changes only an effect rebuilds the bundle and reports it")
        void aReloadThatChangesOnlyAnEffectRebuilds() throws IOException {
            Path f = file(block("SL", "m", "temperature = 0.7"));
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .configFiles(List.of(f))
                    .keyPolicy(KeyPolicy.builder()
                            .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore()).build())
                    .build()) {
                LlmBundle<Void> before = registry.get("SL");
                assertThat(before.policyEffects()).hasSize(1);

                // The parsed configuration is the same either way: no temperature.
                Files.writeString(f, block("SL", "m", ""), StandardCharsets.UTF_8);
                Optional<ReloadChange> change = registry.reload();

                assertThat(change).hasValueSatisfying(
                        c -> assertThat(c.updated()).containsExactly("SL"));
                assertThat(registry.get("SL")).isNotSameAs(before);
                assertThat(registry.get("SL").config()).isEqualTo(before.config());
                assertThat(registry.get("SL").policyEffects()).isEmpty();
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
                    .build(),
                    block("SL", "m", "temperature = 0.7, log-requests = true"),
                    block("SH", "m", ""))) {
                for (String name : List.of("SL", "SH")) {
                    LlmBundle<Void> bundle = registry.get(name);
                    assertThat(bundle.config().temperature()).contains(0.2);
                    assertThat(bundle.config().logRequests()).isFalse();
                    assertThat(bundle.policyEffects()).containsExactly(
                            effect(ConfigKey.TEMPERATURE, Effect.FORCED),
                            effect(ConfigKey.LOG_REQUESTS, Effect.FORCED));
                }
            }
        }

        @Test
        @DisplayName("a forced value goes through the same validation as a written one")
        void aForcedValueIsValidated() {
            assertThatThrownBy(() -> registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.force(3.0)).build(),
                    block("SL", "m", "")))
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("temperature must be between 0.0 and 2.0");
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
        @DisplayName("moderation.enabled can be forced off")
        void moderationCanBeForcedOff() throws IOException {
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.MODERATION_ENABLED, KeyRule.force(false)).build(),
                    block("SL", "m", "moderation { enabled = true }"))) {
                assertThat(registry.get("SL").config().moderationEnabled()).isFalse();
                assertThat(registry.get("SL").moderationModel()).isEmpty();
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
                    .build(), block("SL", "m", ""))) {
                LlmBundle<Void> bundle = registry.get("SL");
                assertThat(bundle.config().timeout()).isEqualTo(Duration.ofMillis(1500));
                assertThat(bundle.config().memory())
                        .contains(new MemoryConfig.TokenWindow(800, false));
                assertThat(bundle.policyEffects()).containsExactly(
                        effect(ConfigKey.TIMEOUT, Effect.DEFAULTED),
                        effect(ConfigKey.MEMORY, Effect.DEFAULTED));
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
        @DisplayName("the library's own default is not 'set by the file'")
        void theLibraryDefaultIsNotSetByTheFile() throws IOException {
            // timeout = 60s comes from the library's defaults, merged after the rules run.
            try (LlmRegistry<Void> registry = registry(KeyPolicy.builder()
                    .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30))).build(),
                    block("SL", "m", ""))) {
                assertThat(registry.get("SL").config().timeout())
                        .isEqualTo(Duration.ofSeconds(30));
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
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forBlock("SL", ConfigKey.TIMEOUT, KeyRule.reject())
                    .forProvider("openai", ConfigKey.TIMEOUT, KeyRule.ignore())
                    .forProvider("mistral", ConfigKey.TIMEOUT, KeyRule.ignore())
                    .build();
        }

        @Test
        @DisplayName("a glob matches only with *, and other characters stand for themselves")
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
        }
    }

    @Nested
    @DisplayName("messages")
    class Messages {

        private KeyPolicy.Applied apply(KeyPolicy policy, String block) {
            Config raw = ConfigFactory.parseString(block,
                    ConfigParseOptions.defaults().setOriginDescription("test layer"));
            return policy.apply("SL", raw);
        }

        private List<String> warnings(KeyPolicy.Applied applied) {
            return applied.messages().stream().filter(KeyPolicy.Message::warn)
                    .map(KeyPolicy.Message::text).toList();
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
            assertThat(warnings(applied)).hasSize(5);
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
        @DisplayName("a forced secret is reported without either value")
        void aForcedSecretIsNotPrinted() {
            KeyPolicy.Applied applied = apply(KeyPolicy.builder()
                    .forAll(ConfigKey.API_KEY, KeyRule.force("new-secret-1"))
                    .forAll(ConfigKey.MEMORY, KeyRule.force(new MemoryConfig.MessageWindow(9)))
                    .build(),
                    "provider = p, model-name = m, api-key = \"old-secret-2\","
                    + " memory { type = message-window, max-messages = 3 }");
            assertThat(warnings(applied)).hasSize(2).allSatisfy(text -> assertThat(text)
                    .contains("is replaced by key rule")
                    .doesNotContain("secret-1").doesNotContain("secret-2")
                    .doesNotContain("max-messages").doesNotContain("9"));
        }

        @Test
        @DisplayName("an ignore warns, and a default is logged at DEBUG only")
        void ignoreWarnsAndDefaultIsDebug() {
            KeyPolicy.Applied applied = apply(KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(9)))
                    .build(), "provider = p, model-name = m, temperature = 0.7");
            assertThat(applied.messages()).extracting(KeyPolicy.Message::warn)
                    .containsExactly(true, false);
            assertThat(applied.messages().get(0).text()).contains("is ignored by key rule #1");
            assertThat(applied.messages().get(1).text()).contains("llm.SL.timeout is not set");
        }

        @Test
        @DisplayName("a provider that is not text matches no provider scope")
        void aProviderThatIsNotTextMatchesNothing() {
            KeyPolicy.Applied applied = apply(KeyPolicy.builder()
                    .forProvider("p", ConfigKey.TEMPERATURE, KeyRule.ignore()).build(),
                    "provider = [p], model-name = m, temperature = 0.7");
            assertThat(applied.effects()).isEmpty();
        }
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
    @DisplayName("two scopes made the same way are equal, with the same hash")
    void scopesHaveValueEquality() {
        assertThat(BlockScope.provider("a")).isEqualTo(BlockScope.provider("a"))
                .hasSameHashCodeAs(BlockScope.provider("a"))
                .isNotEqualTo(BlockScope.blockName("a"))
                .isNotEqualTo(BlockScope.provider("b"));
        assertThatThrownBy(() -> BlockScope.modelName(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
