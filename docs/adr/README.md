# Architecture Decision Records

One file per decision, numbered sequentially, never deleted. A decision that turns out
wrong is not edited away — a new ADR supersedes it and both stay in the history.

## Format

`NNNN-kebab-case-title.md`, starting at `0001`. Copy `0000-template.md`.

The body follows a **Context → Forces → Decision → Consequences** shape, extending the
Forces/Decision/Consequences form already used by the project's decision records: what
was being decided and why then, what pressures made it a real choice, what was chosen, and
what the project now lives with. Consequences include the costs, not only the benefits —
an ADR that lists no downside was not a decision.

The header carries `Supersedes` (this ADR replaces one wholesale) and `Amends` (this ADR
narrows or widens part of one). Both default to `—`.

## Status values

| Status | Meaning |
|---|---|
| `Proposed` | Written up, not yet agreed |
| `Accepted` | In force; implementation must follow it |
| `Accepted — <aspect> amended by ADR-NNNN` | Still in force, but a later ADR narrowed or widened part of it; the later ADR wins where they differ |
| `Superseded by ADR-NNNN` | Replaced wholesale; kept for the reasoning trail |

`amended` may be `widened` or `narrowed` where that is more precise — ADR-0008 reads
*"swap scope widened by ADR-0012"*. What may not vary is the rest of the shape: the row and
the ADR's own `Status` line must match **exactly**, and the pointer must name an ADR number.
`build/check-docs.py` enforces both.

Superseding or amending an ADR means editing only the old file's `Status` line and adding
the pointer. Its body stays untouched — including the parts the newer ADR overrode, since
those are what make the change legible.

**The body is also frozen against additions.** A measurement that confirms an ADR, a finding
that came later, a note that upstream has since changed — none of these are appended here, no
matter how clearly dated. They belong in [`../tasks/`](../tasks/README.md), which exists to
record what was found.

**One narrow exception:** the *conditions* of a figure the ADR already quotes may be
completed in place. ADR-0038's "about two per million" named no machine, and a number whose
meaning depends on the hardware is incomplete without one; supplying it contradicts nothing
and changes no decision. If the new words change what the ADR claims, it is a new ADR
instead.

## When to write one

Whenever a discussion settles something that constrains future code: a dependency taken
on, an API shape fixed, a scope boundary drawn, a mechanism chosen over an alternative
that was genuinely considered. Not for reversible implementation details, and not for
things the code states plainly on its own.

Discussion transcripts and half-formed thinking do **not** belong here — those go to the
discussion log, which the owner keeps outside this repository. An ADR is the distilled,
rewritten result, safe to publish.

Work items do not belong here either. What to do, and whether it is done, lives in
[`../tasks/`](../tasks/README.md) (ADR-0015); an ADR explains why the work is shaped the
way it is.

## Index

ADR-0002 through ADR-0014 were backfilled on 2026-07-26 from the decision records in the
project's planning document; the decisions themselves predate the records and were made
before implementation began. They are grouped below by what they govern rather than listed
by number, since the numbering only reflects the order of the original appendix.

**Scope and positioning**

| ADR | Title | Status |
|---|---|---|
| [0002](0002-scope-to-langchain4j-llm-configuration.md) | Scope to LangChain4j LLM configuration, not generic reloadable config | Accepted |
| [0003](0003-bundle-holds-config-shaped-inputs-only.md) | A bundle holds the config-shaped inputs only | Accepted |
| [0011](0011-independent-name-and-deferred-wrapper.md) | Independent name; the hot-swap wrapper deferred to v2 | Accepted |
| [0017](0017-apache-2-0-license.md) | License under Apache 2.0, with no NOTICE file | Accepted — the NOTICE decision amended by ADR-0035 |
| [0025](0025-fix-coordinates-under-io-github-maxtrezzi.md) | Fix the coordinates at `io.github.maxtrezzi:modelrack4j-*` | Accepted |
| [0033](0033-provider-exceptions-pass-through-untranslated.md) | Provider exceptions pass through untranslated; the swap boundary is construction, not invocation | Accepted |
| [0034](0034-the-repository-is-public-before-it-is-released.md) | The repository is public before it is released | Accepted |
| [0035](0035-ship-a-notice-file-for-attribution.md) | Ship a NOTICE file; §4(d) is the only attribution clause that reaches a binary | Accepted |
| [0036](0036-claude-md-is-local-only.md) | `CLAUDE.md` is local-only; the tracked documentation is the source | Superseded by ADR-0037 |
| [0037](0037-claude-md-is-tracked-and-maintained.md) | `CLAUDE.md` is tracked and maintained; hiding a file does not stop it drifting | Accepted — the file's name amended by ADR-0046 |
| [0046](0046-agent-guidance-lives-in-agents-md.md) | Agent guidance lives in `AGENTS.md`, with `CLAUDE.md` left as a pointer | Accepted |

**Structure and configuration**

