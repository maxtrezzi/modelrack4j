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
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.maxtrezzi.modelrack4j.testing.RecordingLogs;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Text beside a block or a list, which Typesafe Config refuses: the refusal reaches the
 * caller as this library's own failure, changes nothing, and never prints a value (ADR-0074).
 */
class RefusedConcatenationTest {

    private static final String SECRET = "sk-not-a-real-key-12345";

    private static final String VALID = """
            llm {
              SL = {
                provider = fake-local
                api-key = "%s"
                model-name = "first"
              }
            }
            """.formatted(SECRET);

    /** Refused while the text is parsed. The block starts at line 2 and the ';' is on line 6. */
    private static final String STRAY_SEMICOLON = VALID.replace("  }\n}", "  };\n}");

    /**
     * Refused only when the substitutions are resolved, which is when the parser learns that
     * {@code ${x}} is a word. By then the key is no longer {@code ${secret}} but its value.
     */
    private static final String REFUSED_WHEN_RESOLVED = """
            secret = "%s"
            x = word
            llm {
              SL = {
                provider = fake-local
                api-key = ${secret}
                model-name = "first"
              } ${x}
            }
            """.formatted(SECRET);

    @TempDir
    private Path dir;

    private Path file;

    @BeforeEach
    void aValidLayer() throws IOException {
        file = dir.resolve("app.conf");
        write(VALID);
    }

    @Test
    @DisplayName("build() names the layer and the line where the block starts")
    void build_namesTheLayerAndTheLine() throws IOException {
        write(STRAY_SEMICOLON);

        ConfigValidationException refused = refusalOfBuild();

        assertThat(refused)
                .hasMessageContaining("Configuration source " + file + " could not be parsed")
                .hasMessageContaining("app.conf: 2: a { } block")
                .hasMessageContaining("such as a ';'");
        assertPrintsNoSecret(refused);
    }

    @Test
    @DisplayName("build() refuses in the same words when only resolving shows the problem")
    void build_whenResolvingFails_namesTheLine() throws IOException {
        write(REFUSED_WHEN_RESOLVED);

        ConfigValidationException refused = refusalOfBuild();

        assertThat(refused)
                .hasMessageContaining("Configuration could not be resolved")
                .hasMessageContaining("app.conf: 4: a { } block");
        assertPrintsNoSecret(refused);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"quoted\"", "[1]", "word", "3", "${n}"})
    @DisplayName("whatever stands beside the block, the block is not printed")
    void build_printsNoValueWhateverIsBeside(String beside) throws IOException {
        write("n = 3\n" + VALID.replace("  }\n}", "  } " + beside + "\n}"));

        assertPrintsNoSecret(refusalOfBuild());
    }

    @Test
    @DisplayName("a value beside a list is not printed either")
    void build_doesNotPrintAKeyBesideAList() throws IOException {
        write(VALID.replace("\"" + SECRET + "\"", "[1] " + SECRET));

        assertPrintsNoSecret(refusalOfBuild());
    }

    @Test
    @DisplayName("a rejected reload keeps the previous snapshot and logs no value")
    void reload_keepsTheSnapshotAndLogsNoValue() throws IOException {
        for (String text : List.of(STRAY_SEMICOLON, REFUSED_WHEN_RESOLVED)) {
            write(VALID);
            try (LlmRegistry<Void> registry = LlmRegistry.builder().configFiles(file).build()) {
                List<ReloadFailure> failures = new ArrayList<>();
                registry.onReloadFailure(failures::add);
                LlmBundle<Void> before = registry.get("SL");
                write(text);
                RecordingLogs.clear();

                ConfigValidationException refused = catchThrowableOfType(
                        ConfigValidationException.class, registry::reload);

                assertPrintsNoSecret(refused);
                assertThat(registry.get("SL")).isSameAs(before);
                assertThat(failures).singleElement()
                        .satisfies(failure -> assertThat(failure.cause()).isSameAs(refused));
                assertThat(RecordingLogs.of(LlmRegistry.class)).singleElement()
                        .satisfies(line -> assertThat(line.text())
                                .contains("reload rejected")
                                .contains("a { } block")
                                .doesNotContain(SECRET));
            }
        }
    }

    @Test
    @DisplayName("a refused store keeps the previous snapshot and leaves the file alone")
    void store_changesNothing() throws IOException {
        WritableConfigSource target = ConfigSource.ofWritableFile(file);
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(target).build()) {
            LlmBundle<Void> before = registry.get("SL");

            for (String text : List.of(STRAY_SEMICOLON, REFUSED_WHEN_RESOLVED)) {
                ConfigValidationException refused = catchThrowableOfType(
                        ConfigValidationException.class, () -> registry.store(target, text));

                assertPrintsNoSecret(refused);
                assertThat(registry.get("SL")).isSameAs(before);
                assertThat(file).hasContent(VALID);
            }
        }
    }

    @Test
    @DisplayName("a layer whose root is a list keeps the parser's own message")
    void aListAtTheRootIsReportedAsSuch() throws IOException {
        // The same exception type, for another problem: nothing is joined here, and the
        // message names two types and no value.
        write("[ { api-key = \"" + SECRET + "\" } ]");

        ConfigValidationException refused = refusalOfBuild();

        assertThat(refused).hasMessageEndingWith("has type LIST rather than object at file root");
        assertPrintsNoSecret(refused);
    }

    @Test
    @DisplayName("a block copied from a key that was null first still gets the library's defaults")
    void aCopiedBlockWithNullInItsHistoryGetsTheDefaults() throws IOException {
        // Until Typesafe Config 1.4.10 the copy also carried "take nothing from below", so the
        // defaults never reached it and the block was refused for having no timeout.
        write("""
                base = null
                base { provider = fake-local, api-key = "k", model-name = "m" }
                llm { SL = ${base} }
                """);

        try (LlmRegistry<Void> registry = LlmRegistry.builder().configFiles(file).build()) {
            assertThat(registry.get("SL").config().timeout()).isEqualTo(Duration.ofSeconds(60));
        }
    }

    private ConfigValidationException refusalOfBuild() {
        return catchThrowableOfType(ConfigValidationException.class,
                () -> LlmRegistry.builder().configFiles(file).build().close());
    }

    /** Looks at everything a logger prints for an exception, the causes included. */
    private static void assertPrintsNoSecret(Throwable refused) {
        assertThat(refused).isNotNull();
        StringWriter printed = new StringWriter();
        refused.printStackTrace(new PrintWriter(printed, true));
        assertThat(printed.toString()).doesNotContain(SECRET);
    }

    private void write(String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
