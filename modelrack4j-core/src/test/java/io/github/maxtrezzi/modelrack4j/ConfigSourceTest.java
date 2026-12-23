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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Configuration that does not come from a file, and the reload an application asks for
 * (ADR-0042).
 */
class ConfigSourceTest {

    /** Short enough to keep the suite quick, still well above the burst one write makes. */
    private static final Duration DEBOUNCE = Duration.ofMillis(60);

    /** Generous: a loaded CI runner is slow, and a too-tight bound is a flaky test. */
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @TempDir
    private Path dir;

    private static String block(String name, String modelName) {
        return "llm { " + name + " { provider = fake-local, api-key = \"k\""
                + ", model-name = \"" + modelName + "\" } }";
    }

    /** A source standing in for a database row: its text is whatever was last stored in it. */
    private static final class MutableSource implements ConfigSource {

        private final String id;
        private final AtomicReference<String> text;
        private final AtomicInteger reads = new AtomicInteger();

        MutableSource(String id, String text) {
            this.id = id;
            this.text = new AtomicReference<>(text);
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String text() {
            reads.incrementAndGet();
            return text.get();
        }

        void store(String newText) {
            text.set(newText);
        }

        int reads() {
            return reads.get();
        }
    }

    @Test
    @DisplayName("a registry can be built from configuration that never touches the disk")
    void buildsFromTextAlone() {
        try (LlmRegistry<Void> registry = LlmRegistry.builder()
                .sources(List.of(ConfigSource.of("row#1", block("SL", "m"))))
                .build()) {
            assertThat(registry.names()).containsExactly("SL");
            assertThat(registry.get("SL").config().modelName()).isEqualTo("m");
        }
    }

