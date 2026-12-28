# AGENTS.md

Guidance for a coding agent working in this repository. It was called `CLAUDE.md` until
2026-09-02, when it was renamed so that it names the job rather than one tool
([ADR-0046](docs/adr/0046-agent-guidance-lives-in-agents-md.md)). `CLAUDE.md` is still there
and points here; every ADR that cites the old name still resolves.

## Project state

**v1 is complete, the repository is public, and `0.7.0` is the current release.** Ten Maven
modules and six providers, hot reload, a two-part manual with a provider catalogue and a page on
testing beside it, and eight runnable examples. M0–M6 are
done: M6's trigger fired on 2026-09-02, when the owner tested the library and judged it
publishable, and `io.github.maxtrezzi:modelrack4j-*:0.1.0` was signed and published to Maven
Central the same evening. `0.2.0` followed on 2026-09-07 — custom properties, a closed schema,
an empty configuration, `writableSources()`, and a generic registry that is a source break for
a caller who used the raw type. `0.3.0` followed on 2026-10-04 — `base-url`, the Ollama
provider, and `api-key` optional where a provider allows it, with `LlmConfig.apiKey()` now an
`Optional` and two methods every `ProviderFactory` must implement. `0.4.0` followed on
2026-10-28 — the Mistral provider, model listeners passed to factories in a `ModelContext`,
LangChain4j 1.22.0, Jackson 2.22.4, and a BOM without test libraries. `0.5.0` followed on
2026-12-20 — LangChain4j 1.25.0 (fixing GHSA-3465-jj5v-v897 in the Gemini and Ollama modules),
SLF4J 2.0.20, and Jackson no longer managed because `langchain4j-core` 1.25.0 declares 2.23.0.
`0.6.0` followed on 2026-12-23 — key rules, `find()`, `LlmConfig.builder()`, reload listeners that
unsubscribe through a `ListenerRegistration`, one base type for the library's exceptions, and hot
reload that survives a replaced directory. `0.7.0` followed on 2026-12-28 — Typesafe Config 1.4.10,
which refuses text beside a block or a list, and a file that cannot be parsed reported without its
text, which up to `0.6.0` could put an API key in the log. `modelrack4j-examples` is not published and
is confirmed absent from Central for all seven releases.

**A published version can never be changed or deleted.** That is new, and it changes what a
mistake costs: before M6 a wrong API shape was a commit, now it is a permanent artifact. The
project is `0.x` and its CHANGELOG reserves the right to break in a minor, so a fix is
allowed — it is just also permanent. Releasing is ADR-0045: everything that signs or uploads
lives in the `release` profile, `autoPublish=false` keeps a human at the Portal, and the tag
comes after the publish.

**This file is tracked and public.** It drifted badly once — its Project state section still
claimed "no code exists yet" long after v1 shipped, and its watcher guidance still described
a symlink strategy ADR-0024 had reversed. That is why it is tracked rather than local: a
tracked file changes through review, a hidden one drifts unseen (ADR-0037). **Keep it
current in the same commit as the work it describes**, and treat a stale instruction here as
a defect, not as background noise — a future session will follow it.

Four documents matter, with different jobs:

- **`docs/tasks/`** — what to do next and whether it is done: the Phase 0 verification
  tasks, milestones M0–M6, the post-v1 items P1…, and any decision waiting on the owner.
  **Start here.**
- **`docs/adr/`** — why the work is shaped this way. ADR-0002 … ADR-0014 were backfilled
  from the plan's Appendix A; everything from ADR-0015 on was written as the decision was
  taken. Read the index in `docs/adr/README.md` for what governs what.
- **`docs/manual/`** — the user-facing account: a tutorial and a reference covering every
  configuration key, every public method, and what a reload guarantees.
- **The owner's original specification** — not in this repository. It was
  `brainstorm/PLAN.md`, local-only and never committed; on 2026-09-18 it moved out, with the
  discussion log, to a private place the owner keeps. The tracked documents have since
  absorbed nearly all of it, so prefer them; ask the owner for the intent the ADRs and the
  manual do not cover.

They overlap deliberately. Where they differ: the ADR wins on a *decision*, `docs/tasks/`
wins on *status*, the manual wins on *how a user drives it*, and the plan is the owner's
working copy rather than an authority.

**`brainstorm/` is local-only and MUST NEVER be committed.** It is git-ignored; never
`git add -f` it, never quote it into a commit message, README, issue, or PR body, and
never copy its contents into a tracked file. Anything from the plan that consumers need
must be rewritten for its destination (README, Javadoc, CHANGELOG), not pasted.

**The directory is empty since 2026-09-18** and the rule above still binds whatever lands
there next. It stays in `.gitignore` and in the license check's exclusions because it is a
confidentiality boundary (ADR-0034), not because of what it currently holds.

## Decision workflow — follow this every session

Three artifacts, different audiences (ADR-0001, ADR-0015):

- **The discussion log** — one dated file per discussion, kept outside this repository
  since 2026-09-18. Log every substantive design discussion: what was asked, what was
  weighed, what was rejected and why, what is still open. Write it at the end of the
  discussion, not from memory three sessions later. It was `brainstorm/discussions/` until
  that date; **do not recreate that directory** — a log split across two places is worse
  than either, and the half here would have no history and no backup. Ask the owner where
  it lives now.
- **`docs/adr/NNNN-title.md`** — tracked and publishable. Whenever a discussion *settles*
  something that constrains future code — a dependency taken on, an API shape fixed, a
  scope boundary drawn, a mechanism chosen over a real alternative — write an ADR. Copy
  `docs/adr/0000-template.md`, take the next number, follow
  Context → Forces → Decision → Consequences, and add a row to the index in
  `docs/adr/README.md`.
- **`docs/tasks/`** — tracked. Update the status of whatever you worked on, in the entry
  and in the status board, in the same commit as the work. Verification tasks record what
  was *found*, not just that they finished. Never renumber an item: `Task 0.8` and `M3` are
  cited from this file, and others from the ADRs.

Seed the session task list from `docs/tasks/` when starting work, and treat the files as
the durable record — the session list is a working copy, not a second source of truth.

**Branch before starting, and branch from `dev`.** Every task gets its own branch and
nothing is committed directly to either protected branch (ADR-0016). Name it after the work
item — `task/0.1-pin-langchain4j-version`, `milestone/m0-skeleton`,
`decision/d2-repository-visibility`, or `docs/<slug>` for work with no task ID. One branch
carries the work, its status update in `docs/tasks/`, and any ADR it produces.

**`dev` is the default branch and `main` carries releases only (ADR-0061).** Every pull
request targets `dev`. `main` holds one commit per released version, each with its tag, so its
tree is always what Maven Central has — which is what makes `git log main..dev` the list of
what an unreleased version would contain. A release is a pull request to `main`, squashed,
whose subject is the version; the version commit itself — every POM, the CHANGELOG heading,
`project.build.outputTimestamp` — lands on `dev` first like any other work. **The pull request's
head is `release/<version>-main`, not `dev` (ADR-0067)**: `dev` plus one
`git merge -s ours origin/main`, so the tree is exactly `dev`'s and the squash of the previous
release is a parent. Opened from `dev` itself it conflicts, as #86 did on 36 files for `0.4.0`,
because `main`'s last squash is not in `dev`'s history. That conflict is the sign the step was
skipped, never a reason to merge `main` into `dev`.
**Never merge `main` into `dev`, never branch from `main`, never rebase `dev` onto it.** After
a release the two hold the same tree and unrelated histories, because the merge was a squash;
`dev` simply carries on. Nothing enforces that — the protection rules cannot express it — so
it is a rule kept because it is right, the same trade ADR-0040 already takes.

