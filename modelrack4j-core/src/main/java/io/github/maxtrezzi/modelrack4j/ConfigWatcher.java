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

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_DELETE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;
import static java.nio.file.StandardWatchEventKinds.OVERFLOW;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Watches the configured files and calls back when they change.
 *
 * <p>The mechanism is the part that is easy to get wrong, and the choices here were measured
 * against a real {@link WatchService} rather than reasoned about (Task 0.8):
 *
 * <ul>
 *   <li><strong>Directories, not files.</strong> {@code WatchService} registers on
 *       directories. Each configured file contributes the directory that contains it, once
 *       per directory.
 *   <li><strong>The path itself, never its target.</strong> For a symlinked config the
 *       directory watched is the one holding the <em>link</em>. Registering on the resolved
 *       target's directory observes nothing at all when a Kubernetes ConfigMap swaps the
 *       link, because the swap creates a new directory rather than touching the old one.
 *   <li><strong>The directory is checked, because it does not report on itself.</strong> A
 *       registration follows the directory it was made on, not the path: when that directory is
 *       renamed away and another one takes its place, no event arrives and every later edit is
 *       missed. Once a second each path is resolved again and compared with what is registered
 *       (ADR-0073).
 *   <li><strong>Two filtering modes.</strong> A plain file's events are filtered by
 *       filename, which is what discards the three events of a temp-file-then-rename save.
 *       A symlinked file's are not filtered at all: no event in a ConfigMap swap is named
 *       after the config file, so a filename filter would discard every one of them and the
 *       watcher would silently never reload. The extra wakeups cost a parse and a diff, and
 *       an unchanged snapshot swaps nothing.
 *   <li><strong>Create and modify are the same event.</strong> An ordinary save may arrive
 *       as either, and which one varies between editors and between runs.
 *   <li><strong>Debounce.</strong> One logical write produces a burst of events — one to
 *       four, varying run to run. A quiet period collapses the burst into a single reload.
 * </ul>
 *
 * @implNote The callback runs on this watcher's own daemon thread, one call at a time. That
 *     is no longer what keeps reloads from overlapping — the registry can be reloaded by its
 *     application too, so it serialises reloads itself (ADR-0042). The callback must not
 *     throw; failures belong to the registry's failure listeners.
 */