    @Test
    @DisplayName("sources() gives back the layers that were supplied, in the same order")
    void sourcesAreReportedInPrecedenceOrder() {
        ConfigSource base = ConfigSource.of("row#base", block("SL", "from-base"));
        ConfigSource over = ConfigSource.of("row#over", block("SL", "from-over"));

        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(base, over))
                .build()) {
            // Lowest precedence first, which is the order sources(...) documents and the
            // order the winning value proves: the last layer is the one that wins.
            assertThat(registry.sources()).containsExactly(base, over);
            assertThat(registry.get("SL").config().modelName()).isEqualTo("from-over");
        }
    }

    @Test
    @DisplayName("sources() hands back a list a caller cannot change under the registry")
    void sourcesCannotBeModified() {
        ConfigSource row = ConfigSource.of("row#1", block("SL", "m"));

        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(row)).build()) {
            List<ConfigSource> reported = registry.sources();

            assertThatThrownBy(() -> reported.add(ConfigSource.of("row#2", "")))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThat(registry.sources()).containsExactly(row);
        }
    }

    @Test
    @DisplayName("the writable layer can be found through sources() and stored through")
    void theWritableLayerIsReachableFromTheRegistry() throws IOException {
        Path file = dir.resolve("runtime.conf");
        Files.writeString(file, block("SL", "before"), StandardCharsets.UTF_8);
        ConfigSource base = ConfigSource.of("row#base", block("SH", "fixed"));

        try (LlmRegistry<Void> registry = LlmRegistry.builder()
                .sources(List.of(base, ConfigSource.ofWritableFile(file)))
                .build()) {
            // The example in sources()'s javadoc, run: an application that did not keep the
            // reference alongside the registry can still find the layer it may write.
            WritableConfigSource writable = registry.sources().stream()
                    .filter(WritableConfigSource.class::isInstance)
                    .map(WritableConfigSource.class::cast)
                    .findFirst()
                    .orElseThrow();

            registry.store(writable, block("SL", "after"));

            assertThat(registry.get("SL").config().modelName()).isEqualTo("after");
            assertThat(registry.get("SH").config().modelName()).isEqualTo("fixed");
        }
    }

    @Test
    @DisplayName("a failure listener is handed the same layers sources() reports")
    void aFailureReportsTheSameLayers() {
        MutableSource row = new MutableSource("row#1", block("SL", "m"));
        List<ReloadFailure> failures = new ArrayList<>();

        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(row)).build()) {
            registry.onReloadFailure(failures::add);
            row.store("llm { SL { provider = nope } }");

            assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);

            // ReloadFailure carried the layers before sources() existed, on the one path an
            // application is least likely to have written. The two must not drift apart.
            assertThat(failures).singleElement()
                    .extracting(ReloadFailure::sources)
                    .isEqualTo(registry.sources());
        }
    }

    @Test
    @DisplayName("reload() publishes what the source now says, and reports what changed")
    void manualReloadPublishesTheNewText() {
        MutableSource row = new MutableSource("row#1", block("SL", "before"));
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(row)).build()) {
            row.store(block("SL", "after"));

            // Nothing watches a database row, so until it is asked the registry is right to
            // still be serving the old value.
            assertThat(registry.get("SL").config().modelName()).isEqualTo("before");

            Optional<ReloadChange> change = registry.reload();

            assertThat(change).isPresent();
            assertThat(change.get().updated()).containsExactly("SL");
            assertThat(registry.get("SL").config().modelName()).isEqualTo("after");
        }
    }

    @Test
    @DisplayName("reload() re-reads the source rather than trusting what it read before")
    void manualReloadRereadsTheSource() {
        MutableSource row = new MutableSource("row#1", block("SL", "m"));
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(row)).build()) {
            int afterBuild = row.reads();

            registry.reload();

            assertThat(row.reads()).isGreaterThan(afterBuild);
        }
    }

    @Test
    @DisplayName("reload() reports nothing when the configuration did not actually change")
    void unchangedReloadIsEmpty() {
        MutableSource row = new MutableSource("row#1", block("SL", "m"));
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(row)).build()) {
            LlmBundle<Void> before = registry.get("SL");

            assertThat(registry.reload()).isEmpty();
            assertThat(registry.get("SL")).isSameAs(before);
        }
    }

    @Test
    @DisplayName("a rejected manual reload throws to the caller and keeps the old snapshot")
    void rejectedManualReloadThrowsAndChangesNothing() {
        MutableSource row = new MutableSource("row#1", block("SL", "good"));
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(row)).build()) {
            LlmBundle<Void> live = registry.get("SL");
            row.store("llm { SL { provider = nope-not-a-provider, api-key = \"k\""
                    + ", model-name = \"m\" } }");

            assertThatThrownBy(registry::reload)
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("nope-not-a-provider");

            assertThat(registry.get("SL")).isSameAs(live);
            assertThat(registry.get("SL").config().modelName()).isEqualTo("good");
        }
    }

    @Test
    @DisplayName("a rejected manual reload reaches the failure listeners as well as the caller")
    void rejectedManualReloadAlsoNotifiesListeners() {
        MutableSource row = new MutableSource("row#1", block("SL", "good"));
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(row)).build()) {
            AtomicReference<ReloadFailure> seen = new AtomicReference<>();
            registry.onReloadFailure(seen::set);
            row.store("llm { SL { provider = fake-local } }");   // no api-key

            assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);

            assertThat(seen.get()).isNotNull();
            assertThat(seen.get().sources()).extracting(ConfigSource::id).containsExactly("row#1");
        }
    }

    @Test
    @DisplayName("the source's id, not a file name, is what a parse error names")
    void parseErrorsNameTheSource() {
        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(ConfigSource.of("llm_config#42", "llm { SL { =")))
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("llm_config#42");
    }

    @Test
    @DisplayName("a file layer still resolves an include relative to itself")
    void aFileLayerResolvesItsIncludes() throws IOException {
        Files.writeString(dir.resolve("extra.conf"), block("SH", "included"),
                StandardCharsets.UTF_8);
        Path base = dir.resolve("base.conf");
        Files.writeString(base, "include \"extra.conf\"\n" + block("SL", "own"),
                StandardCharsets.UTF_8);

        try (LlmRegistry<Void> registry =
                LlmRegistry.builder().configFiles(List.of(base)).build()) {
            // Reading the file and parsing the text loses this: the includer then resolves
            // against the working directory and the classpath instead of the file's own
            // directory, and drops SH in silence because an include is allow-missing. It
            // only looks harmless from a working directory that happens to hold extra.conf.
            assertThat(registry.names()).containsExactly("SH", "SL");
            assertThat(registry.get("SH").config().modelName()).isEqualTo("included");
        }
    }

    @Test
    @DisplayName("a configured path with no parent directory still resolves an include")
    void aPathWithNoParentResolvesItsIncludes() throws IOException {
        // The path has to be relative for this to mean anything, so the files go where a
        // relative path is resolved from: the working directory. new File("base.conf") has a
        // null parent, which used to leave parseFile with no directory to resolve against.
        Path cwd = Path.of(System.getProperty("user.dir"));
        Path sibling = cwd.resolve("p39-extra.conf");
        Path base = cwd.resolve("p39-base.conf");
        // Fail rather than clobber: this is the one test that writes outside its @TempDir,
        // and the finally below deletes what it finds there.
        assertThat(base).doesNotExist();
        assertThat(sibling).doesNotExist();
        try {
            Files.writeString(sibling, block("SH", "included"), StandardCharsets.UTF_8);
            Files.writeString(base, "include \"p39-extra.conf\"\n" + block("SL", "own"),
                    StandardCharsets.UTF_8);

            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .configFiles(List.of(Path.of("p39-base.conf")))
                    .build()) {
                assertThat(registry.names()).containsExactly("SH", "SL");
                assertThat(registry.get("SH").config().modelName()).isEqualTo("included");
            }
        } finally {
            Files.deleteIfExists(base);
            Files.deleteIfExists(sibling);
        }
    }

    @Test
    @DisplayName("two spellings of one file are one source, and report one id")
    void twoSpellingsOfOneFileAreOneSource() {
        ConfigSource plain = ConfigSource.ofFile(Path.of("a.conf"));
        ConfigSource dotted = ConfigSource.ofFile(Path.of("./a.conf"));

        // Both halves matter together: normalising only inside id() left these reporting one
        // identity while comparing unequal, so store() through the other spelling was refused
        // against a list of sources that looked like it contained it.
        assertThat(dotted).isEqualTo(plain);
        assertThat(dotted.id()).isEqualTo(plain.id());
        assertThat(Path.of(plain.id())).isAbsolute();
    }

    @Test
    @DisplayName("watch(true) with no file among the layers is refused, and says which they are")
    void watchingWithoutFilesIsRefused() {
        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(ConfigSource.of("row#1", block("SL", "m"))))
                .watch(true)
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("row#1")
                .hasMessageContaining("reload()");
    }

    @Test
    @DisplayName("watch(true) watches a file layer given through sources(...)")
    void watchingAFileGivenThroughSources() throws IOException {
        Path file = dir.resolve("app.conf");
        Files.writeString(file, block("SL", "first"), StandardCharsets.UTF_8);

        // Every layer here is a file, and this was refused for having none (ADR-0050).
        try (LlmRegistry<Void> registry = LlmRegistry.builder()
                .sources(List.of(ConfigSource.ofFile(file)))
                .watch(true)
                .debounce(DEBOUNCE)
                .build()) {
            Files.writeString(file, block("SL", "second"), StandardCharsets.UTF_8);

            awaitModel(registry, "SL", "second");
        }
    }

    @Test
    @DisplayName("a registry mixing a file and a row is watched over its file half")
    void watchingAMixedRegistryWatchesTheFile() throws IOException {
        Path file = dir.resolve("base.conf");
        Files.writeString(file, block("SL", "first"), StandardCharsets.UTF_8);
        MutableSource row = new MutableSource("row#1", block("SH", "unwatched"));

        try (LlmRegistry<Void> registry = LlmRegistry.builder()
                .sources(List.of(ConfigSource.ofFile(file), row))
                .watch(true)
                .debounce(DEBOUNCE)
                .build()) {
            Files.writeString(file, block("SL", "second"), StandardCharsets.UTF_8);

            awaitModel(registry, "SL", "second");
            // The row is not watched and nothing pretends otherwise: it changed, and only
            // the file's event carried the change into the registry.
            assertThat(registry.get("SH").config().modelName()).isEqualTo("unwatched");
        }
    }

    @Test
    @DisplayName("one registry can store a layer and pick up a hand edit of another")
    void storingAndWatchingInOneRegistry() throws IOException {
        Path base = dir.resolve("base.conf");
        Path user = dir.resolve("user.conf");
        Files.writeString(base, block("SL", "first"), StandardCharsets.UTF_8);
        Files.writeString(user, block("SH", "first"), StandardCharsets.UTF_8);
        WritableConfigSource target = ConfigSource.ofWritableFile(user);

        try (LlmRegistry<Void> registry = LlmRegistry.builder()
                .sources(List.of(ConfigSource.ofFile(base), target))
                .watch(true)
                .debounce(DEBOUNCE)
                .build()) {
            registry.store(target, block("SH", "stored"));
            assertThat(registry.get("SH").config().modelName()).isEqualTo("stored");

            Files.writeString(base, block("SL", "edited"), StandardCharsets.UTF_8);

            awaitModel(registry, "SL", "edited");
            assertThat(registry.get("SH").config().modelName()).isEqualTo("stored");
        }
    }

    @Test
    @DisplayName("watch(true) and a supplied notifier together are refused as ambiguous")
    void watchAndNotifierTogetherAreRefused() {
        assertThatThrownBy(() -> LlmRegistry.builder()
                .configFiles(List.of(Path.of("unused.conf")))
                .watch(true)
                .notifier(new NoopNotifier())
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("not both");
    }

    @Test
    @DisplayName("two sources sharing an id are refused, because the id has to identify one")
    void duplicateIdsAreRefused() {
        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(
                        ConfigSource.of("same", block("SL", "m")),
                        ConfigSource.of("same", block("SH", "m"))))
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("same");
    }

    @Test
    @DisplayName("a source whose id is blank is refused, because the id is what names a layer")
    void aBlankIdIsRefused() {
        // The mistakes below belong to whoever writes a ConfigSource of their own, which is
        // the reason the interface exists (ADR-0042). Every fake in this suite is written
        // correctly, so nothing else reaches these two checks.
        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(new ConfigSource() {
                    @Override
                    public String id() {
                        return "  ";
                    }

                    @Override
                    public String text() {
                        return block("SL", "m");
                    }
                }))
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("non-blank id");
    }

    @Test
    @DisplayName("a source whose text is null is refused, naming the source rather than failing"
            + " inside the parser")
    void aNullTextIsRefused() {
        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(new ConfigSource() {
                    @Override
                    public String id() {
                        return "empty_row#7";
                    }

                    @Override
                    public String text() {
                        return null;
                    }
                }))
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("empty_row#7")
                .hasMessageContaining("returned no text");
    }

    @Test
    @DisplayName("a resolution that fails for a reason other than an unset variable says so")
    void aResolutionFailureThatIsNotASubstitutionIsReported() {
        // Concatenating a string with an object fails at resolve() with WrongType rather than
        // UnresolvedSubstitution, so it lands in the other branch — the one that must not
        // advise setting an environment variable, because there is none to set.
        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(ConfigSource.of("row#1",
                        "o { x = 1 }\nllm.SL { provider = fake-local, api-key = \"k\","
                                + " model-name = \"m\"${o} }")))
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("could not be resolved")
                .hasMessageNotContaining("mandatory substitution");
    }

    @Test
    @DisplayName("a file source reads its file as UTF-8, every time it is asked")
    void aFileSourceReadsItsFile() throws IOException {
        Path file = dir.resolve("app.conf");
        Files.writeString(file, "# città, naïve\n" + block("SL", "m"), StandardCharsets.UTF_8);
        ConfigSource source = ConfigSource.ofFile(file);

        assertThat(source.text()).contains("città, naïve").contains("SL");

        Files.writeString(file, block("SL", "edited"), StandardCharsets.UTF_8);
        assertThat(source.text()).contains("edited");
    }

    @Test
    @DisplayName("a file source that cannot read names the file and the reason")
    void aFileSourceThatCannotReadSaysSo() {
        ConfigSource source = ConfigSource.ofFile(dir.resolve("absent.conf"));

        assertThatThrownBy(source::text)
                .isInstanceOf(ConfigAccessException.class)
                .isNotInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("absent.conf")
                .hasMessageContaining("does not exist or is not readable");
    }

    @Test
    @DisplayName("a layer that cannot be read fails the build as access, not as validation")
    void aLayerThatCannotBeReadFailsTheBuild() {
        assertThatThrownBy(() -> LlmRegistry.builder()
                .configFiles(List.of(dir.resolve("absent.conf")))
                .build())
                .isInstanceOf(ConfigAccessException.class)
                // Kept apart on purpose: an application answering an HTTP request has to tell
                // "your text is wrong" from "the medium failed", and a subclass would not let
                // it. This assertion is what stops the two being merged later.
                .isNotInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("absent.conf");
    }

    @Test
    @DisplayName("a layer that becomes unreadable is reported as access and changes nothing")
    void aLayerThatBecomesUnreadableIsReportedAsAccess() throws IOException {
        Path file = dir.resolve("app.conf");
        Files.writeString(file, block("SL", "first"), StandardCharsets.UTF_8);
        List<ReloadFailure> failures = new ArrayList<>();

        try (LlmRegistry<Void> registry =
                LlmRegistry.builder().configFiles(List.of(file)).build()) {
            registry.onReloadFailure(failures::add);
            Files.delete(file);

            assertThatThrownBy(registry::reload)
                    .isInstanceOf(ConfigAccessException.class)
                    .isNotInstanceOf(ConfigValidationException.class);

            assertThat(failures).hasSize(1);
            assertThat(failures.get(0).cause()).isInstanceOf(ConfigAccessException.class);
            assertThat(registry.get("SL").config().modelName()).isEqualTo("first");
        }
    }

    @Test
    @DisplayName("two spellings of one file are the duplicate layer they are")
    void twoSpellingsOfOneFileAreOneLayer() throws IOException {
        Path file = dir.resolve("app.conf");
        Files.writeString(file, block("SL", "m"), StandardCharsets.UTF_8);

        assertThatThrownBy(() -> LlmRegistry.builder()
                .configFiles(List.of(file, dir.resolve(".").resolve("app.conf")))
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("distinct ids");
    }

    @Test
    @DisplayName("a bad layer closes the notifier the caller had handed over")
    void aBadLayerClosesTheSuppliedNotifier() {
        NoopNotifier notifier = new NoopNotifier();

        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(ConfigSource.of("row#1", "llm { SL { provider = fake-local } }")))
                .notifier(notifier)
                .build())
                .isInstanceOf(ConfigValidationException.class);

        // build() threw, so the caller never got the registry that owns it.
        assertThat(notifier.closed).isTrue();
    }

    @Test
    @DisplayName("an Error raised while the bundles are built closes the notifier too")
    void anErrorWhileBuildingClosesTheSuppliedNotifier() {
        NoopNotifier notifier = new NoopNotifier();
        AssertionError raised = new AssertionError("an assert in the application's handler");

        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(ConfigSource.of("row#1", block("SL", "m")))
                .customPropertiesHandler(properties -> {
                    throw raised;
                })
                .notifier(notifier)
                .build())
                .isSameAs(raised);

        assertThat(notifier.closed).isTrue();
    }

    @Test
    @DisplayName("a build refused before any layer is read closes the notifier too")
    void aRefusedBuildClosesTheSuppliedNotifier() {
        NoopNotifier withWatch = new NoopNotifier();
        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(ConfigSource.of("row#1", block("SL", "m")))
                .watch(true)
                .notifier(withWatch)
                .build())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("not both");
        assertThat(withWatch.closed).isTrue();

        NoopNotifier withoutLayers = new NoopNotifier();
        assertThatThrownBy(() -> LlmRegistry.builder().notifier(withoutLayers).build())
                .isInstanceOf(ConfigValidationException.class);
        assertThat(withoutLayers.closed).isTrue();
    }

    @Test
    @DisplayName("a source over text never prints the text, wherever the registry reports it")
    void aTextSourceDoesNotPrintItsText() {
        String secret = "sk-this-must-not-be-printed";
        ConfigSource source = ConfigSource.of("row#1", block("SL", "m").replace("\"k\"",
                '"' + secret + '"'));
        MutableSource broken = new MutableSource("row#2", "");
        List<ReloadFailure> failures = new ArrayList<>();

        assertThat(source.toString()).contains("row#1").doesNotContain(secret);
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(source, broken).build()) {
            assertThat(registry.get("SL").config().apiKey()).hasValue(secret);
            registry.onReloadFailure(failures::add);
            broken.store("llm { SL { timeout = soon } }");
            assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);

            assertThat(registry.sources().toString()).contains("row#1").doesNotContain(secret);
            assertThat(failures).singleElement().asString()
                    .contains("row#1").doesNotContain(secret);
        }
    }

    @Test
    @DisplayName("a supplied notifier drives the reload, and is closed with the registry")
    void aSuppliedNotifierDrivesTheReload() {
        MutableSource row = new MutableSource("row#1", block("SL", "before"));
        NoopNotifier notifier = new NoopNotifier();
        try (LlmRegistry<Void> registry =
                LlmRegistry.builder().sources(List.of(row)).notifier(notifier).build()) {
            row.store(block("SL", "after"));

            notifier.fire();   // what a database LISTEN/NOTIFY would do

            assertThat(registry.get("SL").config().modelName()).isEqualTo("after");
        }
        assertThat(notifier.closed).isTrue();
    }

    @Test
    @DisplayName("a notifier's failing reload is swallowed, logged and reported, never thrown")
    void aNotifiersFailingReloadDoesNotEscape() {
        MutableSource row = new MutableSource("row#1", block("SL", "good"));
        NoopNotifier notifier = new NoopNotifier();
        AtomicInteger failures = new AtomicInteger();
        try (LlmRegistry<Void> registry =
                LlmRegistry.builder().sources(List.of(row)).notifier(notifier).build()) {
            registry.onReloadFailure(f -> failures.incrementAndGet());
            row.store("llm { SL { provider = fake-local } }");   // no api-key

            notifier.fire();   // must not throw into the notifier's thread

            assertThat(failures).hasValue(1);
            assertThat(registry.get("SL").config().modelName()).isEqualTo("good");
        }
    }

    /**
     * Two threads reloading at once must not overlap.
     *
     * <p>Without the registry's lock both read the same live snapshot, both build, and the
     * later write discards the earlier one — after its listeners have already announced it.
     * The source below reports the highest number of readers it ever saw at one time, and
     * sleeps long enough that unsynchronised reloads would certainly overlap. Removing the
     * {@code synchronized} in {@code LlmRegistry.reload()} makes this fail.
     */
    @Test
    @DisplayName("concurrent reloads run one at a time")
    void concurrentReloadsAreSerialised() throws InterruptedException {
        int threads = 4;
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger highWaterMark = new AtomicInteger();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);

        // A fresh text each time, so no reload can exit early on an empty diff and skip the
        // window this test is trying to open.
        AtomicInteger generation = new AtomicInteger();
        ConfigSource slow = new ConfigSource() {
            @Override
            public String id() {
                return "slow";
            }

            @Override
            public String text() {
                highWaterMark.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
                try {
                    Thread.sleep(50);
                    return block("SL", "m" + generation.incrementAndGet());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                } finally {
                    inFlight.decrementAndGet();
                }
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> running = new ArrayList<>(threads);
        try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(List.of(slow)).build()) {
            for (int i = 0; i < threads; i++) {
                running.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    registry.reload();
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        // A submitted task's exception lands in its Future and nowhere else, so without this
        // a reload that threw would leave the high-water mark at 1 and the test green.
        for (Future<?> f : running) {
            assertThatCode(f::get).doesNotThrowAnyException();
        }
        assertThat(highWaterMark).hasValue(1);
    }

    @Test
    @DisplayName("a file notifier starts once, and a closed one is spent rather than reusable")
    void aFileNotifierStartsOnce() {
        FileChangeNotifier notifier =
                FileChangeNotifier.of(List.of(dir.resolve("app.conf")), Duration.ofMillis(50));
        try {
            notifier.start(() -> { });

            assertThatThrownBy(() -> notifier.start(() -> { }))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("STARTED");
        } finally {
            notifier.close();
        }

        assertThatThrownBy(() -> notifier.start(() -> { }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOSED");
    }

    @Test
    @DisplayName("a file notifier rejects a debounce the builder would also reject, the same way")
    void aFileNotifierRejectsANonPositiveDebounce() {
        List<Path> file = List.of(dir.resolve("app.conf"));

        // The same invalid value reaches this class through two public doors. Both are a
        // programming error rather than a bad configuration, so both throw the same type.
        assertThatThrownBy(() -> FileChangeNotifier.of(file, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("debounce must be positive");
        assertThatThrownBy(() -> FileChangeNotifier.of(file, Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LlmRegistry.builder().debounce(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);

        // An empty list stays a ConfigValidationException: nothing to watch is a statement
        // about the configuration, not about a malformed argument.
        assertThatThrownBy(() -> FileChangeNotifier.of(List.of(), Duration.ofMillis(50)))
                .isInstanceOf(ConfigValidationException.class);
    }

    @Test
    @DisplayName("a debounce that overflows nanoseconds is rejected eagerly by both doors")
    void anOverflowingDebounceIsRejectedEagerly() {
        List<Path> file = List.of(dir.resolve("app.conf"));
        Duration maxNanos = Duration.ofNanos(Long.MAX_VALUE);
        Duration tooLarge = Duration.ofDays(300_000);
        Duration justOver = maxNanos.plusNanos(1);

        assertThatCode(() -> FileChangeNotifier.of(file, maxNanos)).doesNotThrowAnyException();
        assertThatCode(() -> LlmRegistry.builder().debounce(maxNanos)).doesNotThrowAnyException();

        for (Duration overflow : List.of(tooLarge, justOver)) {
            assertThatThrownBy(() -> FileChangeNotifier.of(file, overflow))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("debounce is out of range")
                    .hasCauseInstanceOf(ArithmeticException.class);
            assertThatThrownBy(() -> LlmRegistry.builder().debounce(overflow))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("debounce is out of range")
                    .hasCauseInstanceOf(ArithmeticException.class);
        }
    }

    @Test
    @DisplayName("a file notifier fails to start when the parent directory does not exist, stays"
            + " NEW, and closes safely")
    void aFileNotifierFailsToStartWhenParentDirectoryIsMissing() {
        Path missing = dir.resolve("missing-dir").resolve("app.conf");
        FileChangeNotifier notifier =
                FileChangeNotifier.of(List.of(missing), Duration.ofMillis(50));

        assertThatThrownBy(() -> notifier.start(() -> { }))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("Cannot watch the configuration files")
                .hasCauseInstanceOf(NoSuchFileException.class);

        // A failed start must leave state NEW rather than STARTED or CLOSED, so a second attempt
        // still fails on the missing directory instead of reporting IllegalStateException.
        assertThatThrownBy(() -> notifier.start(() -> { }))
                .isInstanceOf(UncheckedIOException.class)
                .hasCauseInstanceOf(NoSuchFileException.class);

        assertThatCode(notifier::close).doesNotThrowAnyException();

        assertThatThrownBy(() -> notifier.start(() -> { }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOSED");
    }

    @Test
    @DisplayName("a file notifier fails to start when a configured path has no parent directory")
    void aFileNotifierFailsToStartWhenPathHasNoParent() {
        Path root = dir.toAbsolutePath().getRoot();
        FileChangeNotifier notifier =
                FileChangeNotifier.of(List.of(root), Duration.ofMillis(50));

        assertThatThrownBy(() -> notifier.start(() -> { }))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("no parent directory")
                .hasCauseInstanceOf(IOException.class);

        assertThatCode(notifier::close).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a notifier that fails to start is closed, because nobody else could")
    void aNotifierThatFailsToStartIsClosed() {
        FailingNotifier notifier = new FailingNotifier(new IllegalStateException("cannot watch"), null);

        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(ConfigSource.of("row#1", block("SL", "m"))))
                .notifier(notifier)
                .build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("cannot watch");

        // build() never returns, so the caller has no registry to close it with.
        assertThat(notifier.closed).isTrue();
    }

    @Test
    @DisplayName("a close that also fails is attached to the start failure, not swallowed")
    void aFailingCloseIsSuppressedRatherThanLost() {
        FailingNotifier notifier = new FailingNotifier(new IllegalStateException("cannot watch"),
                new IllegalStateException("close broke"));

        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(List.of(ConfigSource.of("row#1", block("SL", "m"))))
                .notifier(notifier)
                .build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("cannot watch")
                .satisfies(thrown -> assertThat(thrown.getSuppressed())
                        .singleElement()
                        .extracting(Throwable::getMessage)
                        .isEqualTo("close broke"));
    }

    @Test
    @DisplayName("an Error from start closes the notifier, and an Error from close is attached")
    void anErrorFromTheNotifierIsHandledLikeAnException() {
        AssertionError startFailure = new AssertionError("start broke");
        AssertionError closeFailure = new AssertionError("close broke");
        FailingNotifier notifier = new FailingNotifier(startFailure, closeFailure);

        assertThatThrownBy(() -> LlmRegistry.builder()
                .sources(ConfigSource.of("row#1", block("SL", "m")))
                .notifier(notifier)
                .build())
                .isSameAs(startFailure)
                .hasSuppressedException(closeFailure);

        assertThat(notifier.closed).isTrue();
    }

    /** A notifier whose {@code start} always fails, and whose {@code close} may. */
    private static final class FailingNotifier implements ChangeNotifier {

        private final Throwable startFailure;
        private final Throwable closeFailure;
        private boolean closed;

        /** @param startFailure unchecked, like {@code closeFailure}, which may be null */
        FailingNotifier(Throwable startFailure, Throwable closeFailure) {
            this.startFailure = startFailure;
            this.closeFailure = closeFailure;
        }

        @Override
        public void start(Runnable onChange) {
            raise(startFailure);
        }

        @Override
        public void close() {
            closed = true;
            raise(closeFailure);
        }

        private static void raise(Throwable failure) {
            if (failure instanceof RuntimeException e) {
                throw e;
            }
            if (failure instanceof Error e) {
                throw e;
            }
        }
    }

    /**
     * Closing from several threads must call the notifier's {@code close()} once.
     *
     * <p>Unlike the reload lock, this one is probabilistic, because the window between
     * reading the field and clearing it is two instructions wide. The rounds are what make it
     * usable. Measured against a deliberately broken {@code close()}: a single round caught
     * the defect in 3 runs out of 5, and 40 rounds in 10 out of 11. Good enough to defend the
     * fix, not a proof — what actually makes the double close impossible is
     * {@code getAndSet}, and this test is here so that removing it is noticed.
     */
    @Test
    @DisplayName("the notifier is closed exactly once, however many threads close the registry")
    void theNotifierIsClosedExactlyOnce() throws InterruptedException {
        int threads = 4;
        int rounds = 40;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < rounds; round++) {
                AtomicInteger closes = new AtomicInteger();
                LlmRegistry<Void> registry = LlmRegistry.builder()
                        .sources(List.of(ConfigSource.of("row#1", block("SL", "m"))))
                        .notifier(new CountingNotifier(closes))
                        .build();

                CountDownLatch go = new CountDownLatch(1);
                List<Future<?>> closing = new ArrayList<>(threads);
                for (int i = 0; i < threads; i++) {
                    closing.add(pool.submit(() -> {
                        go.await();
                        registry.close();
                        return null;
                    }));
                }
                go.countDown();
                for (Future<?> f : closing) {
                    assertThatCode(f::get).doesNotThrowAnyException();
                }

                // AutoCloseable.close() is explicitly not required to be idempotent, and
                // this is a public extension point, so a second call would be outside the
                // implementer's contract rather than merely wasteful.
                assertThat(closes).hasValue(1);
            }
        } finally {
            pool.shutdownNow();
        }

        // Asserted after the try, not inside the finally: a shutdown that timed out there
        // would replace whatever the rounds above were failing for.
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }

    /** Counts how often the registry closed it. */
    private static final class CountingNotifier implements ChangeNotifier {

        private final AtomicInteger closes;

        CountingNotifier(AtomicInteger closes) {
            this.closes = closes;
        }

        @Override
        public void start(Runnable onChange) {
            // Nothing to start: this test is about closing.
        }

        @Override
        public void close() {
            closes.incrementAndGet();
        }
    }

    /** A notifier that does nothing until a test fires it by hand. */
    private static final class NoopNotifier implements ChangeNotifier {

        private Runnable onChange;
        private boolean closed;

        @Override
        public void start(Runnable onChange) {
            this.onChange = onChange;
        }

        void fire() {
            onChange.run();
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    @Nested
    @DisplayName("varargs builder overloads")
    class VarargsOverloads {

        @Test
        @DisplayName("configFiles(Path...) accepts one or more files in lowest-to-highest precedence order")
        void configFilesVarargsSingleAndMultiple() throws IOException {
            Path base = dir.resolve("v-base.conf");
            Path over = dir.resolve("v-over.conf");
            Files.writeString(base, block("SL", "from-base") + "\n" + block("SH", "from-base"),
                    StandardCharsets.UTF_8);
            Files.writeString(over, "llm.SL.model-name = \"from-over\"\n", StandardCharsets.UTF_8);

            try (LlmRegistry<Void> single = LlmRegistry.builder().configFiles(base).build()) {
                assertThat(single.get("SL").config().modelName()).isEqualTo("from-base");
            }

            Path[] array = new Path[] {base, over};
            LlmRegistry.Builder<Void> builder = LlmRegistry.builder().configFiles(array);
            array[1] = base; // mutating caller's array must not affect builder

            try (LlmRegistry<Void> layered = builder.build()) {
                assertThat(layered.get("SL").config().modelName()).isEqualTo("from-over");
                assertThat(layered.get("SH").config().modelName()).isEqualTo("from-base");
                assertThat(layered.sources()).hasSize(2);
            }
        }

        @Test
        @DisplayName("sources(ConfigSource...) accepts one or more sources in lowest-to-highest precedence order")
        void sourcesVarargsSingleAndMultiple() {
            ConfigSource base = ConfigSource.of("v#base", block("SL", "from-base"));
            ConfigSource over = ConfigSource.of("v#over", "llm.SL.model-name = \"from-over\"");

            try (LlmRegistry<Void> single = LlmRegistry.builder().sources(base).build()) {
                assertThat(single.sources()).containsExactly(base);
                assertThat(single.get("SL").config().modelName()).isEqualTo("from-base");
            }

            ConfigSource[] array = new ConfigSource[] {base, over};
            LlmRegistry.Builder<Void> builder = LlmRegistry.builder().sources(array);
            array[1] = base;

            try (LlmRegistry<Void> layered = builder.build()) {
                assertThat(layered.sources()).containsExactly(base, over);
                assertThat(layered.get("SL").config().modelName()).isEqualTo("from-over");
            }
        }

        @Test
        @DisplayName("empty varargs behave like an empty list and fail at build()")
        void emptyVarargsFailAtBuild() {
            assertThatThrownBy(() -> LlmRegistry.builder().configFiles().build())
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("At least one configuration source");
            assertThatThrownBy(() -> LlmRegistry.builder().sources().build())
                    .isInstanceOf(ConfigValidationException.class)
                    .hasMessageContaining("At least one configuration source");
        }

        @Test
        @DisplayName("null varargs array or null element throws NullPointerException")
        void nullArrayOrElementThrows() throws IOException {
            Path file = dir.resolve("v-null.conf");
            Files.writeString(file, block("SL", "m"), StandardCharsets.UTF_8);
            ConfigSource source = ConfigSource.of("v#1", block("SL", "m"));

            assertThatThrownBy(() -> LlmRegistry.builder().configFiles((Path[]) null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> LlmRegistry.builder().configFiles((Path) null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> LlmRegistry.builder().configFiles(file, null))
                    .isInstanceOf(NullPointerException.class);

            assertThatThrownBy(() -> LlmRegistry.builder().sources((ConfigSource[]) null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> LlmRegistry.builder().sources((ConfigSource) null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> LlmRegistry.builder().sources(source, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    @DisplayName("listener unsubscription via ListenerRegistration (ADR-0072)")
    class ListenerUnsubscription {

        @Test
        @DisplayName("closing a reload registration stops notifications while other listeners keep running")
        void closeStopsReloadNotifications() {
            MutableSource row = new MutableSource("row#1", block("SL", "v1"));
            AtomicInteger first = new AtomicInteger();
            AtomicInteger second = new AtomicInteger();

            try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(row).build()) {
                ListenerRegistration kept = registry.onReload(c -> second.incrementAndGet());
                try (ListenerRegistration scoped = registry.onReload(c -> first.incrementAndGet())) {
                    assertThat(scoped).isNotNull();
                    row.store(block("SL", "v2"));
                    registry.reload();
                    assertThat(first).hasValue(1);
                    assertThat(second).hasValue(1);
                }

                row.store(block("SL", "v3"));
                registry.reload();
                assertThat(first).hasValue(1);
                assertThat(second).hasValue(2);

                kept.close();
                row.store(block("SL", "v4"));
                registry.reload();
                assertThat(second).hasValue(2);
            }
        }

        @Test
        @DisplayName("closing a failure registration stops notifications while other listeners keep running")
        void closeStopsFailureNotifications() {
            MutableSource row = new MutableSource("row#1", block("SL", "v1"));
            AtomicInteger first = new AtomicInteger();
            AtomicInteger second = new AtomicInteger();

            try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(row).build()) {
                ListenerRegistration reg1 = registry.onReloadFailure(f -> first.incrementAndGet());
                ListenerRegistration reg2 = registry.onReloadFailure(f -> second.incrementAndGet());

                row.store("llm { SL { provider = nope } }");
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
                assertThat(first).hasValue(1);
                assertThat(second).hasValue(1);

                reg1.close();
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
                assertThat(first).hasValue(1);
                assertThat(second).hasValue(2);

                reg2.close();
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
                assertThat(second).hasValue(2);
            }
        }

        @Test
        @DisplayName("registering the same Consumer twice creates two independent registrations and close() is idempotent")
        void duplicateConsumerAndIdempotentClose() {
            MutableSource row = new MutableSource("row#1", block("SL", "v1"));
            AtomicInteger reloadCalls = new AtomicInteger();
            AtomicInteger failureCalls = new AtomicInteger();
            Consumer<ReloadChange> onReload = c -> reloadCalls.incrementAndGet();
            Consumer<ReloadFailure> onFailure = f -> failureCalls.incrementAndGet();

            try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(row).build()) {
                ListenerRegistration r1 = registry.onReload(onReload);
                ListenerRegistration r2 = registry.onReload(onReload);
                ListenerRegistration f1 = registry.onReloadFailure(onFailure);
                ListenerRegistration f2 = registry.onReloadFailure(onFailure);

                row.store(block("SL", "v2"));
                registry.reload();
                assertThat(reloadCalls).hasValue(2);

                // Closing r1 once removes only r1; closing r1 a second time must not remove r2.
                r1.close();
                r1.close();
                row.store(block("SL", "v3"));
                registry.reload();
                assertThat(reloadCalls).hasValue(3);

                r2.close();
                r2.close();
                row.store(block("SL", "v4"));
                registry.reload();
                assertThat(reloadCalls).hasValue(3);

                // Same guarantee for failure listeners.
                row.store("llm { SL { provider = nope } }");
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
                assertThat(failureCalls).hasValue(2);

                f1.close();
                f1.close();
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
                assertThat(failureCalls).hasValue(3);

                f2.close();
                f2.close();
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
                assertThat(failureCalls).hasValue(3);
            }
        }

        @Test
        @DisplayName("a listener may close its own registration from inside a reload or failure callback")
        void listenerCanCloseItselfInsideCallback() {
            MutableSource row = new MutableSource("row#1", block("SL", "v1"));
            AtomicInteger selfReloads = new AtomicInteger();
            AtomicInteger otherReloads = new AtomicInteger();
            AtomicInteger selfFailures = new AtomicInteger();
            AtomicInteger otherFailures = new AtomicInteger();

            try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(row).build()) {
                AtomicReference<ListenerRegistration> selfReload = new AtomicReference<>();
                selfReload.set(registry.onReload(c -> {
                    selfReloads.incrementAndGet();
                    selfReload.get().close();
                }));
                registry.onReload(c -> otherReloads.incrementAndGet());

                AtomicReference<ListenerRegistration> selfFailure = new AtomicReference<>();
                selfFailure.set(registry.onReloadFailure(f -> {
                    selfFailures.incrementAndGet();
                    selfFailure.get().close();
                }));
                registry.onReloadFailure(f -> otherFailures.incrementAndGet());

                row.store(block("SL", "v2"));
                registry.reload();
                row.store(block("SL", "v3"));
                registry.reload();

                assertThat(selfReloads).hasValue(1);
                assertThat(otherReloads).hasValue(2);

                row.store("llm { SL { provider = nope } }");
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
                assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);

                assertThat(selfFailures).hasValue(1);
                assertThat(otherFailures).hasValue(2);
            }
        }

        @Test
        @DisplayName("closing another listener's registration inside a callback skips it even on the current reload")
        void closingAnotherRegistrationInsideCallbackSkipsItImmediately() {
            MutableSource row = new MutableSource("row#1", block("SL", "v1"));
            AtomicInteger secondCalls = new AtomicInteger();
            AtomicReference<ListenerRegistration> secondReg = new AtomicReference<>();

            try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(row).build()) {
                registry.onReload(c -> secondReg.get().close());
                secondReg.set(registry.onReload(c -> secondCalls.incrementAndGet()));

                row.store(block("SL", "v2"));
                registry.reload();
                row.store(block("SL", "v3"));
                registry.reload();

                assertThat(secondCalls).hasValue(0);
            }
        }

        @Test
        @DisplayName("onReload(null) and onReloadFailure(null) still reject null listeners")
        void nullListenersAreRejected() {
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .sources(ConfigSource.of("row#1", block("SL", "v1")))
                    .build()) {
                assertThatThrownBy(() -> registry.onReload(null))
                        .isInstanceOf(NullPointerException.class);
                assertThatThrownBy(() -> registry.onReloadFailure(null))
                        .isInstanceOf(NullPointerException.class);
            }
        }

        @Test
        @DisplayName("concurrent registration and close across threads never throws and stops calls once closed")
        void concurrentCloseDuringReloadsIsThreadSafe() throws Exception {
            MutableSource row = new MutableSource("row#1", block("SL", "v0"));
            AtomicInteger callsAfterClose = new AtomicInteger();
            int workers = 4;
            ExecutorService pool = Executors.newFixedThreadPool(workers);
            try (LlmRegistry<Void> registry = LlmRegistry.builder().sources(row).build()) {
                List<ListenerRegistration> registrations = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    registrations.add(registry.onReload(c -> { }));
                }
                CountDownLatch go = new CountDownLatch(1);
                List<Future<?>> tasks = new ArrayList<>();
                tasks.add(pool.submit(() -> {
                    go.await();
                    for (int i = 1; i <= 20; i++) {
                        row.store(block("SL", "v" + i));
                        registry.reload();
                    }
                    return null;
                }));
                for (int t = 0; t < workers - 1; t++) {
                    int worker = t;
                    tasks.add(pool.submit(() -> {
                        go.await();
                        for (int i = worker; i < registrations.size(); i += workers - 1) {
                            registrations.get(i).close();
                            registrations.get(i).close();
                        }
                        return null;
                    }));
                }
                go.countDown();
                for (Future<?> task : tasks) {
                    assertThatCode(task::get).doesNotThrowAnyException();
                }

                // Register one more, close it, and verify no notification leaks afterwards.
                ListenerRegistration probe = registry.onReload(c -> callsAfterClose.incrementAndGet());
                probe.close();
                row.store(block("SL", "final"));
                registry.reload();
                assertThat(callsAfterClose).hasValue(0);
                assertThat(registry.reloadListenerCount()).isZero();
            } finally {
                // No assertion here: it would replace the failure that brought us here. Every
                // task's Future was asserted above, so a task still running has failed already.
                pool.shutdown();
                if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
                    pool.shutdownNow();
                }
            }
        }

        @Test
        @DisplayName("closing a registration removes it from the registry's listener list on the first close")
        void closeRemovesRegistrationFromInternalLists() {
            try (LlmRegistry<Void> registry = LlmRegistry.builder()
                    .sources(ConfigSource.of("row#1", block("SL", "v1")))
                    .build()) {
                assertThat(registry.reloadListenerCount()).isZero();
                assertThat(registry.failureListenerCount()).isZero();

                ListenerRegistration r1 = registry.onReload(c -> { });
                ListenerRegistration r2 = registry.onReload(c -> { });
                assertThat(registry.reloadListenerCount()).isEqualTo(2);

                r1.close();
                assertThat(registry.reloadListenerCount()).isEqualTo(1);
                r1.close();
                assertThat(registry.reloadListenerCount()).isEqualTo(1);
                r2.close();
                assertThat(registry.reloadListenerCount()).isZero();

                ListenerRegistration f1 = registry.onReloadFailure(f -> { });
                ListenerRegistration f2 = registry.onReloadFailure(f -> { });
                assertThat(registry.failureListenerCount()).isEqualTo(2);

                f1.close();
                assertThat(registry.failureListenerCount()).isEqualTo(1);
                f1.close();
                assertThat(registry.failureListenerCount()).isEqualTo(1);
                f2.close();
                assertThat(registry.failureListenerCount()).isZero();
            }
        }
    }

    private static void awaitModel(LlmRegistry<Void> registry, String name, String modelName) {
        await().atMost(TIMEOUT)
                .until(() -> registry.names().contains(name)
                        && registry.get(name).config().modelName().equals(modelName));
    }
}