**No `Claude-Session:` trailer in a commit message.** The owner asked for this on 2026-09-09,
after three commits on one branch carried one. The link opens for nobody reading the
repository, and this repository is public, so it is noise in a history that outlives the
session it points at.
`Co-Authored-By:` stays. The environment supplies the trailer as a default, so it is a rule
that has to be applied rather than inherited: strip it before committing. If it is already in a
pushed commit on a branch of your own, this rewrites the messages and nothing else — check with
`git diff <old-head> HEAD --stat`, which must come back empty — then force-push with
`--force-with-lease`:

```bash
git filter-branch -f --msg-filter 'grep -v "^Claude-Session:"' origin/dev..HEAD
```

Never on a branch somebody else may have checked out, and never on `dev` or `main`, where
force-pushing is blocked anyway.

**`main`'s documentation is frozen at release time, and that is the design rather than drift.**
`main` holds what Maven Central holds, so everything on it — `CONTRIBUTING.md`, this file, the
ADR index — describes the project as it was on the day of that release. Between `0.2.0` and
`0.3.0`, `main`'s `CONTRIBUTING.md` said to branch from `main` and its `build.yml` triggered on
`main` alone, because both were true when `0.2.0` shipped; `0.3.0` carried the correction
across, which is the mechanism working as intended. **Do not "fix" such a file on `main`**: a
commit on `main` that is not a release is what ADR-0061 point 2 forbids, and the next release
carries the correction across with everything else. The exposure is small because GitHub reads
the community files, the repository home and a new pull request's base from the *default* branch,
which is `dev` — checked on 2026-09-08, `CONTRIBUTING.md` served by the API matched `dev`'s
blob and not `main`'s. The one thing to confirm rather than assume at each release is that the
release pull request still runs the six checks: it does, because a `pull_request` event uses
the workflow from the merge result, and both of `dev`'s workflows list both branches.

**Both `dev` and `main` are protected on the remote (ADR-0040, widened by ADR-0061), but
not against you.** A pull request is
required, force-pushing and deleting are blocked, and six checks must pass and be current with
the branch before a merge — the five in `.github/workflows/build.yml` and `known
vulnerabilities` in `.github/workflows/vulnerabilities.yml` (ADR-0064) — with no approving
review needed — so for an outside contributor a green build is the whole gate.
**`enforce_admins` is `false`, and the only collaborator is an admin**, which is every
session working in this repository: none of those gates will actually stop you. Treat the
branch rule as binding anyway. It is a rule you keep because it is right, not because
something enforces it, and ADR-0040 accepts that trade deliberately — turning
`enforce_admins` on is all-or-nothing on GitHub's side and would also impose a fake
single-maintainer review requirement.

One branch may carry several `docs/tasks/` entries when they are genuinely one piece of
work — see the convention note in `docs/tasks/README.md`, and say so in the entries, so a
branch matching no identifier reads as a decision rather than as drift.

**ADR numbers are only safe once they are on `dev`.** Two branches that each take "the next
free number" are both correct and still collide, and `build/check-docs.py` cannot warn about
it because from inside either branch nothing is wrong. Renumbering is cheap while nothing is
pushed and the ADR is referenced from nowhere outside the repository, and stops being cheap
after either. This has already happened once (P13). `CONTRIBUTING.md` carries the
contributor-facing version of this rule, because an outside contributor never reads this
file.

**A renumber is a tree-wide `grep`, not a rename**, and P35 is what happens when it is not.
P31 deliberately took 0051 so that D5 and D6 could renumber to 0052 and 0053, and moved the
ADR file, the index and the commit message — but four javadoc comments in
`modelrack4j-core/src/main` still cited 0053, which by then was a real and *different*
accepted ADR, so the reference resolved to the wrong document rather than to none. Nothing
caught it on the way in or afterwards: `build/check-docs.py` only walks tracked `.md` files
and never opens a `.java` one, `AGENTS.md` and
`docs/tasks/` used the number correctly throughout, and a pass scoped to *documentation* does
not open `src/main` — P16's lesson, arriving a second time by a second route. So after
changing an ADR's number, `grep -rn "ADR-00NN"` the whole tree, source included, and check
what each hit is claiming rather than only that a hit exists.

Content moves from the discussion log to the ADR by **rewriting**, never copying — the log
is private material, the ADR is the distilled public result. Accepted ADRs are immutable **in
their substance**: to change a decision, write a new ADR and mark the old one
`Superseded by ADR-NNNN` (or `Accepted — <aspect> amended by ADR-NNNN` if only part of it
moved), leaving the argument alone. **A later measurement, correction or finding does not get
appended**, however well dated or however clearly it confirms the decision. It goes to
`docs/tasks/`, which is where "what was found" belongs (ADR-0015). `Status`, `Supersedes` and
`Amends` change freely, because those *are* the amend mechanism.

**One narrow thing may be completed in place: the conditions of a figure the ADR already
quotes.** The owner ruled this on 2026-09-01, after ADR-0038's "about two per million" was
found to name no machine. A number whose meaning depends on the hardware is incomplete
without it, and supplying it adds nothing to the argument, contradicts nothing, and changes
no decision — that is what makes it a detail rather than substance. The exception stops
exactly there. It is not a licence to append a finding, a date, a correction, or a "this
later turned out to be…"; if the new words change what the ADR *claims*, it is a new ADR.

Not every discussion produces an ADR; every discussion produces a log. Recording too
little is the failure mode — a short ADR beats none.

## What modelrack4j is

A plain-Java (no framework) library that turns layered HOCON config files into **named,
ready-to-use bundles of LangChain4j objects**, with file-watch hot reload. Define `SL`,
`SH`, `CR` in a config file; get a consistent `ChatModel` + `StreamingChatModel` +
`ModerationModel` + `ChatMemoryProvider` per name; edit the file and the registry picks it
up atomically, validated, without a restart.

It is an **unofficial, independent** library that depends on LangChain4j. Never use the
`langchain4j-` artifact prefix. Its first consumer is the owner's own application,
developed in parallel in a separate repository and named in the owner's original
specification. Governing rule from the plan: *when library and application disagree, the
application wins and the library changes* — so a requirement traced to that application
outranks a preference of the library's own design.

## Build and test

Maven multi-module, Apache 2.0, artifacts `io.github.maxtrezzi:modelrack4j-*` (ADR-0025).
Publishing lives entirely in the `release` profile (ADR-0045), so an ordinary build never
signs and never contacts Central. A release needs Maven 3.9.2+ — `/usr/bin/mvn` here is 3.8.7
and SDKMAN's 3.9.16 is only on an *interactive* shell's `PATH` — and it needs the GPG
passphrase, which is not cached. The passphrase does not require an interactive shell: gpg's
default pinentry here is `pinentry-gnome3` and `DISPLAY` is set, so a signing step started
from any shell opens a dialog on the desktop for a human to type into. **Do not conclude
otherwise from `gpg --pinentry-mode error`** — that flag orders gpg to fail rather than ask,
so its `No pinentry` says nothing about what is available. **Never run the signing step with
`-B`**: in batch mode `maven-gpg-plugin` passes that same flag itself, so the dialog never opens
and the build fails with `No pinentry`. The dialog gives up after about a minute if nobody
types. **From `0.3.0` the artifacts are signed with a second key**,
`EB71EAD0CD7AEE667D093D309EC2E218A2086E72`, because the passphrase of the key that signed
`0.1.0` and `0.2.0` was lost; with both in the keyring, gpg picks the old one unless the
release names the new one with `-Dgpg.keyname=<fingerprint>`.
`build/check-release-bundle.sh` checks a built bundle before it is uploaded.