| ADR | Title | Status |
|---|---|---|
| [0005](0005-provider-factory-spi-via-serviceloader.md) | Abstract Factory per provider, discovered via `ServiceLoader` | Accepted — core's dependency set amended by ADR-0020 |
| [0020](0020-core-depends-on-langchain4j-aggregate.md) | Core also depends on the `langchain4j` aggregate, for `ChatMemoryProvider` | Accepted — dependency set amended by ADR-0028 |
| [0028](0028-core-logs-through-slf4j-api.md) | The watcher logs, and core takes slf4j-api to do it | Accepted |
| [0007](0007-layered-hocon-via-typesafe-config.md) | Layered HOCON via Typesafe Config as a core dependency | Accepted |
| [0042](0042-read-configuration-from-sources-not-files.md) | Read configuration from sources, not files; the application can ask for a reload | Accepted — the write half widened by ADR-0044, the watch condition amended by ADR-0050 |
| [0044](0044-store-a-layer-back-as-text-validated-before-it-is-stored.md) | Store a layer back as text, validated before it is stored | Accepted |
| [0006](0006-named-configurations-with-per-name-diffing.md) | Named configurations, one merged snapshot, per-name diffing | Accepted — the per-name diff amended by ADR-0069 |
| [0032](0032-description-is-part-of-the-config-record.md) | `description` is an ordinary part of the config record | Accepted |
| [0047](0047-redact-the-credential-from-llmconfig-tostring.md) | Redact the credential from `LlmConfig.toString()` | Accepted |
| [0074](0074-report-a-refused-join-without-its-values.md) | Report a refused join without its values | Accepted — its scope widened by ADR-0075 |
| [0075](0075-say-what-the-parser-refused-in-our-own-words.md) | Say what the parser refused in our own words | Accepted |
| [0010](0010-discriminators-only-with-two-real-variants.md) | Discriminated variants only where two real variants exist today | Accepted — estimator-availability premise amended by ADR-0021 |
| [0004](0004-expose-chatmemoryprovider.md) | Expose `ChatMemoryProvider`, not a bare `ChatMemory` | Accepted — estimator-availability premise amended by ADR-0021 |
| [0021](0021-token-estimation-is-universal-but-two-cost-classes.md) | Token estimation is universal; the capability that varies is its cost | Accepted — the universality premise amended by ADR-0022 |
| [0027](0027-remote-token-counting-is-opt-in.md) | Token-window memory on a remote estimator is opt-in | Accepted |
| [0048](0048-providers-report-capabilities-core-enforces-them.md) | Providers report capabilities; core enforces them | Accepted |
| [0049](0049-validate-a-credentials-shape-when-the-provider-requires-it.md) | Validate a credential's shape, never its content | Accepted |
| [0050](0050-watch-the-file-layers-whichever-method-supplied-them.md) | Watch the file layers, whichever builder method supplied them | Accepted — the mechanism amended by ADR-0051 |
| [0051](0051-layer-answers-for-itself-adapted-at-the-boundary.md) | A layer answers for itself, adapted at the boundary | Accepted |
| [0052](0052-no-version-token-the-expected-text-is-the-token.md) | No version token — the expected text is the token | Accepted |
| [0053](0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md) | A separate exception for a layer that cannot be reached | Accepted — common superclass amended by ADR-0071 |
| [0071](0071-a-sealed-common-base-for-library-exceptions.md) | A sealed common base for library exceptions | Accepted |
| [0054](0054-the-registry-reports-its-own-layers.md) | The registry reports its own layers | Accepted |
| [0055](0055-custom-properties-are-carried-as-text.md) | Carry a configuration block's custom properties as text | Accepted — its compatibility consequence amended by ADR-0059 |
| [0056](0056-an-unknown-key-is-an-error.md) | Reject a key the schema does not know | Accepted |
| [0057](0057-an-empty-configuration-is-valid.md) | A registry with no configurations is valid | Accepted |
| [0058](0058-null-does-not-remove-a-configuration.md) | Null does not remove a configuration | Accepted |
| [0076](0076-a-block-after-a-null-starts-from-nothing.md) | A block after a null starts from nothing | Accepted |
| [0059](0059-the-generic-registry-is-a-source-break.md) | Accept that a generic registry breaks source compatibility | Accepted |
| [0060](0060-the-registry-hands-over-its-writable-layers.md) | The registry hands over its writable layers | Accepted |
| [0062](0062-a-provider-declares-its-key-requirements.md) | A provider declares whether a block may or must set `api-key` and `base-url` | Accepted |
| [0063](0063-listeners-are-registered-on-the-registry-and-reach-the-factory-in-a-context.md) | Model listeners are registered on the registry, per configuration, and reach the factory in a context | Accepted |
| [0069](0069-key-rules-are-declared-in-code-and-run-on-the-raw-block.md) | Key rules are declared in code and run on the raw block, before the defaults | Accepted — when the log lines are written amended by ADR-0070 |
| [0070](0070-warn-when-an-edit-is-overridden-even-if-nothing-is-rebuilt.md) | Warn when an edit is overridden by a key rule, even if nothing is rebuilt | Accepted |
| [0030](0030-one-timeout-in-the-schema.md) | One `timeout` in the schema; providers map it onto their own client | Accepted |
| [0018](0018-manage-langchain4j-versions-via-bom.md) | Manage LangChain4j versions by importing its BOM | Accepted — the BOM import set amended by ADR-0022 |
| [0022](0022-glm-via-the-community-module-and-its-bom.md) | Take GLM from the community module, and import its BOM alongside the main one | Accepted |
| [0023](0023-gemini-via-the-stable-google-ai-gemini-module.md) | Take Gemini from `langchain4j-google-ai-gemini`, the stable module | Accepted |
| [0065](0065-manage-jackson-when-langchain4j-lags-a-security-fix.md) | Manage Jackson in the parent and the BOM while LangChain4j brings a vulnerable one | Accepted |
| [0066](0066-the-bom-manages-what-the-library-ships-not-its-test-tools.md) | The BOM manages what the library ships, not the tools it is tested with | Accepted |
| [0019](0019-target-java-17.md) | Target Java 17, build on a newer JDK | Accepted — CI matrix amended by ADR-0026 |
| [0026](0026-ci-matrix-is-floor-dev-jdk-and-current-lts.md) | The CI matrix is the floor, the development JDK, and the current LTS | Accepted |

