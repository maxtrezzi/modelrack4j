# ADR-0069: Key rules are declared in code and run on the raw block, before the defaults

- **Status:** Accepted — when the log lines are written amended by [ADR-0070](0070-warn-when-an-edit-is-overridden-even-if-nothing-is-rebuilt.md)
- **Date:** 2026-12-21
- **Supersedes:** —
- **Amends:** [ADR-0006](0006-named-configurations-with-per-name-diffing.md) — the per-name diff also compares the effects of the key rules

## Context

An application sometimes needs to say what its configuration files may not contain, or what
to use when they are silent. Two cases are known. A model may reject a `temperature` other than
its default: the error arrives at the first request, although the file that sets it is loaded
at startup. An application may need request logging off, whatever a file says, because the
requests hold personal data.

Today the library offers no way to express either. Every value comes from a file, and a value
is accepted or refused only by the library's own validation and by the provider factory. The
one place where an application sees a configuration is the custom properties handler, and that
handler receives the finished `LlmConfig`. It cannot tell a value the file wrote from a value
the library filled in as a default, so it cannot tell whether a key was set.

Fixed constraints: a per-name diff on record equality decides which bundles are rebuilt
(ADR-0006); an unknown key is an error derived from the parse (ADR-0056); a factory decides
whether a block may or must set a key (ADR-0062); `LlmConfig.toString()` hides the API key
(ADR-0047).

## Forces

- **The rule needs to know what the file wrote.** `DEFAULT` means "when the file is silent"
  and `REJECT` means "the file must not say it". Both need the raw text of the block. After the
  library's defaults are merged in, a key the file never wrote looks the same as one it did.
  So the rules run before the defaults.
- **A rule protects the application from its file, so the file cannot declare it.** If the
  rules were in the file, a file could disable its own protection. The rules are code.
- **A rule changes what the file says, not what the library accepts.** A forced value goes
  through the same validation as a written value. A rule cannot make an invalid `temperature`
  valid.
- **The errors and the warnings are uniform only if the library writes them.** Each application
  writing its own check would produce its own messages, could not report what it changed, and
  could not detect a rule that can never fire.

Alternatives considered and rejected:

- *Rules in the configuration file.* The file would govern its own protection (see above).
- *A hook on `LlmConfig` after parsing.* It cannot tell a written key from a default, so
  `DEFAULT` and `REJECT` are impossible there.
- *A generic function on the raw `Config`.* It has the information, but leaves every error,
  warning and effect to the application, and cannot check for rules that never fire.
- *A built-in list of models that reject a `temperature`.* It goes out of date with each new
  model, and the library would be asked to know models it does not test.
- *Most specific rule wins, like CSS.* It is implicit: the reader must know the scale of
  specificity, and two rules at one level still need a tie-break. Declaration order is explicit.
- *Scopes that combine a provider and a model name.* There is no concrete need in the first
  version. A combined scope can be added later without breaking the existing ones.

## Decision

1. **Rules are declared in Java.** A `KeyPolicy` is an ordered list of rules, built with
   `KeyPolicy.builder()` and passed to `LlmRegistry.Builder.keyPolicy(KeyPolicy)`. The default
   is `KeyPolicy.none()`, and with it the behaviour is unchanged. A configuration file cannot
   declare, change or remove a rule.

2. **A rule has three parts.** A `ConfigKey<V>` names the key, with its Java type: `temperature`
   (`Double`), `timeout` (`Duration`), `log-requests`, `log-responses`, `streaming` and
   `moderation.enabled` (`Boolean`), `base-url` and `api-key` (`String`), and `memory`. A
   `KeyRule<V>` is one of four actions: `reject()`, `ignore()`, `force(V)` or `defaultTo(V)`.
   A `BlockScope` says which blocks the rule applies to: `allBlocks()`, `provider(String)`,
   `blockName(String)` or `modelName(String glob)`. The glob supports `*` only. It matches the
   `model-name` text of the raw block, and a block without `model-name` does not match.

3. **Keys a rule may not touch.** `provider` and `model-name` decide the scope, so a rule on
   them would be circular. `description` changes nothing in the model. `custom-properties`
   belongs to the application through `CustomPropertiesHandler`. `memory` accepts all four
   actions. Its value is a `MemoryConfig`, and a `force` replaces the file's whole `memory` block:
   it does not merge with it, because fields of two variants cannot be mixed.