```bash
mvn clean install                        # full build, all modules
mvn -pl modelrack4j-core -am test        # build core and its deps, run core tests
mvn -pl modelrack4j-core test -Dtest=LlmRegistryTest                        # single class
mvn -pl modelrack4j-core test -Dtest='LlmRegistryTest#unknownNameThrows'    # single method
mvn -Pintegration verify                 # provider tests against real APIs (keys from env)
mvn -pl modelrack4j-core org.pitest:pitest-maven:mutationCoverage   # mutation testing, core only
./run-atomic.sh                          # an example (also database, properties, rules, local, swap, chat, council; --help each)
```

Scope `-Dtest=` to a module with `-pl`. Running it from the root across all modules fails
in every module that does not contain the named test unless `-DfailIfNoTests=false` is
added.

**A `-Dtest=` method name that does not exist is a silent no-op, not an error.** Scoped with
`-pl`, a misspelled or renamed method prints `Tests run: 0` and `BUILD SUCCESS`, so a session
reads the green and concludes the test passed. The example above named
`LlmRegistryTest#reloadSwapsAtomically` from the first guidance commit on 2026-07-26 until
P36 ran it, and no such method has ever existed. Check that the run reports the test count you
expected, and prefer copying a method name out of the file to typing one from memory.

Integration tests are skipped by default and require real API keys from the environment;
everything else must pass offline with no keys (that is what `FakeProviderFactory` in core
test scope is for). `OllamaProviderIT` is the exception in both directions: it costs nothing,
and it needs a running server rather than a key — it is enabled by `OLLAMA_BASE_URL`, and the
model (`llama3.2`, or `OLLAMA_MODEL`) must already be pulled on that server. Without
`OLLAMA_BASE_URL` a `-Pintegration` run skips it; with the variable set and no server
listening, it fails to connect. Where the owner's server runs and which models it holds is
machine configuration, not guidance, and the owner ruled on 2026-09-22 that it does not belong
in this file. Ask the owner.

Toolchain on this machine: JDK 25.0.3 (Temurin), Maven 3.8.7. The language floor is Java 17
and `maven.compiler.release` is set to it (ADR-0019); CI runs the floor, the development JDK
and the current LTS (ADR-0026).

**Mutation testing is configured on core and nowhere else, and that is a money rule
(ADR-0041).** PIT runs the covering tests once per mutant; each provider module carries an
`*IT.java` that calls a paid API under `-Pintegration`. Never add the plugin to a provider
module, to `modelrack4j-examples`, or to the parent POM — the parent inherits it into every
module, and because the goal is bound to no lifecycle phase this stays invisible until someone
runs `mutationCoverage` from the reactor root, at which point the bill is the error message.
`mvn clean install` is unaffected. **It is also never in CI, in any form (ADR-0043)** — not a
required check, not an optional job, not a nightly: a full run is 122 s against a whole gate of
about 42 s, and more to the point a job at `mutationThreshold = 0` is permanently green while
one equivalent mutant makes any threshold either permanently red or arbitrary. Run it by hand,
on a tree that has stopped moving. `mutationThreshold` is `0` on purpose: the deliverable is
the survivor list in `target/pit-reports/`, not the score, and a survivor is a question about
the tests rather than a defect. P17 is the worked example — four defects in the suite, none in
the code, and the most useful one was a test whose *name* described a contract its assertion
never checked. **Read `NO_COVERAGE` and `SURVIVED` as different questions, and answer both by
running something.** P27's single survivor was `Optional.empty()` mutated to
`Optional.empty()` — an equivalent mutant, no gap, nothing to do — while its uncovered line
was the opposite: `WritableFileConfigSource.destination()` guarded a catch with `Files.exists`,
which follows links, so both causes the comment named were filtered out before the `try`. A
throwaway probe established that; the fix was `NOFOLLOW_LINKS`, a corrected comment **and** a
test, and that test is what covers the branch now. Neither answer was visible from the report
alone. **The `NO_COVERAGE` you will see today is a different line** — the cleanup branch in
`stage()`, which needs a filesystem that fails between `createTempFile` and `writeString` and
is left untested on purpose. **`mutationCoverage` does not compile anything**: it mutates
whatever `target/classes` already holds, and its output never says which source tree that was.
Build first, and check the report contains a class you know you just wrote — P31 ran it on
another branch's classes and got a plausible, wrong report (198 mutants instead of 205, and no
`Layer` in it). Take the current report from `target/pit-reports/`, not from this
paragraph: what is uncovered moves as the code does, and P29 found this description already
pointing at the wrong method. `docs/tasks/post-v1.md` carries the per-run tables. Mutants are
deterministic syntactic edits, so none of this bears on the concurrency guarantee in ADR-0038;
do not read a high score as evidence for it.

**Model identifiers rot, and only a live run catches it.** Two of the five hosted ones the ITs
use — `gemini-3.6-flash` and `glm-5.3` — are outside upstream's enums at `1.25.0`, so
`mvn -Pintegration verify` is the only check that a configured model
still exists. It cost two stale IDs the first time it ran (P6). An enum can still warn you: at
`1.25.0`, `OpenAiChatModelName.GPT_5_MINI` is deprecated for removal, and its Javadoc says
OpenAI shut `gpt-5-mini` down on 2026-12-11 — the model `OpenAiProviderIT` and `catalog.conf`
named until P61 moved them to `gpt-6.1-terra`, the replacement that Javadoc names. A deprecation
is the vendor's word passed on by LangChain4j, so the new name was confirmed only when the live
run answered, on 2026-12-20.

## Architecture: the load-bearing constraints

These are the parts that require reading several decisions together. Do not "simplify" them
away — each protects a specific failure mode, and the full reasoning is in `docs/adr/`. Read
the ADR before changing anything below; the summaries here are pointers, not the argument,
and where a summary and an ADR disagree the ADR wins and the summary is the bug.

**Snapshot-wide atomicity (ADR-0012, widening ADR-0008, amended by ADR-0038).** All config
files are merged in memory into ONE snapshot. A reload parses → validates → builds every
changed bundle in a *staging area*, then swaps a single snapshot reference. Any failure
anywhere means nothing swaps, the previous snapshot stays live, and `onReloadFailure`
fires exactly once. Success fires exactly ONE `onReload(change)` with `updated`/`added`/
`removed` name sets. Per-bundle callbacks are derived from that object, never fired
independently — two callbacks would let an application observe new-SL with old-SH, which
is a correctness hazard for multi-model councils. The staging step is load-bearing:
builders throw for reasons `validate()` cannot predict.

**The swap comes before the callbacks, and that ordering is a trap for tests.** `reload()`
assigns the new snapshot and only then calls the listeners, so a bundle read through `get()`
can arrive before the `onReload` announcing it. A test that waits on the registry and then
reads something a listener wrote — a counter, a captured `ReloadChange` — is racing, however
wide the gap looks. Wait for the callback instead. Six of `ReloadTest`'s twenty-one tests did
it the racing way until P36; widening the window by 300 ms inside `reload()` failed all six.

**How much of that atomicity a caller gets is a separate question, and ADR-0038 answers it.**
`get()` reads the live snapshot on every call, so two consecutive calls can straddle a swap
and return bundles from different generations — measured at about two per million pairs, on
an AMD Ryzen 7 7840HS running Temurin 25.
`snapshot()` reads the generation once and hands back an `LlmSnapshot`, and `get()` now
delegates to it. Do not re-describe `get()` as "a volatile read and a map lookup": it also
allocates that wrapper (P14). A held snapshot never updates, so one per unit of work, never
one at startup — that is the caching trap again.

**Resolve after merging, never per layer (ADR-0007).** Typesafe Config separates parsing
from resolution. Parse each layer **without resolving**, merge with `withFallback`
(lowest → highest precedence), then call `.resolve()` exactly ONCE on the merged result.
Resolving per layer breaks mandatory `${VAR}` substitution in layered setups. This has a
dedicated regression test; keep it.

