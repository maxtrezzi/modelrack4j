# ADR-0073: Check that a watched path still leads to the registered directory

- **Status:** Accepted
- **Date:** 2026-12-23
- **Supersedes:** —
- **Amends:** [ADR-0013](0013-watch-directories-resolve-symlinks.md) — when a watched directory
  is registered again

## Context

[ADR-0013](0013-watch-directories-resolve-symlinks.md) watches the directories that hold the
configured files, and says *"Re-register when a watched directory is lost."* The watcher learned
that a directory was lost from its `WatchKey`: when the directory is deleted, `reset()` returns
`false`.

A registration belongs to the directory, not to the path it was made through. On Linux it follows
the inode. So when a directory is renamed away and another one takes its place, as in
`mv conf conf.old && mv conf.new conf`, the key stays valid, no event arrives, and the watcher
goes on watching `conf.old`. Every later edit under the configured path is missed, and nothing is
logged. The registry looks healthy and keeps serving the old configuration.

The same thing happens when a symbolic link on the way to the directory changes target:
`/srv/app/current/llm.conf`, where `current` moves from `releases/v1` to `releases/v2`. The
watcher resolved the directory once, at the start. This second case was documented as a limit;
the first was not.

## Forces

- **Both are ordinary deployments.** Replacing a directory and switching a `current` link are two
  common ways to publish a release. Hot reload that stops at the first deployment, in silence, is
  the failure [ADR-0024](0024-watch-the-symlink-s-directory-not-its-real-path.md) calls the worst
  shape available.
- **Documenting the limit was the alternative.** It costs nothing at run time. It also leaves the
  reader to find out from a model that no longer follows its file, because there is no error to
  search for.
- **Watching the parent directory as well** would turn a rename of `conf` into an event. It covers
  one level only: a rename or a link two levels up is missed again, so every ancestor up to the
  root would have to be registered, and most of them are busy directories the application may not
  be allowed to read.
- **Polling the files instead of watching them** would cover everything and give up the property
  [ADR-0002](0002-scope-to-langchain4j-llm-configuration.md) names as a differentiator. The gap is
  in what a path leads to, not in the contents of a directory, so only that needs polling.
- **An idle watcher used to sleep until a file changed.** A periodic check gives that up.

## Decision

**Once a second, resolve the directory of each configured path and compare it with the one that
was registered. Where they differ, register the new directory and ask for a reload.**

- A directory is identified by its real path **and** by `BasicFileAttributes.fileKey()`, which on
  Linux and macOS is the device and the inode. The real path alone does not change when a
  directory is replaced by another of the same name.
- The identity is read **before** registering. A directory replaced between the two steps is then
  remembered as the old one, and the next check corrects it. The other order would remember the
  new directory while watching the old one.
- Directories are grouped by the path **as configured**, not as resolved, because what a path
  leads to can change. Two spellings of one directory share one `WatchKey`, so an event is
  offered to every group that holds the key, and a key is cancelled only when no group holds it.
- When the path leads nowhere, the registration is given up and one reload is asked for. It fails
  and reports the missing file, as a deletion already did. It is asked for once, not at every
  check.
- The same check replaces the separate retry for deleted directories. There is one interval.

File changes still arrive as events, through the debounce. Nothing polls the files.

## Consequences

- A directory that is replaced, or a link that is switched, is picked up within about a second,
  plus the debounce. An edit to a file is as fast as before.
- **The watcher thread wakes up once a second, forever.** One check costs a `toRealPath()` and one
  read of attributes per directory: about 10 µs, measured on an AMD Ryzen 7 7840HS with ext4 on
  NVMe, Pop!_OS 24.04 and Temurin 25. One machine is not a benchmark, and a network file system
  costs more.
- **On Windows a replaced directory is not noticed.** `fileKey()` is `null` there, so only a change
  of the real path is seen. Read in the source of JDK 25 (`WindowsFileAttributes`), not run on
  Windows.
- **A configured file that is itself a link into another directory** still produces no event when
  the file it points at is edited in place. This check looks at directories, not at the targets of
  links to files. Measured: neither an edit of the target nor an edit through the link is an event
  in the link's directory.
- **Do not replace the identity with a comparison of paths.** It looks sufficient, and it reopens
  the first case, where the path never changes. Do not group by the resolved directory either: the
  groups would be fixed at the start, which is what made the second case invisible.