**Reload semantics**

| ADR | Title | Status |
|---|---|---|
| [0008](0008-fail-fast-validation-staged-build-atomic-swap.md) | Fail-fast validation, staged build, atomic swap | Accepted — swap scope widened by ADR-0012 |
| [0012](0012-reload-atomicity-is-snapshot-wide.md) | Reload atomicity is snapshot-wide, not per-bundle | Accepted — the width reaching a caller amended by ADR-0038 |
| [0013](0013-watch-directories-resolve-symlinks.md) | Watch directories, resolve symlinks, document the macOS caveat | Accepted — symlink strategy and filename filter amended by ADR-0024; re-registration amended by ADR-0073 |
| [0024](0024-watch-the-symlink-s-directory-not-its-real-path.md) | Watch the symlink's own directory; filename filtering cannot gate a ConfigMap swap | Accepted |
| [0073](0073-check-that-a-watched-path-still-leads-to-the-registered-directory.md) | Check that a watched path still leads to the registered directory | Accepted |
| [0014](0014-lifecycle-of-removed-names-and-superseded-bundles.md) | Lifecycle of removed names and superseded bundles | Accepted |
| [0009](0009-holder-api-primary-listeners-optional.md) | Holder API primary, listeners optional | Accepted |
| [0038](0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md) | `snapshot()` gives callers the atomicity the swap already had | Accepted |
| [0029](0029-reload-callbacks-are-quiet-contained-and-not-a-heartbeat.md) | A reload callback means something changed — nothing else | Accepted — failure path amended by ADR-0031 |
| [0031](0031-a-rejected-reload-is-always-logged.md) | A rejected reload is logged whether or not anyone is listening | Accepted |
| [0072](0072-reload-listeners-unsubscribe-through-a-registration-handle.md) | Reload listeners unsubscribe through a registration handle | Accepted |

**Process**

| ADR | Title | Status |
|---|---|---|
| [0001](0001-record-decisions-as-adrs.md) | Record decisions as ADRs; keep discussion logs out of the repo | Accepted |
| [0015](0015-track-work-items-in-docs-tasks.md) | Track work items in `docs/tasks/`, alongside the ADRs | Accepted |
| [0016](0016-one-feature-branch-per-task.md) | One feature branch per task | Accepted — the branch a task targets amended by ADR-0061 |
| [0039](0039-user-facing-prose-is-written-for-a-non-native-reader.md) | Write user-facing prose for a non-native reader, terse but self-explaining | Accepted |
| [0040](0040-protect-main-with-required-checks-not-required-review.md) | Protect `main` with required checks, not required review | Accepted — the branch it protects widened by ADR-0061, the required set widened by ADR-0064 |
| [0041](0041-mutation-testing-on-core-only.md) | Run mutation testing on core only, never on a provider module | Accepted — the deferred CI question amended by ADR-0043 |
| [0043](0043-keep-mutation-testing-out-of-ci.md) | Keep mutation testing out of CI, in every form | Accepted |
| [0045](0045-publish-through-the-central-portal-from-a-release-profile.md) | Publish through the Central Portal, from a `release` profile, with the last step manual | Accepted |
| [0064](0064-scan-dependencies-for-known-vulnerabilities-as-a-required-check.md) | Scan the dependencies for known vulnerabilities, as a required check and weekly | Accepted |
| [0068](0068-publish-no-advisory-of-our-own-for-a-vulnerability-in-a-dependency.md) | Publish no advisory of our own for a vulnerability in a dependency | Accepted |
| [0061](0061-work-lands-on-dev-and-main-carries-releases.md) | Work lands on `dev`; `main` carries releases only | Accepted — the release pull request's head amended by ADR-0067 |
| [0067](0067-a-release-pull-request-records-main-as-a-parent.md) | A release pull request records `main` as a parent | Accepted |
