# Work items

What to do next, and what is done. The reasoning behind *why* the work is shaped this way
lives in [`../adr/`](../adr/README.md) — tasks and ADRs answer different questions and
should not restate each other.

| Question | Answer lives in |
|---|---|
| What do I do next? Is it done? | here |
| Why is it built this way? What did we reject? | [`../adr/`](../adr/README.md) |

A task that settles a design question closes by writing an ADR and linking to it. A task
that merely gets work done closes by being marked `Done`.

## Files

- [`phase-0-verification.md`](phase-0-verification.md) — Tasks 0.1–0.8. Facts that must be
  checked against upstream sources before design details are fixed. Several ADRs rest on
  assumptions these tasks confirm or refute.
- [`milestones.md`](milestones.md) — M0–M6. What ships, in what order.
- [`open-decisions.md`](open-decisions.md) — items blocked on the owner, not on work.
- [`post-v1.md`](post-v1.md) — P1, P2, … work taken on after v1 closed.

## Conventions

**Identifiers never change.** `Task 0.4` and `M3` are cited from `AGENTS.md` and from the
ADRs. Renumbering silently breaks those references, so items are retired in place rather
than renumbered, and new work takes the next free number.

**Status values**

| Status | Meaning |
|---|---|
| `Not started` | Ready to pick up |
| `In progress` | Someone is on it |
| `Blocked` | Waiting on another task; names which one |
| `Needs decision` | Waiting on the owner, not on work |
| `Done` | Finished, with its outcome recorded in the entry |

**Closing a task** means recording what was *found*, not just ticking a box — a
verification task whose answer is lost has to be redone. Findings that contradict a current
ADR trigger an amendment to that ADR (see the folder README there for the mechanism).

**Every task gets its own branch** ([ADR-0016](../adr/0016-one-feature-branch-per-task.md)),
cut from `dev` and merged back into it
([ADR-0061](../adr/0061-work-lands-on-dev-and-main-carries-releases.md); `main` carries
released versions only). Branch before starting, never commit to either protected branch, and
name the branch after the item:
`task/0.1-pin-langchain4j-version`, `milestone/m0-skeleton`,
`decision/d2-repository-visibility`. The branch carries the work, the status update here,
and any ADR the task produces.

**One branch may carry several entries when they are one piece of work.** P11 through P15
share `docs/documentation-reorganisation` because they are one documentation
reorganisation split into five records, not five tasks batched for convenience — and
because two of them independently took the same next-free ADR number, which only a shared
branch could reconcile. P14 joined them because most of what it corrects was written by the
other three, and P15 because most of what it corrects was written by P14. Name such a branch
after the work rather than after any one item, and say so in the entries, so that a branch
matching no identifier reads as a decision rather than as drift.

**The owner can also put small items together.** P72, P74, P75, P78 and a part of P76 share a branch and
a pull request because the owner asked for it on 2026-12-25: with one pull request for each small item,
each one waits for the checks of the one before. Each item keeps its own entry. P79 and P80 share a branch
for the same reason.

## Status board

Phase 0 gates everything else; nothing below M0 should start before its blockers clear.

