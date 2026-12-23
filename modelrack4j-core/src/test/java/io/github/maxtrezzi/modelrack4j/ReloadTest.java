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

import io.github.maxtrezzi.modelrack4j.testing.RecordingLogs;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.event.Level;

/**
 * Hot reload: what the watcher sees, what the diff publishes, and what a rejected snapshot
 * leaves behind.
 *
 * <p>These tests drive a real {@link java.nio.file.WatchService} against real files, because
 * the behaviours that matter here — a save arriving as CREATE, a ConfigMap swap naming no
 * file the library knows about — are properties of the filesystem, not of the code. A mock
 * would assert the assumptions instead of testing them.
 */
class ReloadTest {

    /** Short enough to keep the suite quick, still ~25x the event burst one write makes. */
    private static final Duration DEBOUNCE = Duration.ofMillis(60);

    /**
     * For the one test that counts reloads across several writes. The watcher times the quiet
     * period from when it reads an event, so a stall longer than the debounce between two writes
     * is a real pause and the extra reload it causes is correct. At {@link #DEBOUNCE} a 60 ms
     * stall on a shared CI runner was enough: all ten failed CI runs up to 2026-10-04 were that
     * test, counting 2 or 3 reloads (P52).
     */
    private static final Duration BURST_DEBOUNCE = Duration.ofSeconds(1);

    /** Generous: a loaded CI runner is slow, and a too-tight bound is a flaky test. */
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /** Long enough for a reload that should not happen to have happened. */
    private static final Duration QUIET = Duration.ofMillis(400);

    /**
     * Bound for a reload callback, which is much tighter than {@link #TIMEOUT} on purpose: by
     * the time the registry shows the new model the listeners are one method call away on the
     * thread that just published, not a filesystem event away. Keeping the generous bound here
     * turns a callback that never comes into a ten-second wait per test instead of a fast
     * failure — measured at 76 s for this class against 6.6 s, with the call removed.
     */
    private static final Duration CALLBACK_TIMEOUT = Duration.ofSeconds(2);

    @TempDir
    Path dir;

    private final AtomicInteger reloads = new AtomicInteger();
    private final List<ReloadChange> changes = new CopyOnWriteArrayList<>();
    private final List<ReloadFailure> failures = new CopyOnWriteArrayList<>();
    private LlmRegistry<Void> registry;

    @AfterEach
    void closeRegistry() {
        if (registry != null) {
            registry.close();
        }
    }

    @Test
    @DisplayName("an edited block is rebuilt and reported as updated")
    void editedBlockIsRebuilt() throws IOException {
        Path file = write("app.conf", block("SL", "first"));
        watch(file);

        write("app.conf", block("SL", "second"));

        awaitModel("SL", "second");
        awaitReloads(1);
        assertThat(changes).hasSize(1);
        assertThat(changes.get(0).updated()).containsExactly("SL");
        assertThat(changes.get(0).added()).isEmpty();
        assertThat(changes.get(0).removed()).isEmpty();
    }

    @Test
    @DisplayName("a listener that fails an assertion stops neither the other listeners nor"
            + " the watcher")
    void aListenerThrowingAnErrorDoesNotStopTheWatcher() throws IOException {
        // The README promises that a listener which throws cannot break reloading. An Error
        // is the case that broke it: an assert in an application's listener ended the watcher
        // thread, so every later edit was ignored and only System.err said so.
        Path file = write("app.conf", block("SL", "first"));
        registry = LlmRegistry.builder()
                .configFiles(List.of(file))
                .watch(true)
                .debounce(DEBOUNCE)
                .build();
        // Registered before the counting listener, so that it would also stop that one.
        registry.onReload(change -> {
            throw new AssertionError("an assert in the application's own listener");
        });
        listen();

        write("app.conf", block("SL", "second"));
        awaitModel("SL", "second");
        awaitReloads(1);

        write("app.conf", block("SL", "third"));
        awaitModel("SL", "third");
        awaitReloads(2);
    }

