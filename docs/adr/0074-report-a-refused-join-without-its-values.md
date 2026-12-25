# ADR-0074: Report a refused join without its values

- **Status:** Accepted — its scope widened by ADR-0075
- **Date:** 2026-12-25
- **Supersedes:** —
- **Amends:** —

## Context

HOCON joins values written side by side: two blocks merge, two lists become one, two words become a
string. A block or a list beside anything else cannot be joined, and Typesafe Config refuses it with
`ConfigException.WrongType`. Its message holds both values, written out in full.

Typesafe Config `1.4.10` ([P72](../tasks/post-v1.md#p72--typesafe-config-1410)) refuses this for a stray
`;` or a word, which `1.4.9` dropped in silence. So one character after a block,
`SL = { api-key = "..." };`, now gives a message that contains the block, key included. When a
`${VAR}` stands beside the block, the refusal comes only while substitutions are resolved, and by then
the block holds the credential and no longer `${VAR}`.

This library wraps the parser's exceptions: their message goes into a `ConfigValidationException`, and
the exception itself becomes the cause. A rejected reload logs both at `WARN`.

[ADR-0047](0047-redact-the-credential-from-llmconfig-tostring.md) already decided that a credential in a
log is the worse mistake, for the library's own `toString()`. Here the text comes from the parser.

## Forces

- **The parser's messages are the useful part of a failure.** They name the file, the line and the
  problem, and hiding all of them would hide the help.
- **This one can be replaced without loss.** What a reader needs is the place and the kind of mistake.
  The exception carries the place in `origin()`, and the kind is always the same.
- **Removing the known values from the message was the alternative.** It means knowing which strings are
  secret. At this point there are no keys, only text that did not parse, and a value in
  `custom-properties` can be a credential too (ADR-0055).
- **Keeping the exception as the cause undoes the work.** A logger prints the message of every cause, and
  so does `printStackTrace()`. What is lost without it is a stack trace inside the parser, which helps
  nobody correct a file.
- **The same type also reports a layer whose root is a list.** That message names two types and no value,
  and it is the right one for that mistake.

## Decision

`ConfigLoader` catches `ConfigException.WrongType` before `ConfigException`, both where it parses a
layer and where it resolves the merged result, and throws a `ConfigValidationException` that:

1. names the place, from `origin()`, and says in this library's words what was refused and what to look
   for;
2. contains no value, and says so, with the reason;
3. **has no cause.**

The one exception is the message for a layer whose root is not a block, which is passed on as it is. The
code recognises *that* message and hides every other. The other way round, a message upstream rewords
would be printed.

## Consequences

- A stray character after a block is reported with its file and line, and the block stays out of the
  exception and of the log.
- **`getCause()` is null for this refusal**, unlike for the other parse failures. A test prints the
  whole stack trace and looks for the key, so putting the cause back fails.
- The place is where the block **starts**, because that is what the parser records. In a long block the
  stray text is further down, and the message says to look beside the brackets.
- **On every bump of Typesafe Config, read which exceptions carry a value.** The tests cover the forms
  known today; a new one is not caught by anything.
- This is about one exception type. It is not a promise that no message of the parser ever repeats a
  piece of the text it could not read.
