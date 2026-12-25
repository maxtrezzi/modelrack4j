# ADR-0076: A block after a null starts from nothing

- **Status:** Accepted
- **Date:** 2026-12-25
- **Supersedes:** —
- **Amends:** —

## Context

In HOCON two blocks with the same name merge, and a `null` between them stops that: the second block takes
nothing from the first. So a higher layer can write a configuration again without the keys of the layers
below:

```hocon
llm.SL = null
llm.SL { provider = openai, api-key = ${OPENAI_API_KEY}, model-name = "gpt-6.1-terra" }
```

This was refused, with `No configuration setting found for key 'timeout'`, although `timeout` has a default.
The parser keeps a mark on the block, "take nothing from below", and the library puts its own defaults below
the block. They were dropped with the rest. A block that wrote every key with a default passed.

[ADR-0058](0058-null-does-not-remove-a-configuration.md) decided that null never removes a configuration,
and says nothing about a block that follows one. The question was put to the owner as
[D11](../tasks/open-decisions.md#d11--a-block-that-was-null-before).

## Forces

- **The text has one meaning in HOCON, and it is a useful one.** Changing the provider of a block leaves the
  old `base-url` or `temperature` behind, unless each of them is cleared by name.
- **Refusing it in clear words was the alternative.** ADR-0058 says that layers add and override. But here
  the configuration is there, and complete: nothing is removed. And the refusal could not be written well,
  because after the merge nothing public says that a `null` came before.
- **The defaults are not a layer.** They say what happens when a key is not written, so what stops the
  merge between layers has no reason to stop them.

## Decision

A block that follows a `null`, in the same file or in a higher layer, is a configuration like any other. It
has the keys written after the `null`, and the library's defaults for the rest.

`SnapshotLoader.withDefaults` builds a new object from the keys of the block before it puts the defaults
below. The mark belongs to the old object. The new one keeps its origin, because a message about a missing
key starts with it.

A `null` that is the last thing written stays refused, for a block and for the whole `llm` section
(ADR-0058).

## Consequences

- A higher layer can start a configuration again. Everything the lower layers said about it is gone, the
  `api-key` included, so the new block has to be complete.
- **The copy of the keys looks useless and is not.** `block.withFallback(defaults)` gives the same result
  for every block except this one, and a test covers it.
- A key rule still sees only the keys that are written (ADR-0069): the copy comes after the rules.
