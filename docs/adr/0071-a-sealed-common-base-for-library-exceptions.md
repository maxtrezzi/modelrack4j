# ADR-0071: A sealed common base for library exceptions

- **Status:** Accepted
- **Date:** 2026-12-23
- **Supersedes:** —
- **Amends:** [ADR-0053](0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md) — introduces a common sealed superclass while keeping `ConfigAccessException` and `ConfigValidationException` unrelated siblings

## Context

The library defines four unchecked exceptions: `ConfigValidationException`,
`ConfigAccessException`, `StaleLayerException` and `UnknownConfigurationException`. Each
extended `RuntimeException` directly.

[ADR-0053](0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md) separated
`ConfigAccessException` from `ConfigValidationException` so an application mapping failures onto
HTTP responses cannot confuse invalid configuration (`400`) with an unreachable medium (`500` or
`503`). That separation is load-bearing and must stay intact.

At the same time, callers that want a single catch-all boundary around library operations —
startup wrappers, CLI entry points, health endpoints, or structured error mappers — had to catch
four unrelated types or widen to `RuntimeException` (which also catches programming bugs such as
`NullPointerException` and provider invocation failures). With Java 17 as the language floor
([ADR-0019](0019-target-java-17.md)), a sealed base class makes the library's own exception
hierarchy explicit and closed.

Fixed constraints: `ConfigAccessException` and `ConfigValidationException` must remain disjoint
siblings (ADR-0053); provider call failures pass through untranslated and never wrap into a
library exception ([ADR-0033](0033-provider-exceptions-pass-through-untranslated.md)); the
language floor is Java 17 (ADR-0019).

## Forces

- **A catch-all boundary should match library failures without swallowing unrelated bugs.**
  Catching `RuntimeException` catches `NullPointerException`, `IllegalArgumentException` and
  provider errors alongside modelrack4j errors. A dedicated base lets callers distinguish
  modelrack4j failures from everything else.
- **Preserving ADR-0053's disjointness.** Making `ConfigAccessException` extend
  `ConfigValidationException` is forbidden by ADR-0053 because it silently restores the bug of
  answering `400` for an unreachable disk. A *common* superclass above both preserves disjointness:
  `catch (ConfigValidationException)` still never catches `ConfigAccessException`, and vice versa.
- **Sealed vs open base class.** An open `ModelrackException` allows external code to subclass it,
  breaking exhaustiveness for callers that dispatch over the four failure modes. A `sealed` base
  with package-private constructors fixes the closed set at compile time.
- **Excluded exceptions.** `UncheckedIOException` (thrown when a watched directory cannot be
  registered) is a JDK type and cannot extend `ModelrackException`; provider invocation errors are
  untranslated by ADR-0033. Both stay outside the hierarchy.

Alternatives considered and rejected:

- *Keep the four types flat under `RuntimeException`.* Leaves callers choosing between four-way
  multi-catch clauses everywhere or an over-broad `catch (RuntimeException)`.
- *Make `ModelrackException` non-sealed.* Foregoes compile-time exhaustiveness and implies third
  parties are meant to invent new library exception types.
- *Wrap `UncheckedIOException` in a new `ModelrackException` subtype.* Unnecessary breaking change
  to `build()`'s documented watch-registration failure contract; directory-watch setup is an I/O
  setup failure that callers already recognise as `UncheckedIOException`.

## Decision

1. **Add `public abstract sealed class ModelrackException extends RuntimeException`** in
   `io.github.maxtrezzi.modelrack4j`, permitting exactly:
   `ConfigAccessException`, `ConfigValidationException`, `StaleLayerException`, and
   `UnknownConfigurationException`.
2. **Keep `ModelrackException`'s constructors package-private** (`(String)` and
   `(String, Throwable)`) so only the permitted subclasses in the core package can instantiate it.
3. **Make all four library exceptions extend `ModelrackException`.** All existing public
   constructors, methods, and `final` modifiers on the four subclasses stay unchanged.
4. **Preserve ADR-0053 unchanged in substance:** `ConfigAccessException` and
   `ConfigValidationException` remain unrelated siblings beneath `ModelrackException`. Neither
   subclasses the other.

## Consequences

- Callers can catch `ModelrackException` for a clean library boundary without catching arbitrary
  `RuntimeException`s, and callers on Java 21+ can switch exhaustively over the four permitted
  subtypes without a `default` branch.
- Source- and binary-compatible for every caller catching any of the four concrete types or
  `RuntimeException`.
- Adding a fifth library exception in the future requires updating the `permits` list of
  `ModelrackException`, which is a visible API change for exhaustive pattern-matching callers —
  intentional, because a new failure mode is part of the public contract.
- **Do not make `ConfigAccessException` a subclass of `ConfigValidationException` (or vice
  versa).** The shared parent does not weaken ADR-0053's rule; dedicated tests pin both the
  sealed hierarchy and the sibling disjointness.
- **Do not wrap provider call exceptions in `ModelrackException`:** ADR-0033 remains in full force.
