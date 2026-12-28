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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression tests for the layering trap: every layer is parsed without resolution, merged,
 * and resolved exactly once at the end.
 *
 * <p>Resolving each file as it is parsed is the natural-looking mistake, and it fails only in
 * layered setups — which is why this has dedicated tests rather than relying on the registry
 * suite to notice.
 */
class LayeredResolutionTest {

    @TempDir
    Path dir;

    /** Every registry a test built, so none is left open when it ends. */
    private final List<LlmRegistry<?>> built = new ArrayList<>();

    @Test
    @DisplayName("a mandatory substitution in a lower layer is fine when a higher layer overrides that key")
    void higherLayerOverridesUnresolvableLowerLayerValue() throws IOException {
        // MODELRACK4J_ABSENT_VAR is deliberately not set in the environment. Resolving this
        // layer on its own would throw; resolving after the merge never sees it, because the
        // customer layer has replaced the whole key.
        Path defaults = write("defaults.conf", """
                llm {
                  SL {
                    provider = fake-local
                    api-key = ${MODELRACK4J_ABSENT_VAR}
                    model-name = "default-model"
                  }
                }
                """);
        Path customer = write("customer.conf", """
                llm {
                  SL {
                    api-key = "supplied-by-customer"
                    model-name = "customer-model"
                  }
                }
                """);

        var registry = registryOver(defaults, customer);

        assertThat(registry.get("SL").config().apiKey()).contains("supplied-by-customer");
        assertThat(registry.get("SL").config().modelName()).isEqualTo("customer-model");
    }

    @Test
    @DisplayName("a higher layer can clear an unresolvable key with null, and the key is absent")
    void higherLayerClearsUnresolvableLowerLayerValue() throws IOException {
        // What lets a development layer switch a production block to a provider that takes no
        // key (ADR-0062) without editing the production file: `api-key = null` replaces the
        // substitution before resolution runs, so the unset variable is never read, and the
        // key is then absent rather than null.
        Path production = write("production.conf", """
                llm {
                  SL {
                    provider = fake-local
                    api-key = ${MODELRACK4J_ABSENT_VAR}
                    model-name = "production-model"
                  }
                }
                """);
        Path development = write("development.conf", """
                llm {
                  SL {
                    api-key = null
                    base-url = "http://127.0.0.1:1"
                  }
                }
                """);

        var registry = registryOver(production, development);

        assertThat(registry.get("SL").config().apiKey()).isEmpty();
        assertThat(registry.get("SL").config().baseUrl()).contains("http://127.0.0.1:1");
    }

    @Test
    @DisplayName("a mandatory substitution unresolved after merging fails with a message naming the fix")
    void unresolvedAfterMergingFails() throws IOException {
        Path only = write("only.conf", """
                llm {
                  SL {
                    provider = fake-local
                    api-key = ${MODELRACK4J_ABSENT_VAR}
                    model-name = "m"
                  }
                }
                """);

        assertThatThrownBy(() -> registryOver(only))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("mandatory substitution")
                .hasMessageContaining("higher-precedence layer");
    }

    @Test
    @DisplayName("a value in a lower layer can reference a key that only a higher layer defines")
    void crossLayerReferenceSeesMergedValues() throws IOException {
        Path defaults = write("defaults.conf", """
                shared { model = "unset" }
                llm {
                  SL {
                    provider = fake-local
                    api-key = "k"
                    model-name = ${shared.model}
                  }
                }
                """);
        Path customer = write("customer.conf", """
                shared { model = "defined-higher-up" }
                """);

        var registry = registryOver(defaults, customer);

        assertThat(registry.get("SL").config().modelName()).isEqualTo("defined-higher-up");
    }

    @Test
    @DisplayName("later files win on conflict")
    void precedenceIsLowestFirst() throws IOException {
        Path low = write("low.conf", """
                llm { SL { provider = fake-local, api-key = "k", model-name = "low", temperature = 0.1 } }
                """);
        Path high = write("high.conf", """
                llm { SL { temperature = 0.9 } }
                """);

        var registry = registryOver(low, high);

        assertThat(registry.get("SL").config().temperature()).contains(0.9);
    }

