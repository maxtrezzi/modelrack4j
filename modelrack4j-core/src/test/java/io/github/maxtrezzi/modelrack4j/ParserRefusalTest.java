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

import com.sun.net.httpserver.HttpServer;
import io.github.maxtrezzi.modelrack4j.testing.RecordingLogs;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A text the parser refuses: the message says where and what kind of mistake it is, and never
 * repeats the text (ADR-0075).
 *
 * <p>Every case puts the same secret where the mistake is, so each one also checks that it
 * does not reach the exception. A bump of Typesafe Config that rewords a message fails here,
 * on the reason, before a reader gets the general sentence instead of the specific one.
 */
class ParserRefusalTest {

    private static final String SECRET = "sk-not-a-real-key-12345";

    private static final String VALID = block("api-key = \"" + SECRET + "\"");

    private static final String NOT_SHOWN =
            "The text is not shown, because it can contain an API key.";

    @TempDir
    private Path dir;

    /**
     * One mistake.
     *
     * @param text the whole layer
     * @param extension of the file, which decides the syntax
     * @param line where the parser stopped, which for a missing {@code =} is the line after
     * @param reason words of the sentence the reader must get
     */
    private record Mistake(String name, String text, String extension, int line, String reason) {

        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Mistake> mistakes() {
        return Stream.of(
                conf("no '=' after a key", block("api-key " + SECRET), 5,
                        "a key has no '=' or ':' after it"),
                conf("no '=' after a key, value in quotes", block("api-key \"" + SECRET + "\""), 5,
                        "a key has no '=' or ':' after it"),
                conf("a value split over two lines", block("api-key = sk-\n" + SECRET), 6,
                        "a key has no '=' or ':' after it"),
                conf("a quote never closed", block("api-key = \"" + SECRET), 4,
                        "a text in double quotes has a line break"),
                conf("a reserved character", block("api-key = " + SECRET + "@x"), 4,
                        "allowed only inside double quotes"),
                conf("a '$' alone", block("api-key = " + SECRET + "$x"), 4,
                        "allowed only inside double quotes"),
                conf("a single backslash", block("api-key = \"" + SECRET + "\\x\""), 4,
                        "a backslash must be written twice (\\\\)"),
                conf("a \\u that is not a number", block("api-key = \"" + SECRET + "\\uzzzz\""), 4,
                        "a backslash must be written twice (\\\\)"),
                conf("a block never closed", "llm.SL { api-key = " + SECRET, 1,
                        "the text ends too early"),
                conf("a triple quote never closed", "a = \"\"\"" + SECRET, 1,
                        "the text ends too early"),
                conf("one } too many", block("api-key = " + SECRET) + "}", 8,
                        "a } that closes nothing"),
                conf("two commas in a list", block("api-key = [" + SECRET + ",, 1]"), 4,
                        "a [ ] list is not closed, or has two commas"),
                conf("two keys on one line", block("api-key = " + SECRET + " timeout = 1s"), 4,
                        "two keys are on one line"),
                conf("a ':' in a value", block("api-key = " + SECRET + ":x"), 4,
                        "needs double quotes"),
                conf("no value", block("api-key = , a = " + SECRET), 4,
                        "a value is missing"),
                conf("text after a block", block("api-key {} " + SECRET), 4,
                        "more text after a value or a block"),
                conf("text after the root block", "{ a = 1 } " + SECRET, 1,
                        "more text after a value or a block"),
                conf("two dots in a key", block("api-key.." + SECRET + " = 1"), 4,
                        "has a '.' at its start or its end"),
                conf("${ } inside ${ }", block("api-key = ${a${" + SECRET + "}}"), 4,
                        "a character that needs double quotes"),
                conf("an include with no quotes", "include " + SECRET, 1,
                        "an include must name a file"),
                conf("an include of a bad address", "include url(\"" + SECRET + "\")", 1,
                        "an include must name a file"),
                conf("'+=' in a list", "a = [ { b += " + SECRET + " } ]", 1,
                        "'+=' cannot be used"),
                conf("a list for a whole layer", "[ " + SECRET + " ]", 1,
                        "It must be a { } block"),
                conf("a mistake with no sentence of its own", ", api-key = " + SECRET, 1,
                        "the text on this line, or just above it, cannot be read"),
                json("a text with no quotes", "{ \"api-key\": " + SECRET + " }",
                        "this file is read as JSON"),
                json("${ } in JSON", "{ \"api-key\": ${" + SECRET + "} }",
                        "this file is read as JSON"),
                json("a key twice", "{ \"" + SECRET + "\": 1, \"" + SECRET + "\": 2 }",
                        "this file is read as JSON"),
                json("a comma after the last key", "{ \"api-key\": \"" + SECRET + "\", }",
                        "this file is read as JSON"),
                json("an empty file", "", "the text ends too early"));
    }