    @Test
    @DisplayName("an Error raised while a reload is built leaves the watcher running")
    void anErrorDuringAReloadDoesNotStopTheWatcher() throws IOException {
        // A custom-properties handler, a listener function and a ConfigSource are all
        // application code that runs inside a reload, and an assert in any of them throws an
        // AssertionError the registry does not report. The watcher logs it and keeps going.
        Path file = write("app.conf", block("SL", "first"));
        try (LlmRegistry<String> watched = LlmRegistry.builder()
                .configFiles(List.of(file))
                .watch(true)
                .debounce(DEBOUNCE)
                .customPropertiesHandler(config -> {
                    if (config.modelName().equals("broken")) {
                        throw new AssertionError("an assert in the application's own handler");
                    }
                    return config.modelName();
                })
                .build()) {

            write("app.conf", block("SL", "broken"));
            // Nothing to wait on but time: the failed reload swaps nothing and calls nothing.
            await().during(QUIET).atMost(QUIET.plusSeconds(2))
                    .until(() -> watched.get("SL").config().modelName().equals("first"));

            write("app.conf", block("SL", "second"));
            await().atMost(TIMEOUT)
                    .until(() -> watched.get("SL").config().modelName().equals("second"));
        }
    }

    @Test
    @DisplayName("a burst of rapid writes produces exactly one reload")
    void rapidWritesCollapseIntoOneReload() throws IOException {
        Path file = write("app.conf", block("SL", "v0"));
        watch(BURST_DEBOUNCE, file);

        for (int i = 1; i <= 5; i++) {
            write("app.conf", block("SL", "v" + i));
        }

        awaitModel("SL", "v5");
        // The point of the debounce. Without it this is five reloads, four of which rebuild
        // a model object nobody ever sees.
        awaitReloads(1);
    }

    @Test
    @DisplayName("a save written through a temporary file and renamed is seen, once")
    void tempFileThenRenameIsSeen() throws IOException {
        Path file = write("app.conf", block("SL", "before"));
        watch(file);

        // How editors and deployment tools actually save: the config file's own event is
        // ENTRY_CREATE, and the temp file produces three events that must be discarded.
        Path temp = write("app.conf.tmp", block("SL", "after"));
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);