4. **The rules run on the raw block.** For each block, after the layers are merged, and before
   the library's defaults are added and `LlmConfig.fromBlock` runs, the policy is applied to the
   block as written.

5. **The first matching rule decides, per key.** Rules are checked in declaration order, and
   for a key the first rule whose scope matches applies. The builder rejects a rule that can
   never match, with an `IllegalArgumentException` when the rule is added: a rule on a key that an
   earlier `allBlocks` rule covers, or that an earlier rule with an equal scope covers. Overlaps
   between different model-name globs are not checked.

6. **The four actions.**
   - `REJECT`: if the file sets the key, loading fails with a `ConfigValidationException` that
     names the block, the key, the file and line where it was set, and the position of the rule.
     A reload that violates it is refused, and the previous snapshot stays live. A `store` of
     such a text is refused.
   - `IGNORE`: the key is removed from the raw block. If the file set it, the effect `IGNORED`
     is recorded and a `WARN` is logged. If the file did not set it, nothing is recorded. Without
     the key, the provider's own value applies, which for `temperature` means no value is sent.
   - `FORCE(v)`: the key gets the value `v`. The effect `FORCED` is recorded whenever the rule
     applies. A `WARN` is logged when the file set a different value.
   - `DEFAULT(v)`: if the file does not set the key, the key gets `v`, the effect `DEFAULTED`
     is recorded, and a `DEBUG` line is logged. If the file sets it, nothing happens.
   - A key is "set by the file" when the merged layers hold it. A key cleared with `= null` in a
     higher layer is not set. The library's own defaults, such as `timeout = 60s`, are not set
     by the file, because they are merged after the rules run.

7. **Rule values are validated like written values.** A `FORCE` or `DEFAULT` value is converted
   to a HOCON value and then goes through `LlmConfig.fromBlock` and the factory's validation, as
   a value from the file does. A `Duration` is written in nanoseconds, a form HOCON reads with
   no loss, not as `java.time` text, because `PT30S` is not a HOCON duration. The value carries
   the rule as its origin, so a validation error names the rule instead of a file and line.

8. **Effects are recorded on the bundle.** `LlmBundle` gains `policyEffects()`, a list of
   `PolicyEffect`, each with the `ConfigKey` and an `Effect` (`IGNORED`, `FORCED` or `DEFAULTED`).
   An effect never carries a value. Bundle reuse on reload compares the configuration and the
   effects, so a change that only alters an effect rebuilds the bundle, and `ReloadChange`
   reports the name as updated. This amends the reuse check of ADR-0006, which compared the
   configuration only.

9. **Secret values are never printed.** For `api-key` and `memory`, neither a log message nor a
   load error written by the rules contains the value, whether it came from the file or from a
   rule. For the other keys, the `WARN` of a `force` prints both values.

10. **The policy is fixed at build.** Reload and `store` validate the new text with the same
    policy. A `store` that violates a `REJECT` is refused, like any invalid text (P20).

## Consequences

- An application can state what its files may not contain, and the file's author gets the error
  at load time, not at the first request. A rule that is silently wrong (an unreachable rule, a
  forced value that is invalid) is caught at build time or by the library's own validation.
- The library gains five public types in core: `KeyPolicy` (with `KeyPolicy.Builder`),
  `BlockScope`, `KeyRule` (with `KeyRule.Action`), `ConfigKey` and `PolicyEffect` (with
  `PolicyEffect.Effect`). A rule is a package-private record. Core's compile dependencies do not
  change (ADR-0005).
- `LlmBundle` is a public record, and `policyEffects` is a new last component, which changes its
  canonical constructor. The previous six-argument constructor is kept and gives an empty list,
  so a caller who builds a bundle by hand still compiles. Its `equals` now also compares the
  effects.
- Reuse on reload is slightly more costly to reason about: the bundle is equal only when both the
  configuration and the effects are equal. The effects contain no value, so changing a value of
  an ignored key does not rebuild anything.
- A `WARN` is logged when a block is built, not on every reload. A block that is reused logs
  nothing again, which is the same rule as for any other rebuild. The lines are written only
  once the whole snapshot is built, so a rejected reload does not log rules for bundles it
  discards.
- Do not "simplify" the order. Applying the rules after the defaults removes the only
  information `DEFAULT` and `REJECT` have.
- Do not add a rules section to the configuration file format. Its absence is the protection.
- Model-name globs may overlap without an error. The order decides, and the rule is visible in
  the code, which is where it is written.