    @ParameterizedTest
    @MethodSource("mistakes")
    @DisplayName("build() names the file, the line and the mistake, and prints no text")
    void build_saysWhatIsWrongWithoutTheText(Mistake mistake) throws IOException {
        Path file = dir.resolve("app." + mistake.extension());
        write(file, mistake.text());

        ConfigValidationException refused = refusalOf(file);

        assertThat(refused)
                .hasMessageStartingWith("Configuration source " + file + " could not be parsed: "
                        + file + ": " + mistake.line() + ": ")
                .hasMessageContaining(mistake.reason())
                .hasMessageEndingWith(NOT_SHOWN);
        assertPrintsNoSecret(refused);
    }

    @Test
    @DisplayName("files that include each other are reported, and the text of the layer is not")
    void anIncludeCycleIsReported() throws IOException {
        // The parser lists every layer it was reading, and for one that is not a file that is
        // its whole text.
        Path cycle = dir.resolve("cycle.conf");
        write(cycle, "include file(\"" + cycle + "\")\n");
        ConfigSource row = ConfigSource.of("llm_config#42",
                VALID + "include file(\"" + cycle + "\")\n");

        ConfigValidationException refused = catchThrowableOfType(ConfigValidationException.class,
                () -> LlmRegistry.builder().sources(row).build().close());

        assertThat(refused)
                .hasMessageStartingWith("Configuration source llm_config#42 could not be parsed")
                .hasMessageContaining("cycle.conf")
                .hasMessageContaining("the included files include each other");
        assertPrintsNoSecret(refused);
    }

    @Test
    @DisplayName("an included address that cannot be loaded is not reported as unreadable text")
    void anIncludedAddressThatCannotBeLoadedIsReported() throws IOException {
        HttpServer server = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(403, -1);
            exchange.close();
        });
        server.start();
        Path file = dir.resolve("app.conf");
        write(file, "include url(\"http://127.0.0.1:" + server.getAddress().getPort()
                + "/models.conf?token=" + SECRET + "\")\n" + VALID);

        ConfigValidationException forbidden;
        try {
            forbidden = refusalOf(file);
        } finally {
            server.stop(0);
        }
        ConfigValidationException noAnswer = refusalOf(file);

        for (ConfigValidationException refused : List.of(forbidden, noAnswer)) {
            assertThat(refused)
                    .hasMessageStartingWith("Configuration source " + file)
                    .hasMessageContaining("an include url(...) names an address that cannot be"
                            + " loaded")
                    .hasMessageEndingWith(NOT_SHOWN);
            assertPrintsNoSecret(refused);
        }
    }

    @Test
    @DisplayName("a rejected reload logs the mistake and not the text")
    void reload_logsNoText() throws IOException {
        Path file = dir.resolve("app.conf");
        write(file, VALID);
        try (LlmRegistry<Void> registry = LlmRegistry.builder().configFiles(file).build()) {
            LlmBundle<Void> before = registry.get("SL");
            write(file, block("api-key \"" + SECRET + "\""));
            RecordingLogs.clear();

            ConfigValidationException refused = catchThrowableOfType(
                    ConfigValidationException.class, registry::reload);

            assertPrintsNoSecret(refused);
            assertThat(registry.get("SL")).isSameAs(before);
            assertThat(RecordingLogs.of(LlmRegistry.class)).singleElement()
                    .satisfies(line -> assertThat(line.text())
                            .contains("reload rejected")
                            .contains("a key has no '=' or ':' after it")
                            .doesNotContain(SECRET));
        }
    }

    private static ConfigValidationException refusalOf(Path file) {
        return catchThrowableOfType(ConfigValidationException.class,
                () -> LlmRegistry.builder().configFiles(file).build().close());
    }

    /** A layer with one block, whose line 4 is the one given. */
    private static String block(String line4) {
        return """
                llm {
                  SL {
                    provider = fake-local
                    %s
                    model-name = "m"
                  }
                }
                """.formatted(line4);
    }

    private static Mistake conf(String name, String text, int line, String reason) {
        return new Mistake(name, text, "conf", line, reason);
    }

    private static Mistake json(String name, String text, String reason) {
        return new Mistake(name, text, "json", 1, reason);
    }

    /** Looks at everything a logger prints for an exception, the causes included. */
    private static void assertPrintsNoSecret(Throwable refused) {
        assertThat(refused).isNotNull();
        StringWriter printed = new StringWriter();
        refused.printStackTrace(new PrintWriter(printed, true));
        assertThat(printed.toString()).doesNotContain(SECRET);
    }

    private static void write(Path file, String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