| Item | What | Status |
|---|---|---|
| [Task 0.1](phase-0-verification.md#task-01--pin-the-langchain4j-version) | Pin the LangChain4j version | **Done** — `1.20.0`, re-pinned twice |
| [Task 0.2](phase-0-verification.md#task-02--verify-the-java-baseline) | Verify the Java baseline | **Done** — `release` 17 |
| [Task 0.3](phase-0-verification.md#task-03--glm-module-status) | GLM module status | **Done** — module is maintained |
| [Task 0.4](phase-0-verification.md#task-04--which-gemini-module) | Which Gemini module | **Done** — the stable one |
| [Task 0.5](phase-0-verification.md#task-05--confirm-interface-names) | Confirm interface names | **Done** — one mismatch |
| [Task 0.6](phase-0-verification.md#task-06--provider-capability-matrix) | Provider capability matrix | **Done** — expectation refuted |
| [Task 0.7](phase-0-verification.md#task-07--name-and-coordinates) | Name and coordinates | **Done** — `io.github.maxtrezzi` |
| [Task 0.8](phase-0-verification.md#task-08--watch-strategy-spike) | Watch strategy spike | **Partly done** — macOS unmeasured |
| [M0](milestones.md#m0--skeleton-and-ci) | Skeleton and CI | **Done** — build green |
| [M1](milestones.md#m1--core-without-watching) | Core without watching | **Done** — 37 tests green |
| [M2](milestones.md#m2--openai-and-anthropic) | OpenAI and Anthropic | **Done** — 52 tests green |
| [M3](milestones.md#m3--hot-reload) | Hot reload | **Done** — 69 tests green |
| [M4](milestones.md#m4--gemini-and-glm) | Gemini and GLM | **Done** — 87 tests green |
| [M5](milestones.md#m5--release-readiness) | Release readiness — **v1 done** | **Done** — README, CHANGELOG, artifacts verified |
| [M6](milestones.md#m6--gpg-signing-and-central-portal-publishing) | GPG signing and Central Portal publishing | **Done** — `0.1.0` on Maven Central, examples excluded, resolved from an empty repository |
| [P1](post-v1.md#p1--console-chat-example) | Console chat example | **Done** — reload seen live |
| [P2](post-v1.md#p2--a-short-description-per-configuration) | A short description per configuration | **Done** — ADR-0032 |
| [P3](post-v1.md#p3--the-manual) | The manual: tutorial and reference | **Done** — every command run |
| [P4](post-v1.md#p4--two-examples-for-the-two-undemonstrated-strengths) | Examples for the two undemonstrated strengths | **Done** — atomicity shown, and made to fail |
| [P5](post-v1.md#p5--repository-hygiene-ignore-rules-and-a-contributing-guide) | Ignore rules and a contributing guide | **Done** — rules tested, one gap found |
| [P6](post-v1.md#p6--the-integration-tests-against-live-apis) | The integration tests against live APIs | **Done** — all four answered; ADR-0033 |
| [P7](post-v1.md#p7--closing-out-the-outside-review-of-the-public-repository) | Closing out the outside review | **Done** — ADR-0035, ADR-0037 |
| [P8](post-v1.md#p8--status-line-drift-and-a-check-that-would-have-caught-it) | Status-line drift, and a check for it | **Done** — 4 ADRs fixed; `build/check-docs.py` |
| [P9](post-v1.md#p9--the-three-things-that-had-to-be-right-before-a-first-release) | Pre-release correctness and metadata | **Done** — `snapshot()`, ADR-0038 |
| [P10](post-v1.md#p10--a-code-review-of-llmsnapshot-and-a-self-correction-found-while-checking-the-fix) | Review of `LlmSnapshot`, plus a self-caught perf regression | **Done** — delegation, no duplication |
| [P11](post-v1.md#p11--the-user-facing-text-read-as-a-non-native-reader-would-read-it) | The user-facing text, read as a non-native reader would | **Done** — 2 stale claims, 23 phrases |
| [P12](post-v1.md#p12--testing-the-examples-by-hand-and-a-live-break-in-anthropics-sampling-parameters) | Testing the examples by hand | **Done** — Anthropic dropped non-default `temperature` on claude-sonnet-5 |
| [P13](post-v1.md#p13--branch-protection-on-main) | Branch protection on `main` | **Done** — required checks, PR required, 0 reviews; ADR-0040 |
| [P14](post-v1.md#p14--a-coherence-pass-over-the-tracked-documentation) | A coherence pass over the tracked documentation | **Done** — 8 substantive findings, 3 of them miscounts |
| [P15](post-v1.md#p15--a-second-coherence-pass-and-what-the-first-one-missed) | A second coherence pass over the same documentation | **Done** — 5 defects, 2 of them in P14's own write-up |
| [P16](post-v1.md#p16--a-third-coherence-pass-and-the-surface-the-first-two-searched-past) | A third coherence pass, over the code's own Javadoc too | **Done** — 2 defects; a 4th copy of the ADR-0038 over-claim |
| [P17](post-v1.md#p17--mutation-testing-on-core) | Mutation testing on core | **Done** — 4 defects in the suite, none in the code; ADR-0041 |
| [P18](post-v1.md#p18--the-distance-between-arriving-and-running-something) | README ordering, a launcher for the examples, and where the Java idiom rule lives | **Done** — config example moved from line 165 to line 11; one `run-*.sh` per example; `examples.conf` |
| [P19](post-v1.md#p19--configuration-sources-and-a-reload-the-application-can-ask-for) | Configuration sources, and a reload the application can ask for | **Done** — a layer can be a database row; ADR-0042 |
| [P20](post-v1.md#p20--writing-a-configuration-layer-back) | Writing a configuration layer back | **Done** — validate before storing; the edit API built and removed; ADR-0044 |
| [P21](post-v1.md#p21--what-the-library-leaves-available-said-out-loud) | What the library leaves available, said out loud | **Done** — *configuring* those from a file is what is out of scope; `ConsoleChat` gained `/tools`, and the example set stayed at five |
| [P22](post-v1.md#p22--the-council-asks-your-question-and-mavens-warning-stops-landing-in-the-output) | `ThreeModelCouncil` asks the questions you type, and the launcher silences a warning that is not ours | **Done** — a question loop on standard input with no default and `/exit` to leave; `--sun-misc-unsafe-memory-access=allow`, probed rather than assumed |
| [P23](post-v1.md#p23--housekeeping-key-shaped-files-cannot-be-committed-and-the-guidance-is-called-agentsmd) | Housekeeping: key-shaped files cannot be committed, and the guidance is called `AGENTS.md` | **Done** — 12 ignore patterns, tested in both directions; ADR-0046 |
| [P24](post-v1.md#p24--watchtrue-cannot-see-file-backed-layers-given-through-sources) | `watch(true)` cannot see file-backed layers given through `sources(...)` | **Done** — at least one file layer, the rest ignored; the condition had been stricter than the ADR it came from; ADR-0050 |
| [P25](post-v1.md#p25--a-malformed-glm-key-fails-before-the-call-past-the-exception-guarantee) | A malformed GLM key fails before the call, past the exception guarantee | **Done** — three pre-call failures, not one; the shape is validated at load; ADR-0049 |
| [P26](post-v1.md#p26--two-documentation-gaps) | Two documentation gaps | **Done** — both reproduced; the tutorial's step 7 printed a `WARN` its own `mvn -q` command suppresses |
| [P27](post-v1.md#p27--a-review-of-all-seven-modules-the-examples-and-the-manual) | A review of all seven modules, the examples and the manual | **Done** — 8 findings, none critical; a credential in `LlmConfig.toString()`; ADR-0047 and ADR-0048 |
| [P28](post-v1.md#p28--a-failing-model-ends-the-council-round) | A failing model ends the council round | **Done** — one dead key cost all three answers; the other two examples already caught it |
| [P29](post-v1.md#p29--a-global-check-and-the-eight-things-it-found) | A global check over a tree three sessions had just moved | **Done** — 8 findings: a `null` `Optional` that was an NPE at one call site of three, and seven sentences that had stopped being true, two of them in `AGENTS.md`'s own guidance |
| [P30](post-v1.md#p30--configaccessexception-the-implementation-of-d6) | `ConfigAccessException`: the implementation of D6 | **Done** — five planned throw sites moved and a sixth found by a test; a missing file had been reported as a parse failure; ADR-0053 |
| [P31](post-v1.md#p31--a-layer-answers-for-itself-instead-of-being-recognised) | A layer answers for itself, instead of being recognised | **Done** — an internal `sealed Layer` built once at the boundary; the public SPI is untouched, and the marker idea was the one ADR-0042 refused twice; ADR-0051 |
| [P32](post-v1.md#p32--the-recipe-d5s-argument-rests-on) | The recipe D5's argument rests on | **Done** — the conditional-write recipe for a remote writer; the `catch` is not a repeat of the `if`, and a probe shows why |
| [P33](post-v1.md#p33--the-messages-d6-leaves-a-user-and-where-they-are-looked-up) | The messages D6 leaves a user, and where they are looked up | **Done** — the table had no row for an unreadable layer; a write failure named a temporary file and no cause |
| [P34](post-v1.md#p34--langchain4j-1200-and-the-jar-the-aggregate-started-bringing) | LangChain4j `1.20.0`, and the jar the aggregate started bringing | **Done** — the aggregate stopped being free (`mutiny-zero`, kept on purpose) and the bump needs a `jspecify` pin to build |
| [P35](post-v1.md#p35--four-corrections-from-a-java-review) | Four corrections from a Java review | **Done** — a renumbered ADR left four javadoc citations pointing at the wrong accepted ADR; a discarded `Future` hid a reader failure in `AtomicSnapshot`; `ConsoleChat` closed `System.in` |
| [P36](post-v1.md#p36--housekeeping-a-test-that-raced-its-own-listener-and-the-first-read-of-five-merged-branches) | Housekeeping: a test that raced its own listener, and the first read of five merged branches | **Done** — six `ReloadTest` tests read a listener's counter after waiting on the registry, which publishes before it announces; a Java review of the test tree then found the concurrency test that defends ADR-0038 could not fail when it detected a torn bundle; the combined read of `#50`–`#54` found nothing to correct; the version was still the published `0.1.0` and is now `0.2.0-SNAPSHOT` |
| [P37](post-v1.md#p37--what-a-failed-store-tells-you-and-the-layers-the-registry-would-not-name) | What a failed store tells you, and the layers the registry would not name | **Done** — the consuming application re-ran the seven awkward points against a build of `main`: a store fails on the *directory* and nothing public said so, while the reference said a read-only file makes one fail; two `ConfigAccessException` messages named a path the caller had never seen; `StaleLayerException` did not say that its comparison includes the final newline; and `LlmRegistry.sources()` now reports the layers `ReloadFailure` was already handing out (ADR-0054) |
| [P38](post-v1.md#p38--running-the-examples-and-reading-the-manual-against-them) | Running the examples and reading the manual against them | **Done** — all five examples run, which is also the only check that `examples.conf`'s model names still exist; the tutorial printed a ConsoleChat line the program stopped printing at P21 and a council snippet using the two-`get()` shape ADR-0038 argues against; the reference gave two different answers for which thread a listener runs on, and an out-of-date list of where `id()` is printed |
| [P39](post-v1.md#p39--a-relative-configuration-path-loses-its-sibling-includes) | A relative configuration path loses its sibling includes | **Done** — `Path.of("app.conf")` had no parent, so `parseFile` resolves `include "sibling.conf"` to nothing; an optional key would go missing with no error at all, and the watcher and the write path were unaffected because both absolutise first. Fixed in the compact constructor of both file-backed records, which also repaired the second defect found there: two spellings of one path reported one `id()` and compared unequal |
| [P40](post-v1.md#p40--custom-properties-carried-as-text) | Custom properties, carried as text | **Done** — the text goes in `LlmConfig` for the diff and the parsed object in `LlmBundle`; the handler is generic, so `LlmRegistry`, `LlmBundle` and `LlmSnapshot` gained a type parameter while `LlmConfig` did not, which is why no provider changed. Rendering the merged block kept a key a higher layer had cleared, as an explicit null, and now strips them at every depth; ADR-0055 |
| [P41](post-v1.md#p41--reject-a-key-the-schema-does-not-know) | Reject a key the schema does not know | **Done** — the known keys are produced by the parse recording what it asks for, and one error lists every offending key with its layer and line. A missing required value is now collected rather than thrown on, so the recorded set is complete and a misspelled required key names the misspelling instead of the absence it caused; ADR-0056 |
| [P42](post-v1.md#p42--an-empty-configuration-and-the-layer-that-empties-it) | An empty configuration, and the layer that empties it | **Done** — the last configuration can now be removed, which ADR-0014 always promised; `= null` on a block or on the root is refused in words that say why; and `llm = 5`, found while handling the cases around it, no longer escapes as Typesafe Config's own exception; ADR-0057, ADR-0058 |
| [P43](post-v1.md#p43--what-the-consuming-application-found-in-020) | What the consuming application found in 0.2.0 | **Done** — the manual never said what to do with `ReloadChange.removed()`, and a store fires no listener, so clean-up written only in `onReload` left state behind when the application deleted a connection through its own editor; plus a stale `Records` block and a missing troubleshooting row for the generic break |
| [P44](post-v1.md#p44--the-pre-release-check-of-020) | The pre-release check of 0.2.0 | **Done** — review, mutation testing, live integration tests, the examples and the documentation before the release. One defect in the code: a misspelled key inside `memory` reported the key it hid, because `readMemory` is the one place that builds a validating record during the parse. 43 raw-type warnings the build was printing and nobody was reading, 8 of them in `LlmRegistry` itself — the class ADR-0059 is about; `writableSources()` had no CHANGELOG entry; the tutorial printed output its own command does not produce; and three error conditions had no test at all, each of them a mistake only an application writing its own `ConfigSource` can make |
| [P45](post-v1.md#p45--020-published) | 0.2.0 published | **Done** — on Maven Central 2026-09-07. Seven artifacts with their signatures, `modelrack4j-examples` absent as intended, resolved from an empty local repository, and the reproducible-build timestamp verified inside a jar downloaded from Central — `versions:set` had overwritten it with the instant the command ran |
| [P46](post-v1.md#p46--dev-returns-to-a-snapshot-and-the-checklist-gains-its-last-two-steps) | `dev` returns to a snapshot | **Done** — `dev` was cut from `main` after the release commit, so its POMs said `0.2.0` and every `mvn install` overwrote a released artifact in `~/.m2`. Now `0.3.0-SNAPSHOT`. It is P36's finding returning after the next release, because that checklist ended at the tag: it now ends at the GitHub release and the snapshot bump |
| [P47](post-v1.md#p47--the-readme-shows-the-library-beside-what-it-replaces) | The README shows the library beside what it replaces | **Done** — the only Java block in `Why` was the LangChain4j constructor call the library replaces, 174 lines from the nearest modelrack4j example, so the section arguing for the library showed nobody using it; `LlmRegistry<Void>` appeared at no site that builds a registry, only as a field type in the section about caching; and `custom-properties` was reachable only from the schema table. Writing the type out then made every example `<Void>`, so `Quick start` gained a worked example with a real one — whose obvious form, a record with camelCase components, Jackson refuses against kebab-case configuration keys — and the rule settled at `var` wherever no handler is registered. Also: the handler runs for every configuration, including blocks with no `custom-properties`, which the README had never said |
| [P48](post-v1.md#p48--api-key-and-base-url-what-a-provider-permits-and-requires) | `api-key` and `base-url`: what a provider permits and requires | Done — target 0.3.0; ADR-0062 |
| [P49](post-v1.md#p49--an-ollama-provider) | An Ollama provider | Done — target 0.3.0 |
| [P50](post-v1.md#p50--the-pre-release-check-of-030) | The pre-release check of 0.3.0 | **Done** — `dev` at `8fd4089` builds green and all five live ITs pass, Ollama included; no code changed. LangChain4j `1.21.0` is out but its community train is not, so 0.3.0 stays on `1.20.0` |
| [P51](post-v1.md#p51--030-published) | 0.3.0 published | **Done** — on Maven Central 2026-10-04, verified from an empty local repository. Signed with a new key, because the old one's passphrase is lost; `-B` turned out to make signing impossible, and the bundle check reported present signatures as missing on some runs |
| [P52](post-v1.md#p52--rapidwritescollapseintoonereload-fails-on-ci-about-one-run-in-fourteen) | `rapidWritesCollapseIntoOneReload` fails on CI about one run in fourteen | **Done** — all ten failed CI runs since 2026-08-20 were this test; a stall longer than the 60 ms test debounce is a real quiet period, so the extra reload was correct. The test now has a 1 s debounce of its own and still asserts exactly one reload |
| [P53](post-v1.md#p53--the-readmes-opening-sentence-leaves-out-gemini) | The README's opening sentence leaves out Gemini | **Done** — the README's first sentence named four of the five providers, the four of the example under it; it now names Gemini too. No other provider list in the README, the manual or `CONTRIBUTING.md` leaves one out |
| [P54](post-v1.md#p54--langchain4j-1220) | LangChain4j `1.22.0` | **Done** — target 0.4.0. Nothing new in core's compile scope; the `jspecify` pin is removed because Guava `33.7.2-jre` now brings the same version as `langchain4j-core`; the builders changed only by addition; all five live integration tests pass |
| [P55](post-v1.md#p55--listeners-on-the-models-the-registry-builds) | Listeners on the models the registry builds | **Done** — target 0.4.0; a function on the builder gives each configuration its listeners, and the factory gets them in a `ModelContext` through overloads with defaults, so no factory breaks; core refuses a model that does not report them. The custom-properties handler ran after the models it was meant to precede; ADR-0063 |
| [P56](post-v1.md#p56--a-mistral-provider) | A Mistral provider | **Done** — target 0.4.0; its moderation model has no default name, so the factory takes `mistral-moderation-latest` from upstream's enum, and the live run in P58 shows the endpoint accepts it |
| [P57](post-v1.md#p57--a-catalogue-of-providers-and-compatible-services) | A catalogue of providers and compatible services | **Done** — target 0.4.0; fifteen rows on `docs/manual/providers.md`, the same blocks in `catalog.conf`, and a test that checks the two give equal configurations. No outside key, so every hosted row is Declared; Ollama through `openai` is Tested. Kimi through `anthropic` is doubtful on its auth header |
| [P58](post-v1.md#p58--the-pre-release-check-of-040) | The pre-release check of 0.4.0 | **Done** — offline green, API additive, a 0.3.0 provider jar still works, all six providers live; Jackson 2.22.1's seven advisories fixed through the parent and the BOM (ADR-0065); a vulnerability check in CI (ADR-0064), required on both branches |
| [P59](post-v1.md#p59--the-pre-release-check-of-040-part-two) | The pre-release check of 0.4.0, part two | **Done** — GitHub Actions at `checkout@v7` and `setup-java@v6`; the weekly jobs named; the BOM no longer exports test libraries (ADR-0066); two Java reviews: the two `create` methods could recurse, a listener's `Error` stopped hot reload, a `write()` that threw an `Error` left a store half done — all fixed, every test and example run again |
| [P60](post-v1.md#p60--040-published) | 0.4.0 published | **Done** — on Maven Central 2026-10-28, verified from an empty local repository and byte for byte against the release build. The pull request from `dev` to `main` conflicted on 36 files; a release branch with `git merge -s ours` of `main` is now the step (ADR-0067) |
| [P61](post-v1.md#p61--langchain4j-1250-which-fixes-ghsa-3465-jj5v-v897) | LangChain4j `1.25.0`, which fixes GHSA-3465-jj5v-v897 | **Done** — target 0.5.0. Bumped, 358 tests green, no Java change, Jackson no longer managed; the recipe for `0.1.0`–`0.4.0` is checked, and managing only the two affected modules breaks Gemini. OSV missed the advisory because GitHub has not reviewed it into its database. `gpt-5-mini` and `gpt-5.1-mini` are replaced by `gpt-6.1-terra`; no repository advisory, now a rule for every dependency (ADR-0068). Live run green on 2026-12-20 for five providers, GLM skipped because its account has no tokens |
| [P62](post-v1.md#p62--050-published) | 0.5.0 published | **Done** — on Maven Central 2026-12-20, verified from an empty local repository and byte for byte against the release build; `release/0.5.0-main` merged cleanly onto `main` under ADR-0067 |
| [P63](post-v1.md#p63--key-rules-reject-ignore-force-or-default-a-configuration-key) | Key rules: reject, ignore, force or default a configuration key | **Done** — target 0.6.0. ADR-0069 and ADR-0070 `Accepted`; 61 tests in `KeyPolicyTest`, 361 mutants with 4 survivors on the 12 new/changed classes (0 uncovered), eighth example `KeyRules` |
| [P64](post-v1.md#p64--core-validation-and-edge-case-fixes) | Core validation and edge-case fixes | **Done** — target 0.6.0. Non-object `moderation`, deferred `MemoryConfig` construction with block-prefixed range errors, eager `debounce` overflow check, null-`text()` guard in `storeIfUnchanged`, `LlmConfig` null Javadoc, and 12 new core tests (435 total) |
| [P65](post-v1.md#p65--watcher-deadline-arithmetic-and-coverage) | Watcher deadline arithmetic and coverage | **Done** — target 0.6.0. Fixed `ConfigWatcher.waitMillis` `System.nanoTime()` wraparound, `Long.MAX_VALUE` sentinel, and large-debounce rounding overflow; documented parent-directory symlink caveat in `ConfigWatcher.group`; removed redundant path normalisations in `WritableFileConfigSource`; added 11 core tests (446 total), lifting `FileChangeNotifier` to 100.0% line/branch and `ConfigWatcher` to 93.8% line / 93.3% branch |
| [P66](post-v1.md#p66--provider-spi-contract-test-coverage-and-warning-cleanup) | Provider SPI contract, test coverage and warning cleanup | **Done** — target 0.6.0. Aligned both `ProviderFactory.createStreamingChatModel` Javadoc overloads with `SnapshotLoader`; eliminated all 6 `CountingPort` `-Xlint:try` warnings (0 `javac` warnings across all 10 modules); fixed `System.nanoTime()` deadline comparison in all 6 `*ProviderIT` classes; added 10 provider tests (456 total), lifting all 6 provider factories to 100.0% line/branch/instruction JaCoCo coverage |
| [P67](post-v1.md#p67--api-ergonomics-for-060) | API ergonomics for 0.6.0 | **Done** — target 0.6.0. `find()`/`contains()` lookup symmetry, varargs `configFiles`/`sources`, non-aliasing/non-null `customPropertiesHandler` + `withoutCustomPropertiesHandler()`, `ListenerRegistration` unsubscription (ADR-0072), `LlmConfig.builder()`/`toBuilder()`, and sealed `ModelrackException` (ADR-0071 amending ADR-0053); 24 new core tests (480 total) |
| [P68](post-v1.md#p68--javadoc-cleanup-documentation-drift-fixes-and-audit-closeout) | Javadoc cleanup, documentation drift fixes and audit closeout | **Done** — target 0.6.0. 0 `javac` and 0 `javadoc` warnings across all 10 modules; removed unused import in `CatalogTest`; fixed 3 doc drifts (`open-decisions.md`, `docs/adr/README.md`, `AtomicSnapshot`); PIT caught and closed 1 P67 leak-test gap in `LlmRegistry$Registration.close` (0 non-equivalent survivors remaining across 44 mutated core classes); JaCoCo 97.8% line / 95.6% branch on core and 100.0% across all 6 providers; 481 tests green; all 5 free examples exited 0 |
| [P69](post-v1.md#p69--review-after-the-refactorings) | Review after the refactorings | **Done** — target 0.6.0. `ConfigSource.of(...)` no longer prints its text (a credential could reach a log, `0.1.0`–`0.5.0`); hot reload survives a watched directory that is replaced or a `current` link that is switched (ADR-0073) and an interrupted watcher thread; `store()` recognises every `include` and validates in the file's own syntax; `build()` always closes the notifier when it fails; a wrapped provider factory is accepted; unknown keys are reported before any other mistake. 525 tests. The user pages checked against the code and corrected, with a `SECURITY.md` |
| [P70](post-v1.md#p70--an-advisory-against-jjwt-impl-with-no-fixed-version) | An advisory against `jjwt-impl`, with no fixed version | **Done** — target 0.6.0. GHSA-j78m-9g88-c867 reaches the GLM provider only, which signs tokens and never reads one; no fixed version exists, so `osv-scanner.toml` records it until 2027-01-31 and the CHANGELOG says who is exposed |
| [P71](post-v1.md#p71--060-the-pre-release-check-and-the-release) | 0.6.0: the pre-release check and the release | **Done** — on Maven Central 2026-12-23, verified from an empty local repository and byte for byte against the release build. The check found one breaking change the CHANGELOG did not name, record patterns on `LlmBundle` |
| [P72](post-v1.md#p72--typesafe-config-1410) | Typesafe Config `1.4.10` | **Done** — target 0.7.0; its refusal printed the block, key included, so the library now writes its own message; ADR-0074 |
| [P73](post-v1.md#p73--a-fixed-jjwt-impl-by-2027-01-31) | A fixed `jjwt-impl`, by 2027-01-31 | Blocked — on a release of `jjwt` upstream; target 0.7.0. The exception in `osv-scanner.toml` ends on that date either way |
| [P74](post-v1.md#p74--a-guide-to-testing-an-application-without-a-provider) | A guide to testing an application without a provider | **Done** — target 0.7.0; the page's code is compiled and run in the build |
| [P75](post-v1.md#p75--a-shorter-readme) | A shorter README | **Done** — target 0.7.0; 7,543 words to 4,737 |
| [P76](post-v1.md#p76--more-services-in-the-catalogue-and-more-of-them-tested) | More services in the catalogue, and more of them tested | In progress — llama.cpp, LocalAI and Xinference are done and are in 0.7.0; the rest has no target release. Cohere, Qwen and OpenRouter wait for a key, LM Studio for the owner's machine |
| [P77](post-v1.md#p77--cohere-a-row-or-a-module) | Cohere: a row or a module | Blocked — on P76, whose calls say whether `provider = openai` is enough; no target release |
| [P78](post-v1.md#p78--xinference-a-row-or-a-module) | Xinference: a row or a module | **Done** — target 0.7.0; a row and no module |
| [P79](post-v1.md#p79--the-parsers-refusals-in-this-librarys-words) | The parser's refusals, in this library's words | **Done** — target 0.7.0; the file, the line and the kind of mistake, never the text; ADR-0075 |
| [P80](post-v1.md#p80--a-block-that-follows-a-null) | A block that follows a `null` | **Done** — target 0.7.0; settles D11; ADR-0076 |
| [P81](post-v1.md#p81--the-parsers-messages-as-a-security-note) | The parser's messages, as a security note | **Done** — target 0.7.0; `0.1.0` to `0.6.0` print a key after one mistake in the syntax, and log it with `watch(true)`; the advisory is published with the release |
| [P82](post-v1.md#p82--langchain4j-1251) | LangChain4j `1.25.1` | Blocked — on `langchain4j-community-bom` `1.25.1-beta35`, not on Central on 2026-12-28; 0.7.0 does not wait for it |
| [P83](post-v1.md#p83--an-external-review-before-070) | An external review before 0.7.0 | **Done** — target 0.7.0; an `include url(...)` that cannot be loaded was reported as unreadable text, and now has its own sentence |
| [P84](post-v1.md#p84--secrets-in-the-address-of-an-include-url) | Secrets in the address of an `include url(...)` | Not started — no target release; the CHANGELOG of 0.7.0 warns about it |
| [P85](post-v1.md#p85--070-the-pre-release-check-and-the-release) | 0.7.0: the pre-release check and the release | **Done** — on Maven Central 2026-12-28, verified from an empty local repository and byte for byte against the release build |
| [D1](open-decisions.md#d1--glm-route-if-no-maintained-module-exists) | GLM route if no maintained module | **Closed** — never became live |
| [D2](open-decisions.md#d2--repository-visibility) | Repository visibility | **Settled** — public, not released; ADR-0034 |
| [D3](open-decisions.md#d3--token-window-memory-on-a-remote-estimator) | Token-window memory on a remote estimator | **Settled** — opt-in flag |
| [D4](open-decisions.md#d4--mutation-testing-in-ci) | Mutation testing in CI | **Settled** — never, in any form; ADR-0043 |
| [D5](open-decisions.md#d5--a-version-token-for-optimistic-concurrency) | A version token for optimistic concurrency | **Settled** — no token; the `ETag` pattern already works on the current signature; ADR-0052 |
| [D6](open-decisions.md#d6--cannot-store-is-not-your-configuration-is-invalid) | "Cannot store" is not "your configuration is invalid" | **Settled** — `ConfigAccessException`, standalone, covering reads as well as writes; ADR-0053 |
| [D7](open-decisions.md#d7--custom-properties-on-a-configuration-block) | Custom properties on a configuration block | **Settled** — carried as text, interpreted by nobody but the application, with an optional caller handler whose parse *is* the validation; ADR-0055 |
| [D8](open-decisions.md#d8--a-key-the-schema-does-not-know) | A key the schema does not know | **Settled** — an error listing every offending key, not a warning: a warning would repeat on every reload while the bad configuration stayed live; ADR-0056 |
| [D9](open-decisions.md#d9--finding-the-writable-layer) | Finding the writable layer | **Settled** — `writableSources()` returns a list, because the library will not guess which of two writable layers a caller meant; ADR-0060 |
| [D11](open-decisions.md#d11--a-block-that-was-null-before) | A block that was `null` before | **Settled** — accepted: it starts the configuration again; ADR-0076 |

**Phase 0 is complete except for one measurement, and M0 is done — the build is green.** Tasks 0.1–0.7 are
done; Task 0.8 is done on Linux and open only on the macOS latency figure, which qualifies
documentation rather than changing code and so gates neither M0 nor M3.

What the phase settled: the pin (`1.19.0` then, `1.20.0` now) and the two-BOM import it later needed, `release`
17 as the compile target, the type names and the one mismatch ADR-0020 resolves, the
capability matrix, GLM on the maintained community module, Gemini on the stable one, the
coordinates `io.github.maxtrezzi:modelrack4j-*`, and — from the spike — the symlink watch
strategy ADR-0013 got wrong.

Three of the eight verification tasks **refuted the premise they were written with**: the GLM
module was not removed, token estimation was not OpenAI-only, and resolving symlinks to their
real path does not see a ConfigMap swap. That is the phase working as intended.

**v1 is complete.** M0 through M5 are done: layered configuration, capability-aware
validation, four providers, hot reload atomic across the whole snapshot, and — as of M5 — a
README and CHANGELOG, with the installed `0.1.0-SNAPSHOT` artifacts proven consumable by a
throwaway project outside the reactor.

**M6 was unscheduled, its trigger fired on 2026-09-02, and it finished the same evening.** The
owner tested the library, judged it publishable, and `0.1.0` went to Maven Central: seven
artifacts signed and published, `modelrack4j-examples` excluded and confirmed absent from both
the Portal and `repo1.maven.org`, and the whole thing resolved back from an empty local
repository to prove the download comes from Central. The `v0.1.0` tag is created on `main`
after the merge, never before the publish.

**Nothing rests on unexercised code any more.** `mvn -Pintegration verify` reached a live API
on 2026-08-24 ([P6](post-v1.md#p6--the-integration-tests-against-live-apis)): all four
providers answered a real request. It cost two stale model IDs and produced one portability
finding, [ADR-0033](../adr/0033-provider-exceptions-pass-through-untranslated.md). What it
leaves behind is a standing cost rather than an open item — model IDs rot, and two of the four
are now outside upstream's enums, so only a live run can catch the next one.

**The repository became public on 2026-08-25, and stayed unreleased on purpose**
([D2](open-decisions.md#d2--repository-visibility),
[ADR-0034](../adr/0034-the-repository-is-public-before-it-is-released.md)). The source and
the reasoning are readable. Public without released held for eight days: the version was
`0.1.0-SNAPSHOT` with no tag, no release and no artifact until M6's trigger fired on
2026-09-02. Two habits became rules with that switch:
`brainstorm/` is now a confidentiality boundary rather than a convention, and secret
discipline is pre-push rather than pre-release.

**The first outside reading of the public repository is closed**
([P7](post-v1.md#p7--closing-out-the-outside-review-of-the-public-repository)). Ten findings;
two were wrong about the code and wrong in the project's favour, two forced decisions
([ADR-0035](../adr/0035-ship-a-notice-file-for-attribution.md) adds a `NOTICE` file, and
`CLAUDE.md` was untracked and then put back within hours —
[ADR-0037](../adr/0037-claude-md-is-tracked-and-maintained.md) supersedes
[ADR-0036](../adr/0036-claude-md-is-local-only.md), because hiding a file does not stop it
drifting), and the rest were documentation the code had already outgrown.

**Both decisions raised by the first consumer putting `0.1.0` behind HTTP are now settled.**
[D5](open-decisions.md#d5--a-version-token-for-optimistic-concurrency), whether
a layer should have a version token smaller than its whole text, was settled on 2026-09-03: it
should not, because the `ETag` pattern it was raised for already works on the current
signature. [D6](open-decisions.md#d6--cannot-store-is-not-your-configuration-is-invalid),
whether "cannot store" deserves its own exception, was settled the same day: it does, and it
covers reads as well as writes
([ADR-0053](../adr/0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md),
implemented in [P30](post-v1.md#p30--configaccessexception-the-implementation-of-d6)).

> **Corrected 2026-09-06.** This paragraph said D6 was "still marked `Needs decision` and is
> the next item" for three days after it was settled, while the decisions table above it
> already recorded the outcome. It is the drift `AGENTS.md` describes: a sentence that was true
> when written, falsified by work that updated the table beside it and not the prose.

**D1 to D8 are all settled, so `open-decisions.md` is a record rather than a queue.** The last
two were taken on 2026-09-06 and are the whole of 0.2.0's planned work:
[D7](open-decisions.md#d7--custom-properties-on-a-configuration-block) carries a block's custom
properties as text that the library never interprets (ADR-0055), and
[D8](open-decisions.md#d8--a-key-the-schema-does-not-know) makes a key the schema does not know
an error rather than silence (ADR-0056). They ship together: until the first gave application
values a declared place, nothing distinguished a misspelling from a value someone put there on
purpose. The implementations are [P40](post-v1.md#p40--custom-properties-carried-as-text) and
[P41](post-v1.md#p41--reject-a-key-the-schema-does-not-know).
[P39](post-v1.md#p39--a-relative-configuration-path-loses-its-sibling-includes) is in the same
version and is **done**: it needed no decision behind it, because a configuration path with no
parent directory losing the files it includes is a defect rather than a choice.
All three are done, on one branch: they change the same loop and P41 cannot ship without P40, so
they are one piece of work rather than three batched together.
[P42](post-v1.md#p42--an-empty-configuration-and-the-layer-that-empties-it) joined them in 0.2.0
without an entry here, because it was not a question waiting on the owner: an empty configuration
becomes valid ([ADR-0057](../adr/0057-an-empty-configuration-is-valid.md)) — which repairs an
inconsistency with ADR-0014, since the last configuration could not be removed — and `= null` on
a configuration is refused in words that say so rather than by an accident of a type check
([ADR-0058](../adr/0058-null-does-not-remove-a-configuration.md)).

A second question was spun out of the same discussion and left without a number, because taking
one is the owner's call: whether a key the library's own schema does not know should be an
error rather than ignored in silence, as it is today.

One thing waits on hardware rather than on a decision: the macOS half of
[Task 0.8](phase-0-verification.md#task-08--watch-strategy-spike). The README states that gap
rather than papering over it.

**Configuration no longer has to be a file, and a layer the application owns can be written
back** ([P19](post-v1.md#p19--configuration-sources-and-a-reload-the-application-can-ask-for),
[ADR-0042](../adr/0042-read-configuration-from-sources-not-files.md);
[P20](post-v1.md#p20--writing-a-configuration-layer-back),
[ADR-0044](../adr/0044-store-a-layer-back-as-text-validated-before-it-is-stored.md)). A layer
is text and a label, so it can be a database row; files keep their watcher, and anything else
asks for a reload. `store(target, text)` closes the loop the other way: it validates the new
text against the whole configuration, applies it, and only then stores it, so a text that
would not load is refused before it is saved rather than after. P20 built a fluent per-key
edit API first and removed it — the library had an opinion about *what* to write, and only
the ordering was ever worth owning.

**The tutorial's step 7 printed output its own command cannot produce**
([P26](post-v1.md#p26--two-documentation-gaps)). `mvn -q … exec:java` runs the example inside
Maven's process, and `-q` sets the SLF4J level there to `error`, so the library's `WARN` for a
rejected reload never reaches the terminal — while the page showed it. The `WARN` itself was
real; it came from a run of a command the page does not print. Both halves of P26 were
reproduced here before either was written down.
