# ADR-0075: Say what the parser refused in our own words

- **Status:** Accepted
- **Date:** 2026-12-25
- **Supersedes:** —
- **Amends:** ADR-0074

## Context

[ADR-0074](0074-report-a-refused-join-without-its-values.md) replaced one message of Typesafe Config,
because it wrote out two values in full. It ended by saying that it covered one exception type, and
promised nothing about the others.

The others quote what they could not read. That is a good habit for a parser and a bad one for this file,
where the text next to a mistake can be a credential. The parser cannot say which part of a text it could
not read is one, and neither can this library: nothing was parsed, so there are no keys and no values yet.

The parser's exception reaches the application as the message and as the cause of a
`ConfigValidationException`, and a rejected reload logs both.

## Forces

- **Hiding the messages one by one does not end.** Typesafe Config `1.4.10` quotes the text in many
  places: after a key, after a block, in a list, in JSON, in a path, in an `include`. A list of messages to
  hide is right on the day it is written.
- **Hiding all of them without a replacement is worse than it looks.** A mistake in the syntax is what a
  person who edits a file meets most often, and "line 5 cannot be read" does not help them.
- **A list of messages that are safe to print was the closest alternative.** Many hold only punctuation:
  `Expecting close brace } or a comma, got end of file`. But a pattern that accepts those and nothing else
  has to describe every token of the parser, and the text it lets through is hard to read:
  `got 'newline' (JSON does not allow unescaped newline in quoted strings, use a backslash escape) (if you
  intended 'newline' (JSON does not allow…`.
- **One message has to keep the text.** A `${VAR}` that is not set can be corrected only by a reader who is
  told the name.

## Decision

`ParserRefusal` describes every `ConfigException` that `ConfigLoader` gets while it parses a layer or
resolves the merged result, except the two below. It gives:

1. **the place**, from `origin()`;
2. **the kind of mistake, in a sentence of this library.** Fixed words of the parser's message select the
   sentence, and nothing of that message is passed on. A message that matches nothing gets a general
   sentence;
3. **a last sentence that says the text is not shown, and why.**

The `ConfigValidationException` has no cause, as in ADR-0074. The message for a layer whose root is a list,
which ADR-0074 passed on, now has its own sentence too.

The two exceptions:

- **`UnresolvedSubstitution`** is passed on, with the exception as the cause. It holds the names inside
  `${ }`, and they are what the reader has to look for.
- **`IO`** is about a file that cannot be reached, holds its path, and becomes a `ConfigAccessException`
  (ADR-0053).

## Consequences

- **No refusal of the parser repeats the text, whatever upstream does.** A reworded message costs a
  specific sentence and prints nothing. `ParserRefusalTest` has a case for each sentence, so a bump of
  Typesafe Config that rewords one fails there.
- **`getCause()` is null for every text that cannot be read**, where it was the parser's exception.
- **The reader loses the word the parser stopped at**, and gets the line. The parser stops where it can no
  longer go on, which for a missing `=` is the line after, so that sentence says "or just above it".
- **A name inside `${ }` is printed.** It is meant to be the name of a variable or of a key.
- Do not pass a message on again because it looks harmless. Whether it is depends on the text of the file
  and on the next version of the parser.
- This is about text that was not parsed. The messages about a key that was, such as `llm.SL.timeout`, still
  show the value where they did.