final class ConfigWatcher implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ConfigWatcher.class);

    /** How often each watched path is compared with the directory registered for it. */
    private static final long DIRECTORY_CHECK_NANOS = Duration.ofSeconds(1).toNanos();

    /** How long {@link #close()} waits for the thread to finish an in-flight reload. */
    private static final long CLOSE_TIMEOUT_MILLIS = 5_000;

    private final WatchService service;
    private final long debounceNanos;
    private final Runnable onChange;
    private final Thread thread;
    private final List<WatchedDirectory> directories;

    private boolean pending;
    private long pendingSince;
    private long checkAt;

    private volatile boolean running = true;

    /**
     * Registers every directory and starts watching.
     *
     * @param configFiles the configured layers
     * @param debounce the quiet period a burst of events must clear before a reload
     * @param onChange run on the watcher thread once per debounced burst
     * @return a running watcher
     * @throws IOException if the watch service cannot be created or a directory cannot be
     *     registered
     */
    static ConfigWatcher start(List<Path> configFiles, Duration debounce, Runnable onChange)
            throws IOException {
        ConfigWatcher watcher = new ConfigWatcher(configFiles, debounce, onChange);
        watcher.thread.start();
        return watcher;
    }

    private ConfigWatcher(List<Path> configFiles, Duration debounce, Runnable onChange)
            throws IOException {
        this.debounceNanos = Objects.requireNonNull(debounce, "debounce").toNanos();
        this.onChange = Objects.requireNonNull(onChange, "onChange");
        this.service = FileSystems.getDefault().newWatchService();
        try {
            this.directories = group(configFiles);
            for (WatchedDirectory directory : directories) {
                register(directory, DirectoryIdentity.of(directory.path));
            }
        } catch (IOException | RuntimeException e) {
            closeService();
            throw e;
        }
        this.checkAt = System.nanoTime() + DIRECTORY_CHECK_NANOS;
        this.thread = new Thread(this::run, "modelrack4j-config-watcher");
        this.thread.setDaemon(true);
        // Without it, a thread that dies anyway reports only to System.err, which an
        // application usually does not read, and hot reload stops with nothing in its logs.
        this.thread.setUncaughtExceptionHandler((dead, cause) -> log.error(
                "modelrack4j config watcher stopped; configuration changes are no longer"
                        + " reloaded", cause));
    }

    /**
     * Groups the configured files by the directory that contains them, as it is written.
     *
     * @implNote Two spellings of one directory make two groups, and that is harmless: the
     *     watch service returns the same key for both, and {@link #consume(WatchKey)} asks every
     *     group holding that key. Grouping by the resolved directory instead would fix the
     *     groups at the start, while what a path resolves to can change afterwards.
     */
    private static List<WatchedDirectory> group(List<Path> configFiles) throws IOException {
        Map<Path, List<Path>> byDirectory = new LinkedHashMap<>();
        for (Path file : configFiles) {
            // toAbsolutePath, never toRealPath: resolving the configured path here is
            // exactly the mistake that makes a ConfigMap swap invisible.
            Path absolute = file.toAbsolutePath();
            Path parent = absolute.getParent();
            if (parent == null) {
                throw new IOException("Configuration file has no parent directory: " + file);
            }
            byDirectory.computeIfAbsent(parent, key -> new ArrayList<>()).add(absolute);
        }

        List<WatchedDirectory> watched = new ArrayList<>(byDirectory.size());
        byDirectory.forEach((directory, files) -> watched.add(
                new WatchedDirectory(directory, files)));
        return watched;
    }

    /**
     * Registers a directory and remembers which one it was.
     *
     * @param directory the directory to watch
     * @param identity what its path led to <em>before</em> this call. A directory replaced
     *     between the two is then remembered as the old one, so the next check registers again;
     *     reading the identity afterwards would remember the new one while watching the old
     */
    private void register(WatchedDirectory directory, DirectoryIdentity identity)
            throws IOException {
        directory.refreshMode();
        directory.key = identity.realPath().register(service, ENTRY_CREATE, ENTRY_MODIFY,
                ENTRY_DELETE);
        directory.registered = identity;
    }

    private void run() {
        try {
            while (running) {
                WatchKey key = awaitEvent();
                if (!running) {
                    return;
                }
                if (key != null) {
                    consume(key);
                }
                long now = System.nanoTime();
                reloadIfQuiet(now);
                checkDirectoriesIfDue(now);
            }
        } catch (ClosedWatchServiceException closed) {
            // Only close() closes the service, so this is the normal way out. Caught around
            // the whole loop because registering a directory throws it too: caught only where
            // the thread waits, a close during a check was logged as a watcher that had died.
        }
    }

    /**
     * Blocks until the next event, or until the earliest deadline, whichever comes first.
     * Returns {@code null} on a timeout.
     */
    private WatchKey awaitEvent() {
        try {
            return service.poll(waitMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // Neither restored nor obeyed, which is this class's choice to make because the
            // thread is its own: close() is what stops it, and never by interrupting. The flag
            // comes from application code that ran during a reload, and ending the thread for
            // it would stop hot reload. Restoring it would make every later wait throw.
            log.warn("modelrack4j config watcher was interrupted, probably by a listener or a"
                    + " handler that set the thread's interrupt flag; watching continues");
            return null;
        }
    }

    /** Millis until the earliest deadline. */
    private long waitMillis() {
        return waitMillis(System.nanoTime(), pending, pendingSince + debounceNanos, checkAt);
    }

    /**
     * Millis until the next directory check, or until the end of the debounce when one is
     * running and ends sooner.
     *
     * @implNote Deadlines come from {@link System#nanoTime()}, which wraps across
     *     {@link Long#MAX_VALUE} to {@link Long#MIN_VALUE}, so they must be compared by signed
     *     difference against {@code now} rather than with {@link Math#min(long, long)} on raw
     *     timestamps. Rounding up to milliseconds also avoids adding {@code 999_999} to
     *     {@code remaining}, which would overflow for a deadline near {@link Long#MAX_VALUE}
     *     nanoseconds away.
     */
    static long waitMillis(long now, boolean pending, long debounceDeadline, long checkAt) {
        long remaining = checkAt - now;
        if (pending) {
            remaining = Math.min(remaining, debounceDeadline - now);
        }
        if (remaining <= 0) {
            // Never return 0: poll(0) would spin.
            return 1;
        }
        long millis = remaining / 1_000_000L;
        if (remaining % 1_000_000L != 0) {
            millis++;
        }
        return millis;
    }

    private void consume(WatchKey key) {
        List<WatchedDirectory> watched = directories.stream()
                .filter(directory -> key.equals(directory.key))
                .toList();
        for (WatchEvent<?> event : key.pollEvents()) {
            if (event.kind() == OVERFLOW) {
                // Events were dropped. Assume the change was one of them rather than risk
                // missing an edit entirely.
                markPending();
            } else if (event.context() instanceof Path context) {
                String fileName = context.getFileName().toString();
                if (watched.stream().anyMatch(directory -> directory.accepts(fileName))) {
                    markPending();
                }
            }
        }
        if (!key.reset()) {
            // The directory is gone. The next check registers whatever takes its place.
            watched.forEach(directory -> directory.key = null);
        }
    }

    private void markPending() {
        // Trailing edge: each event pushes the deadline out, so a burst produces one
        // reload once the writer stops rather than one per event.
        pending = true;
        pendingSince = System.nanoTime();
    }

    private void reloadIfQuiet(long now) {
        if (!pending || now - (pendingSince + debounceNanos) < 0) {
            return;
        }
        pending = false;
        // A deployment can replace a plain file with a symlink between one reload and the
        // next, which changes how this directory's events must be filtered.
        directories.forEach(WatchedDirectory::refreshMode);
        try {
            onChange.run();
        } catch (RuntimeException | LinkageError | AssertionError e) {
            // The registry reports its own failures; reaching here means a bug in the
            // callback, and letting it out would silently stop all future reloads. The two
            // Errors are those application code raises during a reload — an assert, a class
            // missing from the classpath — in a custom-properties handler, a listener
            // function or a ConfigSource. A VirtualMachineError still ends the thread.
            log.error("modelrack4j reload callback threw; watching continues", e);
        }
    }

    /**
     * Compares each path with the directory registered for it, and registers again where the two
     * differ: the directory was deleted, renamed away and replaced, or is reached through a
     * symbolic link that now points elsewhere.
     */
    private void checkDirectoriesIfDue(long now) {
        if (now - checkAt < 0) {
            return;
        }
        for (WatchedDirectory directory : directories) {
            boolean wasRegistered = directory.key != null;
            try {
                DirectoryIdentity current = DirectoryIdentity.of(directory.path);
                if (wasRegistered && current.equals(directory.registered)) {
                    continue;
                }
                release(directory);
                register(directory, current);
                // Another directory in this place is a redeployment, not a no-op: the events
                // that would have announced the new content were delivered while nothing was
                // registered on it.
                markPending();
            } catch (IOException e) {
                if (wasRegistered) {
                    // Usually renamed away, with nothing in its place yet. Deleting it would
                    // have announced itself; this did not, so the reload that reports the
                    // missing file is asked for here, once.
                    release(directory);
                    markPending();
                }
                log.debug("modelrack4j cannot re-register {} yet: {}",
                        directory.path, e.toString());
            }
        }
        checkAt = now + DIRECTORY_CHECK_NANOS;
    }

    /** Gives up a registration, cancelling it unless another group shares it. */
    private void release(WatchedDirectory directory) {
        WatchKey key = directory.key;
        directory.key = null;
        if (key != null && directories.stream().noneMatch(other -> key.equals(other.key))) {
            key.cancel();
        }
    }

    /** Stops the watcher thread, waiting for any reload already in flight to finish. */
    @Override
    public void close() {
        running = false;
        closeService();   // unblocks poll() with ClosedWatchServiceException
        if (Thread.currentThread() == thread) {
            // A reload listener closed the registry it was called from. Joining here would
            // be this thread waiting for itself; the loop exits on `running` instead.
            //
            // This guard covers THIS thread only, and is not a general licence to close
            // from a listener. A listener running on another thread holds the registry's
            // reload lock, which this thread may be waiting for, so the join below then
            // runs to its timeout. The public rule is in LlmRegistry.onReload.
            return;
        }
        try {
            thread.join(CLOSE_TIMEOUT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void closeService() {
        try {
            service.close();
        } catch (IOException e) {
            log.debug("modelrack4j watch service did not close cleanly: {}", e.toString());
        }
    }

    /**
     * Which directory a path leads to at one moment.
     *
     * @param realPath the path with its symbolic links followed
     * @param fileKey the file system's own identifier for the directory, which is what tells a
     *     directory from another one created later under the same name. {@code null} where the
     *     file system has none, as on Windows; only a change of {@code realPath} is noticed there
     */
    private record DirectoryIdentity(Path realPath, Object fileKey) {

        static DirectoryIdentity of(Path directory) throws IOException {
            Path realPath = directory.toRealPath();
            return new DirectoryIdentity(realPath,
                    Files.readAttributes(realPath, BasicFileAttributes.class).fileKey());
        }
    }

    /**
     * One watched directory, the configured paths inside it, its registration, and how to
     * filter its events. Touched by the watcher thread only, once the constructor has returned.
     */
    private static final class WatchedDirectory {

        /** The directory as configured, never resolved: what it leads to can change. */
        private final Path path;
        private final List<Path> configuredPaths;

        /** The current registration, or null while the directory is missing. */
        private WatchKey key;

        /** What {@link #path} led to when {@link #key} was made. */
        private DirectoryIdentity registered;

        /** Filenames to accept; empty and unused when {@link #acceptAny} is set. */
        private Set<String> fileNames = Set.of();

        /** True when any configured path here is a symlink — see the class comment. */
        private boolean acceptAny;

        WatchedDirectory(Path path, List<Path> configuredPaths) {
            this.path = path;
            this.configuredPaths = List.copyOf(configuredPaths);
        }

        /** Re-decides the filtering mode from the paths as they are right now. */
        void refreshMode() {
            Set<String> names = new HashSet<>();
            boolean any = false;
            for (Path path : configuredPaths) {
                if (Files.isSymbolicLink(path)) {
                    any = true;
                } else {
                    names.add(path.getFileName().toString());
                }
            }
            this.fileNames = names;
            this.acceptAny = any;
        }

        boolean accepts(String fileName) {
            return acceptAny || fileNames.contains(fileName);
        }
    }
}