**Key rules run on the raw block, before the defaults (ADR-0069).** `SnapshotLoader` applies the
application's `KeyPolicy` to each block after the layers are merged and before
`withFallback(defaults)`. Do not move it after the defaults: `reject` and `defaultTo` need to
know whether the file set a key, and once `timeout = 60s` is merged in, a key the file never
wrote looks the same as one it did. The rules come only from code, never from a file, because a
file that could declare them could also remove its own protection. Bundle reuse and
`ReloadChange` compare the configuration **and** `policyEffects()`: a file that stops setting
an ignored key parses to the same `LlmConfig`, and comparing the configuration alone left the
old `IGNORED` report live. Three more things here look like detail and are not. **A refusal
carries its key** (`ConfigValidationException.key()`, package-private), which is how the message
names the rule: searching the message for the key blamed a rule on `timeout` for any error in a
file called `timeout.conf`. Only a provider's refusal is searched, because a factory never sees a
path. **Where a key is written is read from the merged layers before they are resolved**
(`ConfigLoader.Merged.written`), because resolving gives `api-key = ${VAR}` the origin
`env variables`; every value still comes from the resolved one. **A carried bundle can still have
something to log (ADR-0070)**, so the registry keeps the last accepted load beside the snapshot:
do not move the logging into the build of a bundle.

**A layer is a `ConfigSource`, not a file (ADR-0042).** `ConfigSource` is `id()` plus
`text()` and names no file, path or URL, so a layer can be a database row; `ChangeNotifier`
carries "how do I learn this changed" separately, and `FileChangeNotifier` wraps the existing
watcher unchanged. Four consequences that look like tidying and are not:

- **A file layer is parsed with `parseFile`, everything else with `parseString`, and which one
  a layer gets is decided once by `Layer.of` — not in `ConfigLoader.parse`, which only adds the
  origin description.** `include "sibling.conf"` resolves relative to the file containing it,
  and only `parseFile` knows which file that is. Give the same bytes to `parseString` and the
  includer resolves against the process's working directory or the classpath instead — and
  because an include is allow-missing by default, the included block then **disappears with no
  error**. P19 shipped that regression and a review caught it; there is now a regression test.
  Two traps around this, both measured on 2026-09-06. The failure **hides in development**: with
  the working directory set to the directory holding the configuration, `parseString` finds the
  sibling and everything looks fine, so it has to be reproduced from an unrelated working
  directory. And `parseFile` was not enough on its own — a path with no parent, `Path.of("app.conf")`,
  gives `new File(...).getParentFile() == null` and lost the include as well (P39). Every
  file-backed record now stores `FileBacked.stored(file)`, so **do not move that back to the
  factory method or into `id()`**: normalising in `id()` alone is where the bug lived, and it
  also left two spellings of one path reporting one identity while comparing unequal, so a
  `store()` through the other spelling was refused. The normalisation is lexical and therefore
  opens a different file when a `..` follows a symbolic link — measured, accepted, and written
  in that method's `@implNote`, because resolving the link instead is what ADR-0024 forbids.
- **`LlmRegistry.reload()` is public, and the `synchronized (reloadLock)` around the
  compare-then-swap is not removable.** The watcher thread is no longer the only writer: an
  application can reload too, and two reloads at once would both read the same snapshot and
  the later would discard the earlier in silence, after its listeners had announced it.
  Readers do not take that lock, so ADR-0038 is unaffected.
- **`watch(true)` asks the layers, never the builder method that supplied them, and
  `configFiles(...)` keeps no path list of its own (ADR-0050).** It watches every file layer
  and ignores the rest; only a registry where *no* layer is a file is refused. The old
  condition read a `watchableFiles` field that only `configFiles(...)` filled, so a registry
  whose every layer was a file was refused for having none — which also blocked `store()` and
  hot reload together, because a `WritableConfigSource` can only arrive through `sources(...)`.
  ADR-0042's own Decision already said "without file sources", so the code had been stricter
  than the ADR it came from. Do not reintroduce a field that remembers which method was called.
- **A layer answers for itself; only `Layer.of` asks what kind it is (ADR-0051).** The two
  questions a `ConfigSource` cannot answer — how to parse it, what to watch for it — used to be
  recovered with `instanceof FileBacked` at each use site. They are now answered once, at
  `Builder.build()`, into an internal `sealed Layer` (`FileLayer`, `TextLayer`), and the
  internals carry `List<Layer>`. **The fix for a third such question is a method on `Layer`,
  never a marker on `ConfigSource`:** an address on the public interface is what ADR-0042
  refused twice, and a notifier per source undoes ADR-0013. `Layer.sourcesOf` unwraps for the
  public types that report a source back — `LlmRegistry.sources()`, `ReloadFailure` and
  `requireOwnLayer`'s message — and is called **once**, in the registry's constructor, because
  the layers are fixed at `build()`.
  `StagedWrite.prepare` keeps its own `instanceof`, on purpose: it asks whether a *writable*
  target is a file, which is a different axis, and folding it in would buy an unreachable
  branch.

**A layer the application owns can be written back (P20).** `store(target, text)` stages the
text, validates the whole configuration against the staged copy, publishes, and only then
stores — and puts the previous snapshot back if storing fails. Six things about it are
load-bearing:

- **The order is the contract, and it is why the method exists at all.** Writing first and
  reloading second — the only route P19 left — leaves invalid text in the layer when the
  reload rejects it, and the next start fails. Publishing *before* storing is what leaves a
  waking watcher an empty diff, so a store fires no listener with no flag to arrange it.
- **`storeIfUnchanged(target, expected, text)` is a third writer, and the reload lock now
  covers a read-modify-write.** A plain `store` cannot hold the caller's `text()` and its own
  write together; the compare happens inside the lock, against a fresh `text()`, and throws
  `StaleLayerException` carrying the current text. Two concurrent stores are still serialised
  either way — what the CAS adds is that the *caller's* read is part of the deal.
- **"Cannot store" is not "your configuration is invalid" (ADR-0053, amended by ADR-0071).**
  A layer that cannot be reached throws `ConfigAccessException`, which is **not** a subclass of
  `ConfigValidationException` — an application mapping these onto HTTP has to tell `400` from
  `500`, and a subclass would let it go on answering `400` for a full disk. Both sit as
  unrelated siblings beneath sealed `ModelrackException`, alongside `StaleLayerException` and
  `UnknownConfigurationException` (ADR-0071). The line is the
  thing to maintain, not the list of sites: the access type means the library learned nothing
  about the configuration because it could not reach it, the validation type means it read
  something and objected. The symlink-and-`include` refusal involves a file and stays
  validation for exactly that reason. Note that moving `FileConfigSource` was not enough —
  a file layer is parsed with `parseFile` and never through `text()`, so the load path is
  `ConfigLoader`, which now separates `ConfigException.IO` from `ConfigException.Parse` (P30).
- **The registry stores text, never an `LlmConfig`.** An application holds resolved values,
  so an API that took one back would write the resolved secret into the layer. Measured in
  P20: `api-key = ${?HOME}` in the layer, `/home/...` from `config.apiKey()`.
- **A file store needs a writable *directory*, not a writable file, and the messages have to
  say what failed (P37).** `stage()` writes beside the target and `commit()` renames onto it,
  so `chmod 444` on the file leaves a store working — measured — while a read-only directory
  refuses it. That is now in `ConfigSource.ofWritableFile`'s javadoc and in the reference,
  whose own sentence had said a read-only *file* makes a store fail. P33 fixed half of the
  message: it interpolates `e` rather than `e.getMessage()`, because an `IOException` over a
  path carries only that path and here that path is the staged temporary file. The half it
  left is that nothing said what that path *was*, so a reader was handed a hidden filename
  that no longer exists. `stage()` now names the directory and says it is what needs write
  permission; `commitStaged` goes through
  `describeReplacedFile`, which adds the resolved path when it differs from the configured
  one, because that is the file a write replaces and, in a read-only mount behind a link, the
  one that failed. Neither message claims the staged file was cleaned up: when
  `createTempFile` is what failed, the path in the cause is a name that was never created.