    @Test
    @DisplayName("a higher layer clears a lower layer's description with null")
    void nullClearsAValueSetLowerDown() throws IOException {
        // The error message for a blank description tells the user to do this, so the
        // mechanism it points at has to actually work: HOCON's null removes the key, and
        // `hasPath` is then false rather than the value being present and empty.
        Path low = write("low.conf", """
                llm { SL { provider = fake-local, api-key = "k", model-name = "m"
                           description = "inherited from the defaults layer" } }
                """);
        Path high = write("high.conf", """
                llm { SL { description = null } }
                """);

        var registry = registryOver(low, high);

        assertThat(registry.get("SL").config().description()).isEmpty();
        assertThat(registryOver(low).get("SL").config().description())
                .contains("inherited from the defaults layer");
    }

    @Test
    @DisplayName("null and then a whole block starts the configuration again from nothing")
    void nullThenABlockStartsAgain() throws IOException {
        // The parser drops everything below the null, which is what the reader asked for. It
        // used to drop the library's defaults too, and the block was refused for a missing
        // timeout, which is not a required key (ADR-0076).
        Path base = write("base.conf", """
                llm { SL { provider = fake-local, api-key = "k", model-name = "old"
                           temperature = 0.1, timeout = 5s } }
                """);
        Path nulled = write("nulled.conf", "llm.SL = null\n");
        Path again = write("again.conf", """
                llm { SL { provider = fake-local, api-key = "k", model-name = "new" } }
                """);
        Path both = write("both.conf", """
                llm.SL = null
                llm.SL { provider = fake-local, api-key = "k", model-name = "new" }
                """);

        for (LlmRegistry<Void> registry : List.of(
                registryOver(base, nulled, again), registryOver(base, both))) {
            LlmConfig config = registry.get("SL").config();
            assertThat(config.modelName()).isEqualTo("new");
            assertThat(config.temperature()).as("set only below the null").isEmpty();
            assertThat(config.timeout()).as("the default, not the 5s below the null")
                    .isEqualTo(Duration.ofSeconds(60));
        }
    }

    @Test
    @DisplayName("a block after a null still needs its required keys, and the message says where")
    void nullThenAPartOfABlockIsRefused() throws IOException {
        Path base = write("base.conf", """
                llm { SL { provider = fake-local, api-key = "k", model-name = "m" } }
                """);
        Path higher = write("higher.conf", """
                llm.SL = null
                llm.SL { provider = fake-local, api-key = "k" }
                """);

        assertThatThrownBy(() -> registryOver(base, higher))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("higher.conf: 2")
                .hasMessageContaining("No configuration setting found for key 'model-name'");
    }

    @Test
    @DisplayName("an unreadable layer is reported by path")
    void missingFileIsReported() {
        Path missing = dir.resolve("nope.conf");

        assertThatThrownBy(() -> registryOver(missing))
                .isInstanceOf(ConfigAccessException.class)
                .hasMessageContaining("nope.conf");
    }

    @Test
    @DisplayName("config files are read as UTF-8 regardless of the platform default charset")
    void configFilesAreReadAsUtf8() throws IOException {
        // Java 17 predates JEP 400, so the platform default charset still follows the
        // locale. HOCON mandates UTF-8, and this pins that the library actually gets it:
        // the bytes are written as UTF-8 explicitly and must survive the round trip.
        Path file = dir.resolve("utf8.conf");
        Files.write(file, ("llm { SL { provider = fake-local, api-key = \"k\""
                + ", model-name = \"modèle-ünïcode-模型\" } }").getBytes(StandardCharsets.UTF_8));

        var registry = registryOver(file);

        assertThat(registry.get("SL").config().modelName()).isEqualTo("modèle-ünïcode-模型");
    }

    /** Builds over the given layers, lowest precedence first, and closes it afterwards. */
    private LlmRegistry<Void> registryOver(Path... files) {
        LlmRegistry<Void> registry = LlmRegistry.builder().configFiles(List.of(files)).build();
        built.add(registry);
        return registry;
    }

    @AfterEach
    void closeRegistries() {
        built.forEach(LlmRegistry::close);
    }

    private Path write(String name, String content) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }
}
