# ADR-0070: Warn when an edit is overridden by a key rule, even if nothing is rebuilt

- **Status:** Accepted
- **Date:** 2026-12-23
- **Supersedes:** —
- **Amends:** [ADR-0069](0069-key-rules-are-declared-in-code-and-run-on-the-raw-block.md) — when the log lines of the key rules are written

## Context

ADR-0069 writes the log lines of the key rules when a block is built. A block that a reload
carries over writes nothing.

A review on 2026-12-23 found the case this leaves out. `force` records `FORCED` whether or not
the file sets the key. So when a file that was silent starts to set a different value, the parsed
configuration is the same, the effects are the same, and the bundle is carried over. Measured
with `force(false)` on `log-requests` and an edit that adds `log-requests = true`: `reload()`
returned empty, no listener ran, and nothing was logged. The same text at startup does log a
`WARN`.

Fixed constraints: a reload that changes nothing is not announced (ADR-0029); an effect never
carries a value, and a new value of an ignored key does not rebuild anything (ADR-0069).

## Forces

- **The person who edits the file is not the person who wrote the rule.** They save, nothing
  happens, and the rule is in code they may not know. The log line is the only thing that can
  tell them, and it is missing exactly when the edit happens while the application runs.
- **A line on every reload is noise.** A watched directory wakes the registry for unrelated
  files. The same `WARN` each time would teach the reader to ignore it.
- **The line number moves.** Two loads can find the same value on different lines, so comparing
  the text of the messages would repeat a warning after any edit above the key.

Alternatives considered and rejected:

- *Leave it and document it.* The manual would explain a silence that the library can end.
- *A different effect when the file disagrees with a forced value.* The effects take part in the
  diff, so the bundle would be rebuilt and `onReload` would announce a change, although nothing
  live is different.
- *Compare only which keys were overridden.* A second wrong value for the same key would be
  silent again, and whoever wrote it has the same question.

## Decision

1. **A load warns about a value that a rule overrides and that the last accepted load did not
   find there.** This holds for `ignore` and for `force`, whether the bundle is built or carried
   over.
2. **Two loads are compared by key and value, not by message.** The same value on another line is
   not new. A value that goes away and comes back is new.
3. **A bundle that is built writes all its lines**, as ADR-0069 says.
4. **Only an accepted load counts.** A rejected reload and a store that could not be written log
   nothing and are not remembered, so the next load compares with the one before them.
5. **Nothing else changes.** The bundle keeps its instance, `reload()` returns empty, and no
   listener runs.

## Consequences

- An edit that a rule overrides is always answered in the log, at startup and at run time.
- The registry remembers the overridden values of the last accepted load, to compare them. For
  `api-key` that is a secret the application does not use. It is held in memory only, like the
  key in `LlmConfig`, and the record that holds it leaves it out of its `toString()`.
- `reload()` can return empty and still have written a `WARN`. The return value reports what
  changed in the live configuration, and nothing did.
- Do not simplify this by logging from the bundle or only when a bundle is built: the case above
  has no new bundle.