- **ADR-0042's include hazard has a write-side twin, and the check compares directories
  rather than testing for a symlink.** A staged file sits beside its destination so an
  include resolves during validation the way it will resolve afterwards — but the layer is
  parsed through the *configured* path, so when a link points into another directory the two
  disagree. Measured with `config-1.4.9`: parsing through the link finds the sibling next to
  the link, parsing the staged copy finds the one next to the target. That combination is
  refused, and only on the validating path: a plain `WritableConfigSource.write` validates
  nothing and must not inherit the refusal. Resolve the destination **once**, in `stage()`,
  and carry it to the commit — resolving again lets a ConfigMap swap the link in between.
  **Whether the text has an include is asked of the parser** (`IncludeDetector`), never of a
  regular expression: the one that was there missed `include"a.conf"`, and it had already been
  corrected once. The staged file also takes the *configured* path's extension, because Typesafe
  Config picks the syntax from it: always `.conf` meant HOCON validated into an `app.json` that
  the next reload could not parse (P69).

**Core dependency isolation (ADR-0005, amended by ADR-0020 and then ADR-0028).**
`modelrack4j-core` declares exactly four compile dependencies: `langchain4j-core`,
`com.typesafe:config`, `org.slf4j:slf4j-api` — for the watcher, whose thread has no caller
to throw at (ADR-0028) — and, for `ChatMemoryProvider` alone, which is *not* in
`langchain4j-core`, the `dev.langchain4j:langchain4j` aggregate with `opennlp-tools`
excluded. The aggregate cost one jar and no transitive dependency until 1.19.0; at 1.20.0
it also brings `io.smallrye.reactive:mutiny-zero` (58 KB), which the reactive `AiServices`
path added in that release needs. **Do not exclude that one.** The opennlp exclusion is safe
because `DocumentBySentenceSplitter` is out-of-scope RAG splitting (ADR-0003), while
mutiny-zero backs a way of *using* `AiServices`, which was never out of scope and which P21
said out loud. The measurement is in M0's verification block, re-run in P34, P54 and P61 — **re-run
it yourself on every bump**, because an upstream dependency lands there silently — one did at
`1.20.0`, and the release notes did not mention it. A bump has a second trap in the same
place: neither BOM manages `jspecify`, so when guava, through the GLM module, brings a
different one than `langchain4j-core`, `DependencyConvergence` fails the build. At `1.20.0` it
did and the parent POM pinned it; at `1.22.0` the two agree and P54 removed the pin, and at
`1.25.0` they still do. If the rule names `jspecify` again, the pin is the fix to put back.
**Jackson is not managed, and ADR-0065 is the mechanism to put back if it has to be**:
`langchain4j-core` `1.22.0` named `jackson-databind` `2.22.1`, which had seven known
advisories, so `0.4.0` managed `jackson-core` and `jackson-databind` in the parent POM and in
`modelrack4j-bom`. `1.25.0` names `2.23.0`, which has none, so P61 removed the entries, as
ADR-0065 point 5 says — leaving them would have moved Jackson *down*. On every bump, read
which Jackson `langchain4j-core` names and let the `known vulnerabilities` check (ADR-0064) say
whether it is clean. **`osv-scanner.toml` holds the findings that do not apply, each with an expiry
date**; read it on every bump, because an entry goes away when a fixed version exists. Since P70 it
holds one, for `jjwt-impl`, until 2027-01-31. **A vulnerability in a dependency gets no advisory of this repository
(ADR-0068)**: the CHANGELOG names the upstream advisory, the releases that bring it, when an
application is exposed and how to reach a fixed version. Only shading, this project's own code
making the flaw reachable, or a fix that needs this project's code changes that. A managed
version reaches this build and every application importing the BOM, and nobody else — Maven
applies only the application's own `dependencyManagement` — which is why core never declares
Jackson. **Keep `slf4j.version` equal to what `langchain4j-core`
names** — `2.0.20` at `1.25.0` — and know that nothing checks it: a managed version always
converges, so `DependencyConvergence` passed with the pin at `2.0.18` against `2.0.20`. Until
P61 the parent POM's comment claimed the opposite.
**The parent's `dependencyManagement` is exported to applications**,
because `modelrack4j-bom` inherits it, so only what the library ships may go there (ADR-0066):
test libraries and build tools are declared with their versions where they are used. **No provider artifact, ever.**
Each provider lives in its own module
(`modelrack4j-provider-openai|anthropic|gemini|glm|ollama|mistral`) implementing the
`ProviderFactory` SPI, discovered via `java.util.ServiceLoader`
(`META-INF/services/...spi.ProviderFactory`). Providers differ in *capabilities* — only OpenAI
and Mistral moderate, and token estimation is three-valued rather than a boolean: `ABSENT`
(GLM, Ollama, Mistral), `LOCAL` (OpenAI), `REMOTE` (Anthropic, Gemini), because a remote
estimator puts a billed network call inside memory eviction
(ADR-0021, opt-in per ADR-0027). **A factory *reports* a capability; core enforces it
(ADR-0048).** A factory reports four things: `tokenEstimation()` and `supportsModeration()`
say what the provider can do, and `apiKeyRequirement()` and `baseUrlRequirement()` say whether
a block may and must set each key (`KeyRequirement`: `FORBIDDEN`, `OPTIONAL`, `MANDATORY`,
ADR-0062). `SnapshotLoader.validateCapabilities` owns every rule and every message, so every
provider refuses the same configuration in the same words. Do not restate any of these checks
in a provider's `validate()` — that is only for a rule core cannot see. **The two requirement
methods have no default, and must not get one**: a default of `MANDATORY` would refuse every
block of a keyless provider that forgot to override it, which trades a compile error for a
wrong answer. The price of no default is that a factory compiled against `0.2.0` throws
`AbstractMethodError`, an `Error` that `reload()` does not catch — it once ended the watcher
thread in silence, and it still bypasses the WARN line and the failure listeners.
**`SnapshotLoader.requirementOf` translates it into a `ConfigValidationException`, and
`buildBundleReportingLinkage` does the same for any `LinkageError` a factory raises while its
bundle is built; do not remove either, and do not widen the catch to `Error`** — a linkage
error belongs to one provider's classes, an `OutOfMemoryError` does not. It is a
`ConfigValidationException` rather than a new type because that is what a rejected reload is
reported as; it stretches ADR-0053's "read something and objected" a little, since the
objection is to the provider rather than to the text. **The one deliberate exception is
application code run by a reload or a store:** `LlmRegistry.notify` and
`ConfigWatcher.reloadIfQuiet` catch `RuntimeException`, `LinkageError` and `AssertionError`,
because a listener that failed an `assert` or reached a missing class otherwise ended the
watcher thread, and with it hot reload, with nothing in the application's logs (P59).
`VirtualMachineError` still propagates there too, and the watcher thread has an
uncaught-exception handler that logs if it dies anyway. `storeHoldingTheLock` puts the previous
snapshot back in a `finally`, so a `write()` that throws any `Error` cannot leave a snapshot
live that was never stored. P27 emptied the three `validate()` bodies that had been restating a
capability; P25 then gave GLM's real work, and P48 gave OpenAI's one rule, so **four of the six are empty
and GLM's and OpenAI's are not**. OpenAI's refuses a block with neither `api-key` nor
`base-url`, because only that factory knows no address means `api.openai.com`; it is the one
key rule that stays in a provider. **`base-url` goes to every builder a factory calls for the
block** — chat, streaming, moderation, remote estimator — and each provider's test proves it
with a local port that counts connections, because a closed port shows that a call failed and
not where it went. GLM's rule (ADR-0049) is the boundary to copy from rather than the
code: a provider may check the *shape* of a credential when its own code requires that shape
before it makes any call — GLM parses the key and signs a token with it, so `id.secret` with a
secret of at least 16 bytes is a property of code on the classpath. It may never check a
credential's content, or a catalogue of values a vendor controls, which is why `model-name`
is still unvalidated. `supportsModeration()` defaults
to `true` for compatibility rather than for truth, which is why `requireProduced` still
catches a missing model afterwards: that fallback is what makes the permissive default safe,
and it is not redundant.
`ChatMemoryProvider` is built in core (provider-independent), except the
`TokenCountEstimator` needed by token-window memory, which comes from the factory.

