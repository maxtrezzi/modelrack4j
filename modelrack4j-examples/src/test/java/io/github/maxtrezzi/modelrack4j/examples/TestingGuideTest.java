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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Keeps {@code docs/manual/testing.md} true: every Java block on the page is a piece of these test
 * sources, which compile and run, and the file it ships is {@code support.conf}.
 */
class TestingGuideTest {

    /** Surefire runs in the module's directory, so every path is relative to it. */
    private static final Path PAGE = Path.of("../docs/manual/testing.md");
    private static final Path SOURCES =
            Path.of("src/test/java/io/github/maxtrezzi/modelrack4j/examples");
    private static final Path RESOURCES = Path.of("src/test/resources");

    @Test
    @DisplayName("every java block on the page is in the sources")
    void theCodeIsTheSame() throws IOException {
        String sources = code(Files.readString(SOURCES.resolve("SupportDesk.java")))
                + code(Files.readString(SOURCES.resolve("FakeProvider.java")))
                + code(Files.readString(SOURCES.resolve("SupportDeskTest.java")));

        List<String> blocks = blocks("java");

        assertThat(blocks).as("java blocks on %s", PAGE).isNotEmpty();
        assertThat(blocks).allSatisfy(block -> assertThat(sources).contains(code(block)));
    }

    @Test
    @DisplayName("the shipped file and the service entry are the same too")
    void theFilesAreTheSame() throws IOException {
        String shipped = Files.readString(RESOURCES.resolve("support.conf"));
        String entry = Files.readString(RESOURCES.resolve(
                "META-INF/services/io.github.maxtrezzi.modelrack4j.spi.ProviderFactory"));

        assertThat(code(blocks("hocon").get(0))).isEqualTo(code(shipped));
        assertThat(blocks("text")).containsExactly(entry);
    }

    private static List<String> blocks(String language) throws IOException {
        return Pattern.compile("```" + language + "\\n(.*?)```", Pattern.DOTALL)
                .matcher(Files.readString(PAGE)).results()
                .map((MatchResult block) -> block.group(1))
                .toList();
    }

    /**
     * Leaves only what matters for the comparison. The page moves a method to the left margin and
     * leaves out its {@code @DisplayName}, and the file has comments of its own.
     */
    private static String code(String text) {
        return text.lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .filter(line -> !line.startsWith("@DisplayName") && !line.startsWith("#"))
                .collect(Collectors.joining("\n", "", "\n"));
    }
}
