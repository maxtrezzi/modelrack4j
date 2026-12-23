# ADR-0072: Reload listeners unsubscribe through a registration handle

- **Status:** Accepted
- **Date:** 2026-12-23
- **Supersedes:** —
- **Amends:** —

## Context

`LlmRegistry.onReload(Consumer<ReloadChange>)` and
`LlmRegistry.onReloadFailure(Consumer<ReloadFailure>)` are optional secondary hooks
([ADR-0009](0009-holder-api-primary-listeners-optional.md),
[ADR-0029](0029-reload-callbacks-are-quiet-contained-and-not-a-heartbeat.md)). Through `0.5.0`
both methods returned `void` and offered no way to unregister a listener.

For process-wide components that live as long as the registry, permanent registration is
sufficient. For shorter-lived components — per-tenant services, reloadable plugins, UI views, or
tests sharing a registry — a listener that cannot be removed leaks the component and its captured
state for the lifetime of the registry, and keeps firing after the component has shut down.

Fixed constraints: the library is pre-1.0 (`0.x`), where breaking changes are permitted in minor
releases with a documented migration; reload listeners are held in `CopyOnWriteArrayList` and run
on the thread that caused the reload while `reloadLock` is held; `LlmRegistry.close()` must not
be called from inside a listener, while unregistering a listener must be safe there.

## Forces

- **Registration handle (`ListenerRegistration`) vs `remove*(Consumer)` methods.**
  - `removeReloadListener(Consumer)` fails cleanly for lambdas and method references: in Java,
    two evaluations of `this::onChange` or `c -> ...` are not guaranteed to be `equals`-identical,
    so callers must store the `Consumer` reference separately just to remove it later.
  - Worse, if the same `Consumer` instance is registered twice, `List.remove(consumer)` removes
    whichever copy it finds first, and a duplicate remove call accidentally deletes the other
    registration.
  - A handle returned by `onReload` / `onReloadFailure` works identically with lambdas, method
    references and shared `Consumer` instances, fits Java's `try`-with-resources via
    `AutoCloseable`, and makes each registration an independent identity.
- **No checked exception on `close()`.** `AutoCloseable.close()` declares `throws Exception`,
  which forces every caller to write `try`/`catch` around unsubscription. Overriding `void close()`
  with no `throws` clause removes that ceremony while remaining an `AutoCloseable` (the same
  choice already made for `ChangeNotifier.close()`).
- **Compatibility cost.** Changing the return type of `onReload` and `onReloadFailure` from `void`
  to `ListenerRegistration` is source-compatible for every caller that ignores the return value
  (statements like `registry.onReload(c -> ...)` compile unchanged), and binary-breaking for
  bytecode compiled against `0.5.0` or earlier because the JVM method descriptor includes the
  return type. Pre-1.0 rules allow this in `0.6.0`.

Alternatives considered and rejected:

- *Add `removeReloadListener(Consumer)` and `removeReloadFailureListener(Consumer)`.* Fragile
  with lambdas/method references, ambiguous under duplicate registrations, and does not compose
  with `AutoCloseable` lifecycle management.
- *Keep `onReload` returning `void` and add `addReloadListener` returning a handle.* Splits one
  concept across two parallel method pairs and permanently doubles the listener API surface to
  avoid a pre-1.0 binary break.

## Decision

1. **Add public interface `ListenerRegistration extends AutoCloseable`** in
   `io.github.maxtrezzi.modelrack4j` with a single method `@Override void close()` declaring no
   checked exception.
2. **Change `LlmRegistry.onReload(Consumer<ReloadChange>)` and
   `LlmRegistry.onReloadFailure(Consumer<ReloadFailure>)` to return `ListenerRegistration`.**
3. **Wrap each registered listener in a unique internal entry** (identity equality) stored in the
   existing `CopyOnWriteArrayList`, guarded by an `AtomicBoolean`:
   - `close()` removes **only** that specific registration, even if the same `Consumer` instance
     was registered multiple times.
   - `close()` is idempotent: a second call is a no-op and never removes another registration.
   - `close()` is thread-safe and safe to call from inside a reload or failure callback without
     deadlocking or throwing `ConcurrentModificationException`.
   - Notification checks whether an entry has already been closed before invoking its listener, so
     a listener closing another registration during the same reload prevents that closed listener
     from running in that reload as well.

## Consequences

- Short-lived components can unregister listeners cleanly with `registration.close()` or
  `try`-with-resources, with no memory leak and no `Consumer` identity hazards.
- Existing source code that calls `registry.onReload(...)` or `registry.onReloadFailure(...)` as
  a statement compiles without changes. Code compiled against `0.5.0` or earlier must be
  recompiled against `0.6.0` (binary-breaking return-type change, documented in `CHANGELOG.md`).
- Contrast with `LlmRegistry.close()` stays explicit in the Javadoc and manual: closing a
  `ListenerRegistration` is safe inside a listener callback, whereas closing the `LlmRegistry`
  itself is still forbidden there.
- **Do not simplify the wrapper away to store `Consumer` directly in `CopyOnWriteArrayList` and
  call `list.remove(listener)`.** Doing so breaks duplicate-registration isolation and idempotency
  when the same `Consumer` instance is registered twice.