**A factory now also receives something: a `ModelContext` carrying the application's model
listeners (ADR-0063).** Core calls only the two-argument `create` methods; their defaults call
the one-argument ones, so a factory built before `0.4.0` still works. That default drops the
listeners, and `SnapshotLoader.requireListeners` is what turns the drop into a refusal: it
compares each model's `listeners()` with what it was given. **Do not remove it as redundant**
because the six factories here all pass them — it is what makes the defaults safe for
factories the project does not own, the same role `requireProduced` plays for
`supportsModeration()`. The listeners come from functions on `LlmRegistry.Builder`, called per
bundle built, and never enter `LlmConfig`, for the reason ADR-0055 keeps the parsed custom
properties out of it. The next thing a factory needs from the registry goes on `ModelContext`,
which is a class rather than a record so that adding to it breaks nobody. **The defaults go
through `spi.DefaultCreate`, and that is not removable either**: a factory that writes the
one-argument method as a call to the two-argument one, as the Javadoc advises, and forgets to
override the latter, makes the pair call each other, and the compiler accepts it. Unguarded it
was a `StackOverflowError` — a `VirtualMachineError`, which even the watcher loop does not
catch; the guard turns it into an `IllegalStateException` that names the
method (P59). It compares the factory, by identity, **and** the method: one flag per thread also
refused a factory that wraps another one, where a default inside a default is legitimate (P69).

**A block's custom properties are text in `LlmConfig` and an object on `LlmBundle`
(ADR-0055).** The `custom-properties` sub-block is rendered from the merged configuration with
`ConfigRenderOptions.concise()` and carried as a JSON string; an optional
`CustomPropertiesHandler<T>` registered on the builder turns it into the application's own
object, in `buildBundle`, after `factory.validate` and before `createChatModel`. Five things
here are load-bearing:

- **The parsed object must not go into the record.** The reload diff is record equality on
  `LlmConfig` (ADR-0006), so an application type without `equals` would compare by identity and
  every block would look changed on every reload — every bundle rebuilt, every model
  reconstructed, nothing to warn about it. The text compares exactly and asks the application
  for nothing.
- **The render strips keys a higher layer cleared with `= null`, at every depth.** Without that
  a cleared property reaches the application as an explicit JSON null rather than as absent,
  which is not what clearing means and disagrees with `hasPath`, which already answers false.
  A test clears a key inside a nested object, so the recursion is covered.
- **`customPropertiesHandler` returns a new `Builder<U>` copying every field, and rejects
  `null`; `withoutCustomPropertiesHandler()` returns a new `Builder<Void>` with no handler.**
  Returning a copy removes the unchecked aliasing cast on `this` and closes the `null`
  type-hole, while copying every field keeps method chaining order-independent. Whenever a new
  field is added to `LlmRegistry.Builder`, copy it in the private copy constructor and cover it
  in `CustomPropertiesTest`.
- **A handler that returns `null` is refused, like a factory that produces no model.** The
  type parameter says the object is there, so a `null` would surface as a
  `NullPointerException` in the application, far from the handler that produced it. The
  no-handler case still returns `null`, because `Void` has no other value.
- **The generic reaches `LlmRegistry`, `LlmBundle` and `LlmSnapshot`, and stops at
  `LlmConfig`** — which is why no provider is affected. It **is** a source break for callers
  who used the raw type and chained through `reload()` or `store()`: a raw type erases every
  generic member, including their `Optional<ReloadChange>`. Assigning to a declared type still
  compiles, with an unchecked warning.

**A key the schema does not know is an error, and the known keys are produced by the parse
(ADR-0056).** `LlmConfig.fromBlock` reads through `BlockReader`, which records every path it is
asked for; the unknown keys are the leaf paths of `entrySet()` it never touched, minus anything
under `custom-properties`. **Never replace that with a declared `Set<String>`**: it is the
obvious implementation and it reintroduces the same silent drift with the sign reversed — add a
key to the parse, forget the list, and every file using that key is rejected. Two details that
look incidental and are not: **nothing in the parse may throw** — a missing value, a value of the
wrong type and a refusal of the parse's own (`BlockReader.refuse`) are all *collected*, so the
recorded set is complete even when the block is invalid; until P69 a wrong type and a missing
`memory.type` threw at once and hid the misspelling that had caused them — and
`rethrowFirstFailure` throws the exception Typesafe Config itself raised, because the tutorial
prints that message as real output three times. `askForTheKeysOfEveryType` is not the declared
set in disguise: it is read only for a block that is refused anyway.

**`memory` defers `MemoryConfig` construction until after `requireNoUnknownKeys` and
`rethrowFirstFailure` (P64).** `readMemory` collects every key and returns a
`Supplier<Optional<MemoryConfig>>` whose `buildMemory` helper runs only once unknown-key and
missing-key checks have passed. That prevents `MemoryConfig`'s constructor range check
(*"max-messages must be greater than 0, was 0"*) from firing before `requireNoUnknownKeys` can
name a misspelling such as `max-mesages` or a stray key beside an invalid bound — the failure
ADR-0056 exists to prevent, and which the reference promises is handled *"at every depth"* —
and lets `buildMemory` attach `llm.<name>` and the value's origin to range failures. Do not
construct `MemoryConfig` eagerly inside `readMemory`. A key belonging to the *other* variant is
asked for on purpose, in `refuseIfSetForType`, so that a documented key is refused in its own
words instead of being reported as one the library does not know.

**An empty configuration is valid and `null` never removes one (ADR-0057, ADR-0058).** No `llm`
block, or one defining no names, gives an empty registry rather than a failure; that is what
lets a reload remove the *last* configuration, which ADR-0014 always promised and the old
refusal made impossible. `llm.<name> = null` and `llm = null` are refused in their own words —
tell an explicit null from a genuinely absent root with `root().containsKey`, not `hasPath`,
which answers false for both. **Do not turn either refusal into a skip**: that converts a
refusal into a silent removal, which is the decision ADR-0058 declined. A `null` *followed by a whole
block* is different, and accepted: the block starts again from nothing (ADR-0076). The parser marks it so
that it takes nothing from below, defaults included, which is why `SnapshotLoader.withDefaults` copies the
keys into a new object first. `block.withFallback(defaults)` looks equal and is not.

**Registry keys are config names, never provider names (ADR-0006).** Two named blocks may share
a provider and differ only in parameters. Change detection is per-name diff by *record
equality* on the parsed config, so `LlmConfig` must be an immutable record with validation
in its constructor/loader — invalid configs unrepresentable.