        awaitModel("SL", "after");
        awaitReloads(1);
    }

    @Test
    @DisplayName("a Kubernetes ConfigMap symlink swap is seen, though no event names the file")
    void configMapSymlinkSwapIsSeen() throws IOException {
        // The full three-level layout. A test that merely re-points a symlink with
        // delete-then-create does not reproduce this: the events, and the reason the
        // filename filter has to be off here, come from the atomic rename of ..data.
        Path mount = Files.createDirectory(dir.resolve("mount"));
        Path generation1 = Files.createDirectory(mount.resolve("..2026_08_23_gen1"));
        Files.writeString(generation1.resolve("app.conf"), block("SL", "gen1"),
                StandardCharsets.UTF_8);
        Files.createSymbolicLink(mount.resolve("..data"), generation1.getFileName());
        Path visible = mount.resolve("app.conf");
        Files.createSymbolicLink(visible, Path.of("..data", "app.conf"));

        watch(visible);
        assertThat(registry.get("SL").config().modelName()).isEqualTo("gen1");

        Path generation2 = Files.createDirectory(mount.resolve("..2026_08_23_gen2"));
        Files.writeString(generation2.resolve("app.conf"), block("SL", "gen2"),
                StandardCharsets.UTF_8);
        Path staged = mount.resolve("..data_tmp");
        Files.createSymbolicLink(staged, generation2.getFileName());
        Files.move(staged, mount.resolve("..data"), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);

        awaitModel("SL", "gen2");
    }

    @Test
    @DisplayName("a name added by a reload is available immediately")
    void addedNameBecomesAvailable() throws IOException {
        Path file = write("app.conf", block("SL", "m"));
        watch(file);

        write("app.conf", block("SL", "m") + "\n" + block("SH", "m"));

        await().atMost(TIMEOUT).until(() -> registry.names().contains("SH"));
        awaitReloads(1);
        assertThat(registry.get("SH").chatModel()).isNotNull();
        assertThat(changes.get(0).added()).containsExactly("SH");
        assertThat(changes.get(0).updated()).isEmpty();
    }

    @Test
    @DisplayName("a name removed by a reload is gone, and get() says so")
    void removedNameThrows() throws IOException {
        Path file = write("app.conf", block("SL", "m") + "\n" + block("SH", "m"));
        watch(file);

        write("app.conf", block("SL", "m"));

        await().atMost(TIMEOUT).until(() -> !registry.names().contains("SH"));
        awaitReloads(1);
        assertThatThrownBy(() -> registry.get("SH"))
                .isInstanceOf(UnknownConfigurationException.class);
        assertThat(changes.get(0).removed()).containsExactly("SH");
    }

    @Test
    @DisplayName("one invalid block swaps nothing and fires exactly one failure")
    void invalidBlockSwapsNothing() throws IOException {
        Path file = write("app.conf", block("SL", "good") + "\n" + block("SH", "good"));
        watch(file);
        LlmBundle<Void> liveBundle = registry.get("SL");

        // SL is edited correctly in the same save; ADR-0012 holds it back deliberately,
        // because half a snapshot matches no file the user ever wrote.
        write("app.conf", block("SL", "edited")
                + "\nllm { SH { provider = fake-local, api-key = \"k\" } }");

        await().atMost(TIMEOUT).until(() -> !failures.isEmpty());
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0).cause())
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("SH");
        assertThat(failures.get(0).sources())
                .extracting(ConfigSource::id)
                .containsExactly(file.toString());
        assertThat(reloads).hasValue(0);
        assertThat(registry.get("SL")).isSameAs(liveBundle);
        assertThat(registry.get("SL").config().modelName()).isEqualTo("good");
    }

    @Test
    @DisplayName("an unchanged block keeps its bundle instance across a reload")
    void unchangedBundlesAreCarriedOver() throws IOException {
        Path file = write("app.conf", block("SL", "m") + "\n" + block("SH", "m"));
        watch(file);
        LlmBundle<Void> beforeReload = registry.get("SL");

        write("app.conf", block("SL", "m") + "\n" + block("SH", "changed"));

        awaitModel("SH", "changed");
        // Not merely equal: the same object. Rebuilding an untouched block would replace a
        // live model instance for no reason, and the diff exists to prevent that.
        assertThat(registry.get("SL")).isSameAs(beforeReload);
    }

    @Test
    @DisplayName("rewriting the same content publishes nothing")
    void identicalContentPublishesNothing() throws IOException {
        Path file = write("app.conf", block("SL", "m"));
        watch(file);

        write("app.conf", block("SL", "m"));

        assertNothingHappens();
    }

    @Test
    @DisplayName("an unrelated file in a watched directory does not wake the registry")
    void unrelatedFileIsFilteredOut() throws IOException {
        Path file = write("app.conf", block("SL", "m"));
        watch(file);

        write("something-else.conf", block("SL", "other"));

        assertNothingHappens();
    }

    @Test
    @DisplayName("without watching, edits are ignored")
    void watchingOffIgnoresEdits() throws IOException {
        Path file = write("app.conf", block("SL", "m"));
        registry = LlmRegistry.builder().configFiles(List.of(file)).build();
        listen();

        write("app.conf", block("SL", "changed"));

        assertNothingHappens();
        assertThat(registry.get("SL").config().modelName()).isEqualTo("m");
    }

    @Test
    @DisplayName("close stops reloading")
    void closeStopsReloading() throws IOException {
        Path file = write("app.conf", block("SL", "m"));
        watch(file);
        registry.close();

        write("app.conf", block("SL", "changed"));

        assertNothingHappens();
        assertThat(registry.get("SL").config().modelName()).isEqualTo("m");
    }

    @Test
    @DisplayName("a watched directory that is deleted and recreated is picked up again")
    void lostDirectoryIsReregistered() throws IOException {
        Path nested = Files.createDirectory(dir.resolve("conf.d"));
        Path file = nested.resolve("app.conf");
        Files.writeString(file, block("SL", "before"), StandardCharsets.UTF_8);
        watch(file);

        Files.delete(file);
        Files.delete(nested);
        Files.createDirectory(nested);
        Files.writeString(file, block("SL", "middle"), StandardCharsets.UTF_8);
        awaitModel("SL", "middle");

        // That first reload proves nothing on its own: the deletion's own event is enough
        // to trigger it, and by the time the debounce expires the replacement file is
        // already there. The registration, however, died with the old directory — so this
        // second edit is only ever seen if the watcher re-registered on the new one.
        Files.writeString(file, block("SL", "after"), StandardCharsets.UTF_8);

        awaitModel("SL", "after");
    }

    @Test
    @DisplayName("a watched directory that stays absent past a retry is still picked up once"
            + " recreated")
    void lostDirectoryRetriesUntilRecreated() throws IOException {
        Path nested = Files.createDirectory(dir.resolve("absent-then-back"));
        Path file = nested.resolve("app.conf");
        Files.writeString(file, block("SL", "before"), StandardCharsets.UTF_8);
        watch(file);

        RecordingLogs.clear();
        try {
            Files.delete(file);
            Files.delete(nested);

            // Wait for at least one failed re-registration attempt while the directory is still
            // absent, exercising the retry-failure catch path without a fixed sleep.
            await().atMost(TIMEOUT).until(() -> RecordingLogs.of(ConfigWatcher.class).stream()
                    .anyMatch(line -> line.level() == Level.DEBUG
                            && line.text().contains("cannot re-register")
                            && line.text().contains(nested.toString())));

            // Stage the replacement directory with the updated file before moving it into place
            // so re-registration sees the completed file rather than an empty directory.
            Path staged = Files.createDirectory(dir.resolve("absent-then-back-staged"));
            Files.writeString(staged.resolve("app.conf"), block("SL", "after"),
                    StandardCharsets.UTF_8);
            Files.move(staged, nested, StandardCopyOption.ATOMIC_MOVE);

            awaitModel("SL", "after");
            awaitReloads(1);

            // A subsequent edit confirms the re-registered WatchKey is actively watching.
            Files.writeString(file, block("SL", "after-edit"), StandardCharsets.UTF_8);
            awaitModel("SL", "after-edit");
            awaitReloads(2);
        } finally {
            RecordingLogs.clear();
        }
    }

    @Test
    @DisplayName("a watched directory renamed away and replaced is picked up again")
    void replacedDirectoryIsReregistered() throws IOException {
        // No event announces this. The registration follows the directory that was renamed, so
        // without the periodic check nothing under the configured path is ever seen again.
        Path nested = Files.createDirectory(dir.resolve("conf.d"));
        Path file = nested.resolve("app.conf");
        Files.writeString(file, block("SL", "before"), StandardCharsets.UTF_8);
        watch(file);

        Files.move(nested, dir.resolve("conf.d.old"));
        Files.createDirectory(nested);
        Files.writeString(file, block("SL", "replaced"), StandardCharsets.UTF_8);
        awaitModel("SL", "replaced");

        // The check itself asks for a reload, so only a second edit proves that the new
        // directory is watched.
        Files.writeString(file, block("SL", "edited"), StandardCharsets.UTF_8);
        awaitModel("SL", "edited");

        // The directory that was renamed away is no longer this registry's business.
        reloads.set(0);
        Files.writeString(dir.resolve("conf.d.old").resolve("app.conf"),
                block("SL", "stale"), StandardCharsets.UTF_8);
        assertNothingHappens();
    }

    @Test
    @DisplayName("a watched directory renamed away is reported once, and seen when it returns")
    void directoryRenamedAwayIsReportedOnce() throws IOException {
        Path nested = Files.createDirectory(dir.resolve("conf.d"));
        Path away = dir.resolve("conf.d.away");
        Path file = nested.resolve("app.conf");
        Files.writeString(file, block("SL", "before"), StandardCharsets.UTF_8);
        watch(file);

        Files.move(nested, away);
        await().atMost(TIMEOUT).until(() -> !failures.isEmpty());

        // Longer than one check, so a failure repeated at every check would show here.
        await().pollDelay(Duration.ofMillis(1_500)).atMost(TIMEOUT).until(() -> true);
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0).cause()).isInstanceOf(ConfigAccessException.class);
        assertThat(registry.get("SL").config().modelName()).isEqualTo("before");

        Files.writeString(away.resolve("app.conf"), block("SL", "back"), StandardCharsets.UTF_8);
        Files.move(away, nested);
        awaitModel("SL", "back");
    }

    @Test
    @DisplayName("a symbolic link on the way to the directory is followed when it is swapped")
    void swappedParentLinkIsSeen() throws IOException {
        // The /srv/app/current -> releases/v1 layout, with the configuration inside the release.
        Path v1 = Files.createDirectories(dir.resolve("releases/v1/conf"));
        Path v2 = Files.createDirectories(dir.resolve("releases/v2/conf"));
        Files.writeString(v1.resolve("app.conf"), block("SL", "v1"), StandardCharsets.UTF_8);
        Files.writeString(v2.resolve("app.conf"), block("SL", "v2"), StandardCharsets.UTF_8);
        Path current = Files.createSymbolicLink(dir.resolve("current"), v1.getParent());
        watch(current.resolve("conf/app.conf"));

        Path staged = Files.createSymbolicLink(dir.resolve("current.tmp"), v2.getParent());
        Files.move(staged, current, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        awaitModel("SL", "v2");

        Files.writeString(v2.resolve("app.conf"), block("SL", "v2-edited"),
                StandardCharsets.UTF_8);
        awaitModel("SL", "v2-edited");
    }

    @Test
    @DisplayName("one directory reached by two paths is watched for both, and for one alone")
    void oneDirectoryReachedByTwoPathsIsWatchedForBoth() throws IOException {
        Path shared = Files.createDirectory(dir.resolve("shared"));
        Path other = Files.createDirectory(dir.resolve("other"));
        Path direct = shared.resolve("base.conf");
        Files.writeString(direct, block("SL", "sl-1"), StandardCharsets.UTF_8);
        Files.writeString(shared.resolve("extra.conf"), block("SH", "sh-1"),
                StandardCharsets.UTF_8);
        Files.writeString(other.resolve("extra.conf"), block("SH", "sh-other"),
                StandardCharsets.UTF_8);
        Path link = Files.createSymbolicLink(dir.resolve("link"), shared);
        watch(direct, link.resolve("extra.conf"));

        // The watch service hands out one key for the directory, however it was reached.
        Files.writeString(direct, block("SL", "sl-2"), StandardCharsets.UTF_8);
        awaitModel("SL", "sl-2");
        Files.writeString(shared.resolve("extra.conf"), block("SH", "sh-2"),
                StandardCharsets.UTF_8);
        awaitModel("SH", "sh-2");

        // When one of the two paths moves elsewhere, the other keeps the registration.
        Path staged = Files.createSymbolicLink(dir.resolve("link.tmp"), other);
        Files.move(staged, link, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        awaitModel("SH", "sh-other");
        Files.writeString(direct, block("SL", "sl-3"), StandardCharsets.UTF_8);
        awaitModel("SL", "sl-3");
        Files.writeString(other.resolve("extra.conf"), block("SH", "sh-3"),
                StandardCharsets.UTF_8);
        awaitModel("SH", "sh-3");
    }

    @Test
    @DisplayName("a listener that sets the thread's interrupt flag does not stop the watcher")
    void aListenerInterruptingTheThreadDoesNotStopTheWatcher() throws IOException {
        Path file = write("app.conf", block("SL", "one"));
        watch(file);
        registry.onReload(change -> Thread.currentThread().interrupt());

        RecordingLogs.clear();
        try {
            write("app.conf", block("SL", "two"));
            awaitModel("SL", "two");
            await().atMost(TIMEOUT).until(() -> RecordingLogs.of(ConfigWatcher.class).stream()
                    .anyMatch(line -> line.level() == Level.WARN
                            && line.text().contains("was interrupted")
                            && line.text().contains("watching continues")));

            write("app.conf", block("SL", "three"));
            awaitModel("SL", "three");
        } finally {
            RecordingLogs.clear();
        }
    }

    @Test
    @DisplayName("closing while a directory is being registered again is not logged as a failure")
    void closingDuringARegistrationIsNotAnError() throws Exception {
        // The registration has to run after the watch service is closed, on the thread that is
        // still in its loop. Both callbacks run on that thread, so the order is fixed: the first
        // outlasts the check interval and replaces the directory, the second closes, and the
        // check that follows it in the same turn finds a directory it has to register.
        Path nested = Files.createDirectory(dir.resolve("conf.d"));
        Path file = nested.resolve("app.conf");
        Files.writeString(file, "a = 1", StandardCharsets.UTF_8);
        AtomicReference<ConfigWatcher> watcher = new AtomicReference<>();
        AtomicReference<Thread> thread = new AtomicReference<>();
        AtomicReference<Exception> broken = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch closed = new CountDownLatch(1);

        RecordingLogs.clear();
        try {
            watcher.set(ConfigWatcher.start(List.of(file), Duration.ofNanos(1), () -> {
                try {
                    if (calls.incrementAndGet() == 1) {
                        Thread.sleep(1_100);
                        Files.writeString(file, "a = 3", StandardCharsets.UTF_8);
                        Files.move(nested, dir.resolve("conf.d.old"));
                        Files.createDirectory(nested);
                    } else {
                        thread.set(Thread.currentThread());
                        watcher.get().close();
                        closed.countDown();
                    }
                } catch (IOException | InterruptedException e) {
                    broken.set(e);
                }
            }));
            Files.writeString(file, "a = 2", StandardCharsets.UTF_8);

            assertThat(closed.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();
            thread.get().join(TIMEOUT.toMillis());
            assertThat(thread.get().isAlive()).isFalse();
            assertThat(broken).hasValue(null);
            assertThat(RecordingLogs.of(ConfigWatcher.class))
                    .noneMatch(line -> line.level() == Level.ERROR);
        } finally {
            watcher.get().close();
            RecordingLogs.clear();
        }
    }

    @Test
    @DisplayName("a listener that throws neither breaks the reload nor stops later ones")
    void throwingListenerIsContained() throws IOException {
        Path file = write("app.conf", block("SL", "one"));
        watch(file);
        registry.onReload(change -> {
            throw new IllegalStateException("listener is broken");
        });

        write("app.conf", block("SL", "two"));
        awaitModel("SL", "two");

        write("app.conf", block("SL", "three"));
        awaitModel("SL", "three");
        awaitReloads(2);
    }

    @Test
    @DisplayName("a listener may close the registry it was called from")
    void listenerCanCloseTheRegistry() throws IOException {
        Path file = write("app.conf", block("SL", "one"));
        watch(file);
        AtomicLong closeMillis = new AtomicLong(-1);
        registry.onReload(change -> {
            long start = System.nanoTime();
            registry.close();
            closeMillis.set((System.nanoTime() - start) / 1_000_000);
        });

        write("app.conf", block("SL", "two"));

        await().atMost(TIMEOUT).until(() -> closeMillis.get() >= 0);
        // Closing from inside a listener is the watcher thread asking to join itself. It
        // has to return at once rather than sit out the join timeout.
        assertThat(closeMillis.get()).isLessThan(1_000);
        assertThat(registry.get("SL").config().modelName()).isEqualTo("two");

        write("app.conf", block("SL", "three"));
        await().during(QUIET).atMost(QUIET.plusSeconds(2)).until(() -> reloads.get() == 1);
    }

    @Test
    @DisplayName("get() during a reload returns a whole bundle, never a torn one")
    void getIsSafeDuringReload() throws Exception {
        Path file = write("app.conf", block("SL", "m0"));
        watch(file);

        int readers = 4;
        CountDownLatch ready = new CountDownLatch(readers);
        CountDownLatch stop = new CountDownLatch(1);
        AtomicInteger reads = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(readers);
        List<Future<?>> reading = new ArrayList<>(readers);
        try {
            for (int i = 0; i < readers; i++) {
                reading.add(pool.submit(() -> {
                    ready.countDown();
                    while (stop.getCount() > 0) {
                        LlmBundle<Void> bundle = registry.get("SL");
                        // The bundle and the config it reports must belong together: a
                        // reader must never see a name bound to another block's model.
                        assertThat(bundle.config().name()).isEqualTo("SL");
                        assertThat(bundle.config().modelName()).startsWith("m");
                        assertThat(bundle.chatModel()).isNotNull();
                        reads.incrementAndGet();
                    }
                    return null;
                }));
            }
            assertThat(ready.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            for (int i = 1; i <= 10; i++) {
                write("app.conf", block("SL", "m" + i));
                awaitModel("SL", "m" + i);
            }
        } finally {
            stop.countDown();
            pool.shutdown();
            if (!pool.awaitTermination(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                pool.shutdownNow();
            }
        }
        // A reader that saw a torn bundle threw into its Future and nowhere else: three of
        // the four would carry on, `reads` would still be large, and the test would pass
        // having detected exactly what it exists to detect. The Futures are the assertion.
        for (Future<?> reader : reading) {
            assertThatCode(reader::get).doesNotThrowAnyException();
        }
        assertThat(reads).hasValueGreaterThan(0);
    }

    @Test
    @DisplayName("a non-positive debounce is rejected at build time")
    void debounceMustBePositive() {
        assertThatThrownBy(() -> LlmRegistry.builder().debounce(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive");
    }

    private void watch(Path... files) {
        watch(DEBOUNCE, files);
    }

    private void watch(Duration debounce, Path... files) {
        registry = LlmRegistry.builder()
                .configFiles(List.of(files))
                .watch(true)
                .debounce(debounce)
                .build();
        listen();
    }

    private void listen() {
        registry.onReload(change -> {
            changes.add(change);
            reloads.incrementAndGet();
        });
        registry.onReloadFailure(failures::add);
    }

    @Test
    @DisplayName("a snapshot holds one generation still, and a reload does not move it")
    void snapshotIsImmuneToReload() throws IOException {
        Path file = write("llm.conf", twoBlocks("gen-1"));
        watch(file);

        LlmSnapshot<Void> held = registry.snapshot();
        assertThat(held.get("SL").config().modelName()).isEqualTo("gen-1");

        Files.writeString(file, twoBlocks("gen-2"), StandardCharsets.UTF_8);
        awaitModel("SL", "gen-2");

        // The registry has moved on; the snapshot has not, and both of its names agree.
        assertThat(registry.get("SL").config().modelName()).isEqualTo("gen-2");
        assertThat(held.get("SL").config().modelName()).isEqualTo("gen-1");
        assertThat(held.get("SH").config().modelName()).isEqualTo("gen-1");
    }

    @Test
    @DisplayName("every name in a snapshot comes from the same generation")
    void snapshotIsInternallyConsistent() throws IOException {
        Path file = write("llm.conf", twoBlocks("gen-1"));
        watch(file);

        // The guarantee is structural, not statistical: a snapshot is exactly one volatile
        // read, so either every lookup from it agrees or the mechanism itself is broken.
        // One probe per generation is therefore enough — this is a regression pin, not the
        // stress harness that found the defect in get() in the first place. A high iteration
        // count here bought nothing but CPU load on a shared CI runner, which is what made a
        // neighbouring debounce-timing test flaky.
        for (int generation = 2; generation <= 6; generation++) {
            Files.writeString(file, twoBlocks("gen-" + generation), StandardCharsets.UTF_8);
            awaitModel("SL", "gen-" + generation);
            LlmSnapshot<Void> snapshot = registry.snapshot();
            assertThat(snapshot.get("SL").config().modelName())
                    .isEqualTo(snapshot.get("SH").config().modelName());
        }
    }

    @Test
    @DisplayName("a snapshot keeps a name that a later reload removed")
    void snapshotKeepsRemovedName() throws IOException {
        Path file = write("llm.conf", twoBlocks("gen-1"));
        watch(file);

        LlmSnapshot<Void> held = registry.snapshot();
        assertThat(held.names()).containsExactlyInAnyOrder("SL", "SH");
        assertThat(held.contains("SH")).isTrue();

        Files.writeString(file, block("SL", "gen-2"), StandardCharsets.UTF_8);
        awaitModel("SL", "gen-2");

        assertThatThrownBy(() -> registry.get("SH")).isInstanceOf(UnknownConfigurationException.class);
        assertThat(held.get("SH").config().modelName()).isEqualTo("gen-1");
    }

    @Test
    @DisplayName("an unknown name throws from a snapshot as it does from the registry")
    void snapshotRejectsUnknownName() throws IOException {
        watch(write("llm.conf", twoBlocks("gen-1")));

        LlmSnapshot<Void> snapshot = registry.snapshot();
        assertThat(snapshot.contains("CR")).isFalse();
        assertThatThrownBy(() -> snapshot.get("CR"))
                .isInstanceOf(UnknownConfigurationException.class)
                .hasMessageContaining("CR");
    }

    private static String twoBlocks(String modelName) {
        return "llm { SL { provider = fake-local, api-key = \"k\", model-name = \"" + modelName
                + "\" }\n      SH { provider = fake-local, api-key = \"k\", model-name = \""
                + modelName + "\" } }";
    }

    private void awaitModel(String name, String modelName) {
        await().atMost(TIMEOUT)
                .until(() -> registry.names().contains(name)
                        && registry.get(name).config().modelName().equals(modelName));
    }

    /**
     * Waits for {@code expected} reload callbacks, then pins the count at that number.
     *
     * <p>A reload publishes the new snapshot <em>before</em> it calls the listeners, so a
     * model read through {@code get()} can arrive before the callback announcing it. Waiting
     * on the registry and then reading a counter the listener writes is therefore a race,
     * however wide the gap between the two looks. A probe with a listener that sleeps shows
     * the window directly: {@code get()} reports the new model name while the count is still
     * zero.
     */
    private void awaitReloads(int expected) {
        await().pollDelay(Duration.ZERO).atMost(CALLBACK_TIMEOUT)
                .until(() -> reloads.get() >= expected);
        assertThat(reloads).hasValue(expected);
    }

    /** Asserts that no callback of either kind arrives, and keeps not arriving. */
    private void assertNothingHappens() {
        await().during(QUIET).atMost(QUIET.plusSeconds(2))
                .until(() -> reloads.get() == 0 && failures.isEmpty());
    }

    private Path write(String fileName, String hocon) throws IOException {
        Path file = dir.resolve(fileName);
        Files.writeString(file, hocon, StandardCharsets.UTF_8);
        return file;
    }

    private static String block(String name, String modelName) {
        return "llm { " + name + " { provider = fake-local, api-key = \"k\""
                + ", model-name = \"" + modelName + "\" } }";
    }
}