**`LlmConfig.toString()` is overridden to hide `apiKey`, and `equals` is deliberately not
(ADR-0047).** The component holds the credential *after* substitution, so the generated
`toString()` a record gives you puts a real key into any log line that prints a config or a
bundle — and `LlmBundle` carries the config, so it leaks the same way. Only `toString()` is
redacted: moving the redaction into `equals` would make a rotated key a configuration change
that never reloads, which is why one test asserts both halves at once. The same reasoning
already guards `ConfigSource.id()`, which the library itself prints, and `FixedConfigSource`,
whose generated `toString()` printed the whole text of the layer until P69. **A new record that
holds a layer's text or a resolved value needs its own `toString()`.** The parser is the other
source: its messages quote the text they could not read, and nothing can say which part of that text is
a key. **`ParserRefusal` replaces every one of them (ADR-0074, ADR-0075)**: fixed words of the message
select a sentence of this library, and nothing of the message is passed on. The exception is **not** kept
as the cause, because a logger prints every cause. Do not add the cause back, and do not pass a message on
because it looks harmless. The one that is passed on is `UnresolvedSubstitution`, for the name inside
`${ }`. After a bump of Typesafe Config, a failure in `ParserRefusalTest` means that a message was
reworded: change the marker, not the test.

**Holder API is primary (ADR-0009); reload listeners unsubscribe via `ListenerRegistration`
(ADR-0072).** `registry.get(name)` always returns the current bundle; listeners are optional
and secondary. The classic trap — callers caching a bundle at startup and never seeing reloads
— is documented prominently in the README and the Javadoc; keep it there. `onReload` and
`onReloadFailure` wrap each listener in a unique internal `Registration` entry (identity
equality + `AtomicBoolean`) inside the `CopyOnWriteArrayList` and return a
`ListenerRegistration` (`AutoCloseable`, non-throwing `close()`). Do not simplify the wrapper
away to `list.remove(listener)`: that breaks isolation and idempotency when the same `Consumer`
instance is registered twice.

**Watching directories, not files (ADR-0013, symlink strategy reversed by ADR-0024).**
`WatchService` registers on directories: watch each parent directory once,
treat ENTRY_CREATE and ENTRY_MODIFY identically (editors write via temp-file-then-rename), and
debounce ~300 ms.

**A registration follows the directory, not the path, so once a second the path is resolved again
and compared with what was registered (ADR-0073).** `mv conf conf.old && mv conf.new conf` leaves
the `WatchKey` valid and sends no event; before P69 hot reload simply ended there, with nothing
logged. The comparison is real path **and** `fileKey()`: the path alone does not change in that
case. `ConfigWatcher.group` therefore groups by the path as configured — grouping by the resolved
directory fixes the groups at the start, which is what used to hide a switched `current` link —
and two groups may hold one `WatchKey`, so an event is offered to both and the key is cancelled
only when neither holds it. Two more things on that thread are deliberate: an
`InterruptedException` is logged and ignored, because only `close()` may stop the watcher and the
flag comes from application code; and `ClosedWatchServiceException` is caught around the whole
loop, because registering throws it too.

**Register on the directory containing the configured path itself — the symlink, when it is
one — and NEVER on the resolved real path's directory.** Resolution still happens, to read
the file and to detect that it changed, but never to choose what to watch. The Task 0.8
spike refuted the opposite instruction, which this file carried for months: resolving to the
real path cannot see a Kubernetes ConfigMap swap the link target. The filename filter is
conditional on that — filter by filename for a plain file, but for a symlinked one accept
*any* event in the directory, then re-resolve and compare. An in-place edit of the file such a
link points at, in another directory, is still not seen.

macOS `WatchService` is polling-based internally. Its latency is measured on Linux only and
the gap is stated rather than papered over; do not substitute a plausible figure.

**A latency figure carries the machine it came from, or it is not quoted at all.** "Measured
on Linux, 0.50 ms median" tells a reader nothing they can reproduce or compare against: a
number that depends on the hardware is meaningless without it. The reference and the Task 0.8 entry
quote the watcher figures, and both name the machine — AMD Ryzen 7 7840HS, ext4 on NVMe, Pop!_OS
24.04 (kernel 7.0.11), Temurin 25 — because one machine is not a benchmark. **The README does not
quote them, and is not a second reference (P75)**: it has an example and a link for each feature. A
new detail goes in the reference. `docs/manual/testing.md` is the other page with a rule of its own:
its Java blocks are copied from the test sources of `modelrack4j-examples`, and `TestingGuideTest`
fails when the two differ, so change both.
If you measure something new on this machine, record the machine with it, in `docs/tasks/`.

**Lifecycle (ADR-0014).** A name removed from config is removed from the registry; `get()`
then throws `UnknownConfigurationException`. Superseded bundles are NOT closed in v1 —
in-flight requests may still hold them.

## Scope boundaries (say no to these)

- **Configuring** `AiServices`, `@Tool` methods, RAG retrievers or guardrails from a file —
  code-shaped, not config-shaped. Permanently out of scope (ADR-0003). ***Using* them is not
  out of scope and never was**: they are registered on an `AiServices`, and a bundle holds the
  objects an `AiServices` is built from. The
  documentation said this badly enough to read as a limit on the reader's own application,
  which is what P21 fixed — README and the reference now carry a *What you still write
  yourself* section, and `ConsoleChat`'s `/tools` command runs an `AiServices` proxy with a
  `@Tool` method. Do not let that wording drift back toward "not supported".
- Provider pools / fallback / retry — Resilience4j territory, never.
- `EmbeddingModel` — not in v1 (does not depend on `ChatModel`).
- `ReloadableChatModel` hot-swap wrapper — designed for, deferred to v2. Note hot *reload*
  itself IS in v1 (M3); only the convenience wrapper is deferred (ADR-0011).
- Generic reloadable-config library positioning — Apache Commons Configuration owns that
  space (ADR-0002).

## Working practices for this repo

- **Verify against upstream sources, never from recollection.** That was Phase 0's whole
  point and it outlived the phase: three of its eight verification tasks refuted the premise
  they were written with. Read the artifact with `javap` or `unzip`, query Central, fetch the
  upstream POM. "I believe the API is…" is how this project gets things wrong.
- **That rule covers the numbers you use to describe your own work, and this is where it
  gets broken.** Counts, word deltas, "N places", "the largest", "N precedents" — run the
  command that produces the figure *before* writing the sentence, not after, and prefer the
  measurement to an adjective so the next reader can re-run it. P11 is the cautionary tale.
  Do not read it as "the counts of what to fix were fine and only the write-up drifted" — an
  early draft of that entry claimed exactly this, and an independent review refuted it from
  the entry's own table. One figure went through three wrong versions in a row, each written
  while correcting the previous one, and seven further counts were wrong once each. A
  superlative is a claim; if you have not measured it, do not write it. Note that
  `build/check-docs.py` cannot catch any of this — it checks links, ADR status lines and
  numbering, not whether a sentence is true. The check that did catch it was a session with
  no memory of writing the text, which is the only kind that works here. P14 adds the cheaper
  half of the same rule: three of its findings were enumerations that contradicted their own
  leading number ("seven modules: parent, core, four providers, BOM, examples" is eight), so
  count the list you just wrote before you name its size. And a completeness audit — "every
  public member, 28 of 28" — is true only on the day it runs, so date it or it becomes a
  false claim the next time the API grows.
- **Grepping the figure is not enough; read the whole diff.** The two errors the third review
  of P11 found were invisible to a grep for the number, because the write-up was checked
  against one commit and the work spanned several. One of them was not a miscount at all: the
  entry listed a metaphor it had *written* among the metaphors it had *removed*, and no count
  of anything would have caught it. Before you describe a change, run
  `git diff dev..HEAD` over it and read the output to the end — including when it is long,
  which is exactly when the previous session stopped. **P15 shows the rule reaches a write-up's
  account of its own fix.** P14 wrote that it had put a dated marker on all three of its
  miscounts and had put one on two of them, and named a missing date as the fix for a stale
  completeness audit without adding that date. Neither is a miscount, and both are visible
  only by reading P14's diff against P14's sentences. **P19 adds the next rung: reading the
  diff is not reading the file.** Its `056360d` added a `database)` case at line 28 of
  `build/run-example.sh`, and the two lines that change made stale — the launcher telling
  anyone without a key that `./run-atomic.sh` is *the* free example — sat at lines 76 and
  139, while that diff's last hunk ended at line 55. Three passes read the diff and none saw
  them, because a diff never shows them. When your change touches a file, read that file end
  to end: the lines describing the thing you just changed are exactly the ones a diff hides.
- **An over-claim an ADR corrects can survive in wording the ADR never uses.** ADR-0038's was
  made in four places in four different forms, and took three passes to clear. P14 found two —
  one repeating the sentence ADR-0038 quotes, one a near-paraphrase of it in the example
  ADR-0038 is about — and reported the count as two. The third restated the claim in a
  reader's own terms, in the README's opening pitch, where it had sat since M5 through one
  rewrite of its own paragraph (P15). The fourth was in `LlmRegistry`'s own class Javadoc,
  fifty-two lines above the `get()` Javadoc that contradicts it, and outlasted both passes
  because both scoped themselves to *documentation* and core's `src/main` is not filed under
  that heading (P16). Re-read the passages that *make* a claim, not only the ones that repeat
  its wording, and **read the class the ADR is about, not only the prose about it** — P16's
  own grep over `*.md`, `*.java` and `*.conf` missed the fourth copy, because four wordings of
  one claim share no phrase to grep for. It surfaced only from reading `LlmRegistry` end to
  end for an unrelated check.
- **Prose that was true when it was written is what later code falsifies, and nothing
  re-reads it.** Every false statement P19 found in the manual had been correct on the day it
  was committed. `docs/manual/part-2-reference.md` said `close()` "is safe to call from a
  listener — that case is detected rather than deadlocking", written in P3 (`65b8a4b`) and
  true then: the watcher thread was the only reloader and no reload lock existed. P19 made
  `reload()` public, and that sentence became a deadlock: a probe's `reload()` had still not
  returned when the probe gave up on it after fifteen seconds, and only an interrupt released
  it. The reference said `ConsoleChat` needs "one provider key", written in P4 (`d487fed`)
  and falsified by P18 (`1be72e4`), which created `examples.conf` with two providers and made
  it the default — it stayed false through a whole item before anyone looked. So when you
  change what the code *does*, go and find the sentences that describe the old behaviour. Do
  not grep
  for the words your new code uses: the stale sentence and the new mechanism share no
  vocabulary, which is why every one of these was found by reading rather than by searching.
  A completeness audit cannot help here either — enumerating the API finds a member no
  document mentions, and is structurally blind to a member some document describes wrongly.
- **And some of it was never true: a wrapper makes claims about code it does not contain.**
  P18 built `build/run-example.sh` over five Java mains and gave `run-chat.sh` and
  `run-council.sh` one shared `takes_config` flag, so a single branch printed ConsoleChat's
  wording for both: "Pass several files to see layering". `ThreeModelCouncil` has rejected
  anything but one argument since M2 (`d382c16`), and that `args.length != 1` was sitting in
  the file at `1be72e4`, the commit that promised the opposite. The sentence was false the day
  it was written, contradicted by code nobody opened. The other P18 defect in the same file
  needed a different check again: a configuration path was verified against two directories
  and then handed verbatim to a Maven run that looks in one, which no amount of reading
  reveals and the first run from another directory does. So when you write something that
  describes code elsewhere — a script's help, a README command, a manual's account of an
  example — open that code, and run the thing in the configuration your text claims to
  support. **P26 is the same rule one step further in: paste the output that command
  produced, not output from a neighbouring one.** Step 7 of the tutorial showed the library's
  `WARN` for a rejected reload above the `mvn -q … exec:java` command that suppresses it —
  genuine output of some run, but not of the run the page prints. Nothing about the text
  looked invented, which is why every documentation pass since P3 read past it; only running
  the printed command and comparing the terminal to the page found it.
- **User-facing prose has a register, and it is not this file's (ADR-0039).** The README,
  `docs/manual/`, public Javadoc, the commented `.conf` examples, `CONTRIBUTING.md` and the
  CHANGELOG are written for a technical reader at roughly B2 English who does not read it as
  a first language. Two tests per sentence: would a reader who does not yet know the
  mechanism parse it, and would a non-native reader parse it without a dictionary? Brevity
  stays the default — what the rule constrains is compressing meaning into metaphor or idiom,
  not length. **`docs/adr/`, `docs/tasks/` and this file are deliberately exempt**: their
  readers already hold the context, and an accepted ADR's body cannot be edited anyway. Do
  not "fix" their register, and do not let a user-facing paragraph drift back toward it.
- **A task's exception lands in its `Future` and nowhere else, and a test that drops the
  `Future` cannot fail.** `pool.submit(...)` swallows an `AssertionError` from the task
  itself: the thread dies, its siblings carry on, and a suite asserting only an aggregate
  counter stays green. Keep every `Future` and end with
  `assertThatCode(f::get).doesNotThrowAnyException()`. **The project has now met this three
  times** — `ConfigSourceTest` wrote the rule in a comment, P35 fixed it in `AtomicSnapshot`,
  and P36 found `ReloadTest.getIsSafeDuringReload` — the test defending ADR-0038 — still
  doing it, green while a reader detected a torn bundle. Neither earlier pass looked at the
  file next door. Related: never assert inside a `finally` that follows work which can fail,
  because the assertion replaces the failure; `pool.shutdown()` there takes an
  `if (!awaitTermination(...)) shutdownNow();`, and the check belongs after the `try`.
- **`docs/tasks/open-decisions.md` needs the owner.** Ask; do not decide unilaterally. A new
  entry there is a question for the owner, not work to pick up, and an entry marked
  `Needs decision` blocks the code that depends on it rather than inviting a guess. **D1–D11
  are all settled.** Read the
  file for the current list rather than trusting this sentence — it said "all settled" for a day
  after two entries had been added (P29). D7 to D11 were each added with this line changed in the
  same commit, which is the only thing that keeps a sentence like this true.
- The §2 decision table in the owner's original specification is closed: do not reopen
  those choices without asking. The ADRs carry the same decisions with their reasoning.
- Milestones run M0 → M6 in `docs/tasks/milestones.md`; v1 was done at M5, and M6 gained its
  own entry on 2026-09-02 when its trigger fired. Post-v1 work is P1… in
  `docs/tasks/post-v1.md`.
- **The repository is public (ADR-0034).** Secret discipline is pre-push, not pre-release,
  and `brainstorm/` is a confidentiality boundary rather than a convention. Checks that read
  the working tree answer "does it work here", not "does it work for someone cloning" — the
  two came apart the day it went public.
- **Do not grow the `NOTICE` file.** Apache 2.0 §4(d) binds every downstream redistributor
  to carry its contents forever, so it is four lines on purpose (ADR-0035). It ships inside
  every jar via a `<resources>` entry in the parent POM — and that entry *replaces* the
  default `src/main/resources` rather than adding to it, so the default is restated there.
  Deleting it as redundant silently empties every provider's `META-INF/services` file and
  breaks `ServiceLoader` with no compile error.
- The `java-best-practices-modern` plugin skill is enabled for this project; use it for
  non-trivial Java. It is version-aware and loads exactly one profile: **this project is
  Java 17**, so the profile is `java-17` and everything from 21 on — pattern matching for
  `switch`, record patterns, virtual threads, `ExecutorService` in try-with-resources — is
  unavailable however new the local JDK is. `CONTRIBUTING.md` carries the human-readable half
  of the same rule, stated as an idiom rather than as a tool, because an outside contributor
  has no access to the skill.
