# Post-v1 work

Work taken on after [M5](milestones.md#m5--release-readiness) closed v1, which is neither a
verification task nor a milestone. Items are numbered `P1`, `P2`, … and, like every other
identifier here, are never renumbered.

Milestones describe what v1 had to contain. This file is for everything that comes after
without belonging to the one milestone that is still scheduled (M6, publishing).

---

### P1 — Console chat example

**Status:** Done 2026-08-23 · **Branch:** `task/p1-console-chat-example`

An interactive example: read the configuration layers, list every configured name in a
menu, let the user pick one, chat with it in the terminal, and return to the menu with a
command.

**Why it is worth having.** The library's headline behaviour — edit a file, and a running
application picks it up without a restart — is pinned by 17 reload tests and is still
completely abstract until you watch it happen. `ThreeModelCouncil` asks each model one
question and exits, so it never observes a reload. Nothing in the repository did.

#### Built

`ConsoleChat` in `modelrack4j-examples`. Commands are `/menu` to go back to the list and
`/exit` to leave.

It uses each optional part of the bundle when it is present and skips it when it is not:
streams when a `StreamingChatModel` was configured, moderates the question on the way in
when a `ModerationModel` was, and keeps conversation history when a `memory` block was —
printing *"no memory configured: each turn is independent"* when there is none, because that
is what that configuration actually means and it is better said than silently demonstrated.

It calls `registry.get(name)` **once per turn**, which is the habit
[ADR-0009](../adr/0009-holder-api-primary-listeners-optional.md) exists to encourage, and
the reason the reload is visible at all.

**Three behaviours were driven end to end with dummy keys**, so no money was spent and no
provider was contacted beyond the rejected authentication:

| Driven | Observed |
|---|---|
| menu → chat → `/menu` → menu → `/exit` | the loop, and the choice accepted by number or by name |
| a block **added** to the file mid-session | `[config reloaded: updated=[] added=[DEMO] removed=[]]`, and the next menu listed four models instead of three |
| the block **being chatted with** removed | `removed=[SH]`, then `[SH is no longer configured — back to the menu]`, and a menu of two |

The second and third are the interesting ones: they are
[ADR-0014](../adr/0014-lifecycle-of-removed-names-and-superseded-bundles.md)'s lifecycle
rules, seen rather than asserted.

#### Found — the example is the first code that could hit this

`chat()` looked up the bundle once on entry, to get the memory provider, and that call was
outside any `catch`. A name removed between the menu being drawn and the choice being made
would therefore terminate the application with an `UnknownConfigurationException` stack
trace, rather than returning to the menu the way the per-turn lookup does.

The window is small and the bug is real: a watched file can change at any moment, which is
the entire premise. It is fixed, and it is the sort of thing only an interactive consumer
finds — every test in the suite knows exactly when its own config changes. Worth remembering
the next time an example looks like decoration rather than coverage.

#### Not covered

The streaming, moderation and memory paths have **never run against a live provider** — the
same gap the integration tests still have. With dummy keys the request is rejected at
authentication, so what is proven is that the code takes the right branch and reports the
failure without ending the session.

---

### P2 — A short description per configuration

**Status:** Done 2026-08-23 · **Branch:** `task/p2-configuration-description`

An optional `description` key on each named block, and the examples updated to show it.

**Why.** Names are short because the application types them on every lookup, which leaves
`SL`, `SH` and `CR` meaningless to everyone who did not write the file — including the
console menu [P1](#p1--console-chat-example) had just added, where three initials were the
only thing on offer.

#### Built

`LlmConfig` gains `Optional<String> description`, read from `description` in the block. The
library never reads it: it exists for menus, admin screens and operators.

**Two edges, both pinned by tests:**

| Case | Behaviour |
|---|---|
| `description = ""` or `"   "` | rejected, and the message names `description = null` as the way to clear one |
| `description = null` in a higher layer | clears a description set lower down — HOCON's null removes the key, so `hasPath` is false |

The second is a claim the first one's error message *makes*, so it has its own test in
`LayeredResolutionTest` rather than being assumed to work.

**The design question was whether it belongs in the diff**, settled as
[ADR-0032](../adr/0032-description-is-part-of-the-config-record.md): it is an ordinary record
component, so editing prose alone rebuilds that one bundle. Excluding it would have meant
hand-writing `equals` on a record, breaking [ADR-0006](../adr/0006-named-configurations-with-per-name-diffing.md)'s
one-sentence rule, and — the part that decided it — leaving `config().description()`
returning superseded text forever, which is a stale read with no signal.

**Examples updated:** the console menu prints the description under each entry and in the
chat greeting, `ThreeModelCouncil` prints it under each header, and `council.conf` carries
one per block. In the README's quick start the descriptions replace the trailing `#` comments
that were doing the same job less usefully.

#### Found

Adding the description to the console's greeting reintroduced the exact bug
[P1](#p1--console-chat-example) had just fixed: a second `registry.get(name)` outside the
guarded lookup. Caught before commit, and fixed properly this time — one guarded lookup now
serves the whole greeting, with a comment saying why a second call does not belong there.

Twice in two days on the same three lines suggests the shape is the hazard, not the
attention: `get()` reads mutable shared state and looks exactly like reading a field.

---

### P3 — The manual

**Status:** Done 2026-08-23 · **Branch:** `task/p3-manual`

A developer and user manual in `docs/manual/`: [Part 1](../manual/part-1-tutorial.md), a
tutorial built on the two runnable examples, and [Part 2](../manual/part-2-reference.md), the
reference.

**Why it is separate from the README.** The README answers *what is this* in five minutes and
has to stay that length. Nothing answered *how do I actually use it*, and nothing at all
documented the schema completely — the key table in the README is a summary, and the Javadoc
is organised by type rather than by task.

#### Built

Part 1 runs from an empty directory to a console chat that hot-reloads, in ten steps:
install, first config, first conversation, adding a model **while it runs**, memory and
streaming, three deliberate validation failures, a deliberately broken file, layering, the
three-model council, and finally the dependency and ten lines of Java for the reader's own
project.

Part 2 is the reference: concepts, the complete key table, layering rules, memory and the
token-cost rule, the full API surface, exactly what a reload guarantees, the watcher's
behaviour and measured latency, the logging table, the provider matrix with per-provider
notes, the SPI, threading and lifecycle, scope boundaries, an eleven-row troubleshooting
table, and versioning.

**Every command and every output block in Part 1 was run before it was written.** The outputs
are captures, not reconstructions — including the three validation failures, whose exact
messages are quoted, and the reload sequence. Where output depends on a model's answer the
page says so rather than inventing a plausible one.

#### Found — two things, both from running the documented commands

1. **The examples' own `mvn exec:java` instruction was incomplete and would fail.**
   `exec:java` resolves `modelrack4j-core` from `~/.m2`, not from the reactor, so without a
   prior `mvn install` it runs against whatever stale jar is there — which surfaced as
   `NoSuchMethodError: LlmConfig.description()` from the version installed before
   [P2](#p2--a-short-description-per-configuration). The Javadoc on both examples now shows
   the `install` step, and the tutorial explains why, since the error message names nothing
   that would lead you there.
2. **`exec-maven-plugin` was unpinned.** Being invoked only from the command line, it was
   never declared, so plugin-prefix resolution took whatever was newest on Central — a
   different build on two machines and on two days. Pinned at `3.6.3` in the parent's
   `pluginManagement`.

Both are the kind of defect that only appears when someone runs the instructions instead of
reading them.

---

### P4 — Two examples for the two undemonstrated strengths

**Status:** Done 2026-08-24 · **Branch:** `task/p4-strength-examples`

The README claims four strengths. An audit found two of them had no runnable demonstration
at all: **the provider becoming configuration**, and **snapshot-wide reload atomicity**. The
second is the subtlest thing the library does and a reader simply had to take it on trust.

#### Built

**`AtomicSnapshot` — the guarantee made visible, for free.** `SL` and `SH` are both tagged
`gen-1` in their `description`. Four threads read the pair as fast as they can while a single
save changes **both** blocks to `gen-2`. Measured on this machine:

```
pairs observed, in the order they first appeared:
  1.  SL=gen-1  SH=gen-1                73,753,045 samples
  2.  SL=gen-2  SH=gen-2               169,238,048 samples

torn pairs (SL and SH from different generations): 0
```

243 million observations, no mixed pair. It reads configuration only — literal credentials,
no request ever sent — so it is **the only example that needs no API key and costs nothing**,
which makes it the one to hand someone who wants to see something work in thirty seconds.

**Corrected 2026-08-26 by [P9](#p9--the-three-things-that-had-to-be-right-before-a-first-release),
pointer added by [P14](#p14--a-coherence-pass-over-the-tracked-documentation).** No mixed pair
observed is not the same as no mixed pair possible. P9 measured about two per million pairs of
`get()` calls under a much higher reload rate; this run reported zero because one save gives
the window a single chance to open. The example now samples both ways and prints both
columns.

**It was verified by being made to fail.** A demonstration that cannot fail proves nothing, so
`reload()` was temporarily sabotaged to publish `SL` five milliseconds before the rest of the
snapshot. The example immediately reported the torn pair it exists to catch:

```
  2.  SL=gen-2  SH=gen-1                    28,342 samples
torn pairs (SL and SH from different generations): 28342
TORN — this is a bug: the snapshot swap is no longer atomic.
```

The sabotage was reverted from a backup; `git diff` confirmed the tree clean afterwards.

**`ProviderSwap` — the headline claim, demonstrated.** Asks a question, rewrites the file from
`provider = anthropic` to `provider = openai`, waits for the reload, and asks the same
question through the same method. The output moves from `AnthropicChatModel` to
`OpenAiChatModel` with no recompile and no restart. `ask()` names no provider, imports no
provider type and has no branch — it cannot tell who answered, which is the point.

Without both keys it explains what it needs and exits rather than failing, and points at
`AtomicSnapshot` as the free alternative. A rejected key is caught and reported per call, so a
bad credential does not hide the swap the example exists to show.

#### An outside review, and the regression it caught

`/code-review` over the whole branch, by a reader with no memory of writing it. Seven
findings; the first is the most serious defect this item produced.

**`parseString` silently disabled HOCON `include`.** `include "sibling.conf"` resolves
relative to the file that contains the line, and only `ConfigFactory.parseFile` knows which
file that is. Reading a file's bytes and parsing them as text moves the includer to the
classpath — and because an include is **allow-missing by default, nothing throws**: the
included block simply disappears. An existing user whose `llm.conf` includes `models.conf`
would have upgraded into a registry quietly missing those names.

Measured rather than argued, and the first attempt at measuring it was wrong: the experiment
put the configuration directory on the classpath, where `parseString` found the include after
all and the result came out backwards. Run again with the directory off the classpath,
`parseFile` resolves the include and `parseString` does not.

`ConfigLoader` now parses a file source with `parseFile` and everything else with
`parseString`. The `instanceof` that chooses is deliberate and is now in ADR-0042, in
`CLAUDE.md` and in the manual: an include is a directive about a *directory*, and a layer with
no directory of its own has no answer to give. There is a regression test, checked to fail
without the fix.

**Four smaller ones, all real.** `close()` promised that no listener runs after it returns,
which `FileChangeNotifier` only best-efforts — its join times out after five seconds — and
which a third-party notifier never promised at all; the Javadoc now says what is actually
guaranteed. A user-supplied notifier was dropped unclosed when a *layer* was invalid, because
`chooseNotifier()` runs before the load; the same ownership rule now covers that path.
`FileConfigSource.id()` was the raw path, so `a.conf` and `./a.conf` passed as two layers
while the same file listed twice was rejected; the id is now absolute and normalised.
`CLAUDE.md` still told the next session to use `ConfigFactory.parseFile(...)` *only* — the
instruction ADR-0042 had just reversed — and said nothing about `ConfigSource` or the reload
lock, so a future session would have undone both. Fixed in this commit, which is what
`CLAUDE.md` asks for.

**Two in this entry's own write-up.** The mutation-testing line said "147 mutants, 146 killed"
and then described a timeout, which leaves 148 out of 147 — the P14 pattern, and self-refuting
from its own numbers. It also read "Two further / further mutant timed out", a botched edit
that **a grep for `further further` does not find, because the duplication spans a line
break**. That is the "read the diff, do not grep it" rule turned on the person applying it.

**One the review got half right.** It reported that `origin().filename()` is `null` because of
`parseString`. `filename()` is indeed `null`, and the cause is `setOriginDescription`, which
replaces it — measured on both routes. The finding stands, the explanation did not.

**And one consequence the mutation run reported immediately.** With the loader parsing files
through `parseFile`, `FileConfigSource.text()` stopped being called by the library at all and
came back `NO_COVERAGE` on both its lines. It is still public behaviour through the interface,
so it now has its own tests — the UTF-8 read, the re-read, and the message for a file that is
not there.

#### A fifth example, because the two new features had none

Every v1 feature has a runnable example; P19's two did not, which is the gap
[P18](#p18--the-distance-between-arriving-and-running-something) exists to close.
`DatabaseSource` holds its configuration in memory instead of in a file, standing in for a
row, and calls `reload()` itself. It shows all four answers `reload()` gives — a name added, a
name updated, nothing changed, and a rejected reload after which the previous configuration is
still live — and it needs no key and sends no request, like `AtomicSnapshot`. `run-database.sh`
joins the four launchers, and `docs/manual/part-1-tutorial.md` gained the section the reference
already had: the tutorial is where reload is *taught*, and it only knew about files.

The first version of the example was wrong in a way only running it showed. Step 2 announced
"the user edits SL" and edited both names, because it rewrote the text with a string replace
that matched the identical `SH` block as well. It now builds each block from a name and a
model name, and prints `updated=[SL]`.

#### An accepted ADR was edited, deliberately

ADR-0042 never mentioned includes, and the fix above is exactly the kind of consequence its
*Consequences* section is for. The body of an accepted ADR is frozen, so this needs saying
plainly: **it was edited anyway**, because it has never been on `main`, is referenced from
nowhere outside this branch, and is part of the same unmerged change as the code it describes
— the same reasoning `CLAUDE.md` applies to renumbering an ADR before it is pushed. Once this
merges, the freeze applies normally and a further correction goes in a new ADR.

#### What the manual was still missing, found by enumerating the API rather than reading it

The reference promises *"every configuration key, every public method"*. Asked whether the
manual needed more, the answer came from `javap` over the built jar rather than from reading:
**17 public types, 67 public methods, and 2 undocumented.** Methods, not members: the count
excludes the 9 public constructors, and counting those too gives 76. The rule matters more
than the number, because without it the figure cannot be re-run — a later check read
"members" literally, got 76, and started writing a correction to a figure that was right.
To reproduce it: unpack the built core jar, run `javap` over every class in it, keep the
members of the types `javap` prints as `public`, and drop `equals`, `hashCode`, `toString`
and the enum's `values` and `valueOf`.

Four gaps, three of them introduced by this item:

- **`FileChangeNotifier` appeared nowhere.** A public class with three public methods, added by
  this item, named in no document. It now has its own table under *Asking for a reload*, and
  *The watcher* opens by saying that the watcher **is** that class — one implementation of
  `ChangeNotifier`, not something intrinsic to the registry.
- **The *Concepts* table defined a layer as "One configuration file".** The first definition a
  reader meets, contradicting the rest of the page. A layer is now text given as a
  `ConfigSource`, and *Notifier* joins the table beside it.
- **Three new failure modes had no troubleshooting row**: `watch(true)` refused for layers that
  are not files, two layers sharing an id, and an `include` in a non-file layer that adds
  nothing and says nothing. The last is the one a reader would never diagnose alone, because
  HOCON treats a missing include as success.
- **`UnknownConfigurationException.configurationName()`**, open since
  [P16](#p16--a-third-coherence-pass-and-the-surface-the-first-two-searched-past), is now named
  in the row that already sends readers into that `catch`.

**The two that remain undocumented are P16's, and stay open on purpose.**
`LlmConfig.fromBlock` and `MemoryConfig.unknownType` are accidental API surface, and P16's
reasoning holds: documenting them would make the accident permanent, and narrowing them is an
API change wanting its own item. One new fact for whoever takes it: **`unknownType` cannot
simply be made package-private**, because `MemoryConfig` is an `interface` and a `static`
method in an interface is implicitly public. Narrowing it means moving it out of the
interface. This also settles a claim made while reviewing P16 and reported as a miscount —
that `unknownType` was already package-private and P16 had counted three where there were two.
**P16 was right and that claim was wrong**: `javap` prints `public static`.

This audit is true on **2026-08-31**, and stops being true the next time the API grows. It
was re-run unchanged after the fourth review pass, which added no public member.

#### Verified

`AtomicSnapshot` end to end, including its failure mode. `ProviderSwap` end to end **except
the two answers**: run with dummy credentials, both requests reached their provider and came
back rejected at authentication, which proves the whole path including the network — only a
valid-key response is unproven, the same gap the integration tests still have.

#### The manual, updated with them

Its index claimed "the two runnable examples" and there are now four — the kind of line that
goes stale silently. Replaced with a table of all four and what each costs to run, since the
free one is the useful thing to know.

Two real gaps closed at the same time. Part 1's step 4 now shows that the same edit which adds
a model also **changes its provider** — three lines and a save, pointing at `ProviderSwap` for
the unattended version. The tutorial had never demonstrated the library's headline claim.
Part 2 gained an `Examples` section: one row per program, what it demonstrates, and what it
needs, including the note that `AtomicSnapshot`'s zero is a measurement rather than a
decoration because sabotaging the swap makes it report tens of thousands.

#### Completeness pass on Part 2

Audited mechanically rather than by reading, **on 2026-08-24**: every public API member
(28 of 28) and every configuration key the loader reads (14 of 14) was documented that day.
A completeness audit is true only on the date it runs, and this one stopped being true two
days later — [P9](#p9--the-three-things-that-had-to-be-right-before-a-first-release) added
`snapshot()` and `LlmSnapshot`, and
[P14](#p14--a-coherence-pass-over-the-tracked-documentation) found the reference had never
taken them. The date is added by
[P15](#p15--a-second-coherence-pass-and-what-the-first-one-missed): P14 named the missing
date as the fix and applied it to M5's capture, not here. One real hole —
`grep -cE "modelrack4j-bom|<dependency>|artifactId"` returned **0**, so a reference manual
never said what to put in a POM. Added a `Dependencies` section: the BOM import, one artifact
per provider, the rule that core knows no providers, core's actual dependency tree, and the
reminder that an SLF4J binding is required or every rejected-reload warning is discarded.

Two threading facts were also missing and are the kind asked once and needed answered:
listeners may be registered at any time from any thread (the lists are copy-on-write), and
registering one never replays a reload that already happened.

Part 1 gained four sentences of orientation. It opened with *"Forty minutes, start to
finish"*, which serves a reader arriving from the README and strands one arriving from a
shared link. It now states what the library is for and hands the argument back to the README's
`Why` rather than repeating it — purpose, not pitch. Part 2 deliberately gets none of this; a
reference opens with concepts.

> The orientation paragraph originally linked the README's `Should you use this?` as well.
> That anchor lives on a different unmerged branch, so the link checker caught a cross-branch
> dependency that would have dangled if the two merged out of order. Removed the second link
> instead of sequencing the merges: the README's `Why` already ends with a bridge to that
> section, so one link does the work and P4 stays independently mergeable.

#### Not done

The examples module still depends on OpenAI and Anthropic only, so nothing exercises Gemini or
GLM. Adding them is easy; making a *demo* out of them is not, because mandatory `${VAR}`
substitution is all-or-nothing per snapshot — a four-provider example file needs all four keys
or nothing loads. Not worth solving for a demonstration.

---

### P5 — Repository hygiene: ignore rules and a contributing guide

**Status:** Done 2026-08-24 · **Branch:** `docs/gitignore-and-contributing`

Two items from the pre-publication verification, both small and both only mattering once the
repository is visible ([D2](open-decisions.md#d2--repository-visibility)).

#### Built

**`.gitignore` now covers credential-bearing local files.** It previously listed only
`brainstorm/`, `target/`, IDE directories and `.DS_Store`. Added `local.conf`,
`*.local.conf`, `.env`, `.env.*`, `application-local.*` and `**/secrets.*` — deliberately
wider than the files this project happens to use, because the library's entire domain is
configuration files holding API keys.

Also added `.claude/settings.local.json`, which was previously ignored **only by the author's
global ignore file** (`~/.config/git/ignore`). That does not travel: on any other machine, or
a fresh clone, it would appear untracked and could be committed. The shared
`.claude/settings.json` is deliberately left committable.

**The rules were tested rather than assumed, and one gap was found that way.** `git check-ignore`
against twelve representative paths showed `*.local.conf` does **not** match a file named
plainly `local.conf` — which is exactly the name [Part 1 step 8](../manual/part-1-tutorial.md)
of the manual tells the reader to create for their developer override. Added as its own
entry. Reading the pattern would not have caught it.

**`CONTRIBUTING.md`, deliberately short.** Its job is defensive: to make "open an issue first"
the obvious path, so an unsolicited large pull request that does not fit the scope never has
to be declined after the work is done. It points at the README's out-of-scope list and at
`docs/adr/` for the "would you take a PR for X?" questions those already answer, states that
the default build must pass offline with no keys, and repeats the house rule that a test which
cannot fail is worse than no test.

---

### P6 — The integration tests against live APIs

**Status:** Done 2026-08-24 · **Branch:** `fix/it-model-ids`

`mvn -Pintegration verify` had never reached a provider. Both of its guards were verified in
[M4](milestones.md#m4--gemini-and-glm) — the profile, and the per-class key check — but the
payload behind them had never executed, so every claim about the four provider factories
rested on unit tests against fakes. This was the last thing in the project resting on code
that nothing had ever run.

#### Result

All four pass, in one run of the documented command:

```
mvn -Pintegration verify                                     BUILD SUCCESS

openai     gpt-5-mini          Tests run: 1, ... Skipped: 0    3.272 s
anthropic  claude-sonnet-4-6   Tests run: 1, ... Skipped: 0    1.695 s
gemini     gemini-3.6-flash    Tests run: 1, ... Skipped: 0    3.225 s
glm        glm-5.3             Tests run: 1, ... Skipped: 0    2.441 s
```

`Skipped: 0` on every row is the part that matters: it distinguishes *ran and passed* from
*silently skipped because a key was absent*, which is the failure mode the second guard makes
possible and which looks identical in a build summary.

#### Changed

Two model IDs in integration tests, one line each. Nothing in `src/main` changed; no
user-facing string ever named either model.

- `gemini-2.5-flash` → `gemini-3.6-flash`
- `glm-4.6` → `glm-5.3`

#### What the failures taught, which is most of the value

Three of the four failed before they passed, and **every failure landed past everything this
library is responsible for.** In each case the config parsed, `${VAR}` resolved, validation
passed, the `ServiceLoader` found the factory, the factory built a real client, and the
provider authenticated the credential — then refused for its own reasons.

1. **OpenAI — `insufficient_quota`.** An unfunded account. Diagnostically this was the most
   useful failure of the three: it is a *post-authentication* error, so it proved mandatory
   substitution had carried a real key all the way to an authenticated HTTP call. An
   unresolved `${OPENAI_API_KEY}` throws `ConfigException.UnresolvedSubstitution` and never
   reaches the network at all.

2. **Gemini — `404`, model retired.** *"This model models/gemini-2.5-flash is no longer
   available to new users."* [M4 predicted exactly this](milestones.md#m4--gemini-and-glm):
   `langchain4j-google-ai-gemini` ships no model-name enum, so that string was recorded as the
   one in the milestone that only a live call could verify. It was, and it had rotted. The
   three providers whose IDs came from an upstream enum were the three that did not.

3. **GLM — `余额不足或无可用资源包，请充值。`** Read as an unfunded account, and that reading
   was wrong: the same key succeeded immediately on `glm-5.3`. The resource package covers
   5.3 and not 4.6, so the balance error was **model-scoped, not account-scoped** — a
   distinction the message does not draw and which cost one wrong diagnosis.

#### Findings recorded elsewhere

**Exception types are not portable across providers → [ADR-0033](../adr/0033-provider-exceptions-pass-through-untranslated.md).**
OpenAI's out-of-credit arrives as `RateLimitException`; GLM's arrives as `ZhipuAiException`.
The same real-world condition, two types, decided by which provider the configuration names.
The ADR settles that they pass through untranslated and fixes the swap guarantee at its true
width — construction, not invocation — and the README and manual now say so.

**`glm-5.3` is not in the upstream enum.** `ChatCompletionModel` in
`langchain4j-community-zhipu-ai-1.19.0-beta29` has `GLM_5_1`, `GLM_5`, `GLM_4_7`, `GLM_4_6`
and no `GLM_5_3`. `GlmProviderFactory` passes `config.modelName()` through as a raw `String`,
so this works — but GLM's model name is no longer enum-checked, and it joins Gemini's as a
string only a live call can verify. M4's note is corrected in place.

#### Left alone deliberately

`GeminiProviderFactoryTest` and `GlmProviderFactoryTest` still name the old IDs. They never
touch the network, and beside `api-key = "k"` the string is plainly a stand-in rather than
exemplary configuration. Changing them would be churn in tests whose point is that any string
passes through.

> **2026-09-03 (P25):** the `api-key = "k"` this paragraph points at is gone.
> `GlmProviderFactory` now requires a GLM key to have the shape its own token builder needs,
> so `GlmProviderFactoryTest` carries conforming keys. The argument about *model* names is
> unaffected — those still pass through as any string.

#### Still open

**The ITs run four providers but assert only `isNotBlank()`** — correct, since model output is
not deterministic, but it means these tests prove *reachability*, not correctness of anything
the model said.

**`claude-sonnet-5` and `gpt-5.1`** — the IDs the README tells readers to copy — are still
exercised only by `ProviderSwap`, not by any IT. The ITs deliberately name cheaper models, so
running them does not cover the advertised ones.

**A model ID can rot at any time**, and now two of the four are outside upstream's enums. That
is a standing maintenance cost of the integration suite, not a defect: it is the suite doing
its job.

---

### P7 — Closing out the outside review of the public repository

**Status:** Done 2026-08-25 ·
**Produced:** [ADR-0035](../adr/0035-ship-a-notice-file-for-attribution.md),
[ADR-0036](../adr/0036-claude-md-is-local-only.md)

The repository went public on 2026-08-25 ([D2](open-decisions.md#d2--repository-visibility),
[ADR-0034](../adr/0034-the-repository-is-public-before-it-is-released.md)). An outside review
followed, reading only what a stranger could see: `README.md`, the ADR index, and the manual
index. Ten findings, investigated one at a time against the actual files.

#### What the investigation found

Two findings did not survive contact with the code, and the more interesting one failed in
the project's favour.

**Core is not accumulating dependencies.** The review reasoned from the ADR index that core
had taken on the `langchain4j` aggregate, `com.typesafe:config` and `slf4j-api`, and that the
cumulative effect worked against the original "`langchain4j-core` only" goal.
`mvn dependency:tree` says otherwise: core's whole compile scope is **eight artifacts**, and
the aggregate contributes exactly one jar with **no new transitive dependency at all**. The
number is now recorded in [M0's verification block](milestones.md#m0--skeleton-and-ci).

> **Corrected 2026-08-28 by [P14](#p14--a-coherence-pass-over-the-tracked-documentation).**
> This said "six artifacts" and M0 copied it. The tree has eight: `langchain4j-core`, its
> three Jackson jars, `jspecify`, the aggregate, `com.typesafe:config` and `slf4j-api`. The
> finding this paragraph reports — that core is not accumulating dependencies and the
> aggregate costs one jar — is unaffected.

**Nothing contradicted anything on GLM token estimation.** The review read ADR-0021's title
("token estimation is universal") against the README's provider table (GLM: none) and
concluded one must be wrong. Both are right. `GlmProviderFactory` returns `ABSENT`, the README
matches it, and ADR-0021's body is correct *for its date* — it surveyed four modules before
the GLM route was settled and deliberately kept `ABSENT` representable against exactly this
outcome. What was missing was one status line: ADR-0021 handed amendment pointers to ADR-0004
and ADR-0010, then never received its own when ADR-0022 falsified its premise the same way.

**Every model identifier a reader is told to copy still resolves.** Re-checked live against
all three provider APIs on 2026-08-25. The retired strings survive only in unit tests, which
never make a call, and in dated records here.

**The Spring Boot / Quarkus comparison still holds.** Both upstream pages re-fetched the same
day and scanned for `reload`, `refresh`, `restart` and `hot`: zero occurrences on either. One
objection to expect anyway — a Quarkus user may point at dev-mode live reload, which is a
Quarkus feature rather than a documented capability of the LangChain4j starter.

#### The two decisions it forced

**[ADR-0035](../adr/0035-ship-a-notice-file-for-attribution.md) — a `NOTICE` file after all.**
[ADR-0017](../adr/0017-apache-2-0-license.md) had ruled one out, and it had genuinely weighed
the question — but only as *"does a NOTICE carry attribution someone else is owed?"*, the
vendored-code case. It never asked whether a NOTICE makes a **fork credit this project**,
which is a goal the owner holds and which has a different answer: §4(c) protects source
headers only in the Source form, so **§4(d) is the only clause in the licence that follows the
work into a binary** — and it is conditional on a NOTICE existing. `LICENSE` and `NOTICE` now
ship inside `META-INF/` of every jar, verified by reading them back out of the built
artifacts.

**`CLAUDE.md` — untracked, then reversed within hours.**
[ADR-0036](../adr/0036-claude-md-is-local-only.md) removed it from the tree, arguing that it
summarises `docs/` and can drift against it.
[ADR-0037](../adr/0037-claude-md-is-tracked-and-maintained.md) supersedes it and puts the
file back. Both steps are recorded because the reason the first was wrong is the useful part.

Two things surfaced after ADR-0036 and together they reverse it.

**Untracking removes nothing.** `CLAUDE.md` is in the first commit and in the head commit of
all 26 merged pull requests, which GitHub serves at `refs/pull/N/head` permanently — a
force-push does not touch them. Verified by fetching PR #4's head and reading the file out of
it, 11,222 bytes. Rewriting `main` would change 28 SHAs and leave it exactly as reachable;
the only complete removal is deleting and recreating the repository, which destroys the pull
requests and their review history. So the privacy question was never live.

**The file was materially false in four claims in its opening section** — "no code exists
yet" against 27 `src/main` Java files, "no POM and no source tree" against seven modules, "no
remote configured" against 26 merged PRs, and "ADR-0002 … ADR-0014" against 37 ADRs. Worse,
its watcher guidance still said *"resolve symlinks to their real path"*, which
[ADR-0024](../adr/0024-watch-the-symlink-s-directory-not-its-real-path.md) reversed after the
Task 0.8 spike. A session following it would have reintroduced a fixed bug.

**Which inverts ADR-0036's argument.** Drift is a reason to track, not to hide: a tracked
file changes through pull requests and gets read, an untracked one drifts with no reviewer
and no diff. `CLAUDE.md` reached four false statements *while nominally tracked* because
nobody treated it as a document with an audience — untracking would have removed the only
mechanism that could catch that and left the false version as the last public copy. The file
is now current, and a stale instruction in it counts as a defect.

#### Left alone deliberately

**The tutorial was not reordered.** The review suggested restructuring so the free part comes
first. It already did — steps 1 and 2 send no request. What was missing was the label, and the
distinction that was actually doing the discouraging: every step needs an API key to be *set*,
because substitution is mandatory, but only four need it to be *funded*. Reordering would break
every anchor and the "every command was run before it was written down" guarantee, to buy
something labelling already buys.

**The cost is quantified in requests, not money.** About a dozen short prompts, three of them
in step 9. Dollar figures depend on pricing pages that move and that nothing here can
re-verify; a request count is checkable from the page itself.

#### Still open

**`CLAUDE.md` now carries a standing obligation.** Every change that invalidates a line in it
must fix that line in the same commit. That is the cost ADR-0036 was trying to avoid paying,
and it is cheaper than guidance that quietly instructs the next session to undo finished work.

**ADR-0036's body still describes a dead link in ADR-0025** that is alive again, its target
being tracked once more. That body is frozen and stays as written;
[ADR-0037](../adr/0037-claude-md-is-tracked-and-maintained.md) is where a reader learns it was
reversed. The supersede mechanism working, not a defect in it.

**The freeze itself was sharpened during this work.** A measurement was appended to ADR-0020's
body and the owner ruled it out. `CLAUDE.md` and [`../adr/README.md`](../adr/README.md) now
say frozen means frozen against *additions*, however clearly dated, with `Status`,
`Supersedes` and `Amends` named as the only mutable lines.

**One stale phrase, noted in place rather than rewritten:** M0's verification row says core
resolves to `langchain4j-core`, the aggregate, `com.typesafe:config` "and nothing else". True
at M0; `slf4j-api` became a declared dependency at M1 under
[ADR-0028](../adr/0028-core-logs-through-slf4j-api.md).

---

### P8 — Status-line drift, and a check that would have caught it

**Status:** Done 2026-08-26 · **Branch:** `docs/p8-status-drift-and-doc-checks`

An audit of `CLAUDE.md` after it was brought back under version control
([ADR-0037](../adr/0037-claude-md-is-tracked-and-maintained.md)) found three defects in it —
and finding them exposed a larger one in the ADR index that had been there for months.

#### The one that matters: four ADRs never got the pointer their index row records

The supersede/amend mechanism is a status line. [ADR-0013](../adr/0013-watch-directories-resolve-symlinks.md),
[ADR-0018](../adr/0018-manage-langchain4j-versions-via-bom.md),
[ADR-0019](../adr/0019-target-java-17.md) and
[ADR-0020](../adr/0020-core-depends-on-langchain4j-aggregate.md) each read plain `Accepted`
in their own header while the index row beside them recorded an amendment. A reader opening
the ADR — the normal way to read one — saw a decision that looked untouched.

**It survived two hand-rolled checks**, both of which reported "0 mismatches". Both compared
only the text *before* the em-dash, so `Accepted` and `Accepted — dependency set amended by
ADR-0028` looked identical. The check was structurally incapable of finding the thing it was
written to find, and said so in a reassuring green number.

Fixed in the ADR headers rather than the index rows: the ADR's own header is authoritative.
Two more rows (0017, 0021) had drifted by an article and were aligned to their files.

#### `CLAUDE.md`

- "**Three** documents matter" above **four** bullets — introduced days earlier when
  `docs/manual/` was added to the list.
- **Core's dependency list omitted `slf4j-api`**, and its amendment chain stopped at
  ADR-0020 without reaching [ADR-0028](../adr/0028-core-logs-through-slf4j-api.md). The POM
  declares four compile dependencies; the file named three. This is precisely the failure
  the same file warns about eighteen lines above it — *"where a summary and an ADR disagree
  the ADR wins and the summary is the bug"*.
- "Milestones run **M0 → M6**" against a `milestones.md` with headings for M0–M5 only. M6 is
  named in prose and deliberately has no entry, being unscheduled. Now says so.
- `Task 0.4` was offered as an example of an ID cited from that file; after the rewrite it
  is not cited there at all. Changed to `Task 0.8`, which is.

#### One arithmetic error, in two places

`docs/tasks/README.md` said "three of the **seven** verification tasks refuted the premise
they were written with", and `CLAUDE.md` had copied it. There are **eight** — and one of the
three refutations is Task 0.8 itself, so the sentence excluded a task it was counting.

#### `build/check-docs.py`

Every check in it exists because the corresponding mistake was actually made. It compares
**whole** status strings, and it resolves every link and anchor against `git ls-files` rather
than the filesystem — a target that is git-ignored resolves fine locally and 404s for
everyone who clones, which is how a broken link passed clean the day `CLAUDE.md` was
untracked.

**Proven by breaking the repository on purpose**, not by passing on a clean one: reinstating
ADR-0020's drift, adding a link to a git-ignored file, and adding a bad anchor each produce
exit 1 with the offending line named. Wired into CI as a third job alongside the JDK matrix
and the offline build.

#### What a second pass found, after the first fix was already committed

Re-checking by hand rather than by re-running the new script — the script being the thing
under suspicion — turned up two more, one of them freshly introduced by this very task.

**A status line written during this task did not follow the documented shape.** ADR-0018 was
given `Accepted — one import becomes two, per ADR-0022`, copied verbatim from its index row.
That records the amendment in prose a reader scanning for "amended by" would slide straight
past — the same legibility failure the task was opened to fix, reintroduced while fixing it.
Now `Accepted — the BOM import set amended by ADR-0022`.

**One legitimate variant was not documented.** ADR-0008 has read *"swap scope widened by
ADR-0012"* since the first commit. That is not a deviation — the folder README defines an
amendment as one that "narrows or widens" — but the Status values table only ever showed
`amended`. The table now records `widened` and `narrowed` as equally valid, so the shape can
be enforced without flagging a line that was right all along.

**Amendments are reciprocal, and nothing was checking it.** If A's status says it was amended
by B, B's `Amends` header must name A, and the reverse. Both directions were verified clean
across all 37 ADRs — but only by an ad-hoc script, which is exactly how the original drift
went unnoticed for months. Both directions are now checked on every run.

#### One thing this task got wrong

**A `.pyc` was committed.** `python3 -m py_compile build/check-docs.py`, run while verifying
the checker, left a `build/__pycache__/` that `git add -A` swept into the branch. It reached
`main` in #28 and was removed immediately afterwards, with `__pycache__/` and `*.py[cod]`
added to `.gitignore` — rules that did not exist because until this task the repository had
no Python in it.

Worth recording rather than quietly deleting: five CI jobs, a purpose-built documentation
checker and a hand audit all passed, and none of them was looking at what the commit
*contained*. Every check added here reads the documentation; nothing checks the shape of the
tree itself.

#### Still open

**M6 has no entry in `milestones.md`.** Deliberate — it is unscheduled, so there is nothing
to record beyond its trigger — but it means a reader following a pointer to "M6" finds prose
rather than a work item. Worth writing when publishing is actually scheduled, not before.

---

### P9 — The three things that had to be right before a first release

**Status:** Done 2026-08-26 · **Branch:** `task/p9-release-blocking-fixes` ·
**Produced:** [ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md)

An outside list of pre-publication items. Four of its points were checked against the code;
one was already done, one was the most serious defect found in the project so far.

#### The atomicity guarantee was one notch wider than the truth

[ADR-0012](../adr/0012-reload-atomicity-is-snapshot-wide.md) makes the *swap* atomic, and it
is. What nobody had asked is how much of that a caller receives. `LlmRegistry.get(String)`
reads the published generation on every call — that is what makes reload visible — so two
consecutive calls are two independent reads, and a swap landing between them returns bundles
from different generations.

**Measured rather than argued.** A harness driving ~400 reloads at a 1 ms debounce, with one
thread reading the pair as fast as it could, produced **220 mixed pairs in 111,597,529
reads** — about two per million, on an AMD Ryzen 7 7840HS running Temurin 25. Rare enough never to show up in a normal run of
`AtomicSnapshot`, which is exactly why the example reported zero and the README claimed *"the
mixed pair never appears"*.

Fixed by giving callers a handle on the generation rather than by narrowing the claim:
`registry.snapshot()` performs one read and returns an `LlmSnapshot` from which every lookup
belongs to that generation. `get()` is unchanged and stays primary; its Javadoc now states
what it does not promise. Four tests in `ReloadTest` pin the behaviour, deterministically —
a held snapshot keeps the old generation across a reload, its names agree, it keeps a name a
reload removed, and it rejects an unknown one.

`AtomicSnapshot` now samples **both** ways and prints both columns, so the boundary is
demonstrated instead of asserted. Core went from 59 to 63 tests.

#### `Automatic-Module-Name`, and the collision it caused

Absent from all five published jars. It becomes API on publication — a consumer with a
`module-info` requires it by name — so it had to be set before a first release, never after.
Now `io.github.maxtrezzi.modelrack4j` for core and `…provider.{openai,anthropic,gemini,glm}`
for the providers.

**The first attempt broke the build**, informatively: `modelrack4j-examples` inherited the
parent's default and ended up advertising *core's* module name. Two automatic modules cannot
share a name, and javadoc stopped resolving core's types entirely — an error that reads as
"cannot find symbol" and says nothing about module names. Examples now has its own.

#### Reproducible builds

`<project.build.outputTimestamp>` was absent, so every build embedded "now" and no consumer
could verify that a published jar came from the tag it claims. Set, and **verified by
building twice and comparing SHA-256** — byte-identical. Bump it at each release.

#### What the list got wrong

It said the integration tests had never reached a live API and called that the most
underrated risk. They ran on 2026-08-24 ([P6](#p6--the-integration-tests-against-live-apis)),
all four providers, and cost two stale model IDs and one portability ADR. The claim came from
reading M5, which said exactly that when it was true, without reading P6, which records that
it stopped being true. It also asked for the `io.github.maxtrezzi` namespace to be verified —
[Task 0.7](phase-0-verification.md#task-07--name-and-coordinates) established that Sonatype
grants it automatically — and for `maven.deploy.skip` on the examples module, which has had
it since M0.

#### Still open

Everything in the release mechanics proper: GPG key, Central Portal token, the `release`
profile with the signing and publishing plugins, dropping `-SNAPSHOT`, the tag, and an ADR
amending [ADR-0034](../adr/0034-the-repository-is-public-before-it-is-released.md), which
currently forbids one.

---

### P10 — A code review of `LlmSnapshot`, and a self-correction found while checking the fix

**Status:** Done 2026-08-26 · **Branch:** `task/p10-snapshot-review-fixes`

A review of the code P9 added — `LlmSnapshot`, the `LlmRegistry.get()`/`snapshot()` change,
the four new `ReloadTest` tests, and the updated `AtomicSnapshot` example. Four findings, all
in `LlmSnapshot.java`, none in the public contract.

**Duplicated logic.** `LlmRegistry.get()`/`names()` and `LlmSnapshot.get()`/`names()` were
byte-identical: the same lookup-or-throw and the same `keySet()` wrap, written twice. Fixed
by delegation — `LlmRegistry.get(name)` is now `snapshot().get(name)`, and `names()` likewise
— which costs nothing new (`snapshot()` already performs the single volatile read `get()`
always did) and leaves the lookup living in exactly one place.

**Three smaller ones**, all in `LlmSnapshot`'s constructor and Javadoc: the package-private
constructor took no `Objects.requireNonNull`, unlike every other method in the same class;
`names()` didn't say its result is sorted, though it inherits that from the same `TreeMap`
`LlmRegistry.names()` documents explicitly; and the constructor trusted the caller never to
mutate the map it was handed, an invariant that lives in `SnapshotLoader`, a different file.

**The documentation check this task was also asked to do caught a mistake in its own fix
— which then turned out to be a mistake in a different direction.** First pass: wrapping the
incoming map in `Collections.unmodifiableMap(...)` looked like the obvious defensive move,
until it was checked against the README's and the manual's near-identical claim that
`get()` is *"a read of a volatile field and a map lookup; cheap enough to call per request"*
— once `get()` routes through `snapshot()` on every call, an allocation in that constructor
lands on every lookup, which would have quietly falsified both documents. So the wrap was
dropped.

**That was also wrong, caught on a second review pass minutes later.** `Collections.
unmodifiableMap` recognises a map that is already one of its own unmodifiable wrappers and
returns that exact instance rather than allocating a new one — verified empirically with a
five-line program before trusting it, not assumed from memory, per this project's own Task
0.7 discipline. `SnapshotLoader` always hands out such a map, so wrapping it again in
`LlmSnapshot`'s constructor costs one `instanceof` check and nothing else. The wrap went back
in. Net effect on the constructor across both passes: still guards the invariant locally
(the map cannot be mutated regardless of what `SnapshotLoader` does in the future), and it
does so for the same zero allocations the no-wrap version had — the working code from the
first pass and the safety of the version before it, at once. The `requireNonNull` stayed
throughout.

Two lessons this leaves behind, not one. `build/check-docs.py` verifies links and ADR
metadata, not semantic claims about behaviour — the first catch came from re-reading two
sentences in the README and the manual against the new code, not from a checker. And a
performance argument is a claim about the JDK, which means it needs the same verification
discipline as a claim about an upstream library: the fix that "obviously" cost an allocation
did not, and the only way to know that was to write the five lines and run them.

Verified: core 63/63, reactor 96/96 — unchanged from before any of this, so two rounds of
tightening cost nothing. `javac -Xlint:all` clean on every pass. `build/check-docs.py` clean
across 38 ADRs and 52 files. Every remaining reference to `get()`/`snapshot()`'s internals in
`README.md`, `docs/manual/part-2-reference.md`, the CHANGELOG and ADR-0038 re-read against
the final code and found to still hold. A separate five-line program at the end confirmed,
running against the built jar rather than reasoned about, that two `snapshot()` calls in the
same generation print the same bundle set and that `get()` still resolves through the
delegation chain.

---

### P11 — The user-facing text, read as a non-native reader would read it

**Status:** Done 2026-08-27 · **Branch:** `docs/documentation-reorganisation`

Prompted by the owner failing to parse one of this repository's own sentences. The README
described the `AtomicSnapshot` example as *"One save changes two models; four threads sample
the pair both ways and count the mixed ones — via `snapshot()` the count is zero by
construction"*, which is accurate, short, and unreadable unless you already hold the mental
model it describes. The manual's version of the same sentence had the same problem.

**The distinction this settled, now recorded as
[ADR-0039](../adr/0039-user-facing-prose-is-written-for-a-non-native-reader.md).** Being
brief is not the defect; being brief *by way of a figure of speech the reader must unpack* is.
A short sentence is fine as long as it explains itself on a first reading. And the audience
is technical but does not read English as a first language, so idiom and rare vocabulary are
a second, independent way a sentence can fail — separate from whether the reader knows the
mechanism. Both tests now apply to the README, `docs/manual/`, public Javadoc, the commented
`.conf` files, CONTRIBUTING and the CHANGELOG. The deliberately terse register of the ADRs
and `CLAUDE.md` is unaffected: different audience, and an explicit choice recorded in
ADR-0001 and ADR-0015.

**What a full pass over that text found**, `docs/adr/` excluded because accepted ADR bodies
are frozen and `docs/tasks/` excluded as an internal record:

- **Two stale claims, not style at all.** The README announced "Two provider notes" above a
  list of three. `ThreeModelCouncil`'s Javadoc said the holder API "will make hot reload work
  when it arrives" — hot reload arrived in M3 and shipped in v1, so the sentence had been
  wrong since the day the feature landed and nobody re-read it.
- **Nine metaphors** that decode only for a reader who already knows the answer: a guarantee
  with a "precise width", a boolean that would "bless" every configuration, the caching trap
  "in a new costume", a decision "welded to" the build, memory built with "no ceremony", a
  module on the community "release train", symlink handling that is "not a tidy-up
  candidate", seeing a guarantee "for nothing" (free, or pointless?), and capabilities that
  vary "depending on who you ask".
- **Nine vocabulary items above B2**, the largest being "straddle a reload" in five places:
  the README, `LlmRegistry`, `LlmSnapshot`, the CHANGELOG, and a line `AtomicSnapshot` prints
  at runtime. The replacement was not invented:
  *"a reload landing between them"* was already the phrasing used elsewhere in the same files,
  so the fix was to stop maintaining two ways of saying one thing. Also "hearsay", "inert",
  "page someone", "collectable", "three days in", "sized against", "in miniature", "bites you".
- **Five grammar problems, in eight sentences** — the imperative-as-conditional *"Resolve each
  file as you parse it … and this throws"* in the README and the tutorial; the dangling *"the
  ones that are"*, which never says what the ones in question are, twice in the reference;
  *"no caller to be thrown at"* in the README and in `LlmRegistry`; a doubly-nested relative
  clause about a file the operator expected to be read; and *"stops being entered"*. Grep
  those five over `git diff main..HEAD` to get the eight.

**Two smaller findings the owner ruled on separately.** `licence` appeared once against
`License` everywhere else and in the filename, now uniform. And the Java sample in *Why* uses
`claude-sonnet-4-6` while every configuration example uses `claude-sonnet-5` — deliberate,
because that sample's whole point is a `temperature` fixed in a builder call and
`claude-sonnet-5` rejects a non-default temperature with a 400 — found by
[P12](#p12--testing-the-examples-by-hand-and-a-live-break-in-anthropics-sampling-parameters)
running `ProviderSwap` by hand, not by P6, which this entry first credited in error and P12
caught. It read as an inconsistency, so the reason is now stated where `temperature` is
already discussed.

**One thing this task got wrong about itself, worth recording.** The sentence added to
explain the `claude-sonnet-4-6` choice was first written as *"a temperature welded into a
builder call"* — reintroducing, three edits later, the exact metaphor this task had removed
from that same file's opening section. Caught immediately, but it says something about the
failure mode: the register is a habit, not a decision made once, and a pass like this does
not inoculate the next paragraph written.

**Every number in this work was wrong at least once, including the ones this entry first
claimed were sound.** An earlier draft here said the counts of *what to fix* were all grepped
and held, and that only the counts describing *the fix itself* were estimated. That is
contradicted by the first row of its own table: "straddle" was a what-to-fix count, written
from impression, and wrong. Grepping happened for the lists of items; the totals over them
did not always follow:

| Claimed | Where | Actual |
|---|---|---|
| "straddle a reload" in **six** places | this entry, and commit `418ca5b`'s message | **five** |
| the old README sentence was **eleven** words shorter | ADR-0039, Context | **six** (26 against 32) |
| the README's `AtomicSnapshot` row grew by about **fifteen** words | ADR-0039, Consequences | **six** (35 against 41) |

The last two describe the same edit and disagree with each other, which is what exposed them.
Both sat in an ADR whose subject is careless writing, and the fifteen was in the sentence
justifying the rule's cost — overstating that cost by two and a half times while arguing it
was worth paying.

**The first correction was itself wrong, and a second check caught that.** Replacing
"fifteen" with the measured six, the rewritten sentence called that README row *"the worst
case in the whole pass"* — asserted, not measured, and false: the same example's row in
`part-2-reference.md` grew from 73 words to 99. The next attempt called *that* one the
largest single expansion, which was also wrong; the largest hunk in the commit is a 13-to-63
rewrite in the README, and it belongs to [P12](#p12--testing-the-examples-by-hand-and-a-live-break-in-anthropics-sampling-parameters)'s
`temperature` explanation rather than to this rule, because that one commit carried two
pieces of work. The paragraph now gives whole-file totals — 11,597 words to 11,752, 1.34% —
and names the two sentences it can attribute, with no superlative at all.

Three iterations to state one cost. Each wrong version was written while *correcting* the
previous wrong version, which is the part worth keeping: the impulse to reach for a vivid
figure survived being caught twice, and what finally stopped it was running the measurement
before writing the sentence rather than after.

**An independent review then found four more, and the fix for them produced one more still.**
A session with no memory of writing any of this text was asked to verify by measuring rather
than re-reading. It refuted the framing sentence above the table — an earlier draft claimed
the what-to-fix counts had all been grepped and held, which its own first row contradicts —
and falsified three further figures nobody had checked: the "welded" metaphor came back not
"fifty lines above" but roughly a hundred and fifty; the stale Javadoc line survived two
milestones, not three; and "fifteen precedents" for the ADR amendment convention is ten
ADRs, or twelve relationships, depending on how you count. Writing the CLAUDE.md rule that
came out of all this, the first draft said "four wrong versions in total", which matches
neither the chain of three nor the four one-off counts. It was caught by counting them into
a list before writing the sentence — which is the whole rule, arrived at the long way.

**A third review found that two of the three counts above were still wrong, and that one of
them was not a miscount.** The vocabulary figure held — nine items, with "straddle a reload" in
exactly five files. The other two did not:

- **Ten metaphors was nine.** The tenth, *a "shorter fuse" for a "flaky" connection*, was never
  in any file. `git log --all -S "shorter fuse"` returns only the two commits that *describe*
  this pass, and `-S "flaky connection"` returns nothing at all. It looks like the vivid version
  of a sentence that was **written** rather than removed: the tutorial's replacement text reads
  *"a shorter timeout for an unreliable local connection"*. So the write-up did not merely
  miscount what it had fixed — it credited itself with removing a metaphor it had just invented,
  and did so in the entry whose subject is writing figures without measuring them.
- **Six grammar sentences was five problems over eight sentences.** Six matches neither
  convention used by its two neighbours in the same list, which count distinct items. Three of
  the five appear twice ("Resolve each file as you parse it" in the README and the tutorial,
  "the ones that are" twice in the reference, "no caller to be thrown at" in the README and in
  `LlmRegistry`) and two appear once, which is 8.

Both were found by grepping the whole `main..HEAD` diff rather than the single commit the
earlier rounds had looked at — the pass spans more than one commit, and no earlier round had
read it end to end. The status-board figure moves from 25 to 23 with them.

The tally, for anyone tempted to treat this as a run of bad luck rather than a method failure:
**one figure wrong three times in a row, and seven more wrong once each**, the last two of them
above. Nothing that was measured before being written was ever wrong. And one of the eight is
not a counting error at all: "run the command that produces the figure before writing the
sentence" catches a wrong count, but only reading the diff catches a fix that never happened.

**They were corrected in place in ADR-0039, which its accepted status would normally
forbid.** The judgement: the freeze exists to stop a decision being rewritten after people
have relied on it, and this ADR had never left the branch it was written on, was not on
`main`, and was referenced from nowhere outside this repository — the same reasoning P13's
numbering note used to renumber an ADR at that stage. Leaving figures known to be false
inside an accepted ADR, in order to honour a rule against revisionism, would invert that
rule. The corrected sentences state the measurement rather than an adjective, so the next
reader can check them. Commit `418ca5b`'s message still says "six places" and is left alone:
a commit message is history, not a document.

The same judgement was applied a second time for the two counts above, under the same
conditions: still not on `main`, still unpushed, still referenced from nowhere outside this
repository. Two of the three figures in ADR-0039's Context are now measurements a reader can
re-run, and the Forces section no longer offers *"a shorter fuse"* as an example of an idiom
this repository removed, because it never contained it. What was **not** touched: ADR-0039's
"26 words to 32" for the README's `AtomicSnapshot` row. That figure was correct for the pass it
measures. The same cell is 38 words today, because a separate finding — the row claimed a
`get()` pair "occasionally does" catch a torn read, where five runs of the example gave 2, 0, 0,
1 and 0 — replaced the assertion with what the counter can actually promise. A later edit for a
different reason does not make the earlier measurement false, and does not license a third pass
over a frozen body.

**Two defects the same check turned up, neither of them a count.** Grepping every phrase this
entry claims to have removed against the current working tree found one survivor:
*"clears one set lower down"*, the native-speaker ellipsis the pass fixed in the README, was
left standing in `part-2-reference.md`'s key table and in the CHANGELOG. One of three
instances fixed, and the write-up said nothing about the other two, because the pass worked
file by file and the count was never taken across files. Both are now fixed. Separately, and
older than this branch: in `docs/adr/README.md` the `Superseded by ADR-NNNN` row sits *below*
the paragraph that follows the status table, so it renders as a line of literal pipes rather
than as a table row. `6e53dab` ([P8](#p8--status-line-drift-and-a-check-that-would-have-caught-it))
inserted that paragraph into the middle of the table. The row is moved back inside it.

The lesson is narrower than "verify claims", which this project already knew. It is that the
discipline was applied asymmetrically — rigorously to the subject of the work, not at all to
the description of the work — and the write-up is exactly where nobody thinks to grep.

Verified: `mvn clean install` and the full reactor suite green, offline; every edit is prose,
a comment, or one printed line, so no behaviour changed. `build/check-docs.py` clean.

---

### P12 — Testing the examples by hand, and a live break in Anthropic's sampling parameters

**Status:** Done 2026-08-27 · **Branch:** `docs/documentation-reorganisation`

Before touching anything for M6, the plan was to run the bundled examples by hand rather than
trust that they still worked.

**The premise first written here was wrong, and is corrected rather than deleted.** It said the
four provider modules had only ever been exercised through `-Pintegration verify`'s `ProviderIT`
classes, never through the code a reader actually copies.
[P3](#p3--the-manual) contradicts that: it ran the tutorial's ten steps live on 2026-08-23, the
day *before* [P6](#p6--the-integration-tests-against-live-apis) first reached a provider from an
integration test. What is true is narrower, in two parts. The examples module depends on OpenAI
and Anthropic only, so Gemini and GLM have never appeared in an example at all
([P4](#p4--two-examples-for-the-two-undemonstrated-strengths), *Not done*). And no run of
anything — example or test — had ever sent the combination that broke: a non-default
`temperature` to `claude-sonnet-5`. The conclusion this task reached is unaffected; only the
account of why the gap survived changes.

One thing that leaves unresolved. At P3's commit the tutorial's step 5 already set
`temperature = 0.2` on `claude-sonnet-5`, so either that step's chat was never actually sent —
P3 captured the menu there but no answer — or Anthropic's deprecation landed between
2026-08-23 and this task. Nothing in the repository decides it, and this entry does not guess.

#### Result

`AtomicSnapshot` (no key, no request) reproduced the [ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md)
guarantee live: 2 mixed pairs in roughly 139 million reads through `get()`, 0 through
`snapshot()`. `mvn -Pintegration verify` passed on all four providers, no skips. Then, with
real keys, `ProviderSwap`'s Anthropic branch failed:

```
answer: [request failed: {"type":"error","error":{"type":"invalid_request_error",
"message":"`temperature` is deprecated for this model."}}]
```

#### What broke, and why the existing tests never caught it

Anthropic has deprecated non-default `temperature`/`top_p`/`top_k` on `claude-sonnet-5` (and
on Opus 4.8 and Fable 5): the model's adaptive thinking now controls its own sampling, and a
non-default value is a 400, not a warning. `AnthropicProviderIT` never saw this because it
targets `claude-sonnet-4-6` and sets no `temperature` at all — this is a parameter rejected by
one specific model, not an authentication or account failure, so nothing short of running that
exact combination live could have found it. Same shape of gap as
[P6](#p6--the-integration-tests-against-live-apis), one level down: there it was a model ID
nothing had verified, here it is a parameter nothing had sent.

#### Changed

`council.conf`'s `SL` and `SH` lost `temperature`; they already differed in memory and
streaming, so nothing new had to be invented to keep them distinct. `ProviderSwap.java`'s
`anthropic()` block lost its `temperature` line the same way. `README.md` and
`docs/manual/part-1-tutorial.md` were re-read against the fix and updated everywhere they
quoted the old blocks, including step 8's layering demo, which used to show `local.conf`
overriding `temperature` — it now overrides `timeout` instead, since that field survives
contact with the real API.

One unrelated drift caught in the same pass: step 4's shown console listing displayed `SL`'s
description as *"short and cheap — the everyday answer"* before the file had that description
— it still said *"my first model"* at that point in the walkthrough. Fixed to match the file
as written at each step.

#### A correction P11 needed, made after this entry pointed it out

[P11](#p11--the-user-facing-text-read-as-a-non-native-reader-would-read-it), landed in the
same commit as this task's fix, first explained the `claude-sonnet-4-6`/`claude-sonnet-5`
split in the README's *Why* section as "found by P6's live run." It was not: P6 ran
`claude-sonnet-4-6` with no `temperature` set and could not have hit this. The finding is
this task's, from running `ProviderSwap` by hand rather than the integration tests. Flagged
here rather than fixed directly, since the sentence belonged to an entry this task did not
own — a second session, working the same checkout concurrently, corrected P11's wording in
the time it took to write this paragraph.

Verified: `mvn clean install` green; `ProviderSwap`, `ThreeModelCouncil` and `ConsoleChat` all
re-run afterward and all answered. `build/check-docs.py` clean.

---

### P13 — Branch protection on `main`

**Status:** Done 2026-08-27 · **Branch:** `docs/documentation-reorganisation`

[ADR-0016](../adr/0016-one-feature-branch-per-task.md) left "merge strategy and whether pull
requests are used" open pending [D2](open-decisions.md#d2--repository-visibility). D2 has
been settled since [ADR-0034](../adr/0034-the-repository-is-public-before-it-is-released.md);
nothing on GitHub enforced either sentence in the meantime, though —
`repos/.../branches/main/protection` returned `404 Branch not protected`, and the repository's
only collaborator held unrestricted `admin` push access to `main`.

**Applied**, via `gh api --method PUT repos/.../branches/main/protection`: the five checks
`.github/workflows/build.yml` already runs (`JDK 17`, `JDK 21`, `JDK 25`, `docs consistency`,
`offline, no API keys`) are now required and must be current with the branch; a pull request
is required before merging, with the required approving-review count at `0`; force pushes and
deletion are disallowed on `main`. `enforce_admins` is `false`.
[ADR-0040](../adr/0040-protect-main-with-required-checks-not-required-review.md) records the
decision, including the one non-obvious finding: `enforce_admins` is all-or-nothing on
GitHub's side, so turning it off to avoid a fake single-maintainer review requirement also
exempts the sole admin from the force-push and deletion protections, not just the review gate.
Confirmed against GitHub's own documentation and changelog rather than assumed.

**Numbering note, and how the collision it predicted was settled.** This work was done on a
branch off `main`, whose history stops at P10 and ADR-0038, while a second unmerged branch
independently held its own P11/P12 sections and a file already named `0039-...md`, for
unrelated work. `build/check-docs.py` rejects any gap in ADR numbering, so neither branch
could leave 0039 free for the other: each had to take `main`'s actual next free number, and
this entry was written expecting the two `0039` files to collide and one to be renumbered by
whichever merged second. Task identifiers have no such tooling check, so P13 was chosen over
the technically-free P11/P12 to keep the collision confined to the one place a script forced
it.

That is what happened. The two branches were consolidated into this one, and this ADR was
renumbered to [ADR-0040](../adr/0040-protect-main-with-required-checks-not-required-review.md)
because the prose-register ADR was committed first and lands first in the merged history. The
rule this leaves for next time: **an ADR number is only safe once it is on `main`.** Two
branches that each take "the next free number" are both correct and still collide, and the
checker cannot warn about it, because from inside either branch nothing is wrong. Renumbering
is cheap while nothing is pushed and no ADR is referenced from outside the repository; it
stops being cheap after either.

**This ADR does not amend ADR-0016, and the markers saying it did were removed.** A later
coherence check on this branch added `Amends: ADR-0016` to ADR-0040's header and the matching
`Accepted — the merge strategy amended by ADR-0040` to ADR-0016's status, reasoning from the
dozen existing amendment pairs in `docs/adr/` and from ADR-0016 having no forward pointer to
where its open question was closed. That reasoning skipped the paragraph in ADR-0040's own
Context that had already considered and rejected it: ADR-0016's decision — one branch per
task, nothing direct to `main` — is untouched here, and the amend mechanism is for an ADR
that *narrows or widens* an earlier decision, not for one that supplies a decision the
earlier ADR explicitly declined to make. An independent review caught the header and the body
contradicting each other, and the markers were removed rather than the paragraph rewritten.

Recorded because the argument for adding them is a good one and someone will make it again.
The forward pointer a reader of ADR-0016 might want is real, but the amend fields are the
wrong instrument for it, and `build/check-docs.py` enforces them in pairs, so a marker added
on one side silently forces the other. The relationship is stated in prose in this ADR's
Context, which is where it belongs.

**Not done.** No non-admin collaborator exists yet to observe the protection actually gating
anything; today it is inert for the one person who can push.

---

### P14 — A coherence pass over the tracked documentation

**Status:** Done 2026-08-28 · **Branch:** `docs/documentation-reorganisation`

Asked to check whether the tracked documentation is coherent. `build/check-docs.py` was clean
and the reactor was green offline (core 63, reactor 96), so everything below is the class of
defect that check cannot see: a sentence that contradicts another sentence, or a number that
contradicts the command that produces it.

Carried on the same branch as [P11](#p11--the-user-facing-text-read-as-a-non-native-reader-would-read-it),
[P12](#p12--testing-the-examples-by-hand-and-a-live-break-in-anthropics-sampling-parameters)
and [P13](#p13--branch-protection-on-main), which is unmerged. Eight of the eleven files this
task edits are files that branch has already changed — `git diff --name-only main..HEAD`
against the working tree — so a second branch off it would have stacked and then conflicted on
the same paragraphs. Named after the work rather than after P14, per the convention note in
[`README.md`](README.md#conventions).

#### One API addition never reached the reference manual

`registry.snapshot()` and `LlmSnapshot` landed in
[P9](#p9--the-three-things-that-had-to-be-right-before-a-first-release) with
[ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md). The
README, the CHANGELOG and `LlmRegistry`'s Javadoc all took the change. `docs/manual/part-2-reference.md`
did not: its *Using it* table went straight from `get()` to `names()`, `LlmSnapshot` appeared
nowhere on the page except one cell of the examples table, and *Reload semantics* still
described the pre-ADR-0038 world in which the swap's atomicity reaches the caller unaided.

That page is the one that promises "every configuration key, every public method". The
audit behind that promise — "every public API member (28 of 28)" in
[P4](#p4--two-examples-for-the-two-undemonstrated-strengths) — was run before P9 existed and
nothing re-ran it. **A completeness audit is only true on the day it runs.** P4 wrote it as a
permanent fact, so nothing signalled that adding a public method had invalidated it.

Fixed: a `snapshot()` row in the method table, and a new *One lookup, or several that must
agree* subsection carrying `LlmSnapshot`'s three methods, the two-per-million figure, the
per-unit-of-work rule and the pointer to ADR-0038.

#### The over-claim ADR-0038 corrected, still standing in two places

ADR-0038 exists because the README said *"the mixed pair never appears"* and the measurement
said otherwise. P9 quotes that sentence as the thing it fixed. Two copies of it survived:

- **`CHANGELOG.md`** — "four threads sample two models while one save changes both, and the
  mixed pair never appears". Now states both columns and what separates them.
- **`AtomicSnapshot`'s class Javadoc**, whose opening sentence said "nothing ever observes one
  of them updated and another not" fourteen lines above, in the same Javadoc block, a bullet
  explaining that a `get()` pair does exactly that. The lead sentence now names the boundary
  the example exists to show.

Both are inside [ADR-0039](../adr/0039-user-facing-prose-is-written-for-a-non-native-reader.md)'s
user-facing scope, and both were re-read by P11 for *register* without anyone checking them
for *truth*. Worth keeping: a prose pass and a correctness pass do not substitute for one
another, even over the same paragraph.

#### `get()` is no longer only "a volatile read and a map lookup"

The README and the reference both describe `get()` that way.
[P10](#p10--a-code-review-of-llmsnapshot-and-a-self-correction-found-while-checking-the-fix)
made `get()` delegate to `snapshot()` and explicitly asked whether that falsified those two
sentences. It cleared the question by verifying that `Collections.unmodifiableMap` does not
re-wrap a map that is already unmodifiable — which is true, and covers the map. It does not
cover the `new LlmSnapshot(...)` that `snapshot()` allocates on every call, and which
therefore now sits on every `get()`. "Cheap enough per request" still holds; the list of what
happens did not. Both sentences now name the wrapper.

The check that missed it was the right check applied to one of the two allocations in the
change. Nothing here argues for removing the delegation — the duplication P10 removed was
real, and the wrapper is a strong escape-analysis candidate.

#### Three counts that disagree with the command that produces them

| Claimed | Where | Actual |
|---|---|---|
| core's compile scope is **six** artifacts | [P7](#p7--closing-out-the-outside-review-of-the-public-repository), then copied into [M0](milestones.md#m0--skeleton-and-ci) | **eight** — `langchain4j-core`, three Jackson jars, `jspecify`, the aggregate, `config`, `slf4j-api` |
| **seven** modules: "parent, core, four providers, BOM, examples" | [M0](milestones.md#m0--skeleton-and-ci) | that list is **eight**; the seven are the `<modules>` entries, and `mvn` prints `[1/8]` |
| **six** publishable modules install with `-sources` and `-javadoc` jars | [M5](milestones.md#m5--release-readiness) | **five** produce those jars (core and the four providers); seven artifacts install, since the parent and the BOM install as POMs |

None of the three changes a conclusion — the aggregate still costs one jar, the layout is
still the planned one, and the examples module still publishes nothing. All three are
corrected in place with a dated marker, on P11's precedent.

The first is the interesting one. Six is the count in the *next paragraph* of the same
entry — the dependencies the aggregate declares, which is correct — so the figure was carried
up one paragraph by hand rather than mismeasured. The other two are enumerations that
contradict their own leading number, readable without running anything. **All three were
written in the same sentence as the list that refutes them**, which is a cheaper failure to
catch than P11's: no command needed, only counting the items already on the page.

#### `CLAUDE.md`'s amendment chain for ADR-0012 stopped short

Its *Snapshot-wide atomicity* paragraph read "(ADR-0012, widening ADR-0008)" and stopped
there, while `docs/adr/README.md` records ADR-0012 as *"Accepted — the width reaching a caller
amended by ADR-0038"*. `snapshot()` and `LlmSnapshot` appeared nowhere in the file at all, so
a session reading only `CLAUDE.md` would have learned the pre-P9 model of the reload boundary
and would have had no reason to keep `snapshot()` working.

Exactly the defect [P8](#p8--status-line-drift-and-a-check-that-would-have-caught-it) found in
the same file's dependency list, where the chain stopped at ADR-0020 without reaching
ADR-0028. It sat two lines under the sentence that predicts it — *"where a summary and an ADR
disagree the ADR wins and the summary is the bug"* — and both times the `docs/adr/` index was
the side that was right. The paragraph now names ADR-0038 and is followed by one that states
the boundary, including the wrapper allocation above.

#### Four smaller ones

- **`docs/manual/README.md` claimed the root README's examples table "is the single copy"**
  while `part-2-reference.md` carries a second table of the same four examples. The two have
  different jobs — cost against required credentials — so both stay and the index now says
  which is which.
- **Part 1's free/paid callout listed five offline steps** (1, 2, 6, 7, 8) while its own
  contents table and the manual index both say six of ten. Step 10 was the missing one.
- **M5's capture of the README's bundle table** was introduced in the present tense; its
  model identifiers have since moved twice (P6, P12). Dated.
- **P4's "243 million observations, no mixed pair"** had no forward pointer to P9, which
  refuted it — the convention this file uses everywhere else (M4 → P6, P11 → P12). Added.

`docs/tasks/open-decisions.md` was also reordered to D1, D2, D3, matching the status board;
it held D1, D3, D2. Its preamble now says all three are settled, which `CLAUDE.md` already
said and the file did not.

#### What this leaves for next time

Eight substantive findings, counted into a list before this sentence was written: the
reference's missing `snapshot()`, the two surviving copies of the "never appears" over-claim,
`get()`'s description, three miscounts, and `CLAUDE.md`'s truncated amendment chain.

Two findings, one substantive and one small, share a shape this repository has not been
watching for. Both P4's "every public API member (28 of 28)" and M5's "the README's own bundle table" were
**true on the day they were written and became false when something else changed** — no
miscount, nothing to re-measure, nothing a rule about running the command first would have
caught. The fix in each case was a date, not a number. That is the cheapest habit on this
list, and the only one here that costs nothing at all.

Verified: `mvn clean install` green, reactor 96/96, offline with no keys. `build/check-docs.py`
clean. Every edit is prose, a comment or a table row; no behaviour changed.

---

### P15 — A second coherence pass, and what the first one missed

**Status:** Done 2026-08-28 · **Branch:** `docs/documentation-reorganisation`

The same request [P14](#p14--a-coherence-pass-over-the-tracked-documentation) answered, asked
again the same day by a session with no memory of answering it. `build/check-docs.py` was
clean across 40 ADRs and 54 files, and `mvn clean verify` was green offline (core 63, reactor
96), so again nothing here is a defect either of those can see.

Carried on the same branch as [P11](#p11--the-user-facing-text-read-as-a-non-native-reader-would-read-it),
[P12](#p12--testing-the-examples-by-hand-and-a-live-break-in-anthropics-sampling-parameters),
[P13](#p13--branch-protection-on-main) and P14, which is unmerged. **All eight files this task
edits are files that branch has already changed** — `git status --short` compared against
`git diff --name-only main..HEAD` — so a second branch off it would have stacked and then
conflicted. Named after the work rather than after P15, per the convention note in
[`README.md`](README.md#conventions).

Five defects and two smaller items, counted into a list before this sentence was written. Two
of the five are in P14's own write-up, which is the part worth keeping.

#### The over-claim ADR-0038 corrected was standing in three places, not two

P14 found it in `CHANGELOG.md` and in `AtomicSnapshot`'s Javadoc and fixed both. The third
copy is the first place a reader meets the guarantee at all — point 3 of the README's *Why*:

> …atomically across every configured model at once, **so a flow using `SL` and `SH` together
> never sees one of them updated and the other not.**

The README states the opposite 334 lines further down, under *Hot reload*: a reload can land
between two consecutive `get()` calls, at roughly two per million pairs. Its own
`AtomicSnapshot` row says a `get()` pair *can* catch a mix.

`git log -L 57,61:README.md` dates it: the claim arrived with the README itself in M5 (#18),
as *"a multi-model flow never sees a new `SL` next to an old `SH`"*, and #23 rewrote the
sentence and kept the claim. The three copies are worded three different ways. The CHANGELOG's
repeats the sentence ADR-0038 and
[P9](#p9--the-three-things-that-had-to-be-right-before-a-first-release) both quote;
`AtomicSnapshot`'s is a near-paraphrase of it, in the file ADR-0038 is about; this one
restates the claim in a reader's own terms, in the pitch, far from where the guarantee is
explained. Searching for the wording the ADR uses reaches the first and stands a fair chance
at the second. Nothing about it reaches the third.

The paragraph now says what ADR-0038 actually gives: the swap happens in one step across every
configured model, so a half-applied configuration never exists, and a flow that needs two
models from one version of the file asks for a snapshot.

#### Two of P14's own fixes were not the fixes it recorded

Neither is a miscount, and neither is reachable by a grep. Both are P14's sentences read
against P14's diff.

- **"All three are corrected in place with a dated marker."** Two were.
  `grep -n "Corrected 2026-08-28" docs/tasks/milestones.md` returned two lines, both in
  [M0](milestones.md#m0--skeleton-and-ci). [M5](milestones.md#m5--release-readiness)'s "all
  six publishable modules install with `-sources` and `-javadoc` jars" was corrected to five
  with no marker at all. The marker is added, and names who added it.
- **"The fix in each case was a date, not a number."** P14 named
  [P4](#p4--two-examples-for-the-two-undemonstrated-strengths)'s "every public API member
  (28 of 28)" and M5's bundle-table capture as the two claims that were true when written and
  became false when something else changed. M5's capture got its date. P4's audit did not, and
  went on reading as a permanent fact — while `CLAUDE.md` was adopting the rule in the same
  commit, quoting that exact figure. It is dated now, with what falsified it: P9 added
  `snapshot()` and `LlmSnapshot` two days later.

#### Two counts that contradict the documents around them

- **`docs/manual/part-1-tutorial.md`, step 5: "Two of the four parts of a bundle are
  optional."** Three of the four are — `StreamingChatModel`, `ModerationModel` and
  `ChatMemoryProvider` — according to Part 2's *Concepts* row, the README's bundle table and
  `LlmBundle` itself. The step adds two of the three, and the sentence generalised that to the
  bundle. It now names all three and says where moderation is covered.
- **`CHANGELOG.md`: "Sources and javadoc jars attach to every published module."**
  `modelrack4j-bom` is a published module and produces neither — `modelrack4j-bom/target`
  holds no jar at all. This is the same over-claim P14 corrected in M5, one file over, and
  this copy is the user-facing one.

#### Two smaller ones in the reference

**The Anthropic `temperature` finding had reached every user-facing document except the
reference.** [P12](#p12--testing-the-examples-by-hand-and-a-live-break-in-anthropics-sampling-parameters)
recorded it in the README, the tutorial, the CHANGELOG and `council.conf`.
`docs/manual/part-2-reference.md` described `temperature` as 0.0–2.0 with no note, carried no
Anthropic entry among its per-provider notes, and had no troubleshooting row for the error a
reader actually sees. Same shape as P14's finding that `snapshot()` never reached that page: a
fact that landed everywhere except the page promising completeness. It gains a provider note,
a troubleshooting row, and a pointer from the key table.

**One cost taken deliberately.** Before this, `part-2-reference.md` named no model identifier
anywhere — grep for `claude-sonnet`, `gpt-5`, `gemini-` and `glm-` returned nothing. The new
note names `claude-sonnet-5` and `claude-sonnet-4-6`, so the reference now holds two strings
that can rot, and this project has already lost two model IDs that way
([P6](#p6--the-integration-tests-against-live-apis)). Both strings already appear in the README
and the tutorial, so the surface grows by one file rather than from zero, and the alternative —
stating the rule without naming a model — does not tell a reader whether it applies to the
model they configured.

**"Verified against all four live APIs" sat above a three-row table.** Anthropic is missing
from the table because it did not fail.
[ADR-0033](../adr/0033-provider-exceptions-pass-through-untranslated.md) words the same thing
without the mismatch — "Three of the four runs failed" — and the page now follows it.

#### What this leaves for next time

Both rules `CLAUDE.md` gains come out of P14 rather than out of the documentation P14 was
checking.

**A write-up's account of its own fix is subject to the same rule as the fix.** P11 established
"read the whole diff, not just a grep for the figure"; P14 quoted that rule and then described
two corrections it had not fully made. Neither error is a count, so nothing about measuring
before writing would have caught either — only reading P14's diff against P14's sentences did.

**An over-claim can survive in wording the ADR never uses.** Three documents made ADR-0038's
over-claim in three different forms, and the form furthest from the ADR's own wording is the
one in the README's pitch — the one a first-time reader meets first, and the last one any
search for the ADR's sentence would find. The passages that *make* a claim have to be re-read,
not only the ones that repeat its wording.

Verified: `mvn clean install` green offline, reactor 96/96. `build/check-docs.py` clean. Every
edit is prose or a table row; no behaviour changed.

---

### P16 — A third coherence pass, and the surface the first two searched past

**Status:** Done 2026-08-28 · **Branch:** `task/p16-javadoc-and-ci-comment-coherence`

The same request [P14](#p14--a-coherence-pass-over-the-tracked-documentation) and
[P15](#p15--a-second-coherence-pass-and-what-the-first-one-missed) answered, asked a third
time by a session with no memory of the first two, this time with
`docs/documentation-reorganisation` merged into `main` (#32). `build/check-docs.py` was clean
across 40 ADRs and 54 files and `mvn clean install` was green offline (core 63, reactor 96,
`[1/8]` through `[8/8]`), so as before nothing here is a defect either of those can see.

Two defects, both fixed. One further finding is recorded below and deliberately not fixed,
because it is an API question rather than a documentation one.

#### The over-claim ADR-0038 corrected was standing in a fourth place: core's own Javadoc

P15 found three copies — `CHANGELOG.md`, `AtomicSnapshot`'s class Javadoc, and the README's
*Why* — and fixed all three. The fourth is in
`modelrack4j-core/.../LlmRegistry.java`, in the class Javadoc's *Reload* section:

> There is no state in which one name's new configuration is visible next to another's old
> one.

`get()`'s own Javadoc, **fifty-two lines below it in the same file**, says the opposite:
*"two consecutive calls are not guaranteed to come from the same generation"*.
`git log -L 58,62:...LlmRegistry.java` dates the sentence to [M3](milestones.md#m3--hot-reload)
(#16), three days before
[ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md) narrowed
the claim. It was not revised then, nor by either pass since.

This is the same shape P15 recorded — a lead sentence claiming the caller guarantee, with the
paragraph that refutes it further down the same file — and it survived both passes for a
reason worth writing down. **Every copy the first two passes found is in a document or an
example** — a changelog, `AtomicSnapshot`, a README. This one is in the library's
own public Javadoc, which is user-facing under
[ADR-0039](../adr/0039-user-facing-prose-is-written-for-a-non-native-reader.md) but is not a
file anyone opens when checking *documentation*. Reading the ADR's subject matter means
reading the class the ADR is about, not only the pages that describe it.

The paragraph now claims what ADR-0038 actually gives — a half-applied snapshot never exists —
and is followed by one that names the boundary and points at `snapshot()`.

**The same block had the second half of P15's finding too.** Its *Reload* section never
mentioned `snapshot()` at all, so the class-level overview of the API still described the
pre-[P9](#p9--the-three-things-that-had-to-be-right-before-a-first-release) world. That is
exactly the defect P15 found in `docs/manual/part-2-reference.md`, one surface over, and the
new paragraph closes it.

#### `build.yml`'s matrix comment gave the 21 leg a job ADR-0026 had replaced

The comment above `jdk: ['17', '21', '25']` explained 21 as *"it was the development JDK"* and
summarised the matrix as *"the floor, the dev JDK, and the current LTS"* — which is
[ADR-0026](../adr/0026-ci-matrix-is-floor-dev-jdk-and-current-lts.md)'s **title**, not its
Decision. The ADR's table gives 21 a live job the comment dropped: *"the most widely deployed
LTS among likely consumers."* Read against the workflow, the summary also names three roles
for legs where 25 does two of them, so 21 reads as vestigial.

That matters more than a stale comment usually would, because ADR-0026 makes this specific
comment load-bearing: *"the matrix is self-documenting — each leg's purpose is written into the
workflow, so the next person can tell whether a leg is still earning its place instead of
guessing."* The one leg a reader would have questioned is the one whose purpose had gone
missing. The comment now carries the ADR's three jobs, one line each, and the rule for what to
do when moving the 25 leg collides with the 21 leg.

Where a summary and an ADR disagree, the ADR wins and the summary is the bug — the same rule
`CLAUDE.md` states about itself, applied to a file nobody had thought of as a summary.

#### Not done: three public members no document mentions

`docs/manual/part-2-reference.md` promises *"every configuration key, every public method"*.
`grep -rn 'configurationName\|unknownType\|fromBlock' docs/ README.md CHANGELOG.md` returns
nothing, against three public members that exist:

| Member | Reachable by a caller? |
|---|---|
| `UnknownConfigurationException.configurationName()` | yes — in the `catch` the troubleshooting table sends readers to |
| `MemoryConfig.unknownType(String)` | only as an SPI implementer's error helper |
| `LlmConfig.fromBlock(String, Config)` | called from its own package only |

Only the first is a documentation gap. The other two look like accidental API surface —
neither has a caller outside `io.github.maxtrezzi.modelrack4j` — so the fix is plausibly to
narrow them rather than to document them, and narrowing a published member is an API change
that wants its own item and its own reasoning. Documenting them first would make the accident
permanent. Left open on purpose.

#### Re-verified clean, so the next pass need not redo it

Everything below was re-measured on 2026-08-28 rather than taken from an earlier entry, and
matched:

| Claim | How it was checked |
|---|---|
| the reference's *Every key* table is complete | 14 keys read by the loader, 14 rows |
| core's four compile dependencies, and the tree the reference prints | `mvn dependency:tree` — the aggregate still adds no transitive jar |
| `ProviderFactory` is "seven methods, three of which return `Optional.empty()`" | 7 and 3 |
| the five checks in `build.yml`, and JDK 17/21/25 | the workflow |
| `names()` sorted, the watcher's thread name, `OVERFLOW`, the one-second re-register retry, `close()` called from a listener, every logger name and level in the *Logging* table | read against the code |
| the three ADR-0038 copies P15 narrowed | still narrowed |

The completeness audit [P4](#p4--two-examples-for-the-two-undemonstrated-strengths) ran and
P15 dated is **true again as of 2026-08-28** for configuration keys (14 of 14); for public API
members it is true except the three above.

#### What this leaves for next time

**An ADR's blast radius includes the code it is about, not only the prose about it.** Three
passes over the same over-claim found copies in a changelog, an example, a README, and finally
the Javadoc of the class ADR-0038 exists to correct. That last one is the closest of the four
to the decision and was the last to be found, because each pass scoped itself to "the
documentation" and core's `src/main` is not filed under that heading.

**And a grep did not find it here either.** The sweep this pass ran —
`never (appears|observes|sees)`, `mixed pair`, `torn`, over `*.md`, `*.java` and `*.conf` —
returned the three copies P15 had already narrowed and missed this one, because "there is no
state in which one name's new configuration is visible next to another's old one" shares no
phrase with any of them. It turned up while reading `LlmRegistry` end to end to check
`names()`, `close()` and the logger names against the *Logging* table. That is the fourth
different wording of one claim and the fourth time a search for the wording failed, which is
the argument for reading the class an ADR is about rather than searching it.

**A comment an ADR promises will be self-documenting is a tracked document.** Nothing in this
repository treated `.github/workflows/build.yml` as prose subject to review, yet ADR-0026 wrote
a consequence that only that comment can deliver.

Verified: `mvn clean install` green offline, reactor 96/96, `build/check-docs.py` clean, and
the workflow still parses as YAML with the matrix unchanged (`yaml.safe_load`). Every edit is
a comment, prose or a table row; no behaviour changed.

### P17 — Mutation testing on core

**Status:** Done 2026-08-28 · **Branch:** `task/p17-mutation-testing`

PIT configured on `modelrack4j-core`, with the reasoning in
[ADR-0041](../adr/0041-mutation-testing-on-core-only.md). The point was never the score. This
library's promises are mostly negative — nothing swaps, nobody is notified, the flag is inert
— and a test that asserts "nothing happened" also passes when the code is broken in the
direction that makes nothing happen. Mutation testing is the only tool here that can tell
those apart, and what it produces is a list of places to read.

It found **four defects in the test suite and none in the code**. Every survivor was checked
against `src/main` before being classified, and in each case the production logic was
correct; what was missing was anything that would have complained if it had not been.

#### The tooling question, answered by running it rather than by recalling it

`pitest-maven` `1.30.0` and `pitest-junit5-plugin` `1.2.3`, both read from `maven-metadata.xml`
on Central. The versions are three years apart in spirit: PIT `1.30.0` was published
2026-08-27, the JUnit 5 plugin `1.2.3` on 2025-05-20, compiled against `pitest 1.15.2` and
`junit-platform 1.9.2`. This repository is on **JUnit `6.1.3`**, which neither of them knew
about, so whether the combination works at all was a real risk and not a formality. It works,
first try, with no downgrade.

Two mistakes in the first configuration, both found by running it:

- **PIT's `*` is not recursive.** `io.github.maxtrezzi.modelrack4j.*` silently skips the `spi`
  package. Both packages are now named.
- **A bare class name does not match a nested class.** `excludedClasses` said `ConfigWatcher`,
  and PIT mutated `ConfigWatcher$WatchedDirectory` anyway — four mutants, three of which timed
  out, which is exactly the noise the exclusion exists to prevent. It says `ConfigWatcher*` now.

#### The numbers

Three runs, each inside an isolated network namespace (below):

| | Mutants | Killed | Survived | Uncovered | Score | Test strength | Duration |
|---|---|---|---|---|---|---|---|
| Baseline | 113 | 102 | 5 | 6 | 90 % | 95 % | 3 min 56 s |
| After the four defects | 113 | 108 | 1 | 4 | 96 % | 99 % | 3 min 35 s |
| After the four smaller gaps, `toString` excluded | 112 | 112 | 0 | 0 | 100 % | 100 % | 3 min 24 s |

Timeouts stayed at 12, 12 and 11 — 10.6 % of the baseline, against a guard of 30 %. **Expect
the last two columns to move between runs of an identical configuration**: a timeout is a kill
decided by the clock, so the final configuration measured 11 timeouts in 3 min 24 s on one run
and 12 in 3 min 38 s on the next. The mutant total, the survivors and the uncovered count did
not move.

The suite went from 63 tests to 69: five went in for the four defects and one for the four
smaller gaps, because three of those four were assertions added to tests that already existed.

**As of 2026-08-28 there are no surviving and no uncovered mutants in core.** That is a
statement about this date and this configuration, not a standing property: it stops being
true the next time a class is added, and `mutationThreshold` is `0` precisely so that nothing
pretends otherwise.

#### A test that did not test what its name said

`LlmRegistryTest.moderationRejectedByProvider` is named *"a provider without moderation
rejects a config that enables it"* and asserted `hasMessageContaining("moderation")`. Deleting
`factory.validate(config)` from `SnapshotLoader` did not make it fail. `fake-remote` returns
`Optional.empty()` from `createModerationModel`, so the build step further down reports
*"produced no moderation model"* — which also contains the word. The test could not tell the
provider's own objection from an unrelated failure two steps later.

The consequence is larger than one test. That call is the **only** thing in core that invokes
`ProviderFactory.validate`, the SPI hook [ADR-0005](../adr/0005-provider-factory-spi-via-serviceloader.md)
gives a provider for objections core cannot make on its behalf, and whose Javadoc describes
the contract carefully. Nothing in the suite defended it: a refactoring that dropped the call
would have gone green.

Fixed on both sides. The assertion now names the factory's own wording, and a new
`FakeStrictProviderFactory` rejects every model name but one — an objection that can come from
nowhere else, so it pins the contract without depending on the moderation coincidence.

#### A test that looked symmetrical and was not

```java
assertThatThrownBy(() -> new MemoryConfig.MessageWindow(0))    // zero
assertThatThrownBy(() -> new MemoryConfig.TokenWindow(-1, false))  // minus one
```

Two parallel branches, two different values. The boundary is covered for message-window and
not for token-window, so `maxTokens <= 0` could become `maxTokens < 0` and nothing objected:
`max-tokens = 0` would have been accepted. Reading the block does not show this — the visual
symmetry is what hides the asymmetry of the values.

The fix is not the missing case. The bound is now a `@ParameterizedTest` parameter over
`{0, -1}`, so both variants are necessarily checked against the same values and the defect is
no longer expressible.

#### The memory a bundle hands out was never used

The three lambdas in `SnapshotLoader.buildMemoryProvider` were the only uncovered code in the
module. Four tests asserted `chatMemoryProvider()).isPresent()`; **none called `.get(memoryId)`**.
`max-messages` and `max-tokens` were read from configuration, passed to a builder and never
observed by anything: a wrong constant, or the two branches swapped, would have left the suite
green. The code is correct — this is the one place in the lot where an error would not have
been noticed.

Two tests now take the provider, ask it for a memory, add ten messages and check the
configured bound holds. **That the assertions are not vacuous was checked directly**, not
inferred from the mutants dying: raising the configured bounds from 3 to 50 while leaving the
assertions alone fails both tests with *"Expected size: 3 but was: 10"* and *"to be less than
or equal to 3 but was 10"*.

#### Two required keys nobody had ever left blank

`blankRequiredValuesAreRejected` exercised `api-key`. `LlmConfig`'s constructor calls
`requireText` on four keys, and removing the check on `name` or on `provider` broke no test. A
blank `provider` would then have failed much later, with a message about no provider module
being on the classpath — a true statement about the wrong problem. The test now covers all
four inside an `assertAll`.

#### Four smaller gaps, and one exclusion

| Mutant | Verdict |
|---|---|
| `SnapshotLoader:222` — a factory reporting `LOCAL` that supplies no estimator | The missing leg of a pattern that already existed: `FakeIncompleteProviderFactory` covered the same provider bug for streaming and moderation, not for the estimator. It does now |
| `UnknownConfigurationException.configurationName()` | Public API with no coverage — and the member [P16](#p16--a-third-coherence-pass-and-the-surface-the-first-two-searched-past) recorded as the one real documentation gap of the three it found. Asserted where the exception is already caught |
| `LlmBundle.name()` | Public API with no coverage. Asserted against the awkward-name case, where the key and the accessor could plausibly disagree |
| `SnapshotLoader:119` — `Collections.sort` on the provider list in an error message | Kept and tested rather than excluded: `ServiceLoader` order is unspecified, so without the sort the same mistake produces a differently ordered message on another machine. The new test asserts the tail of the message `isSorted()`, so it does not need editing when a fake is added |
| `LlmSnapshot.toString()` | **Excluded**, via `excludedMethods`. A debugging aid whose format nothing promises; killing it would pin that format against every later improvement |

#### The filename filter is an optimisation, not a correctness boundary

The most instructive survivor is one that no longer appears, because the watcher is now
excluded. Forcing `WatchedDirectory.accepts` to return `true` disables filtering by filename,
and `ReloadTest.unrelatedFileIsFilteredOut` **did not notice**. An event on an unrelated file
causes a re-read, the re-read produces an identical snapshot, and the
"identical content publishes nothing" rule
([ADR-0029](../adr/0029-reload-callbacks-are-quiet-contained-and-not-a-heartbeat.md)) makes the
difference invisible from outside.

So the filter saves work; it is the snapshot comparison downstream that provides the
guarantee. [ADR-0024](../adr/0024-watch-the-symlink-s-directory-not-its-real-path.md) settled
*how* to filter and is not contradicted by this — but nothing in `docs/` said which of the two
mechanisms the promise actually rests on, and a reader would reasonably have assumed the
filter.

#### What this says nothing about

Mutants are deterministic syntactic edits and do not explore thread interleavings. The
guarantee in the README that concurrent readers never observe a mixed pair of bundles
([ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md)) is
untouched by any of these numbers, and `ReloadTest.getIsSafeDuringReload` — the test that
covers more code than any other in the suite, 401 blocks by PIT's own count on the final
run — proves no more
about it after this work than before. A mutation score of 100 % is not evidence of concurrent
correctness. The tool for that question is a stress harness such as OpenJDK's jcstress, which
this project does not have and which is not scheduled.

#### How the money guard was checked

Mutation testing runs the suite hundreds of times, and four of this repository's modules have
tests that call paid APIs. Rather than reason about it, all three PIT runs were executed
inside an isolated network namespace:

```
unshare -rn -- env HOME=... sh -c 'ip link set lo up; mvn -o ... mutationCoverage'
```

Loopback only, Maven offline, and the namespace verified to block egress before starting —
`/dev/tcp/151.101.0.0/443` answers `Network is unreachable`. **BUILD SUCCESS** in all three.
Independently: `modelrack4j-core` contains no `*IT.java`, the `integration` profile has no
`<activation>` block and `mvn -pl modelrack4j-core help:active-profiles` lists none, and a
grep for `java.net|HttpClient|Socket|URL(|http://|https://` over the whole of core's `src`
returns nothing.

#### The contributor-facing half, added after the fact

`CLAUDE.md` and ADR-0041 both carry the rule that PIT must never reach a provider module, and
neither is read by an outside contributor — the same gap `CONTRIBUTING.md` already covers for
ADR numbering. It now carries two things: the prohibition, next to the existing paragraph
about the offline build and the API keys, because both protect against spending money by
accident; and the expectation to run mutation testing after changing logic in core, as a
bullet directly under *"a test that cannot fail is worse than no test"*.

The wording of that expectation was corrected in review. Calling the tool **optional**
describes the mechanism accurately and misleads about the value, and it would have
contradicted the rule immediately above it, which `CONTRIBUTING.md` states as an obligation
rather than a choice. The trigger was corrected too: not *"when you add something that needs
tests"* but *"when you change logic in core"*. The three tests this task repaired were written
at [M1](milestones.md#m1--core-without-watching) (#14) and the two code paths they failed to
defend at [M3](milestones.md#m3--hot-reload) (#16), so nothing was being added when the
defects were found — which is exactly the case the narrower trigger would have missed.

#### Verified

`mvn clean install` green offline, 8/8 modules, core 69 tests and 102 across the reactor;
`build/check-docs.py` clean. `git status` confirms **no file under `src/main/java` changed** —
the diff is `modelrack4j-core/pom.xml`, three test classes, one new test fake and one line in
the `META-INF/services` file. PIT is not in `.github/workflows/build.yml` and adding it is a
separate decision, deliberately left open by ADR-0041.

### P18 — The distance between arriving and running something

**Status:** Done 2026-08-30 · **Branch:** `task/p18-examples-and-readme-ergonomics`

Four small things, one theme: what a reader has to get through before the library does
anything for them. None of it changes behaviour. One shell script is added; the only edits
under a `src/main/java` are three Javadoc comment lines in two examples, carrying the renamed
configuration file. No statement in any class changed.

#### The README showed Java and XML before it showed configuration

The first HOCON block was at **line 165 of 600**. Before reaching it a reader passed the pitch
at line 5 — *"Declare `SL`, `SH` and `CR` in a config file"* — then a **Java** snippet at line
32 (the `builder()` anti-example that *Why* argues against) and **two XML** `pom.xml` blocks at
127 and 147.

So a README whose whole argument is *configuration instead of code* showed code, then build
metadata, and only then configuration, 27 % of the way down.

The fix is not a reordering of *Quick start* — dependencies really do come first when someone
follows it. It is a six-line HOCON block and the two lines of Java that use it, placed
immediately after the opening paragraph, where the promise is made. **The first HOCON block is
now at line 11 of 624.**

#### `council.conf` named one of the two examples that read it

| Example | Configuration |
|---|---|
| `ThreeModelCouncil` | reads the file given as an argument |
| `ConsoleChat` | reads the file given as an argument |
| `ProviderSwap` | writes its own at run time, in a temporary directory |
| `AtomicSnapshot` | writes its own at run time, in a temporary directory |

Two of four, not all four — so the file was misnamed rather than overloaded. Renamed to
`examples.conf`, and its header comment now says which examples read it and which do not.

Renaming beat splitting because both readers want the same `SL`/`SH`/`CR` set: two files would
be 43 duplicated lines to keep in step, for no gain.

`council.conf` appeared **12 times across 6 files**. Nine were updated, in `README.md`,
`CHANGELOG.md`, `part-1-tutorial.md`, `ConsoleChat` and `ThreeModelCouncil`. **The remaining
three, in [P12](#p12--testing-the-examples-by-hand-and-a-live-break-in-anthropics-sampling-parameters),
were deliberately left alone**: that entry records what happened on a particular day, and
editing a past record to match a later rename would make it describe something that did not
happen. `check-docs.py` does not flag them because they are prose, not links.

#### Running an example took a command nobody would type twice

```
mvn -q -pl modelrack4j-examples exec:java -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.ThreeModelCouncil -Dexec.args=...
```

There is now **one script per example** at the repository root — `run-atomic.sh`,
`run-swap.sh`, `run-chat.sh`, `run-council.sh` — each with a `--help` that gives what that
example shows, what it costs, which keys it needs and the plain `mvn` command for Windows.

Four commands, one implementation. The first draft was a single `run-example.sh <name>`
dispatcher; four visible commands are better, because the examples are then discoverable from
a directory listing instead of by running something to ask what exists. Each of the four is
therefore a single `exec` line into `build/run-example.sh`, which holds the argument handling,
the per-example help and the checks below — 128 lines of code that four copies would drift out
of step. The argument for four commands is about the interface, not about the implementation.
Calling the shared script directly says so and exits.

Those checks are the three things the raw command gets wrong:

- **`mvn install` is a prerequisite, not a detail.** `exec:java` resolves `modelrack4j-core`
  from `~/.m2` and not from the reactor, so the script installs when the artifact is absent,
  and `--build` forces it — a stale install silently runs old library code.
- **A missing key is reported, not thrown.** The paid examples name the variables that are
  missing and point at `atomic`, which costs nothing, instead of failing inside a provider.
- **Arguments are checked before anything is announced.** An earlier draft printed *"this
  example sends real requests to a paid API"* and then rejected a mistyped file name, which is
  the wrong order to tell someone those two things in.

**There is no `.bat`, by decision.** This machine is Linux only, so a Windows script could not
be run even once, and the precedent in this repository is the macOS `WatchService` latency in
[Task 0.8](phase-0-verification.md#task-08--watch-strategy-spike): state the gap rather than
ship a plausible untested figure. The README, the reference and the script's own help all say
to use the underlying `mvn` command on Windows.

#### Where the Java idiom rule lives, and where it does not

The request was to record in the documentation that the `java-best-practices-modern` skill is
used. It is now recorded in exactly two places, and deliberately not in a third:

- **`CLAUDE.md`** already named the skill; the bullet said too little to act on. It now says
  the skill is version-aware and loads one profile, that this project is Java 17, and which
  constructs are therefore unavailable however new the local JDK is — pattern matching for
  `switch`, record patterns, virtual threads, `ExecutorService` in try-with-resources.
- **`CONTRIBUTING.md`** carries the same rule stated as an idiom rather than as a tool: write
  modern Java, target the floor, `maven.compiler.release` is 17.
- **Not the README.** It is written for someone using the library, who has no use for the
  authoring tools, and naming one there reads as promotion rather than as information.

The reasoning for the split is that a Claude Code plugin skill is unusable advice to an
outside contributor, who has no access to it — the same gap
[P17](#p17--mutation-testing-on-core) closed for the mutation testing rule. What a human
contributor can act on is the constraint on the code, so that is what `CONTRIBUTING.md` states.
The skill governs the Java in this repository, most recently P17's tests, which were written
under its Java 17 profile.

#### Verified

- `mvn clean install` green offline — 8/8 modules, core 69, reactor 102.
- `build/check-docs.py` clean across 41 ADRs and 55 tracked files.
- `examples.conf` confirmed inside `modelrack4j-examples-0.1.0-SNAPSHOT.jar` after the rename,
  read with `unzip -l` rather than assumed.
- The scripts exercised on every path they have: `--help` for an example that takes a
  configuration file and one that does not, a configuration file passed to an example that
  writes its own, a file that does not exist, `build/run-example.sh` invoked directly, and a
  missing key — the last in an isolated copy with the keys unset, because the guard has to be
  proven to stop *before* Maven starts. **`./run-atomic.sh` was then run end to end**, twice
  across the two script layouts, printing its two generations and its torn-pair counts.
- The paid examples were not run. Nothing in this task required it, and P12 is the entry that
  records them being exercised against live APIs.

### P19 — Configuration sources, and a reload the application can ask for

**Status:** Done 2026-08-31 · **Branch:** `task/p19-config-sources-and-manual-reload` ·
**Produced:** [ADR-0042](../adr/0042-read-configuration-from-sources-not-files.md)

The registry has taken `List<Path>` and nothing else since [M1](milestones.md#m1--core-without-watching).
The consuming application now needs a layer that lives in a database — a row of HOCON text —
layered over ordinary files. A database row has no path to parse and no directory to watch,
so two things have to change: what a layer *is*, and who is allowed to trigger a reload.

This item is **reading only**. Writing configuration back is what the request started from,
and it is deliberately left to a later item: written first, it would have been written against
`Path` and deepened the coupling this one removes.

#### What was measured before anything was decided

Four spikes against the real `com.typesafe:config` `1.4.9` jar in `~/.m2`, because the whole
design turns on what the library actually does rather than on what it is expected to do.

| Question | Answer |
|---|---|
| Can a resolved snapshot be rendered back to a file? | **No.** With `api-key = ${MY_SECRET}` in the source, `render()` emitted `"api-key" : "sk-REAL-SECRET-123"` — the secret in plaintext. It also reordered keys alphabetically and moved a trailing comment above the key it followed |
| Does `setShowEnvVariableValues(false)` fix that? | **No.** It emits the literal `"<env variable>"`: the secret is protected and the substitution is destroyed, so the file no longer loads |
| Does an *unresolved* layer round-trip? | **Yes.** Parsed without `resolve()`, `${OPENAI_API_KEY}` survives verbatim; written, re-read and resolved, the value came back from the environment. The secret never reaches the file |
| Is per-key provenance available? | **Yes**, `origin().filename()` and `lineNumber()` gave `base.conf:3` against `local.conf:1`. But `Config.getValue()` **throws** `ConfigException$NotResolved` on a substitution — the unresolved tree is reachable only by traversing `root()` |

That last row was measured on a plain parse, and **the loader as shipped does not behave that
way**: it passes `setOriginDescription(source.id())`, which replaces `filename()` with the id.
Measured on both routes afterwards, `filename()` is `null` and `description()` reads
`"etichetta: 2"` — so error messages keep their provenance, which is what the option is for,
while a future task wanting per-key provenance reads `description()` and `lineNumber()`, or
parses a second time without the option. The row is left as it was measured, with this note
under it, rather than rewritten to describe a spike that was not run.

`ConfigFactory.parseString` and `ConfigParseOptions.setOriginDescription` were confirmed present
with `javap`, so replacing `parseFile` costs no new dependency and keeps error provenance.

#### The shape, and the two proposals that lost

`ConfigSource` is `id()` plus `text()`, and names no file, path or URI. Notification is a
separate `ChangeNotifier`, which is today's `ConfigWatcher` behind an interface it already
fits — it is `AutoCloseable` and already takes a `Runnable onChange`.

Two earlier proposals were refuted in discussion, and both are recorded in ADR-0042 because
the reasoning generalises. `Optional<Path>` on the source put the filesystem back into the
new interface one level below where it had just been removed from four classes.
`Optional<URI>` was worse: an address makes the registry dispatch on scheme, which is the
boundary [ADR-0002](../adr/0002-scope-to-langchain4j-llm-configuration.md) draws. The test
that settled it was asking who needs to *act* on an address rather than print one — and in
this design, nobody does.

#### What it costs

`ReloadFailure` changes from `List<Path>` to `List<ConfigSource>`. That is a breaking change
to a public record, free today at `0.1.0-SNAPSHOT` with no tag and no published artefact, and
not free after [M6](milestones.md), whose preparation is running in parallel. The timing is
the reason this is being done now.

Reloads serialise behind a lock. A public trigger means the compare-then-swap in `reload()`
has a second writer, so the invariant that made it lock-free is gone — **on the read side
alone, before any write API exists.** Readers are unaffected: `get()` and `snapshot()` keep
their volatile read, so [ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md)
is untouched.

#### What the work found

**A parse error was escaping as a third-party exception, and had been since M1.**
`LlmRegistry.build()` documents `@throws ConfigValidationException` for an invalid layer, and
`ConfigLoader` wrapped the failures from `resolve()` — but the parse call itself sat outside
that `try`, so a malformed layer threw `com.typesafe.config.ConfigException$Parse` at the
caller instead. Confirmed pre-existing rather than introduced here, by reading the same loop
on `main`. It is now wrapped, with the source's id and the line kept in the message. The
failure path was never broken by it: `reload()` catches `RuntimeException`, so a broken file
was always logged and reported — only the type a caller catches was wrong.

Nothing in [ADR-0033](../adr/0033-provider-exceptions-pass-through-untranslated.md) is
touched: that decision is about exceptions a *provider* throws, and translating a HOCON
failure is what this loader already did one line further down.

**The concurrency test was checked against the defect it names.** A test that asserts a lock
is doing something has to fail without the lock, or it is one of the tests
[P17](#p17--mutation-testing-on-core) found. With `synchronized` neutralised, the source's
high-water mark of simultaneous readers was **4 of 4 threads**, against the 1 the test
requires. Restored, it is 1.

**Three copies of a claim the lock made false, and one deliberately left.** "The watcher
thread is the only writer, so there is no lock anywhere in the reload path" was true until
this item and is now not. It was in `docs/manual/part-2-reference.md` under *Threading and
lifecycle*, and again in `LlmRegistry`'s own field Javadoc — the surface
[P16](#p16--a-third-coherence-pass-and-the-surface-the-first-two-searched-past) found the
fourth copy of an ADR-0038 over-claim on, which is why the code was searched and not only the
documentation. Both are fixed. The third, in [M3](milestones.md#m3--hot-reload)'s write-up, is
**left as written**: it records what was true when M3 shipped, and editing a past entry to
match a later change would make it describe something that did not happen — the same call
[P18](#p18--the-distance-between-arriving-and-running-something) made about `council.conf`.

#### A review of the code this item wrote, and what it found

The new classes were reviewed against the project's Java skill after they were green, not
instead of being green. Four findings, all in code written by this item.

**A silent swallow.** `reloadQuietly()` catches `RuntimeException` on the grounds that
`reload()` has already logged it and told the failure listeners — true for the load, which is
inside the `try`, and **false for the diff**, which was outside it. A failure in
`ReloadChange.between` would have been swallowed with no log and no listener called, which is
the worst of the two shapes: before this item the same failure escaped to the watcher thread,
loudly. The `try` now covers the diff as well, and stops before the swap, so the message it
prints — the previous configuration stays live — stays true.

**A notifier nobody could close.** `build()` assigned the notifier to the registry and then
started it. If `start()` threw, `build()` did not return, so the caller never received the
registry that owned it, and anything the notifier had allocated leaked with no reference left
to close it. It now closes the notifier and attaches a failing close to the original failure
rather than letting it mask it. `FileChangeNotifier` itself never leaked —
`ConfigWatcher`'s constructor already closes its watch service on failure, checked rather than
assumed — but the interface is public and a third-party notifier has no such guarantee.

**A guard that did not guard.** `FileChangeNotifier.start()` tested a volatile field for null
and then assigned it, so two callers could both pass the test and start two watcher threads,
one of them unreachable and never closed — against a Javadoc line promising
`IllegalStateException` on a second start. It also allowed a *closed* notifier to be started
again, because `close()` nulled the same field. Both are now one three-state transition under
a private lock, with the close itself performed outside that lock, because closing joins the
watcher thread.

**An unreachable check.** `ConfigSources.validated` null-checked each element after
`List.copyOf`, which rejects null elements itself — confirmed by running it rather than by
reading the Javadoc.

**A fifth, found only because the question was asked again.** The review reported four
findings and stopped. Asked whether everything was fixed, the same check-then-act pattern
turned out to be still sitting in `LlmRegistry.close()` — read the field, clear it, close it —
which is the pattern the review had just removed from `FileChangeNotifier` two files away.
Two threads closing at once could both call the notifier's `close()`, and the JDK is explicit
that `AutoCloseable.close()`, unlike `Closeable.close()`, **is not required to be idempotent**
(read out of `src.zip`, not recalled). With `ChangeNotifier` now a public extension point,
that is calling an implementer outside their contract. It is one `getAndSet(null)`.

The lesson is not about the defect, which is small. It is that a review that fixes what it
reports can still leave the same defect in a file it did not name, and that "have you fixed
everything?" is a different question from "what did you find?".

**What that fifth fix could and could not be tested for.** The window is two instructions
wide, so a test for it is probabilistic in a way the reload lock's is not. Measured against a
deliberately broken `close()`: one round caught it in **3 runs out of 5**, and 40 rounds in
**10 out of 11**. The first figure written into the test's Javadoc claimed 40 rounds caught it
*every time* — written before it was measured, and wrong at the second attempt. The test keeps
the measured numbers and says plainly that what makes the double close impossible is
`getAndSet`, not the test.

**Mutation testing then found that two of these fixes had no test.** The notifier-ownership
path came back `NO_COVERAGE` on both of its lines: a safety path added and never exercised,
which is precisely the case [ADR-0041](../adr/0041-mutation-testing-on-core-only.md) buys the
tool for. Two tests now cover it, including the one where the close *also* fails and must be
suppressed rather than lost.

#### Verified

- `mvn clean install` green offline. **8 modules** — parent, core, four providers, BOM,
  examples — and **125 tests**: core 92 (69 before this item, plus 23 new), and 7, 8, 8, 10
  across the four provider modules.
- **Exactly one existing test needed changing**, `ReloadTest`'s assertion on
  `ReloadFailure.configFiles()`, which now reads the sources' ids. Nothing else in the suite
  noticed, because `configFiles(List<Path>)` still means what it meant.
- `build/check-docs.py` clean across 42 ADRs and 56 tracked files.
- `./run-database.sh` run end to end, and its `--help` read: it prints the four `reload()`
  outcomes and ends with the previous configuration still live after the rejected one.
- **Mutation testing on core: 153 mutants — 151 killed, 1 timed out, 1 survived.** PIT's own
  headline says "Killed 152" because it counts a timeout as detected; the breakdown above is
  from `mutations.xml`, and the two ways of counting are why an earlier draft of this line
  claimed a total that did not add up.
  **The survivor is equivalent.** `EmptyObjectReturnValsMutator` replaces whatever an object
  method returns with an empty or default instance of that type — for `Optional`, with
  `Optional.empty()`. It landed on `LlmRegistry.reload()`'s own `return Optional.empty()`, so
  it rewrote that line to itself: the mutant and the original are the same bytecode, and no
  test can distinguish them. The line is covered — `unchangedReloadIsEmpty` asserts exactly
  that path — so this is a known PIT artefact rather than a gap in the suite.
  **The timeout is the one ADR-0041 predicts.** `NullReturnValsMutator` makes
  `chooseNotifier` return null, the registry then watches nothing, and a waiting test hangs:
  "a hung minion, not a finding".
  The report has to be read on a tree that has stopped changing. The first run's line numbers
  were produced while the source was still being edited and were unusable, which is why every
  figure here comes from a re-run.

#### A fourth review pass, and the claim that was measured false

Run with the `java-best-practices-modern` skill on the settled branch. Five findings, and the
first one is the interesting one because **the manual asserted the opposite of what the code
does, and the write-up said so in wording the Javadoc never used**.

**`close()` called from a reload listener does not work, and the manual said it did.** A
listener runs inside `reload()`, which holds `reloadLock`. `close()` then stops the notifier,
and a notifier's `close()` waits for its own thread — which may be waiting for that same lock.
Both halves were measured, with throwaway probes in core's test tree:

| Path | Measured |
|---|---|
| A `ChangeNotifier` whose `close()` calls `Thread.join()` with no timeout | **Deadlock.** `reload()` had not returned after 15 s; only `shutdownNow()`'s interrupt released it |
| The built-in `FileChangeNotifier`, via `watch(true)` | **`close()` took 5001 ms**, then returned — `ConfigWatcher.CLOSE_TIMEOUT_MILLIS` exactly |

The manual said, in the threading list: *"`close()` waits for a reload already in flight, so
no listener runs after it returns. It is safe to call from a listener — that case is detected
rather than deadlocking."* Both sentences are false, and `LlmRegistry.close()`'s own Javadoc
already said the opposite of the first one. The likely origin is a real guard read too
broadly: `ConfigWatcher.close()` does detect being called *on the watcher thread* and returns
instead of joining itself, and that same-thread guard was generalised into a claim about
listeners in general. That is the shape ADR-0038's over-claim had — a true narrow statement
restated as a wider one — so `ConfigWatcher`'s comment now says what the guard does not cover,
next to what it does.

The fix is contract, not structure. Running listeners outside the lock would remove the
hazard and lose the ordering between two reloads' listeners, which is the guarantee the lock
was added for. So the rule is now stated in the four places a reader can meet it:
`LlmRegistry.onReload`, `LlmRegistry.close()`, `ChangeNotifier`'s `@implSpec` — which is what
an implementer actually reads, and which never said `close()` may be called mid-reload — and
the manual's threading list.

**`ConfigSource` never told an implementer that `include` does not work.** The most silent
failure in ADR-0042: in a layer that is not a file, an `include` is looked up on the classpath,
finds nothing, and adds nothing, with no error and no log. It was documented in the manual and
in `ConfigLoader.parse`'s `@implNote` — which is package-private and never reaches published
Javadoc — but not on `ConfigSource.text()`, where someone writing their own source reads. The
`instanceof FileConfigSource` branch can only ever match `ConfigSource.ofFile`, because
`FileConfigSource` is package-private, so a hand-written file-backed source loses its includes
too.

**Three smaller ones.** `FileChangeNotifier.of` threw `ConfigValidationException` for a
non-positive `Duration` while `Builder.debounce` threw `IllegalArgumentException` for the same
value — two public doors, one invalid argument, two types; `of` now throws
`IllegalArgumentException`, with a test asserting both doors agree, and the empty-file-list
case stays `ConfigValidationException` because that is a statement about the configuration.
`LlmRegistry.close()`'s Javadoc contained *"the notifier is closed exactly once whoever
calls"*, which is not a sentence, inside a six-sentence paragraph — against
[ADR-0039](../adr/0039-user-facing-prose-is-written-for-a-non-native-reader.md), which governs public Javadoc.
`DatabaseSource.models(String...)` took name and model as alternating positional strings, so
an odd argument list read past the end of the array; it takes a `Model` record now. That last
one is example code, which is the shape a reader copies.

**Nothing in this pass was a defect in the shipped behaviour.** Four of the five were contract
and prose, and the fifth changed an exception type nobody could have depended on at
`0.1.0-SNAPSHOT`. The deadlock is reachable only through a documented-as-forbidden call, and
it is now documented as forbidden.

#### The commands that launch the examples

Checked after the fifth example was added, because
[P18](#p18--the-distance-between-arriving-and-running-something) built the launcher for four
and P19 made it five. The five scripts, their main classes, the Windows `mvn` commands they
print and their refusal paths were right. Three things were not.

**The reference said `ConsoleChat` needs "one provider key". It needs two.** The shipped
`examples.conf` puts `SL` and `SH` on anthropic and `CR` on openai, all three with mandatory
substitution, so the registry fails to build before any request is sent. Run with only
`ANTHROPIC_API_KEY` set, the message is `Could not resolve substitution to a value:
${OPENAI_API_KEY}` at `examples.conf` line 40. The script had always demanded both; it was the
manual that disagreed with it, and the script was right.

**A configuration path was passed to Maven exactly as typed**, while `exec:java` runs from the
repository root. A path relative to the directory the caller was standing in therefore passed
the script's existence check and was then not found — the check looked in two places and the
run looked in one. Paths are resolved to absolute before the exec now, repository-relative
first so the paths `--help` prints keep working from anywhere. A path containing a space is
refused with a message, because `-Dexec.args` splits on whitespace and the example would
receive two paths.

**`run-council.sh --help` promised layering that `ThreeModelCouncil` does not do.** It reads
`args[0]` and rejects anything else, so a second file made it print its own usage line after
Maven had started. Only `ConsoleChat` layers; the help now says so per example, and the extra
file is refused by the script before Maven runs.

Two smaller ones: the scripts pointed anyone missing a key at `./run-atomic.sh` as *the* free
example, which stopped being true when `DatabaseSource` arrived, and the `--help` now says
that a `.env` file in the repository root is loaded if present — worth stating plainly,
because a key left there is used without being asked for.

#### What this item changed in `CLAUDE.md`

Two commits on this branch touch no P19 code and belong to it anyway: they add three rules to
*Working practices*, each one paid for by a defect above, so the branch carries them rather
than leaving the lesson in a commit message nobody re-reads.

- **Reading the diff is not reading the file**, the next rung on the ladder that already went
  grep → diff. `056360d` added a case at line 28 of `build/run-example.sh`; the lines it made
  stale were at 76 and 139, and that diff's last hunk ended at 55.
- **Prose that was true when written is what later code falsifies.** Both false statements
  found in the manual were correct when committed — P3's and P4's — and were falsified by P19
  and P18. Grep cannot find these, because the stale sentence and the new mechanism share no
  vocabulary.
- **And some of it was never true**, which needs a different check again: a wrapper makes
  claims about code it does not contain, and `run-council.sh`'s promise of layering was
  contradicted by an `args.length != 1` that had been there since M2.

#### Carried over to the write item

Two findings that belong to writing rather than to this item. Writing a whole block to the
top layer would silently pin values inherited from below, freezing them against later edits
to the lower layer — `origin()` is what tells us which keys to write instead. And suppressing
the reload event for a self-inflicted change needs no flag: applying before writing leaves the
watcher's later diff empty, and `reload()` already returns early on an empty diff
(`LlmRegistry.java`, the `change.isEmpty()` guard).

---

### P20 — Writing a configuration layer back

**Status:** Done 2026-09-01 · **Branch:** `task/p20-writing-configuration-back` ·
**Produced:** [ADR-0044](../adr/0044-store-a-layer-back-as-text-validated-before-it-is-stored.md)

The write half of the request [P19](#p19--configuration-sources-and-a-reload-the-application-can-ask-for)
answered the reading half of. `LlmRegistry.store(target, text)` validates a new layer text
against the whole configuration, applies it, and only then stores it;
`storeIfUnchanged(target, expected, text)` does the same while the layer still holds the text
the change was based on. Both take a `WritableConfigSource`, which
`ConfigSource.ofWritableFile(Path)` provides for a file.

#### The edit API that was built, and then removed

The item shipped a fluent per-key editor first — `registry.edit(layer).set(…).commit()`, 302
lines with 440 lines of tests, reviewed and corrected — and then deleted it in favour of
passing the text. The owner's question is what turned it over: *"sembra che il salvataggio
fosse a volte solo parziale."*

**The file was never written partly.** `render()` produced the layer's whole text and the
write was temp-file-then-rename. What was partial by design was the *content*: the layer holds
only its own keys, never the merged result, because writing the merge would freeze every
inherited value in the higher layer. Correct, and from outside the API indistinguishable from
a save that dropped things.

That was the visible symptom of a deeper one: the library had an opinion about what the
application should write. Three more consequences came from the same root — a layer with an
`include` had to be refused outright, `set` needed a second method `setSubstitution` because
it could not tell `"${X}"` from `${X}`, and the layer came back canonicalised. All four are
gone now. What the library kept is the part an application cannot reproduce from outside: the
order, and the rollback. [ADR-0044](../adr/0044-store-a-layer-back-as-text-validated-before-it-is-stored.md)
carries the argument.

#### What the compare-and-set had to answer

A plain `store` is atomic against reloads and against other stores, and still cannot hold the
caller's read and its own write together. Two tests state both halves. The loss is shown
deterministically with latches, not with timing; the fix is shown at 25 rounds of two writers
appending different lines and both surviving. Disabling the comparison in the registry
(`current.equals(current)`) fails five tests, the concurrency one at round 0.

`StaleLayerException` is not a `ConfigValidationException` on purpose: a lost race is
retryable by the program, a validation failure is for a person.

#### What the reviews found

The first review, in the previous session, found three defects in the edit API — two
concurrent commits losing one change in 199 of 200 rounds, a symlinked layer replaced by an
ordinary file, and permissions narrowed from `rw-r--r--` to `rw-------` — plus two staged
classes that were implicitly public because they were declared inside an interface, the same
gotcha [P16](#p16--a-third-coherence-pass-and-the-surface-the-first-two-searched-past) found
in `MemoryConfig.unknownType`.

The second review, over the rewrite, produced eleven findings, all applied. Two mattered:

- **A plain `write(String)` inherited a refusal it did not need.** The include check sat in
  `stage()`, which `write()` shares with the store path, so a direct file write with an
  include through a symlink was refused although it validates nothing. Confirmed by running a
  throwaway test, not by reading. The check moved to `StagedFileWrite`, which is the path that
  validates.
- **The destination was resolved twice**, once in `stage()` and once in `commitStaged()`. A
  ConfigMap swaps its link whenever it likes and does not wait for the reload lock, so the two
  answers can differ: the staged file is written beside one directory and moved onto another,
  carrying permissions copied from a file it no longer replaces. It is resolved once now and
  carried in a `StagedFile` record. `stage_resolvesTheDestinationOnce` pins it, and putting
  the second resolution back fails exactly that test.

The rest were the documentation the code had outgrown — `LlmRegistry`'s class Javadoc still
said configuration is picked up "in one of two ways" and never mentioned that the registry can
write — plus the `write()` contract the rollback silently assumed, which is now stated: **an
implementation must store nothing at all if it throws.**

#### Mutation testing

Run by hand on core, twice, per [ADR-0041](../adr/0041-mutation-testing-on-core-only.md) and
[ADR-0043](../adr/0043-keep-mutation-testing-out-of-ci.md). The first run scored 187 of 192
and found three gaps in the suite, none in the code — matching
[P17](#p17--mutation-testing-on-core)'s pattern:

| Not killed | What it meant |
|---|---|
| `WritableFileConfigSource.write` ×2 | The public `write(String)` was exercised by no test at all: the store path reaches `stage`/`commitStaged` directly through `StagedFileWrite` and never calls it. |
| `StagedFileSource.text` | Never called by anything. It is a `FileBacked` source, so the loader parses it through its file, and `text()` is the unused half of the interface. |
| `destination`'s `catch (IOException)` | Never entered. |

Four tests closed the first two. The final run is **192 of 194**, and the three that remain
are explained rather than open: `LlmRegistry.reload:339` is an **equivalent mutant** — the
line is literally `return Optional.empty();` and the mutator replaces the return value with
`Optional.empty()`, so no test can kill it, and the real contract is asserted in
`ConfigSourceTest:109` and `:137`; `Builder.chooseNotifier:755` times out, which PIT counts as
killed; and `destination`'s fallback needs `Files.exists` to be true and `toRealPath()` to
throw immediately afterwards. That last one is now commented and logged, and left uncovered on
purpose.

#### Two rules the item changed

**A measurement carries the machine it came from.** The owner rejected the watcher latency
figures in the README and the manual: they said "Measured on Linux (inotify, Temurin 25)" and
named no hardware. *"O metti l'hardware o non lo citi."* Dropping the number would leave an
unmeasurable adjective, so the machine went in instead — AMD Ryzen 7 7840HS, ext4 on NVMe,
Pop!_OS 24.04 (kernel 7.0.11), Temurin 25 — beside every copy of the latency figures, the
~2.5 ms event burst the 300 ms debounce is sized against, and ADR-0038's "about two per
million" mixed reads. Each says in the same breath that one machine is not a benchmark.
`CLAUDE.md` carries the rule.

**An accepted ADR is immutable in its substance, not in a detail supplied later.** Completing
that last figure meant editing ADR-0038, which
[ADR-0015](../adr/0015-track-work-items-in-docs-tasks.md)'s practice forbade outright. The
owner ruled that immutability lives in the substance. The exception is exactly one thing — the
*conditions* of a figure the ADR already quotes may be completed in place, because supplying
them adds nothing to the argument and changes no decision — and it is not a licence to append
a finding, a date or a correction. Both `CLAUDE.md` and `docs/adr/README.md` state it with its
limit.

It does **not** reverse the ruling of 2026-08-25, which took a confirming measurement out of
ADR-0020's body and put it in M0's verification record — the `Re-measured 2026-08-25` block
in [M0](milestones.md#m0--skeleton-and-ci). Appending a finding is still forbidden, and that
is still where a finding goes. What changed is narrower than that ruling, not opposite to it.

#### The documentation and the example

`DatabaseSource` was the example this reached, and it was teaching the weaker pattern: it
saved into the row and then reloaded, and its step 4 left the row holding invalid text with
nothing pointing at a better way. It now runs six steps — the four answers `reload()` gives,
then the same rejected change through `store()`, which refuses it before the row is written,
then a valid one applied and stored in one step. Running it caught two sentences the change
had just falsified: the opening line still said every change below is applied by calling
`reload()`, and the report helper printed "reload() returned…" for a store. The two lines that
describe the row's contents now read the row instead of repeating a value by hand.

Two things found while checking the documentation, neither of them caused by this item.
`build/run-example.sh:32` still told `--help` that the example "Shows all four answers reload()
can give" — a wrapper describing code it does not contain, the
[P18](#p18--the-distance-between-arriving-and-running-something) defect. And
`docs/manual/README.md` said *"the one worth knowing here: `AtomicSnapshot` is free"* while
`build/run-example.sh:88` has said for some time that two examples are free.

One sentence P20 made false and then made true again: the tutorial calls Part 2 "the full
API", which stopped holding the moment `store` existed and holds again now that the reference
documents it. One that was simply false: the reference said "Those three are the library's
own" of the exception table, and there are four.

#### Verified

- `mvn -B clean verify` green with every provider key unset in the environment; **137 tests in
  core**, 45 of them in `ConfigStoreTest`.
- `javap` over the built jar: **19 public types**, against 17 on `main` — the branch adds
  `WritableConfigSource` and `StaleLayerException`. The branch's earlier commits also stood at
  19, with `ConfigEdit` where `StaleLayerException` now is, so the net count is unchanged
  across the rewrite and only against `main` is it +2. `StagedFile` is package-private, so the
  P16 gotcha did not recur.
- Mutation testing: 192 of 194, survivors accounted for above.
- Every fix in both reviews checked by reverting it and watching a named test fail.
- `./run-database.sh` run end to end; `./run-database.sh --help` re-read after editing it.
- `build/check-docs.py`: 44 ADRs, 58 tracked markdown files, no problems.

---

### P21 — What the library leaves available, said out loud

**Status:** Done · **Branch:** `task/p21-advanced-langchain4j-stays-available`

The documentation reads as if the advanced parts of LangChain4j were unavailable to a
modelrack4j user. They are not. The library instantiates the models and hands them over;
`AiServices`, `@Tool` methods, RAG retrievers and guardrails keep working exactly as they do
on plain LangChain4j, because a bundle holds the same `ChatModel`, `StreamingChatModel`,
`ModerationModel` and `ChatMemoryProvider` those APIs already take as inputs. What is out of
scope is *configuring* them from a HOCON file, not *using* them.

#### Where the wording misleads

- `README.md:85` — "It deliberately does not do prompt templating, `AiServices`, tools, RAG,
  retries or fallback", in the middle of the pitch. True about the library's own job, and
  read as a limit on the reader's application.
- `README.md:622` and `docs/manual/part-2-reference.md:808` — both **Out of scope** lists
  head the bullet with "`AiServices`, `@Tool` methods, RAG retrievers, guardrails". The
  second half of that same bullet already says the right thing ("This library builds the
  inputs you hand to `AiServices`; it does not wrap it") — it just arrives after a heading
  the reader has already parsed as "not supported here".

All three line numbers were re-checked against `main` at `8232bf3`; they move whenever those
files are edited, so read the quoted words rather than trusting the number.

[ADR-0003](../adr/0003-bundle-holds-config-shaped-inputs-only.md) is not being reopened and
the scope does not move: this is wording plus a demonstration, so it produces no ADR.

#### Two halves

1. **Prose.** Separate "not configured here" from "not usable" wherever the boundary is
   stated — the README pitch, both **Out of scope** lists, and anywhere else the manual
   draws it. Keep the boundary itself intact; the fix is a sentence saying what the caller
   still does with the bundle, not a softer scope.
2. **Code.** Show it: wire a bundle into `AiServices` with an interface and a `@Tool`
   method, and — the part only this library can show — call `registry.get(name)` per request
   so the AiService is rebuilt on the current bundle and survives a reload. Where it goes is
   the next section.

#### Prefer evolving an example over adding one, and consider removing some

The owner's steer, 2026-09-01: **the set of examples is itself a candidate for a clean-up,
and this item must not grow it by default.** Five mains exist today — `AtomicSnapshot` (244
lines), `ConsoleChat` (371), `DatabaseSource` (233 — this entry first said 181, corrected
2026-09-01 by `wc -l` at `8232bf3` and at `a143b43`), `ProviderSwap` (164) and
`ThreeModelCouncil` (86). P20 added no example, so five is still the number. Before writing a
sixth, ask which of the five still earn their place, whether any two are the same
demonstration in different words, and whether the `AiServices` part belongs inside one that
already exists.
`ConsoleChat` is the obvious host — it already loops, and already calls `registry.get(name)`
once per turn, which is exactly the habit an AiService rebuilt per request has to show.

Removing an example costs the same coordinated update as adding one — the script, its
`--help`, `build/run-example.sh`, and the lists in the README and the manual — so settle the
whole shape of the example set in one pass rather than adding here and pruning later.

#### Checked in advance

`dev.langchain4j:langchain4j:1.19.0` is already `compile` scope on `modelrack4j-examples`,
transitively through core's aggregate dependency
([ADR-0020](../adr/0020-core-depends-on-langchain4j-aggregate.md)), and
`dev/langchain4j/service/AiServices.class` is in that jar. So the example needs **no new
dependency** (`mvn -o -pl modelrack4j-examples dependency:list`, 2026-09-01).

#### If it becomes a new example

`build/run-example.sh` and its `--help`, a `run-*.sh` at the repository root, and every list
of the examples in the README and the manual all have to move together. P18 shipped a
launcher whose help described code it did not contain, and P19 left the launcher's "the free
example is `./run-atomic.sh`" line stale in two places a diff never showed.

#### The example set: five stays five

Nothing was added and nothing was removed. Each of the five pins a claim no other one pins:
`AtomicSnapshot` the torn read between two `get()` calls, `DatabaseSource` a layer that is not
a file and the `store()` order, `ProviderSwap` the provider changing under a call site that
names none, `ConsoleChat` the interactive whole, `ThreeModelCouncil` several names answering
one question. The closest pair is `ConsoleChat` and `ThreeModelCouncil` — both loop over
`names()` and both read capabilities off the bundle — and they still part company on the thing
each exists for: the council asks all three the *same* question in one run, which is the
scenario the README opens with, and it does it in 86 lines. Removing it would cost the
coordinated update in five places and buy nothing.

So the `AiServices` demonstration went inside `ConsoleChat`, as the entry above expected. It
is a `/tools` command: typed during a chat it toggles the answering path, and the questions
that follow go through an `AiServices` proxy built on the bundle *that turn* fetched, with one
`@Tool` method (a clock) that prints when it runs. The toggle resets on entering a
configuration, the same way the memory does. Three things made it worth putting here rather
than in a sixth main:

- The per-turn `registry.get(name)` was already there, so the AiService inherits it. The
  point being demonstrated — an assistant built once at start-up holds that snapshot's
  `ChatModel` for ever — is the cached-bundle mistake one level up, and it is visible only
  next to code that does the right thing.
- The bundle's `ChatMemoryProvider` goes straight into `AiServices.chatMemory(...)`, which is
  what [ADR-0004](../adr/0004-expose-chatmemoryprovider.md) exposed it for, and the same
  `ChatMemory` serves both paths — so toggling mid-conversation keeps the history. Verified
  live, below.
- No new script, no new `--help`, no new row in the two example tables: the update was one
  sentence in each of the places that already describe `ConsoleChat`.

The AiService path calls `chatModel()` even when the configuration also builds a streaming
model. An AiService streams by declaring a `TokenStream` return type, which is a second method
rather than a second object, and a demonstration of `@Tool` does not need it.

#### The wording, and a fourth place the entry had not found

The three passages the entry named were all fixed: the README pitch, and both **Out of scope**
lists. The fix is the same in each — the scope boundary is now stated as *configuring* those
features from a file, and the sentence that says using them is unaffected sits in the bullet
rather than after it. `README.md` and `part-2-reference.md` each gained a section, **What you
still write yourself**, with the `AiServices.builder(...)` code and the rule that it is built
at the point of use.

Two further places said it, and only one was findable by grepping for the words the entry
quoted:

- `CONTRIBUTING.md` — "`AiServices`, tools, RAG, retry and fallback pools are all on that
  list". Same defect, different wording, in the file an outside contributor reads *first*.
- `CLAUDE.md`'s own scope-boundaries list, which is exempt from the register rule but not from
  being current. It now separates configuring from using, and says not to let the wording
  drift back.

`docs/manual/part-1-tutorial.md` gained a short paragraph at the end of step 10, where the
caching rule already lives, because the two rules are the same rule.

The first draft of the fix over-claimed in the same way the text it was fixing did. It said
`AiServices`, `@Tool` methods, RAG retrievers and guardrails "take a `ChatModel`, a
`StreamingChatModel`, a `ModerationModel` or a `ChatMemoryProvider` as their input", in three
places. Only the AiService does. `javap` over the aggregate shows guardrails and retrievers
arriving through `inputGuardrails(...)`, `outputGuardrails(...)` and `contentRetriever(...)`
on the same builder, and a retriever's own input is an `EmbeddingModel`, which this library
does not build at all. All three passages now say the accurate thing — they are registered on
an `AiServices`, and a bundle holds what the `AiServices` is built from — and the two
user-facing ones add that RAG needs an `EmbeddingModel` of your own. Caught by reading the
diff before committing, which is the check `CLAUDE.md` asks for.

#### Verified

- `mvn -B clean verify` green with every provider key unset: **137 tests in core**, unchanged,
  because no library module was touched. The only Java changed is `ConsoleChat`.
- Run live, twice, on the machine in this repository's measurement note (AMD Ryzen 7 7840HS,
  Pop!_OS 24.04, Temurin 25), by piping a scripted conversation into `./run-chat.sh`:
  - `CR` (OpenAI `gpt-5.1`, moderated, **no** memory): `/tools`, then "What time is it right
    now?" — one moderation call, then the tool call printed by `now()`, then an answer
    carrying the value the tool returned.
  - `SL` (Anthropic `claude-sonnet-5`, `message-window` memory): a direct turn asking it to
    remember a number, then `/tools`, then a question needing both the number and the time —
    the answer had both, so the `ChatMemory` really is shared across the toggle.
  Five chat calls and one moderation call in total.
- `./run-chat.sh --help` re-read after editing `build/run-example.sh`.
- `build/check-docs.py`: 44 ADRs, 58 tracked markdown files, no problems.
- No ADR: [ADR-0003](../adr/0003-bundle-holds-config-shaped-inputs-only.md) already draws this
  boundary where the work leaves it, and nothing about the scope moved.

---

### P22 — The council asks your question, and Maven's warning stops landing in the output

**Status:** Done 2026-09-01 · **Branch:** `task/p22-council-asks-your-question`

Two complaints from one run of `./run-council.sh`, both about what the terminal showed rather
than about the library: the example asks a question the reader did not choose, and four lines
of JVM warning arrive before it. The first fix went one round further — the question became an
input with a default on Enter, and then the default went away and the single question became a
loop.

#### The questions are now typed, in a loop

`ThreeModelCouncil` had one fixed question in a `private static final String PROMPT`, asked
once. It now reads a question from standard input, puts it to every configured model, and asks
for the next one, until `/exit` — or until standard input ends, which is what makes
`printf '%s\n' "..." /exit | ./run-council.sh` work in a script. An empty line asks again
rather than doing anything.

**There is no default question.** The first version of this had one, on Enter, and the owner
removed it: a question that costs one request per model should be one somebody meant to ask,
and Enter is what a reader presses to see what happens. The example prints how many requests
each question costs — from `registry.names().size()`, so it is right for a configuration that
is not the bundled three.

Standard input rather than a command-line argument, and the reason is in the launcher already:
`exec:java` splits `-Dexec.args` on whitespace, which is why `build/run-example.sh` refuses a
configuration path containing a space. A question does not survive that split either.

The prompt comes **after** the registry is built and the names are printed, so a configuration
that does not parse costs nobody a typed question. Inside one round every model gets the same
question — asking per model would make this a chat, which is what `ConsoleChat` already is.

Two details borrowed from `ConsoleChat`, so the two examples behave the same way: `/exit` is
matched with `equalsIgnoreCase`, and a failing request is **not** caught. A provider error ends
the run with its stack trace here as it does there.

The reader is not closed, on purpose: closing a `BufferedReader` wrapped around `System.in`
closes `System.in` with it. It is opened once, outside the loop.

#### The warning was Maven's, not ours

The block is four lines, three of which name the method:

```
WARNING: A terminally deprecated method in sun.misc.Unsafe has been called
WARNING: sun.misc.Unsafe::objectFieldOffset has been called by
         com.google.common.util.concurrent.AbstractFuture$UnsafeAtomicHelper
         (file:/usr/share/maven/lib/guava.jar)
```

`mvn -pl modelrack4j-examples dependency:tree | grep -c guava` is **0**: Guava is not a
dependency of this project, directly or transitively. The jar is the copy Maven itself ships
(Guava 32.0.1 in Maven 3.8.7 on this machine), and the same warning appears when running
`dependency:tree`, which executes no example code at all. It reaches the example's output
because `exec:java` runs the main class **inside the Maven process**. JDK 24 and later warn on
every `sun.misc.Unsafe` memory-access call, so a newer JDK made a pre-existing call visible.

`build/run-example.sh` now exports
`MAVEN_OPTS=--sun-misc-unsafe-memory-access=allow`, which permits the call without the
warning. Verified: `./run-atomic.sh 2>&1 | grep -c 'sun.misc.Unsafe'` is `0`; the same
`exec:java` run with `MAVEN_OPTS` unset gives `3`.

**The flag is probed, not assumed.** It does not exist before JDK 23, and an unrecognised
launcher option makes the JVM fail to start rather than being ignored:
`-XX:+IgnoreUnrecognizedVMOptions` covers `-XX` options, not launcher ones. This project's
floor is Java 17
([ADR-0019](../adr/0019-target-java-17.md)), so the script runs
`java --sun-misc-unsafe-memory-access=allow -version` first and only exports the flag if that
succeeds. `$JAVA_HOME` is preferred over the `java` on `PATH`, because that is the JVM Maven
will use.

This is a launcher fix, so it applies to all five examples, not only the council.

#### Verified

Run live on the machine in this repository's measurement note (AMD Ryzen 7 7840HS, Pop!_OS
24.04, Temurin 25, Maven 3.8.7):

- `printf '%s\n' "In one short sentence: what is a configuration layer?" /exit | ./run-council.sh`
  — three real requests, three answers to *that* question, the prompt returning afterwards,
  and no warning anywhere in the output.
- The three paths that spend nothing, driven for free by pointing the example at a
  configuration holding a deliberately invalid key: `/exit` on its own leaves without sending
  a request, an empty line asks again, and standard input ending with no `/exit` leaves the
  same way `/exit` does.
- `1 request` rather than `1 requests` on that one-model configuration.
- `./run-council.sh --help` re-read after editing `build/run-example.sh`.

#### No ADR

Nothing here constrains future code. The example's question was never a decision, and the
`MAVEN_OPTS` line changes how a script invokes Maven, not what the library does.

---

### P23 — Housekeeping: key-shaped files cannot be committed, and the guidance is called `AGENTS.md`

**Status:** Done 2026-09-02 · **Branch:** `task/p23-gitignore-keys-and-agents-md` ·
**Produced:** [ADR-0046](../adr/0046-agent-guidance-lives-in-agents-md.md)

Two unrelated pieces of housekeeping, deliberately kept as one item because the owner asked
for them together and neither is large enough to be a task of its own. They share nothing but
the branch.

#### `.gitignore` now covers key material

The gap has a history. On 2026-08-30, while preparing [M6](milestones.md#m6--gpg-signing-and-central-portal-publishing),
the backup commands for the release signing key were run from inside this checkout, so
`chiave-privata.asc` and the revocation certificate landed in the working tree of a **public**
repository as untracked and — the part that mattered — **not ignored**. One `git add -A` would
have staged them. They were moved out, and `git log --all --diff-filter=A` confirmed they had
never reached a git object, but nothing stopped it happening again: `.gitignore` covered
`brainstorm/`, `.env`, `local.conf` and `**/secrets.*`, and nothing key-shaped.

Eleven patterns now do: `*.asc`, `*.gpg`, `*.pgp`, `*.rev`, `*.key`, `*.pem`, `*.p12`, `*.pfx`,
`*.jks`, `*.keystore`, `secring.*`, plus `gpg-backup*/` for the directory the incident actually
created. The list is wider than what this project uses, on purpose — no file of any of those
kinds belongs in this repository, so there is nothing to trade off.

**Checked rather than assumed, in both directions.** `git ls-files` matches **zero** tracked
files against those patterns, so nothing already committed becomes invisible. And recreating
the incident — `touch chiave-privata.asc B9602C49.rev test.p12` — leaves `git status` clean,
with `git check-ignore -v` naming the rule that catches each one.

This closes the loose end [P7](#p7--closing-out-the-outside-review-of-the-public-repository)
left open when it noted that `.gitignore` had no rule of this shape.

#### `CLAUDE.md` is now `AGENTS.md`

The file's name said which tool read it; its contents say nothing tool-specific. Renamed with
`git mv`. **The history follows it only with `--follow`**: because `CLAUDE.md` still exists,
with new content, git records the change as one deletion and one addition rather than as a
rename, so plain `git log AGENTS.md` shows a single commit while `git log --follow AGENTS.md`
walks back through P21, P20 and the rest. Worth knowing before concluding that the file has no
past. `CLAUDE.md` stays behind as a pointer holding no guidance of
its own, because Claude Code loads that name and because seven accepted ADRs cite it — ADR-0015,
ADR-0025, ADR-0026, ADR-0036, ADR-0037, ADR-0039 and ADR-0043 — in bodies that cannot be
edited. [ADR-0046](../adr/0046-agent-guidance-lives-in-agents-md.md) has the reasoning;
[ADR-0037](../adr/0037-claude-md-is-tracked-and-maintained.md)'s status line now records that
its file's name was amended, which is the only part of it that moved.

**Three references were changed and the rest were left alone**, which is the distinction that
took the reading. Inside the file, its title and its opening line named `CLAUDE.md` and now
name `AGENTS.md`; every other self-reference in it says "this file" and needed nothing. In
`docs/tasks/README.md`, one sentence states a *live* rule — that `Task 0.4` and `M3` are cited
from the guidance file — and was updated. Everything else that mentions `CLAUDE.md` across
`docs/tasks/` is a record of something that happened when the file had that name, and rewriting
history to match a rename would make those entries wrong rather than current.

**What this item did not do:** verify how Claude Code treats the `@AGENTS.md` import line. The
pointer works either way, because the sentence above the import tells the reader in plain words
to open the other file, and that is what ADR-0046 relies on. If a later session establishes the
behaviour, it belongs here rather than in the ADR.

#### Verified

- `build/check-docs.py`: clean across 46 ADRs and 61 tracked markdown files.
- `mvn clean install`: green, 170 tests. Nothing here touches code, and that is the point of
  running it.

---

### P24 — `watch(true)` cannot see file-backed layers given through `sources(...)`

**Status:** Done — at least one file layer, the rest ignored; ADR-0050 ·
**Settled:** the argument below was put to the owner on 2026-09-03 and answered

An application that both writes a configuration layer and wants hand edits to keep working
needs `store()` and hot reload at once. The two are configured through builder methods that
exclude each other.

`store()` requires the target layer to be a `WritableConfigSource`, which requires
`sources(...)`. `sources(...)` then makes `watch(true)` throw *"watch(true) watches
configuration files, and this registry has none"* — at the moment when every layer the caller
passed **is** a file (`ConfigSource.ofFile` and `ConfigSource.ofWritableFile`, both
`FileBacked`). The message is accurate about the mechanism and misleading about the situation.

The documented way round is to build the notifier by hand:

```java
.sources(List.of(ConfigSource.ofFile(defaults), runtime))
.notifier(FileChangeNotifier.of(List.of(defaults, runtimeFile), Duration.ofMillis(300)))
```

which works. The cost is that the same paths are now written twice in two shapes with nothing
comparing them: **drop a path from the notifier list and that layer silently stops being
watched.** No error, no log line, and the symptom is the one this library exists to prevent —
edits to a file that never reach the application. The manual's troubleshooting table names the
exception but not this consequence.

**The work, as taken:** `watch(true)` accepts layers from `sources(...)`, watching the
`FileBacked` ones and ignoring the rest, and the exception is kept for the case it was written
for — a registry whose layers are *all* unwatchable.

**The argument against** was that a registry mixing a database row with a file would then be
"watched" in a way that covers only half its layers, and a caller who reads `watch(true)` as
"changes reach me" would be half right — arguably worse than an exception that forces the
question. It was put to the owner and it lost, on a point the entry had missed: refusing the
mixed case does not make the row watchable. It sends the caller to
`FileChangeNotifier.of(...)`, which watches exactly the same half, and adds a second path list
that can silently drift out of step with the first.

#### The decision, and the fact it turned on

The owner's question was whether `watch(true)` is called only when files are present, or
whether that is unpredictable at design time — because if it is predictable, the rule is
simply *at least one file layer, and the rest does not count*.

It is predictable, and statically so. At `build()` the layer list is complete and validated,
and each layer either implements `FileBacked` — `FileConfigSource` and
`WritableFileConfigSource`, what `ConfigSource.ofFile` and `ofWritableFile` return — or it does
not. `ConfigLoader.parse` already makes exactly this test, to choose between `parseFile` and
`parseString`. Nothing about a layer's kind changes after `build()`, so counting files is a
read of the list rather than a forecast. **The rule stands: `watch(true)` requires at least one
file layer; the rest is ignored.**

#### What was found

**The code had been stricter than the ADR it came from.** ADR-0042's Decision section says
`watch(true)` "without file **sources**" fails at `build()` — a statement about layers. The
implementation tested `watchableFiles`, a builder field only `configFiles(...)` fills and
`sources(...)` cleared, which is a statement about which method the caller happened to call.
Nobody had to decide to make the mixed case work: ADR-0042 had already said it. The only
genuinely open question was the one the owner answered.

So ADR-0050 amends ADR-0042 rather than reversing it, and the field is gone: `configFiles(...)`
and `sources(...)` are now exactly equivalent.

**The limit this deliberately keeps.** `FileBacked` is package-private, so an application's own
`ConfigSource` that reads a file cannot declare itself one, and `watch(true)` will not see it.
The way through already exists and is documented — `notifier(FileChangeNotifier.of(...))`.
Making the interface public, or adding a path-shaped method to `ConfigSource`, would put the
filesystem back into the interface ADR-0042 removed it from, and is not taken here.

**The same branch also carries [P31](#p31--a-layer-answers-for-itself-instead-of-being-recognised),**
which removes the `instanceof` this entry's fix had just made the second of two. The owner
asked for it here rather than on a branch of its own, because it finishes the same thought.

**Verification.** `ConfigSourceTest` went from 23 tests to 26: the refusal now also asserts
that the message names the layers, and three cases were added — every layer a file through
`sources(...)`, a mixed registry where the file is watched and the row is asserted *not* to be,
and the case P24 exists for, one registry that stores a writable layer and picks up a hand edit
of another. `mvn clean install` is green at 145 core tests.

PIT on core: 200 mutants, 197 killed, 1 survived, 1 `NO_COVERAGE`, 1 timed out. The two that
are not killed are the two already known — the equivalent `Optional.empty()` in
`LlmRegistry.reload` from P27, and the deliberate cleanup branch in
`WritableFileConfigSource.stage` — so this change added no survivor and no uncovered line.

The end-to-end case was also run outside the test suite, against the real `openai` provider
with an unused key: one registry built from `ofFile` plus `ofWritableFile` with `watch(true)`,
a `store()` that published without firing a listener, then a hand edit of the base file that
arrived as `onReload updated=[SL]`. Both free examples still run — `AtomicSnapshot`, which
uses `configFiles(...)` with `watch(true)`, and `DatabaseSource`, which uses `sources(...)`
with no watching at all.

---

### P25 — A malformed GLM key fails before the call, past the exception guarantee

**Status:** Done — three failure modes, not the one the entry described; ADR-0049

The manual's [exceptions](../manual/part-2-reference.md#exceptions) section tells an application
to catch `dev.langchain4j.exception.LangChain4jException` and says its handling then survives
any provider swap, because all four providers throw beneath it. That claim was checked and it
holds for what a failing **call** throws: `javap` on
`langchain4j-community-zhipu-ai:1.19.0-beta29` confirms `ZhipuAiException extends
LangChain4jException`.

The hole is a failure that happens **before** the call. GLM builds its authorisation token by
splitting the API key on `.` and taking element `[1]`, so a key that is not `id.secret` shaped
throws a bare `java.lang.ArrayIndexOutOfBoundsException` from
`dev.langchain4j.community.model.zhipu.AuthorizationUtils.generateToken`, inside
`ZhipuAiChatModel.doChat`, with nothing in the message about a key. It sails past the catch the
manual recommends, so an application that maps the library's exceptions onto responses reports
a bad credential as an internal fault.

No live GLM call is needed to reproduce it and no funded account either: any key string without
a `.` will do.

**The work, if it is taken**, in the order they are worth doing:

1. `GlmProviderFactory.validate()` rejects a key that is not `id.secret` shaped, at load time.
   This is exactly what that hook is for — a capability check that fails fast, with a message
   naming the block — and it converts an unhandleable runtime crash into the library's own
   `ConfigValidationException`. It is also the only one of the three that this repository
   controls end to end.
2. A sentence in the manual's exceptions section: the `LangChain4jException` guarantee covers
   what a failing call throws, not what a provider throws while assembling credentials.
3. An issue upstream against `langchain4j-community-zhipu-ai`. Lowest leverage, longest loop.

**Open question for the owner:** whether validating a key's *shape* is a capability check or a
credential check. The schema deliberately does not validate `model-name` because upstream's
enums lag the providers, and there is a consistency argument that key shapes rot the same way.
The counter-argument is that this shape is not a catalogue of live values but a format the
provider's own code requires unconditionally, and that the current failure is a JDK exception
with no diagnostic in it.

The owner answered on 2026-09-03: **validate the shape**, on the argument above — a format the
provider's code requires unconditionally is not a catalogue of live values. The upstream issue
(item 3) was not taken.

#### What was found

**The entry described one failure mode and there are three.** All of them happen before any
socket is opened, and none of them is a `LangChain4jException`. Measured by driving a
`ZhipuAiChatModel` at `http://127.0.0.1:1/`, a port nothing listens on, so a key that gets as
far as connecting fails differently from one that does not — `langchain4j-community-zhipu-ai`
`1.19.0-beta29`, Temurin 25.0.3.

| `api-key` | Thrown | From |
|---|---|---|
| `no-dot-in-here-at-all` | `ArrayIndexOutOfBoundsException: Index 1 out of bounds for length 1` | `AuthorizationUtils.generateToken:60` |
| `id.` | the same — `split("\\.")` drops the empty tail | the same |
| `id..s` | `IllegalArgumentException: Empty key` | `javax.crypto.spec.SecretKeySpec.<init>:108` |
| `id.secret` | `io.jsonwebtoken.security.SignatureException` ← `WeakKeyException`, *48 bits … MUST have a size >= 128 bits* | the JWT library, inside `generateToken:72` |
| `id.0123456789abcde` (15 bytes) | the same, *120 bits* | the same |
| `id.0123456789abcdef` (16 bytes) | **`ConnectException`** | `ZhipuAiClient.chatCompletion:109` |
| `.0123456789abcdef` | `ConnectException` | the same |

**The boundary is exactly 16 bytes**, which is RFC 7518 section 3.2: an HS256 key must be at
least as long as the hash output. The last two rows are what makes "before the call" a
measurement instead of a claim: a key of an acceptable shape gets far enough to open a socket,
so every row above it failed earlier than that.

**The first probe proved nothing, and it took a second run to notice.** Its control case was
`id.secret`, chosen as obviously well-formed. That key has a 6-byte secret, so it failed too —
the run showed five failures and no contrast at all. The mistake is worth recording because the
output looked like a clean result: every row threw, every row named the key handling, and
nothing in it announced that the case which was supposed to succeed had not.

**The most likely real mistake was the one the entry's fix would have missed.** A key with no
dot is a typed-in placeholder. A key with a short secret is a truncated copy-and-paste, and it
keeps its dot, so the check as P25 first described it — reject a key that is not `id.secret`
shaped — would have let it through to the same undiagnosable failure. The owner was asked
again with the measurements in hand, and chose to cover both.

**An empty id half is deliberately left alone.** `.0123456789abcdef` signs and is sent, and the
server answers it with a real `ZhipuAiException`. Refusing it here would be this library
guessing about a credential rather than about a shape the provider's code needs.

#### What changed

- `GlmProviderFactory.validate()` rejects both shapes, in one message that names the block and
  never the key. Byte length, not character count, because that is what the provider signs
  with — a test pins the difference with an eight-character, sixteen-byte secret.
- `ZhipuAiKeyHandlingTest`, a new class, characterises the upstream behaviour rather than this
  library's. It exists so that a future module version that reports these properly makes the
  check here visibly redundant, and ADR-0049 says not to delete it for looking like a test of
  someone else's code.
- Five `api-key` values in `GlmProviderFactoryTest` were `"k"` (three) or
  `"test-key-not-used"` (two), none of which the provider could ever have built a token from.
  They are conforming keys now. The moderation and token-window tests would have kept passing
  either way, because
  `validateCapabilities` runs before `factory.validate` — worth knowing, not worth relying on.
- `GlmProviderIT` needed no change: it reads `ZHIPU_API_KEY` by mandatory substitution, so it
  carries whatever key the environment holds. **Whether a real key satisfies the rule was not
  checked here** — `ZHIPU_API_KEY` is not on a non-interactive shell's environment on this
  machine, and `mvn -Pintegration verify` is what would settle it. The argument that no working
  key is refused does not depend on knowing Zhipu's format: the check rejects only keys the
  provider's own token builder cannot use, so anything it refuses could never have made a
  call.
- The manual gained the sentence item 2 asked for, in the exceptions section, plus a
  troubleshooting row and a line in the GLM provider note.
- `AGENTS.md` said P27 had left all four `validate()` bodies empty. True when written, false
  now, and corrected in this commit — the summary there carries the new boundary rather than
  the new code.

#### Verification, and the defect it found

Run after the pull request was already open, on the development machine — AMD Ryzen 7 7840HS,
Temurin 25.0.3, Maven 3.8.7.

**A review against the Java skill found one real defect, in a message.** The rejection for a
key that does not split said *"it has no '.', so it has no secret part"*. `split("\\.")` drops
trailing empty parts, so `api-key = "."` and `api-key = "..."` return a zero-length array and
land in that same branch — and the message then tells the user their key has no dot when it is
nothing but dots. Confirmed by building a registry for each shape and printing what came out,
not by reading. The clause is now *"it has no secret part"*, which is true of every key that
reaches it, and `keyOfNothingButDotsIsRejected` pins it, including asserting that the old
wording is absent.

Nothing else came out of the review. The method is stateless, holds no resource, dereferences
only components `LlmConfig`'s compact constructor has already proven non-null and non-blank,
and names its one constant. `split("\\.")` takes `String`'s two-character fast path and
compiles no `Pattern`, so precompiling it would buy nothing.

**Mutation testing on core: 199 mutants, 197 killed, 2 minutes 23 seconds.** The two that
survive are the two `AGENTS.md` already describes, unchanged and needing nothing:
`LlmRegistry.reload:339` `Optional.empty()` → `Optional.empty()`, equivalent by construction,
and `WritableFileConfigSource.stage:139` `NO_COVERAGE` on the `discardStaged` call in the
cleanup `finally`, which needs a filesystem that fails between `createTempFile` and
`writeString`. **This says nothing about the code in this item.** `GlmProviderFactory` is in a
provider module, and ADR-0041 forbids running PIT there because each provider module carries a
paid `*IT.java`. The figure for comparison: ADR-0043 recorded 122 s over 153 mutants, and core
has grown by P19, P20 and P29 since.

**Both free examples run.** `./run-atomic.sh` and `./run-database.sh` — the two that send no
request — completed with their expected output; the other three need keys, so only their
`--help` was checked. `mvn clean install` is 188 tests green on this branch, and 189 once main is merged in — P29 added one, and `build/check-docs.py` clean.

---

### P26 — Two documentation gaps

**Status:** Done — both reproduced here; step 7 showed output its own command cannot produce

Neither is a defect in the code; both cost time that the manual could have saved.

**`storeIfUnchanged` compares byte for byte, and a shell capture quietly changes the bytes.**
The comparison being on the text rather than on its meaning is deliberate and right
([ADR-0044](../adr/0044-store-a-layer-back-as-text-validated-before-it-is-stored.md)); the trap
is that the obvious way to read a layer in a shell — `expected=$(cat layer.conf)`, or the same
through a command substitution of any kind — strips the trailing newline, so a perfectly good
edit built on it comes back as `StaleLayerException` and the caller concludes the check is
broken. It takes a byte comparison to see it. A troubleshooting row would pay for itself:
*symptom* — a valid edit is refused as stale; *cause* — the expected text lost a trailing
newline in transit; *fix* — carry the layer's text without reshaping it.

**Whether the tutorial's step 7 output reproduces under `mvn -q … exec:java` is unverified.**
An application run through the exec plugin shares Maven's SLF4J binding, where `-q` can leave
**no** application log line on the terminal — neither the reload messages nor the library's own
`WARN` for a rejected reload.
[Step 7](../manual/part-1-tutorial.md#7-break-the-file-on-purpose) shows that `WARN` arriving
from exactly that command shape, and a reader who does not see it learns the wrong lesson about
a rejected reload. **This has not been observed in this repository**, whose launchers may
already differ, so the first task is to reproduce step 7 here as written and only then decide
whether the tutorial or the launchers need to change. Recording it as a finding before that
check would be recording something this repository has not found.

#### What was found

**Both gaps are real, and the second one is worse than the entry expected.** Everything below
was run on this machine — Temurin 25.0.3, Maven 3.9.16, `exec-maven-plugin` 3.6.3, against the
installed `0.1.0` — driving `ConsoleChat` through a fifo so the same script could type `1`,
delete the `model-name` line, and type `/exit`.

**Step 7 of the tutorial showed a `WARN` line that its own command cannot produce.** The
command the tutorial gives is `mvn -q -pl modelrack4j-examples exec:java …`, and under it the
terminal gets only the example's own bracketed `onReloadFailure` line. The library's
`WARN` never appears. Four runs, same script, only the flags differing:

| Command | Maven's own lines | the library's `WARN` |
|---|---|---|
| `mvn -q … exec:java` — what the tutorial prints | none | **absent** |
| `mvn … exec:java` — no `-q` | fourteen `[INFO]` lines, eight before the example starts | present, with the exception's stack trace |
| `-q -Dorg.slf4j.simpleLogger.defaultLogLevel=warn` | none | **absent** |
| `-q -Dorg.slf4j.simpleLogger.log.io.github.maxtrezzi.modelrack4j.LlmRegistry=warn` | none | present, with the stack trace |

A fifth run checked the page rather than the finding: the command the tutorial now prints,
copied out of it flag for flag, gives the `WARN` and no `[INFO]` line at all.

The mechanism is Maven's, and it is in Maven's own artifact rather than inferred from the
behaviour: `org/apache/maven/cli/logging/impl/Slf4jSimpleConfiguration` in
`maven-embedder-3.9.16.jar` carries the strings `org.slf4j.simpleLogger.defaultLogLevel` and
`error`. `-q` makes Maven set that system property, `exec:java` runs the example inside the
same JVM, and the examples' `slf4j-simple` reads the same property — so the application goes
quiet with Maven. A `-D` for that property on the command line changes nothing, because
Maven sets it after parsing the command line. A *per-logger* level is the way through: Maven
never writes `org.slf4j.simpleLogger.log.<logger>`, so it survives, and `-q` still silences
Maven.

The `WARN` text in the tutorial is genuine `slf4j-simple` output, so it was seen — but under a
command the page does not print, and with the stack trace dropped from the transcript. It was
written in P3 (`65b8a4b`) and had stood since.

**The trailing-newline trap reproduces exactly as the entry described.** Compiled against the
examples' classpath and run outside Maven: a layer file of 171 bytes, `expected=$(cat
layer.conf)` giving 170, `text()` ending in a newline and the capture not, and
`storeIfUnchanged` throwing `StaleLayerException` with `current()` 171 characters against an
`expected` of 170. The file was left untouched, which is the part that makes it look like a
broken check rather than a refused write.

#### What changed

- **The tutorial's step 7** now prints what its own command prints — the listener line alone —
  and then gives the command that shows the `WARN` as well, with the property named and
  explained in one paragraph. The launchers keep `-q`: each example already reports a rejected
  reload through its own listener, and the `WARN` brings a stack trace with it.
- **The reference** gained a paragraph under [logging](../manual/part-2-reference.md#logging),
  a sentence in the `storeIfUnchanged` section about the trailing newline, and two
  troubleshooting rows — one per gap.
- **`LlmRegistry.storeIfUnchanged`'s Javadoc** says the same thing about the newline, because
  a consumer reads that before the manual.

#### Verified

- The four table rows above plus the fifth run of the page's own command — five full runs of
  the tutorial's step 7, each driven through a fifo.
- The newline trap, as a compiled reproduction against the installed `0.1.0`.
- `build/check-docs.py`: clean across 46 ADRs and 61 tracked markdown files.
- `mvn clean install`: green, 170 tests. The only code change is a Javadoc paragraph.

---

### P27 — A review of all seven modules, the examples and the manual

**Status:** Done 2026-09-03 · **Branch:** `task/review-all-modules-and-the-council` ·
**Produced:** [ADR-0047](../adr/0047-redact-the-credential-from-llmconfig-tostring.md),
[ADR-0048](../adr/0048-providers-report-capabilities-core-enforces-them.md)

**That branch carries [P28](#p28--a-failing-model-ends-the-council-round) as well**, and is
named after the work rather than after either item, per the convention in
[the README](README.md). P28 is the one behaviour change this review turned up: it was found
by running the council during the verification below, and it changes the method this entry had
just rewritten, so the two could not be reordered and there was nothing to gain by keeping
them apart.

A code review of every module's `src/main`, both manual parts and the README, run against the
Java 17 profile, with a mutation run on core alongside it. Eight findings: four that would
block a pull request, four smaller. None critical, and none in the concurrency core — which is
the part that was most worth checking and the part that came out cleanest.

**Branched from P26 rather than from `main`**, because P26 was unmerged and unpushed and two
of the findings below land in `docs/manual/part-2-reference.md`, which P26 had just corrected.

#### The mutation run

`mvn -pl modelrack4j-core org.pitest:pitest-maven:mutationCoverage`, before any change:
**194 mutants, 191 killed, 1 timed out, 1 survived, 1 uncovered.** The three that were not
killed each needed a different answer, and only one of them was a defect:

| Result | Where | Answer |
|---|---|---|
| `SURVIVED` | `LlmRegistry.reload` line 339 | **Equivalent mutant.** That line is `return Optional.empty()`, and `EmptyObjectReturnValsMutator` replaced `Optional.empty()` with `Optional.empty()`. No gap, nothing to do. This is the unkillable mutant [D4](open-decisions.md#d4--mutation-testing-in-ci) counted when it ruled PIT out of CI. |
| `TIMED_OUT` | `LlmRegistry$Builder.chooseNotifier` line 760 | **Detected.** Returning `null` starts no notifier, so the watch tests wait out Awaitility's 10 s ceiling, which is longer than PIT's own timeout. Caught, just not as a failure. |
| `NO_COVERAGE` | `WritableFileConfigSource.destination` line 190 | **A real finding, and not the one it looked like** — see the second half of finding 5. |

After the work: **199 mutants, 196 killed, 1 timed out, 1 survived, 1 uncovered.** The
survivor and the timeout are the same two. The uncovered line is a different one — the new
cleanup branch in `stage()`, which needs a filesystem that fails mid-write and so is left
untested deliberately rather than covered by a test that proves nothing.

#### What was found

**1. `LlmConfig.toString()` printed the API key.** The record's `apiKey` component holds the
credential *after* substitution, and a record's generated `toString()` prints every component,
so one `log.info("{}", bundle.config())` in an application would write a real key to a log.
`LlmBundle` carries the config, so it leaked the same way. Nothing in this repository prints
one — every log and print statement across the four modules and five examples was checked —
so this was latent rather than observed. The project already guards the weaker case, telling
implementers not to put a secret in `ConfigSource.id()` because the library prints it; the
component actually holding the credential had no guard. ADR-0047, and `equals` deliberately
left alone.

**2. `ConsoleChat`'s menu could throw out of `main`.** `chooseConfiguration` took
`registry.names()` and then called `registry.get(...)` once per row, each reading the live
configuration. A save removing a name between the two throws `UnknownConfigurationException`
out of the loop — and this is the example whose Javadoc says *"Leave it running and edit the
file"*, on a registry built with `watch(true)`, so the gap is open by invitation. The same
hazard was found and fixed in `chat()` by [P1](#p1--console-chat-example), which did not look
at the menu drawing it. Now one `snapshot()` for the whole menu.

**3. The reference's Logging table was missing a logger, including a `WARN`.** Core has three;
the table listed two. `WritableFileConfigSource` logs *"could not remove the staged file"* at
`WARN` — the level the section singles out as the one that matters — plus two `DEBUG` lines.
The table was written in `65b8a4b` (P3) and was correct then, when core had two loggers.
`8232bf3` (P20) added the third and edited that same file without touching the table.

**4. The README's logging rationale was falsified by P19.** It said two things are reported
*"through the log and nowhere else, because they happen on the watcher thread, where there is
no caller to throw them to."* Since `reload()` became public, a rejection also happens on the
caller's thread and *is* thrown to that caller; *"nowhere else"* was contradicted two lines
below by the same section conceding that `onReloadFailure` listeners are told; and the staged-
file `WARN` from finding 3 is a third thing that really is logged and nowhere else. Three
errors in one sentence, all of them true when written.

**5. A staged file leaked, and the comment explaining a nearby branch named two causes that
cannot happen.** In `stage()`, `createTempFile` succeeded and a failing `writeString` threw
past it, leaving a hidden `.modelrack4j-staged-*.conf` beside the configuration that no caller
could ever remove — the `StagedFile` is never returned on that path. Now cleaned up in a
`finally`.

The second half is the more interesting one, and it is what PIT's `NO_COVERAGE` was really
pointing at. `destination()` caught an `IOException` from `toRealPath()` and explained it as
*"a loop, or a directory on the way this process may not traverse"*. Measured with a probe on
this machine — Pop!\_OS 24.04 (kernel 7.0.11), Temurin 25.0.3:

| Case | `Files.exists` | `toRealPath()` |
|---|---|---|
| self-referential symlink | `false` | throws `FileSystemException` |
| two-link cycle | `false` | throws `FileSystemException` |
| unsearchable parent directory | `false` | throws `AccessDeniedException` |

`Files.exists` follows links, so in all three the guard returned `false` and the `try` was
never entered: the catch was reachable only through a race, and both causes the comment named
were exactly the ones it could not see. The guard now asks with `LinkOption.NOFOLLOW_LINKS`,
under which a looping link answers `true` — measured, not assumed. The branch became reachable
and has a test, and the comment is now true. **The fix was the guard and the comment, not a
test**, which is not what an uncovered line usually means.

**6. `ThreeModelCouncil` did not use `snapshot()`.** The reference says to take one *"per unit
of work — per request, per council round"*, and the example named after the council round
looped `registry.names()` with a `get()` per model. Not a live bug: that registry sets no
`watch(true)` and never reloads, so nothing can land mid-round. But it is the loop people copy,
and `AtomicSnapshot` exists to show that a torn council pair is a correctness bug. Fixed, with
the class Javadoc rewritten to say why a snapshot per round is not the caching trap.

**7. The moderation capability rule was restated in three provider modules.** Three identical
`validate()` bodies differing only in a hardcoded provider name — one each class already held
as an unused `PROVIDER_ID` — while core owned the equivalent token-estimation rule and the SPI
Javadoc said capability rules "must not be restated here". ADR-0048: a provider reports,
core enforces. `FakeProviderFactory` had already invented `supportsModeration()` for its own
use, which is corroboration the shape was right rather than a preference.

**8. The threading section never mentioned stores.** `LlmRegistry`'s own `@implNote` says a
store takes the reload lock and holds it across the layer's write; the manual's *Threading and
lifecycle* section covered reloads, listeners and `close()` and said nothing about it, so
nobody implementing a slow database-backed `write` would learn from the manual that it blocks
reloads.

#### A miscount in the review itself

The first write-up closed with *"nine findings … four 🟠, five 🟡"* and listed eight. Four plus
four. The rule in `AGENTS.md` is to count the list you just wrote before naming its size, and
it was broken in the sentence summarising a review whose own finding 4 is about a stale count.
Recorded rather than quietly corrected, because [P14](#p14--a-coherence-pass-over-the-tracked-documentation)
and [P15](#p15--a-second-coherence-pass-and-what-the-first-one-missed) are the same failure and
this is a third instance.

#### Not done, and why

- **The `stage()` cleanup branch has no test.** Forcing `Files.writeString` to fail after
  `createTempFile` has succeeded needs a filesystem that fails mid-write. PIT reports the line
  as uncovered and that report is honest; a test that reached it by another route would be
  testing something else.
- **`ProviderSwap`, `ConsoleChat` and `ThreeModelCouncil` were not run.** All three spend real
  money. The two free examples were run and matched the manual exactly.
- **The exception-type question in [D6](open-decisions.md#d6--cannot-store-is-not-your-configuration-is-invalid)
  was not touched**, although finding 5 sits in the code it is about.

#### Verified

- `mvn clean install`: green. **177 tests**, up from 170.
- PIT on core, before and after, with every non-killed mutant accounted for above.
- `build/check-docs.py`: clean across 48 ADRs and 63 tracked markdown files. It caught one
  broken link in ADR-0047 on the way — a guessed filename for ADR-0006.
- `./run-atomic.sh` and `./run-database.sh`, both matching what the manual says they print.
  AtomicSnapshot reported one torn `get()` pair against zero torn snapshots in ~117 M samples.

---

### P28 — A failing model ends the council round

**Status:** Done 2026-09-03 · **Branch:** `task/review-all-modules-and-the-council`, shared with
[P27](#p27--a-review-of-all-seven-modules-the-examples-and-the-manual)

Found by running `ThreeModelCouncil` during P27's verification, with deliberately invalid keys.
**It is a separate entry but not separate work.** It is none of P27's eight findings — P27
reviewed, this changes behaviour — which is why it is recorded here under its own number rather
than appended to that list. It shares P27's branch because it rewrites the method P27 had just
rewritten: two branches touching one method would have conflicted on whichever merged second,
for no benefit.

`askEveryModel` called `bundle.chatModel().chat(question)` with nothing around it, so the first
model whose request failed threw out of the loop, out of `main`, and ended the session. The
answers already printed above it went with the session. An expired key on one of three
providers therefore cost all three answers, and the question had already been paid for on
whichever models answered before the failure.

**The other two examples already did the right thing**, which is what made this an
inconsistency rather than a choice: `ConsoleChat` catches `RuntimeException` on both answering
paths and `ProviderSwap` catches it in `ask()`, each reporting the failure and carrying on.
The council — the one example where a single failure costs the most, because the other members
have already been billed — was the one that did not.

#### Built

A `try`/`catch` around the request only, so a failure is reported against the model that
produced it and the loop moves to the next member.

**The exception type is printed, not just its message.** This is the one example where several
providers answer the same question, and the reference's
[Exceptions](../manual/part-2-reference.md#exceptions) section records that the same real
condition arrives as a different type per provider. The council now shows that rather than
asserting it — the run below has `AuthenticationException` from both providers carrying
completely different payloads.

**A partial round says so.** Catching the failure introduced a worse hazard than the crash: a
council is a comparison, and a comparison quietly missing one of its terms reads like a
complete answer. A tally after the loop names how many of the members answered.

#### What the run found in the fix itself

The tally had two wordings' worth of work in it and the first draft only wrote one. With two
dead keys it printed:

```
!! incomplete round: 0 of 2 models answered. Compare them knowing one is missing.
```

Two things wrong in one line — *one* is missing when two were, and *compare them* refers to
nothing when nothing answered. Neither is visible by reading the code, because the sentence is
correct for the case its author had in mind. There are two cases and they need two sentences:

```
!! no answers: all 2 models failed.
```

#### Verified

- Driven with two invalid keys, both before and after the wording fix. Both providers failed,
  both failures printed with their type, the loop continued to the next member and then to the
  next question, and `/exit` left cleanly. A 401 is refused before billing, so this cost
  nothing.
- **The partial case — some members answering, some failing — was not run**, because it needs
  at least one working key and a real request. The all-failed branch and the tally's
  `answered == 0` split were exercised; the other branch of that ternary was read, not run.
- `mvn clean install`: green, 177 tests. No test covers this: the examples module has no test
  scope and no offline provider to fail on demand.
- `build/check-docs.py`: clean across 48 ADRs and 63 tracked markdown files.

**Carried with P27 in one commit, and replanted once P26 landed.** P26 merged as `fb22b4c`
(#46) and this branch was rebased with `git rebase --onto origin/main 8bea5f1` — the recipe
P27 had verified against a simulated squash rather than assumed, used twice for real.

**The first attempt to merge P26 conflicted, and the reason is worth keeping.** A local `main`
that had not been fetched was two commits behind: `b131db2` was already on the remote as the
squash `5ae070a` (#45), so the P26 branch was re-proposing work `main` already had and GitHub
answered `CONFLICTING`. The same `--onto` form fixed it — dropping the commit whose content had
landed under another SHA. Under a squash-merge workflow a branch is stale the moment its parent
merges, and the local ref does not say so. **Fetch before reading `main`'s position**, and treat
a conflict on a branch that never diverged as the signal that this has happened.

---

### P29 — A global check, and the eight things it found

**Status:** Done — 1 defect in core, 7 stale or wrong sentences; no ADR

The owner asked for a full pass over a tree that three sessions had just moved: build, tests,
mutation testing, a Java review and a re-verification of the documents and the examples.
Everything mechanical was already green — 177 tests, `check-docs.py` clean across 48 ADRs and
63 markdown files, and PIT returning [P27](#p27--a-review-of-all-seven-modules-the-examples-and-the-manual)'s
survivor and uncovered line and no others. What the pass was actually for is below.

No ADR. Nothing here settles a new question: finding 1 applies an existing rule to the one
call site that had escaped it, and the other seven are sentences that stopped being true.

#### The starting state, measured rather than assumed

| Check | Result |
|---|---|
| `mvn clean install` | green, 8 modules |
| Tests | 177, no failures, no errors, none skipped |
| `build/check-docs.py` | clean, 48 ADRs and 63 tracked markdown files |
| PIT on core | 199 mutants, 1 `SURVIVED`, 1 `NO_COVERAGE` — the same two P27 signed off |
| `./run-atomic.sh` | 1 torn pair through `get()`, 0 through `snapshot()` |
| `./run-database.sh` | all six steps as documented |
| Tutorial step 7 | the printed command run, its output compared line by line |
| Council, two dead keys | round survives, tally correct |

The PIT run is worth a note. It reports `SURVIVED` 1 and `NO_COVERAGE` 1, as P27 recorded —
but the split between `KILLED`, `TIMED_OUT` and `RUN_ERROR` moved between the two runs
(P27: 196 killed, 1 timed out; here: 176 killed, 19 run errors, 2 timed out, which PIT totals
as 197 killed). Those three categories all mean *detected*, and which one a mutant lands in
depends on timing. **Compare the survivor and uncovered lists between runs, not the killed
count** — the count is not stable on a machine doing anything else.

#### What was found

**1. A `null` where the SPI says `Optional` was an NPE, at one call site of three.**
`SnapshotLoader.requireProduced` checks `produced == null` before `isEmpty()`, and
`createStreamingChatModel` and `createModerationModel` both go through it.
`createTokenCountEstimator` did not — it had its own `orElseThrow`, so a factory returning
`null` there failed with:

```
java.lang.NullPointerException: Cannot invoke "java.util.Optional.orElseThrow(...)" because
the return value of "ProviderFactory.createTokenCountEstimator(LlmConfig)" is null
```

Established with a throwaway probe before anything was changed, then re-established as a
failing test. This is the rule the suite already states out loud: `FakeNullProviderFactory`'s
own Javadoc says a misbehaving factory "must surface as a configuration error naming the
provider, not as a bare `NullPointerException`". One call site did not honour it.

The four providers in this repository all return an `Optional`, so nothing here could reach
it — the SPI is a public extension point, which is what makes a third-party factory the
realistic case rather than a hypothetical one. Routed through `requireProduced`, which also
retires a bespoke message: *"supplied no token count estimator"* becomes *"produced no token
count estimator"*, matching the other two. `FakeNullOptionalProviderFactory` is new, and
returns `null` from all three optional methods — `FakeNullProviderFactory` could not cover
them, because its `null` chat model fails first.

**2. `README.md` said `ProviderFactory` is "seven methods". It is eight.** P27 added
`supportsModeration()` and did not move the count. Counted with `javap` on the built
artifact, not by eye. The "three of which return `Optional.empty()`" half was and stays
correct.

This one has a record in this file already: [P16](#p16--a-third-coherence-pass-and-the-surface-the-first-two-searched-past)
re-verified that exact sentence on 2026-08-28 and wrote "7 and 3" in its clean table. That
entry is not wrong — it is dated, which is what the convention asks for, and the dating is
what makes it readable now as *true then*. **A dated audit records a measurement; it does not
protect the sentence afterwards.**

**3. The reference said three of the four factories have an empty `validate()`. All four do.**
Read all four bodies. Three were emptied by P27 and OpenAI's was already empty, which is how
"three were emptied" turned into "three are empty" — a sentence that sends a reader looking
for the fourth provider's surviving rule. `AGENTS.md` had it right ("leaving all four empty")
while the user-facing document did not.

**4. `AGENTS.md`'s own mutation-testing paragraph contradicted the entry it summarises.**
Two errors in the passage P27 added:

- *"the fix was the guard and the comment, not a test"* — a test was added in that same
  commit, `ConfigStoreTest.write_throughALinkThatCannotBeResolved_writesThePathItself`, and it
  is what covers the branch. P27's commit message says so ("fixed with `NOFOLLOW_LINKS` and a
  test"); only the summary in `AGENTS.md` says otherwise.
- It points whoever runs PIT next at `WritableFileConfigSource.destination()`. P27 *fixed*
  that line. Today's `NO_COVERAGE` is `stage()`, a different method — as P27's own table in
  this file states correctly.

So a session reading the guidance would have gone looking for an uncovered line that is
covered, and taken the wrong lesson about what closed it. **`docs/tasks/` wins on what was
found, and this is the shape of the failure the split exists to prevent**: the durable record
stayed right and the summary of it drifted, in the same commit that wrote both. The paragraph
now sends the reader to `target/pit-reports/` for what is uncovered *today*.

**5. Two `.java` files quote the two-per-million figure with no machine.**
`LlmSnapshot`'s class Javadoc and `AtomicSnapshot`'s. ADR-0038, `README.md` and the reference
all name the machine, after the owner ruled on 2026-09-01 that a figure's conditions may be
completed in place. The rule is that a hardware-dependent number without its hardware is not
worth quoting, and it does not stop at markdown.

This is [P16](#p16--a-third-coherence-pass-and-the-surface-the-first-two-searched-past)'s
lesson arriving a second time by the same route: a pass scoped to *documentation* does not
open `src/main`, and the class the ADR is about is exactly where the claim gets restated.

**6. The reference's logging table said the WARN means a store finished.** It can also fire on
a store that was *rejected*. `discardStaged` has three call sites, and two are failure paths
only: `write()`'s `finally` when the commit fails, and `stage()`'s `finally` when the staged
file is never handed over. The third, `StagedFileWrite.discard()`, is reached from
`LlmRegistry`'s own `finally` and runs whether the store was applied or refused — which is the
one the WARN most often comes from. The row now says the store *ended*, and that what changed
is what the store returned or threw.

**7. `AtomicSnapshot` claimed to be "the one example that runs anywhere, at no cost". There are
two.** [P19](#p19--configuration-sources-and-a-reload-the-application-can-ask-for) added
`DatabaseSource`, which sends no request and uses literal keys, and
[P18](#p18--the-distance-between-arriving-and-running-something)'s launcher was updated to say
so — `run-example.sh` names both. The Javadoc of the example itself was not.

**Found only by reading the whole file after editing it** for finding 5. The two sit in the
same class Javadoc, twenty-one lines apart — the machine attribution at line 51, this claim at
line 72 — so a diff of the first shows nothing of the second. This is the P19 rule doing its
job: the sentence a change makes stale is never in that change's diff. The first draft of this
paragraph said "four lines above it", which is what an unmeasured number is worth.

**8. `AGENTS.md` said the open-decisions file "is currently a record rather than a queue".**
It has been a queue since `5ae070a` (#45) added
[D5](open-decisions.md#d5--a-version-token-for-optimistic-concurrency) and
[D6](open-decisions.md#d6--cannot-store-is-not-your-configuration-is-invalid), both
`Needs decision` and both still open. A session that trusted the sentence would have taken
"D1–D4 are all settled" as the whole list and never opened the file — and the two questions
waiting there are about the public API of `store()`, which is exactly the kind of thing a
session should not answer on its own.

Found while writing the board row for this entry, not by any check. It is the second finding
in `AGENTS.md` in one pass, and the two have the same shape: a summary of a tracked file,
written correct, left behind when the file moved. Both now tell the reader to go and read the
file instead of trusting the summary, which is the only version of that sentence that cannot
go stale.

#### Verified

- `mvn clean install`: green, **178 tests**, up from 177 — one new method in `LlmRegistryTest`
  covering all three optional capabilities, plus the new fake. The first draft of this line
  said 181, counting the three assertions inside that method as three tests; the count came
  from `mvn`, and the sentence had been written before it.
- The new test was **run against the unfixed code first** and failed with the NPE above, so it
  tests the fix rather than accompanying it.
- PIT re-run on core after the change: **198 mutants, 195 killed, 1 timed out, 1 survived,
  1 uncovered.** One fewer mutant than before, because the bespoke `orElseThrow` lambda is
  gone and `requireProduced` was already covered. The survivor and the uncovered line are the
  same two P27 signed off — `LlmRegistry.reload` line 339 and `WritableFileConfigSource.stage`
  line 139. No new gap.
- `build/check-docs.py`: clean, 48 ADRs and 63 tracked markdown files.
- `./run-atomic.sh` and `./run-database.sh` re-run after the edits.
- Tutorial step 7 driven end to end: config written, `model-name` deleted mid-run, the `WARN`
  arrived through the flag the page prints, and `/menu` still showed the deleted model name.
  The page matches what the command produces.
- `ThreeModelCouncil` and `ConsoleChat` driven with dummy keys, which a 401 refuses before
  billing. The council's **partial** round still needs a working key and was not run — the same
  gap P28 recorded.

---

### P30 — `ConfigAccessException`: the implementation of D6

**Status:** Done — five throw sites moved, and a sixth the plan had not found; ADR-0053 ·
**Settled by:** [D6](open-decisions.md#d6--cannot-store-is-not-your-configuration-is-invalid)

The decision is D6's and the reasoning is in
[ADR-0053](../adr/0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md). This entry
records what building it found.

#### What was found

**1. Moving the five planned sites did not change what a missing config file does.** The plan
listed two read sites in `FileConfigSource.read` and three write sites in
`WritableFileConfigSource`, and all five moved cleanly. Then a new test — a missing layer at
`build()` — still caught `ConfigValidationException`, saying *"could not be parsed"*.

The reason is ADR-0042: a file layer is parsed with `parseFile`, not by reading its text, so
`FileConfigSource.text()` is never called during a load. The load path for a file layer runs
through `ConfigLoader`, which wrapped every `ConfigException` as a parse failure. So the
commonest read failure in the library — the file is not there — was reported as a problem with
text that had never been read.

`ConfigLoader.load` now catches `ConfigException.IO` before `ConfigException`. Probed against
`config-1.4.9` before writing the catch, rather than assumed: a missing file is
`com.typesafe.config.ConfigException$IO`, an unreadable file is the same, and a syntax error is
`ConfigException$Parse`. The two cases separate exactly on that boundary.

This is the second time in two days that a decision's plan was right about the code it had read
and blind to a path it had not. The plan was written from a grep for `ConfigValidationException`;
what it could not see was which of those sites the loader actually reaches.

**2. The example needed nothing.** `DatabaseSource` has two `catch (ConfigValidationException)`
blocks, and the plan said to check whether each should also catch the new type. Both surround a
deliberately invalid provider name, so both are still exactly right. Its in-memory `Row` never
fails as a medium.

**3. Two javadoc contracts named the wrong type after the move**, and a grep for
`ConfigValidationException` over every `.java` and `.md` file is what found them:
`SnapshotLoader.load` (both overloads) and `StagedWrite.commit` still said an unreadable layer
or a failed store was a validation failure. Reading the diff would not have shown either —
neither file has a throw site, only the `@throws` line above a method whose behaviour changed
underneath it.

**4. A sentence unrelated to D6 was false, found in the same grep.** The reference said *"All
four factories in this repository now have an empty `validate()`"*. P25 (`d0d0ee6`) gave GLM's
a real body two commits earlier, and `AGENTS.md` already said three of four. Corrected here
rather than left for a later pass, and checked by reading all four bodies, not by trusting
`AGENTS.md`.

**5. A test fixture was carrying the old contract.** `ConfigStoreTest.MemoryRow` threw
`ConfigValidationException("the database is unreachable")` from `write`, which is the failure
the new type exists for. It now throws `ConfigAccessException`, so the suite demonstrates the
contract `WritableConfigSource.write` documents instead of contradicting it.

#### Verification

Core went from 142 tests to 145, and `ConfigStoreTest` from 46 to 47. Four assertions were
updated to the new type — a missing file in `LayeredResolutionTest`, an unreadable source and a
failed move in the two store tests, and both rollback cases — and four cases are new:

- a store onto a read-only directory: `ConfigAccessException` from `stage()`, **before** the new
  text is validated, with the previous configuration live and no staged file left behind;
- a missing layer at `build()`;
- a layer deleted between `build()` and `reload()`: the throw, the `ReloadFailure.cause`, and
  the previous snapshot still serving;
- and, in three of those, an explicit `isNotInstanceOf(ConfigValidationException.class)`, so
  turning one type into a subclass of the other fails loudly rather than silently restoring the
  ambiguity.

`mvn clean install` green. While this branch waited, `build/check-docs.py` reported
`ADR numbering gaps: [50, 51, 52]` on it, which was never a defect: 0050 and 0051 belonged to
P24's branch and 0052 to D5's, both unpushed at the time. The gap closed when they merged —
[#50](https://github.com/maxtrezzi/modelrack4j/pull/50) and
[#51](https://github.com/maxtrezzi/modelrack4j/pull/51) — which is also the merge order this
branch was rebased into: P24, then D5, then this.

---

### P31 — A layer answers for itself, instead of being recognised

**Status:** Done — two type tests became one, at a boundary; ADR-0051 ·
**Branch:** carried by P24's branch, at the owner's request — it finishes the same thought

#### Why it came up

P24 fixed `chooseNotifier` by giving it an `instanceof FileBacked`. That was the right fix for
the defect and it made the codebase's second copy of the same test — `ConfigLoader.parse` has
had one since ADR-0042. The owner read the hierarchy afterwards, said `instanceof` is a design
smell and that this one was the ugly kind, and asked for alternatives.

#### What was rejected, and why it is worth recording

The first instinct — a public `MonitorableConfigSource`, so a layer declares that it can be
watched — is the idea ADR-0042 already refused **twice**, in two forms: an address on the
interface (`Optional<Path>`, then `Optional<URI>`) puts the filesystem back where that ADR had
just removed it from, and a notifier per source undoes ADR-0013's single watch service over the
deduplicated parent directories. Neither argument has aged.

Full polymorphism on `ConfigSource` — `parse`, `watchTarget`, `stage` on the public interface —
removes all three tests and takes the SPI from two methods to five, with
`com.typesafe.config.ConfigParseOptions` in it, so every application-written source would have
to implement HOCON parsing. On a published artifact that is the worse trade.

And Java 17 does not sell the elegant version: a `sealed` type plus an exhaustive pattern
`switch` is Java 21. The project already owns that scar — `MemoryConfig` is `sealed` and
`SnapshotLoader` still ends its chain with a throwing default, because nothing checks it.

#### What was done

The repetition is removable without any of that: ask once, at the boundary every layer already
passes through, and keep the answer. An internal `sealed Layer` (`FileLayer`, `TextLayer`) is
built in `Builder.build()`, and `ConfigLoader`, `SnapshotLoader` and `LlmRegistry` carry
`List<Layer>` and call methods. `FileBacked` is now `sealed` and read in exactly one place.

**Two of the three `instanceof` became one.** `StagedWrite.prepare` keeps its own, deliberately:
it asks whether a *writable* target is a file, which is the other axis, and folding it in would
need a third `Layer` variant that exists only to throw for a read-only file layer. An
unreachable branch is worse than a localised factory, and PIT would have reported it as an
uncovered line for the life of the project.

**The public API does not change**, so there is no CHANGELOG entry. That is deliberate, not an
omission.

#### Verification

`mvn clean install` green, core still at 145 tests — no test changed, which is the useful
signal: the behaviour is identical and the existing suite already covered every path through
the new types.

PIT on core: **205 mutants, 202 killed**, one survived and one `NO_COVERAGE`. Both are the two
already known — the equivalent `Optional.empty()` in `LlmRegistry.reload` and the deliberate
cleanup branch in `WritableFileConfigSource.stage`. `Layer`, `FileLayer` and `TextLayer`
contribute **9 mutants, all killed**, so the new code arrived covered by the existing suite.

The total moved from 200 to 205, which is **not** the number the new types added: the refactor
also deleted mutable code where the two `instanceof` used to be. An earlier draft of this
paragraph took the difference of the totals for the count of new mutants and said five. It is
nine, counted per class in `mutations.xml`.

**A mistake worth recording, because it cost a wrong report first.**
`org.pitest:pitest-maven:mutationCoverage` does **not** compile: it mutates whatever
`target/classes` already holds. The first run on this branch was made after checking out two
other branches and running `mvn test` on one of them, so it silently measured *that* branch's
code — 198 mutants, no `Layer` at all, and a `ConfigAccessException.class` from a branch this
one does not contain. Nothing in PIT's output says which source tree it read. Build first, then
run it, and check that a class you expect is in the report.

**The count, measured rather than asserted.** `grep -rn instanceof --include=*.java */src/main`,
with comment lines dropped, gives **nine** expressions in production code. Two of them are the
subject of this entry — `Layer.of` and `StagedWrite.prepare` — and before the change those two
were three, spread over `ConfigLoader.parse`, `Builder.chooseNotifier` and `StagedWrite.prepare`.
The other seven are unrelated and untouched: two in `MemoryConfig`, four in `SnapshotLoader`
(one `ConfigObject` cast and three over `MemoryConfig`'s sealed variants), and one in
`ConfigWatcher` over a `WatchEvent` context. So the number that moved is three to two, and the
difference that matters is that neither survivor sits at a use site.

---

### P32 — The recipe D5's argument rests on

**Status:** Done — the reference now carries the conditional-write recipe ·
**Raised by:** [D5](open-decisions.md#d5--a-version-token-for-optimistic-concurrency)

D5 decided that the library gains no version token, and the argument for that was that an
application behind an HTTP `PUT` can build one itself in a few lines. That argument obliges the
project to write those lines somewhere a user reads. It was only in
[ADR-0052](../adr/0052-no-version-token-the-expected-text-is-the-token.md), which is not
user-facing documentation (ADR-0039).

#### What was missing

Checked before writing anything, and all three were about writers inside one process:

- `docs/manual/part-2-reference.md`, *More than one writer* — the retry loop over
  `text()` / `storeIfUnchanged` / `StaleLayerException.current()`, plus the trailing-newline
  trap. Correct, and written for two threads.
- `README.md` — one sentence, that `storeIfUnchanged` refuses rather than erasing somebody
  else's change.
- The javadoc of `storeIfUnchanged` — the re-read under the lock and its I/O cost, with no
  mention of a token or of a remote caller.

So nothing told a reader how to join `If-Match` to `expected`, which is the bridge the decision
stands on. ADR-0052's Consequences recorded no follow-up either, so the obligation was written
down nowhere.

#### What was added

A subsection in *More than one writer*: the `GET` that serves an `ETag` over `text()`, the
`PUT` that compares it and answers `412`, and the `storeIfUnchanged` that follows. Plus a
sentence in the javadoc of `storeIfUnchanged` saying why there is no token and pointing at the
manual.

**The paragraph that carries the teaching is about the `catch`, not the `if`.** A reader who
sees both a header comparison and a `StaleLayerException` handler will take one of them for
redundancy and delete it. The header compares against a read that is already in the past;
`storeIfUnchanged` re-reads inside the lock. Only the second closes the gap between the check
and the write.

#### Verification

The recipe was run before it was printed, not sketched — the P18 rule. A probe built a registry
over `ofFile` plus `ofWritableFile`, served an `ETag`, and then took both paths: the `PUT` whose
header matches and stores, and the `PUT` whose header **also** matches and is still refused,
because another writer stored between the two lines. Output:

    PUT  header check: true   (passes: nothing has changed yet)
         StaleLayerException on layer user.conf -> answer 412
         current() holds the winner: SH=o3-mini
         registry still holds SH=o3-mini

That second case is the one the paragraph describes, and it is the reason the `catch` stays.

No code changed beyond the javadoc, so there is no CHANGELOG entry.

---

### P33 — The messages D6 leaves a user, and where they are looked up

**Status:** Done — three troubleshooting rows, and a message that named no cause ·
**Raised by:** [D6](open-decisions.md#d6--cannot-store-is-not-your-configuration-is-invalid) ·
**Branch:** carried by D6's branch

[P30](#p30--configaccessexception-the-implementation-of-d6) gave the library a second exception
type. This entry is what that owed a reader: the messages it produces, in the table where a
reader looks a message up.

#### What was missing

The Troubleshooting table in `docs/manual/part-2-reference.md` had **no row for a layer that
cannot be read or written** — not before D6 and not after it. Every other failure the library
can produce has one. A user whose configuration file is missing, or whose store meets a
read-only directory, found the type described in the Exceptions section and nothing in the
table they actually consult when they hold a message.

Checked and found needing nothing: the tutorial, which shows four failures and all four are
about text; the examples, where only `DatabaseSource` catches `ConfigValidationException` and
both of its catches surround a deliberately invalid provider name; and `README.md`, which names
no exception type at all.

#### The defect the probe found

Running the failures to capture their real text — rather than quoting them from the source —
showed one that says nothing:

    Cannot write the configuration beside /…/locked/app.conf: /…/locked/.modelrack4j-staged-3961….conf

`e.getMessage()` on an `IOException` over a path is usually **just that path again**, and here
that path is the staged temporary file, which the user never asked for and cannot act on. The
message named a random hidden filename and no cause. All three write and read sites had the
same shape. They now interpolate `e` rather than `e.getMessage()`:

    Cannot write the configuration beside /…/locked/app.conf: java.nio.file.AccessDeniedException: /…/locked/.modelrack4j-staged-3961….conf

**This was only visible by running it.** The source reads `+ e.getMessage()`, which looks
correct, and no test asserted on the tail of the message.

#### A second thing the probe settled

The message a user meets at `build()` is **not** the one in `FileConfigSource`. A file layer is
parsed with `parseFile` and never through `text()`, so a missing file surfaces from
`ConfigLoader` as `Configuration source … cannot be read`, while
`Configuration file does not exist or is not readable` appears only when the application calls
`text()` itself. The table says both, and which is which — writing only the second would have
sent a reader looking for a string the library never printed to them.

#### What was added

Three rows: the unreadable layer, the store that cannot write, and the migration symptom —
something escaping a `catch (ConfigValidationException)` that used to catch it, with the reason
the split exists.

#### Verification

`mvn clean install` green, core at 148 tests — unchanged by this item, which adds none: the
message text is not asserted anywhere, which is exactly why the defect survived.
`build/check-docs.py` reported only the two expected cross-branch items while this branch
waited on P24's and D5's ADR numbers, and is clean now that both have merged.

#### Checked again before merging, 2026-09-04

Four things were run over the whole branch, on the machine this repository records:
AMD Ryzen 7 7840HS, Temurin 25.0.3.

**Mutation testing on core: 205 mutants, 202 killed, 1 timed out, 1 survived, 1 uncovered,
2 minutes 50 seconds.** The same three that are not killed as
[P31](#p31--a-layer-answers-for-itself-instead-of-being-recognised) recorded, at the line
numbers this branch moved them to: the equivalent `Optional.empty()` in `LlmRegistry.reload`
(341), the timeout in `Builder.chooseNotifier` (798), and the deliberate cleanup branch in
`WritableFileConfigSource.stage` (142). `ConfigAccessException` produces no mutants at all —
it declares constructors and no logic. The report was checked for a class this branch wrote
before its numbers were believed, which is [P31](#p31--a-layer-answers-for-itself-instead-of-being-recognised)'s
lesson: `ConfigLoader.load`'s mutants sit at lines 87, 88 and 96, where this branch's catch
block put them, and not at main's.

**All five examples were run.** `AtomicSnapshot` and `DatabaseSource` cost nothing;
`ProviderSwap`, `ConsoleChat` and `ThreeModelCouncil` made real calls. The council answered
from all three configured models in one round, with moderation on `CR` alone, streaming on
`SH` alone and memory on `SL` alone — the capability matrix, observed rather than asserted.
`ConsoleChat`'s `/tools` was driven to the end: the `@Tool` method ran
(`[tool called: now() -> …]`) and the model used its result, which is
[P21](#p21--what-the-library-leaves-available-said-out-loud)'s claim about `AiServices`
demonstrated rather than described.

**`mvn -Pintegration verify`: four tests, four providers, all passing.** So the four
configured identifiers still exist upstream — `gpt-5-mini`, `claude-sonnet-4-6`,
`gemini-3.6-flash`, `glm-5.3` — and `examples.conf`'s `gpt-5.1` and `claude-sonnet-5` answered
through the examples. **This also settles what
[P25](#p25--a-malformed-glm-key-fails-before-the-call-past-the-exception-guarantee) left open:**
that entry could not check whether a real GLM key satisfies the `id.secret` rule with a secret
of at least 16 bytes, because `ZHIPU_API_KEY` was not on the shell it ran from. `GlmProviderIT`
passed with the real key, so the check refuses no working credential.

**A sixth example, `CustomProperties`.** The feature's whole argument is that the application's
own rules run *inside* the reload, and unit tests do not demonstrate that to anyone who does not
run them — which is what this project's examples are for (P38). It shows the five steps against a
configuration held in memory: the properties arriving as an object, a block with none of them
still reaching the handler as `{}`, a good edit rebuilding only the block that changed, a
rejected edit leaving the previous configuration live *and* the layer holding the text that was
written before asking, and the same change through `store()` refused before anything is written.
Free, no key, and driven from `./run-properties.sh`.

Counting the wrappers to write the sixth found an older defect: four of the five said the work is
"shared with the other three" when there were four others. All six now say five.

**The documentation was checked by running it, not by reading it.** The four failures the
tutorial prints in sections 6 and 7 were reproduced from a probe and match the printed text —
moderation on Anthropic, token-window on Anthropic, an unset mandatory substitution, and a
block with `model-name` deleted, all `ConfigValidationException`. A separate probe deleted a
watched file and called `reload()`: `ConfigAccessException` naming the path, the `WARN` the
README promises, and the previous configuration still live afterwards. One thing to know about
that message — Typesafe's `ConfigException.IO.getMessage()` already begins with the path, so
interpolating the cause puts the path in three times. It is verbose rather than wrong, and
trimming an upstream prefix is a decision rather than a fix.

**One defect found, in the reference's exceptions table.** *"Those five are the library's
own"* — four are. `java.io.UncheckedIOException` is the JDK's, and it has been in that table
since before this branch, which raised the count from four to five and carried the wording
with it. Corrected here: the sentence now says the library throws five and owns four.

---

### P34 — LangChain4j 1.20.0, and the jar the aggregate started bringing

**Status:** Done 2026-09-04 · **Branch:** `task/p34-langchain4j-1-20-0` · no ADR

LangChain4j `1.20.0` was published on 2026-09-04, the community train with it as
`1.20.0-beta30`. The owner asked what in it concerns this project. Most of it does not — the
release is largely MCP, agentic and A2A work, embedding stores, RAG and provider-specific
features this library does not configure. Two things do, and neither is in the release notes.

This is the one-line BOM bump [ADR-0018](../adr/0018-manage-langchain4j-versions-via-bom.md)
was designed to make routine. It needed a second line, and the reason is worth writing down.

#### 1. The aggregate stopped being free

[ADR-0020](../adr/0020-core-depends-on-langchain4j-aggregate.md) lets core take the
`langchain4j` aggregate for `ChatMemoryProvider` alone, and the argument rests on a
measurement recorded in [M0](milestones.md#m0--skeleton-and-ci): the aggregate
declares six dependencies and every one is already present or excluded, so it costs one jar
and adds nothing transitively. M0 says in the same paragraph to re-run the command on every
bump, because a dependency added upstream would land there silently. That is what happened.

| At | Aggregate declares | Core's compile scope | Aggregate jar |
|---|---|---|---|
| `1.19.0` | six | eight artifacts | 317 KB |
| `1.20.0` | seven | **nine** artifacts | 389 KB |

The new one is `io.smallrye.reactive:mutiny-zero:1.3.1`, 58 KB. It arrived with the
release's headline feature: an AI Service method may now return `CompletableFuture<T>` or
`Flow.Publisher<…>` and run without holding a thread. It declares exactly one compile
dependency of its own, `jspecify`, which `langchain4j-core` already brings — so the tree
gains a node and no subtree.

**It is not excluded, and the difference from `opennlp-tools` is the whole point.** The
opennlp exclusion is safe because the only class referencing it, `DocumentBySentenceSplitter`,
does RAG splitting, which [ADR-0003](../adr/0003-bundle-holds-config-shaped-inputs-only.md)
puts permanently out of scope. mutiny-zero backs the reactive `AiServices` path — and *using*
`AiServices` was never out of scope, which is the distinction
[P21](#p21--what-the-library-leaves-available-said-out-loud) spent a whole item making clear.
Excluding it would remove the jar from every consumer's classpath to save 58 KB and break the
new API for anyone who reaches for it. Nothing in ADR-0020's argument changes; the number it
rests on does, and M0 now carries the new one.

#### 2. The bump does not build without a `jspecify` pin

`mvn clean install` at `1.20.0` / `1.20.0-beta30` fails in `modelrack4j-provider-glm`, on the
`DependencyConvergence` rule:

```
org.jspecify:jspecify:1.0.1  <- langchain4j-core 1.20.0
org.jspecify:jspecify:1.0.1  <- langchain4j 1.20.0 -> mutiny-zero 1.3.1
org.jspecify:jspecify:1.0.0  <- langchain4j-community-zhipu-ai 1.20.0-beta30 -> guava 33.6.0-jre
```

`langchain4j-core` moved jspecify from `1.0.0` to `1.0.1`; guava stayed at `33.6.0-jre` in
both community betas and still brings `1.0.0`. Neither BOM manages jspecify, so nothing
reconciles the two. Fixed the way `slf4j-api` already is: a `<jspecify.version>` property and
a `dependencyManagement` entry in the parent POM, with a comment saying which two paths
disagree and to re-check it on the next bump.

This is the same class of failure M0 recorded for the GLM module's `jjwt` — the rule is on
precisely because nearest-wins would otherwise pick a version by depth and flip silently.

#### Everything the pin gates, re-checked against the 1.20.0 artifacts

Read from the jars, not from the release notes.

| Gated by the pin | Re-checked against | Result |
|---|---|---|
| [Task 0.2](phase-0-verification.md#task-02--verify-the-java-baseline) — Java baseline | bytecode of `langchain4j-core-1.20.0` and `langchain4j-1.20.0` | major **61** (= Java 17) on all **752** classes, no `META-INF/versions` overlays — `release` 17 stands |
| [Task 0.5](phase-0-verification.md#task-05--confirm-interface-names) — interface names | both jars' entry listings | all nine types unmoved — the set Task 0.5 tabulates in eight rows, counting the two window memories as one; `ChatMemoryProvider`, `MessageWindowChatMemory` and `TokenWindowChatMemory` still aggregate-only; `TokenCountEstimator` still in `dev.langchain4j.model`; `ChatLanguageModel` still absent. The five request/response types the SPI touches are unmoved too |
| [Task 0.6](phase-0-verification.md#task-06--provider-capability-matrix) — capability matrix | the four provider jars | unchanged: `OpenAiModerationModel` and `OpenAiTokenCountEstimator` in `-open-ai`; an estimator and no moderation model in `-anthropic` and `-google-ai-gemini`; neither in `-community-zhipu-ai` |
| [ADR-0020](../adr/0020-core-depends-on-langchain4j-aggregate.md) — the `opennlp` exclusion | `langchain4j-1.20.0.pom` | still a compile-scope dependency of the aggregate, now at `2.5.11`, so the exclusion is still required |
| [ADR-0018](../adr/0018-manage-langchain4j-versions-via-bom.md) — the two release lines | `langchain4j-bom-1.20.0.pom` | unchanged: `langchain4j.stable.version` = `1.20.0`, `langchain4j.beta.version` = `1.20.0-beta30`; `langchain4j-google-genai` has no plain `1.20.0` (HTTP 404) and is still beta-only |
| `examples.conf`'s enum claim | `javap` on the two enums | still true at `1.20.0`: `GPT_5_1` is in `OpenAiChatModelName`, and `AnthropicChatModelName` still has no `CLAUDE_SONNET_5` |

Dates are `Last-Modified` on the artifacts, per Task 0.1's caveat: the stable BOM 2026-09-04
11:49 GMT, the community BOM the same day at 13:17 GMT.

#### What the release notes flag that does not reach us

- **Non-blocking / reactive AI Services** — additive and `@Experimental`; the synchronous and
  `TokenStream` APIs are untouched. It is the reason mutiny-zero appeared, and it changes
  nothing this library builds. A consumer can use it, which is why the jar stays.
- **Jackson 3 opt-in**, through a `langchain4j-jackson3` artifact nobody has to add. Not
  added here: core takes four compile dependencies and this would be a fifth for no benefit
  to a configuration loader.
- MCP, agentic, A2A, embedding stores, RAG, watsonx, Bedrock — outside what a bundle holds.
- Gemini gained context-cache management, and thinking support at `1.19.0`. Both are
  provider-builder features the schema does not expose, so they neither help nor break here.

#### Verified

- `mvn clean install`: green on all eight reactor projects, **189 tests**, the same count as
  before the bump — a dependency bump changes no test, and the number is here so the next
  bump has something to compare against.
- The convergence failure above was reproduced first, then fixed, then the build re-run: it
  is a fix, not a precaution.
- `build/check-docs.py`: clean, 49 ADRs and 64 tracked markdown files.
- PIT on core after the bump: **198 mutants, 195 killed, 1 timed out, 1 survived,
  1 uncovered, 2 minutes 24 seconds** — the same five counts
  [P29](#p29--a-global-check-and-the-eight-things-it-found) recorded. The survivor and the
  uncovered line are the two it named: `LlmRegistry.reload` line 339, the equivalent
  `Optional.empty()`, and `WritableFileConfigSource.stage` line 139, the cleanup branch left
  untested on purpose. The timeout, which P29 counted without naming, is
  `LlmRegistry$Builder.chooseNotifier` line 760 in this run. A dependency bump should move
  none of this, and it moved none of it.
- `./run-atomic.sh` and `./run-database.sh` re-run against the new jars: both green, and
  neither contacts a provider. `./run-swap.sh` was also run and **did** reach OpenAI — one
  chat call on a key that was in the environment, which was not the intention but is the only
  live evidence in this entry: `gpt-5.1` answered through `OpenAiChatModel` at `1.20.0`.
- **Not run: `mvn -Pintegration verify`.** It needs real keys, and it is the only check that
  a configured model identifier still exists ([P6](#p6--the-integration-tests-against-live-apis)).
  A version bump does not rot a model name, but this entry claims nothing about the live APIs.

---

### P35 — Four corrections from a Java review

**Status:** Done — a renumbered ADR left four wrong citations in `src/main`, and the examples
had a swallowed reader failure and a closed `System.in` ·
**Raised by:** a review of the whole tree against the project's Java-17 guidance

A review read the whole of `src/main` — core, the four providers, the examples — with the five
questions and the Java 17 profile. It was run against D6's branch before that branch merged,
where `src/main` was 5,826 lines; `main` was 5,767 at the time and is 5,865 now that D6 has
landed, so that figure names the tree that was read rather than a count anybody can reproduce
today. It found nothing unsafe in the library's runtime path. It found four other things, and
the first is the one worth remembering.

#### The ADR renumbering did not reach the javadoc

Four javadoc comments cited **ADR-0053** for the decision that a layer answers for itself. That
is [ADR-0051](../adr/0051-layer-answers-for-itself-adapted-at-the-boundary.md). ADR-0053 is the
`ConfigAccessException` split — a real, accepted, *different* decision, so a reader who followed
the reference arrived at the wrong document rather than at no document, which is the worse
failure of the two.

| File | What it said |
|---|---|
| `Layer.java` | "every use site calls a method instead (ADR-0053)" |
| `ConfigLoader.java` | "resolves beside it (ADR-0042, ADR-0053)" |
| `LlmRegistry.java` | "rather than being recognised here (ADR-0053)" |
| `FileBacked.java` | "an application's own source cannot join them (ADR-0053)" |

`ADR-0051` was cited in **zero** Java files; all four sites were on `main`, merged in `23d882b`.

P31's own commit message is where the cause is written down: *"It takes 0051 rather than the
next free number because this branch merges first: D5 and D6 hold 0051 and 0052 on unpushed
branches and must renumber to 0052 and 0053."* The renumber ran over the ADR filename, the index
in `docs/adr/README.md` and the commit message. It did not run over the javadoc that had been
written against the pre-renumber number, and nothing else would ever re-read those four lines.

`AGENTS.md` and `docs/tasks/` had 0053 pointing at the right decision throughout, so the
documentation pass gave no signal. This is P16's lesson arriving a second time by a second
route: `modelrack4j-core/src/main` is not filed under "documentation", so a check scoped to
documents does not reach it. The counting rule in `AGENTS.md` now says a renumber is a
tree-wide `grep`, not a rename.

Verified afterwards: no `ADR-0053` remains anywhere under `modelrack4j-*/src`. `src/main` holds
28 ADR citations in all; the four above were wrong, and the other 24 were checked one by one
against `docs/adr/` and are correct.

#### `AtomicSnapshot` hid a reader failure and could report mid-flight

Two defects in the harness that *measures* the atomicity guarantee, which is what makes them
worth more than their size.

The `Future` from `pool.submit(reader)` was discarded. A reader that threw would have parked its
exception in a `Future` nobody read: that thread stops counting, and the run prints a smaller,
entirely plausible number with nothing to say a thread had died. An example whose whole output
is a measurement cannot swallow the failure of one of its four measuring threads.

And `report(readers)` could run while the readers were still writing. On the branch where
`awaitTermination` returns `false`, the code called `shutdownNow()` and fell straight through to
`report`, which iterates `Reader.observed` — a plain `LinkedHashMap` — and reads two plain
`long` counters that live threads may still be incrementing. Unlikely to fire, since
`stop.countDown()` precedes the `finally`; it is on the path that exists for when things go
wrong, which is the path that gets no other testing.

One change closes both. The futures are kept and drained through `awaitReaders`, which unwraps
`ExecutionException` so the reader's own failure is what surfaces, and cancels on a timeout.
`Future.get()` is also the *documented* happens-before edge for the counters `report` then
reads; `awaitTermination` alone only supplies one through `ThreadPoolExecutor`'s internal lock,
and supplies none at all on the branch where it times out.

The `finally` block keeps `shutdown()` / `awaitTermination` unchanged, including its comment
that `ExecutorService` is not `AutoCloseable` on Java 17 — that part was already right.

#### `ConsoleChat` closed `System.in`; `ThreeModelCouncil` documents that as wrong

`ConsoleChat` had its console reader inside the try-with-resources, so leaving the chat closed
`System.in`. `ThreeModelCouncil` keeps its reader outside and carries the comment saying why.
Neither was broken — `ConsoleChat` closes it as the last act of `main`, so nothing observes the
closed stream — but two shipped examples took opposite positions on one question, and these are
files people copy. `ConsoleChat` now matches, with the same one-line comment and a pointer to
its twin.

#### The `toString` redaction had no guard against drift

`LlmConfig.toString()` is hand-written to hide `apiKey` (ADR-0047), and it was complete: all
twelve components printed. Nothing kept it that way. A thirteenth component would compile, print
nowhere, and be missing from every log line, and `toStringRedactsTheApiKey` asserted only four
component names — `name`, `provider`, `modelName`, `apiKey=***` — so it would not have noticed.

The test now asks the record for its components instead of listing them:

```java
for (RecordComponent component : LlmConfig.class.getRecordComponents()) {
    assertThat(described)
            .as("toString() omits the component '%s'", component.getName())
            .contains(component.getName() + "=");
}
```

`redactionDoesNotWeakenEquality` is untouched: it already pins the other half, that `equals` was
*not* redacted, which is what keeps a rotated key a configuration change.

#### Verification

The guard was proved by making it fail, not by watching it pass. A throwaway probe deleted the
`streaming` component from `toString()`; the four original assertions still passed and the new
loop failed, naming it:

    [toString() omits the component 'streaming']
    Expecting actual:
      "LlmConfig[name=SL, ..., logResponses=false, memory=Optional.empty, moderationEnabled=false]"
    to contain:
      "streaming="

That also settles what the old test would have done on that day: nothing. `LlmConfig.java` was
restored from a copy taken before the probe and `git diff` confirms it is byte-identical.

Both changed examples were run rather than reasoned about (the P18 rule). `./run-atomic.sh`
completed with 178,157,354 samples across four readers, `updated=[SH, SL]` from the single save,
and both torn counters at zero — the readers all finished and reported, so `awaitReaders`
returned cleanly. `ConsoleChat` was driven with a piped `/exit` over a literal-key config and
printed its menu and `bye.` with no request sent.

`mvn clean install` is green: the full suite, all seven modules.

No public API changed and no behaviour changed, so there is no CHANGELOG entry — three of the
four are comments and a test, and the fourth is example code.

---

### P36 — Housekeeping: a test that raced its own listener, and the first read of five merged branches

**Status:** Done — two defects in `ReloadTest`, one of them a concurrency test that stayed
green when it detected the thing it exists to detect; the combined documentation read found
nothing to correct ·
**Raised by:** the owner, who asked for one branch to carry small work instead of one branch
each

This entry is a batch on purpose. Five items in a row (P26, P29, P32, P33, P35) were each a
branch, a task entry, a pull request and five checks for a fix measured in minutes, and the
verification was then repeated from the start for the next one. Small findings now collect
here until there are enough of them to be worth a branch.

#### `ReloadTest` waited on the registry and then read a counter the listener writes

`rapidWritesCollapseIntoOneReload` ended:

```java
awaitModel("SL", "v5");
assertThat(reloads).hasValue(1);
```

`awaitModel` polls `registry.get(name).config().modelName()`. `LlmRegistry.reload()` publishes
first and announces afterwards:

```java
bundles = staged;   // THE swap: one write, whole snapshot, nothing torn
notify(reloadListeners, change, "reload");
```

So the model a reader sees through `get()` can arrive *before* the callback that announces it,
and the assertion above reads a counter that the listener has not written yet. The window is
the width of one `notify` call, which is why no run has ever lost the race.

A probe made it visible rather than arguing about it. A first listener that sleeps 500 ms
widens the window; a second one counts. Inside the sleep:

    PROBE: get() reports model-name=v1 while the reload count is still 0

**Six of the twenty-one tests in the class stood on that ordering**, not one — the other five
read `changes.get(0)` the same way, which fails as an index error rather than as a wrong count.
Proved by widening the window in `LlmRegistry` itself, by 300 ms between the swap and the
notify, and running the suite unchanged: 4 failures and 2 errors, and the two errors were
`ArrayIndexOutOfBounds: Index 0 out of bounds for length 0` from `addedNameBecomesAvailable`
and `removedNameThrows`.

The fix is one helper, used at six call sites:

```java
private void awaitReloads(int expected) {
    await().pollDelay(Duration.ZERO).atMost(TIMEOUT).until(() -> reloads.get() >= expected);
    assertThat(reloads).hasValue(expected);
}
```

It waits on the callback and then pins the count, so it asserts exactly what the old line
asserted and nothing more. `pollDelay(Duration.ZERO)` keeps the cost at nothing: the condition
is already true by the time it is asked.

With the widened window still in place the fixed class is green, which is what says the helper
is not vacuous. `LlmRegistry` was then restored from `git` and the whole build re-run.

#### The debounce itself was not the fragile part

The suspicion worth ruling out was the other one: five writes into a 60 ms trailing-edge
debounce, where one stall longer than the debounce would split the burst into two reloads. A
probe ran the burst 60 times and measured the gap between consecutive writes. **Worst gap
3.43 ms against 60 ms**, and no run saw a reload count other than 1. Measured on the project's
usual machine — AMD Ryzen 7 7840HS, ext4 on NVMe, Pop!_OS 24.04 (kernel 7.0.11), Temurin
25.0.3 — which is one machine and not a benchmark; a loaded CI runner has less room. The
margin is about seventeen-fold, so the debounce constant is left alone.

#### The combined read of five merged branches

`#50` to `#54` merged on 2026-09-04 within four hours, and each was verified against its own
code only. Four documents had been touched by two or three of them and had never been read as
one text: `AGENTS.md`, `docs/tasks/README.md`, `docs/tasks/post-v1.md` and
`docs/manual/part-2-reference.md`.

Nothing needed correcting. Recorded because a check that finds nothing is only worth its cost
if the next session can see it ran:

- Both counted lists in `AGENTS.md` still match their bullets — "Four consequences" over four,
  and P20's "Five things" over five, that last one having gained its fifth bullet from D6.
- The `open-decisions.md` claim in `AGENTS.md`, D1–D6 all settled, matches the file: six
  entries, six `Settled` or `Closed` statuses.
- In `part-2-reference.md` the `build()` row carries both branches' clauses, and Troubleshooting
  has P24's rewritten `watch(true)` row followed by D6's three, in that order.
- `build/check-docs.py`: 53 ADRs, 68 tracked markdown files, no problems.

One thing looked like a defect and was not. Every message the Troubleshooting table quotes was
grepped for in `src/main`; `watch(true) watches configuration files, and none of these layers
is one` returned nothing. The string is split across two source lines between `is` and `one`,
so the table is right and the grep was wrong. A quoted message has to be matched against the
concatenated literal, not against the file.

#### A Java review of the test tree, which had never had one

P35 read the whole of `src/main` and stopped there. The defect above came from `src/test`, so
the batch went back over all 3,806 lines of core's tests against the project's Java-17
guidance. Five findings, all in the tests, none in the library.

**A concurrency test that could not fail for the reason it existed.** `getIsSafeDuringReload`
is what defends ADR-0038: four reader threads assert that a bundle and the config it reports
belong together, while ten reloads run underneath. It discarded all four `Future`s, so a
reader that *found* a torn bundle threw its `AssertionError` into a `Future` nobody read, and
died quietly while the other three carried on. The only net was `reads > 0` at the end, which
catches just the case where every reader dies at once.

Measured rather than argued. Failing one reader once, after 5,000 reads — the shape of a rare
torn read — left the suite green:

```java
if (reads.incrementAndGet() == 5_000) {
    throw new AssertionError("a torn bundle, deliberately");
}
```

    Tests run: 1, Failures: 0, Errors: 0 — BUILD SUCCESS

The `Future`s are now kept and re-raised, and the same sabotage fails the test naming its
cause: `ExecutionException: AssertionError: a torn bundle, deliberately`. **The project had
already written this rule down twice** — `ConfigSourceTest` keeps its futures with a comment
saying an exception "lands in its Future and nowhere else", and P35 fixed the same thing in
`AtomicSnapshot`. This was the site both passes missed, which is the P16 lesson again: a rule
recorded in one file does not check the file next to it.

**An assertion inside `finally` can replace the failure it was meant to report.** Four sites
asserted `pool.awaitTermination(...)` in a `finally`; when the body fails *and* the shutdown
times out, JUnit reports the shutdown and the real cause is gone. Three now fall back to
`shutdownNow()` — which the Java-17 profile asks for anyway, and which none of them did, so
the threads outlived the test — and the fourth moved to after the `try`, where it still
asserts a clean shutdown without competing.

**A fixed `Thread.sleep(600)` became an Awaitility window.** `store_leavesAWakingWatcherNothingToPublish`
slept, then looked once. It now requires the reload count to stay at zero for 300 ms, six
times the 50 ms debounce — a stronger claim, and faster: **0.417 s against 0.608 s**, taking
the class from 0.874 s to 0.666 s. It had been the slowest test in it by a factor of nine.

**A POSIX guard present in one test and missing in its neighbour.**
`store_keepsTheFilesPermissions` skipped itself where POSIX permissions do not exist;
`store_ontoAReadOnlyDirectory_failsAsAccessNotValidation` set them unguarded, which is an
`UnsupportedOperationException` there. Both now also skip under `root`, which ignores the
permissions the test depends on and would have failed it for a reason that says nothing about
the code.

**Registries built and never closed.** `LlmRegistryTest` left 12 open and
`LayeredResolutionTest` 5. Harmless today — `close()` is a no-op with no notifier, which was
checked rather than assumed — but the tests were silently relying on that. Both classes now
track what they build and close it in `@AfterEach`, the shape `ReloadTest` already used.

Two things looked like findings and were not, both checked before being written down: the two
`.formatted(...)` calls in the examples take only `%s` with `String` arguments, so `Locale.ROOT`
would change nothing, and `ConfigSourceTest:490` asserts a shutdown inside its `try`, which is
the correct place.

#### The documentation pass, which found the one defect the code review could not

Re-reading `AGENTS.md` end to end after editing it — the P19 rule, that a diff hides the
lines describing what you changed — turned up a command that had never worked. The Build and
test block gave this as its example of running a single method:

```bash
mvn -pl modelrack4j-core test -Dtest='LlmRegistryTest#reloadSwapsAtomically'
```

**No method of that name has ever existed in this repository.** It arrived with the first
guidance commit on 2026-07-26 and survived the move to `AGENTS.md` in P23. What makes it
worth an entry is the failure mode rather than the typo: scoped with `-pl`, a `-Dtest=`
method name that matches nothing does not fail.

    [INFO] Tests run: 0, Failures: 0, Errors: 0, Skipped: 0
    [INFO] BUILD SUCCESS

A session that followed the line would read the green and conclude the test passed. The
command now names `LlmRegistryTest#unknownNameThrows`, which was run and reports one test, and
the paragraph under the block says that a name matching nothing is a silent no-op.

`CONTRIBUTING.md` already said "a test that cannot fail is worse than no test" and told a
contributor to break the code and confirm the test catches it. That is right and covers the
single-threaded case; it does not cover the one above, where the assertion runs on a thread
whose failure never reaches the test. It gained one line for that, in the user-facing
register.

**`docs/tasks/milestones.md` was checked and deliberately left alone.** Its M1 table says
`LayeredResolutionTest` has 6 tests and `LlmRegistryTest` 18, against 7 and 25 today. That
table is the record of what M1 built, under a heading that says so and with a note explaining
one later growth — editing it to today's counts would misdescribe the milestone rather than
correct it. The same reading applies to ADR-0038's "four tests in `ReloadTest` pin the
behaviour", which is still true and, being an accepted ADR, frozen anyway.

The three other documents that name the changed tests were read and need nothing:
`milestones.md` describes `rapidWritesCollapseIntoOneReload` as "five writes, one reload" and
`getIsSafeDuringReload` as "four reader threads across ten reloads never see a bundle whose
config belongs to another block", both still exactly what the tests do. `./run-atomic.sh
--help` was run and prints what `AGENTS.md` claims for it.

One more stale enumeration sat in the same block: the launcher line offered "swap, chat,
council" beside `run-atomic.sh`, which is four of the five scripts in the repository root.
`run-database.sh` arrived with P19 and never reached the list. All five were run with
`--help` and the line now names all five. The P14 rule — count the list you just wrote before
naming its size — reaches a list whose size is only implied by it.

#### Mutation testing, which found the one thing the review had left wrong

**PIT on core: 205 mutants, 202 killed, 1 timed out, 1 survived, 1 uncovered.** That is the
same profile P33 recorded, on the same three lines, which is the expected answer for a batch
that changed no production code. The report was checked for `Layer`, `FileLayer`, `TextLayer`,
`StagedWrite` and `StaleLayerException` before being read — P31's lesson, that
`mutationCoverage` mutates whatever `target/classes` already holds and never says which tree
that was.

- **`LlmRegistry.reload:341`, survived.** `EmptyObjectReturnValsMutator` replacing
  `return Optional.empty()` with `Optional.empty()`. The same equivalent mutant P27 found:
  no gap, nothing to write.
- **`WritableFileConfigSource.stage:142`, no coverage.** The `discardStaged` call in the
  `finally`, which needs a filesystem that fails between `createTempFile` and `writeString`.
  Left untested deliberately, as `AGENTS.md` says.
- **`LlmRegistry$Builder.chooseNotifier:798`, timed out.** Pre-existing, and PIT counts a
  timeout as killed.

**The first run had a second timeout, and it was this batch's own doing.**
`LlmRegistry.reload:345`, "removed call to `notify`", had been `KILLED` in P33's run and came
back `TIMED_OUT`: 201 killed and 2 timed out instead of 202 and 1. The cause is
`awaitReloads`, which had been given `TIMEOUT` — the ten-second bound that exists because a
loaded CI runner is slow at the *filesystem*. A reload callback is not a filesystem event: by
the time the registry shows the new model, the listeners are one method call away on the
thread that just published. With the callback removed by hand, the class took **76.40 s
against 6.59 s**, seven tests each sitting out the full ten seconds where the old assertion on
a counter had failed at once.

`awaitReloads` now uses its own `CALLBACK_TIMEOUT` of two seconds. The same hand-applied
mutant then costs 28.25 s instead of 76.40 s, still killing it, and the re-run puts the mutant
back to `KILLED` — 202, 1, 1, 1 again. The suite itself is unchanged at 6.77 s, because the
condition is true the first time it is asked.

Worth keeping as the general shape: **a wait inherits the reason for its bound, not just its
number.** The two waits in this class look alike and are not — one waits for an event to cross
the filesystem, the other for a call already in flight — and giving both the generous bound
turned a fast failure into a slow one. The run took 2 min 50 s; `AGENTS.md`'s "122 s" comes
from ADR-0043 over 153 mutants and is not comparable.

#### The examples and the manual, run rather than read

Every command the manual prints was executed and its terminal compared to the page — the P26
rule. The two free examples were run in full; the three that cost money were started with a
dummy key and taken to `/exit`, which sends no request, so what is verified for those is the
command, the configuration path and the startup output, not an answer.

- **`AtomicSnapshot`**, through `./run-atomic.sh` and through the reference's own
  `exec:java` line. The second run is the one worth recording: **1 torn pair through two
  `get()` calls out of 112,186,373 samples, and 0 through `snapshot()`** — ADR-0038's
  guarantee and its limit, both observed in one run rather than quoted. The first run tore
  neither way over 190,786,779 samples, which is what the example's own closing line prepares
  the reader for.
- **`DatabaseSource`** prints the six steps the reference promises, in order: a name added, a
  name updated, a reload that changes nothing, a rejected reload that leaves the row holding
  the broken text, the same change refused by `store()` before the row is written, and a valid
  `store()`.
- **Tutorial step 3.** The `ConsoleChat` menu matches the printed block character for
  character, apart from the `/home/you` placeholder in the path.
- **Tutorial step 7**, the block P26 corrected. Reproduced by starting the session with the
  documented `-Dorg.slf4j.simpleLogger.log...=warn` flag and deleting `model-name` from the
  file while it ran: the `WARN`, the stack trace and the example's own
  `[config rejected, still running the previous one: ...]` all arrive, and the page's `...`
  stands for the merge path the terminal prints in full.
- **Tutorial step 8** runs with its two layers. Its claim that `local.conf` overrides
  `timeout` is not visible in the menu, so that half rests on `LayeredResolutionTest`, not on
  this run.
- **Tutorial step 9.** `ThreeModelCouncil` was given the relative
  `modelrack4j-examples/src/main/resources/examples.conf` **and found it** — the suspicion
  was P18's defect returning, a path verified in one directory and handed to a run that looks
  in another. `exec:java` runs with the reactor root as its working directory, so the line is
  correct as printed.

#### The version was still the published one, and every build overwrote it

Found by running the examples: `exec:java` resolved
`~/.m2/.../modelrack4j-core/0.1.0/modelrack4j-core-0.1.0.jar` with today's timestamp. The POM
had stayed at `0.1.0` after M6 published it, so **every `mvn install` since has written an
unpublished build over the cached copy of a released artifact.** Anything else on the machine
depending on `io.github.maxtrezzi:modelrack4j-core:0.1.0` silently got P24 to P35 instead of
what Central serves. No document recorded a decision either way; the version simply never
moved.

**Now `0.2.0-SNAPSHOT`, set with `versions:set` across all eight POMs.** Two choices inside
that, both deliberate:

- **`0.2.0`, not `0.1.1`.** `[Unreleased]` carries a change marked *Breaking*:
  `ConfigAccessException` is not a subclass of `ConfigValidationException`, so an existing
  `catch` stops catching. The CHANGELOG's own policy makes that a minor.
- **`-SNAPSHOT`, not the bare release number.** This branch is the *base* for the 0.2.0
  release, not the release: ADR-0045 puts the tag after the publish, so the commit that drops
  the suffix and dates the CHANGELOG belongs to the release itself, on `main`. Setting `0.2.0`
  here would date the CHANGELOG on the day of the bump rather than the day of the publish —
  the same shape of defect this entry just fixed. A snapshot is also inert against an
  accidental publish: ADR-0045 established that the plugin branches on the version and that
  snapshot publishing for `io.github.maxtrezzi` answers **403**.

**What was deliberately left at `0.1.0`.** The `<version>` in the README's and the manual's
dependency snippets is not this project's version — it is the instruction to a reader about
what to put in their own POM, and `0.2.0` is not on Central. Changing it now would send
readers to an artifact that does not exist. The README's "Status: `0.1.0`, the first release,
on Maven Central" and the reference's "On Maven Central since `0.1.0`" are true as written.
One README line did change: the build comment said `mvn clean install` "installs 0.1.0 to
~/.m2", which is this project's version and was wrong the moment the bump landed. It now says
"the current version", so it cannot go stale again.

**Checklist for the 0.2.0 release**, since M6 recorded what it did rather than what to do:

1. `mvn versions:set -DnewVersion=0.2.0 -DgenerateBackupPoms=false`. **Then check
   `project.build.outputTimestamp` in the parent POM**: `versions:set` rewrites it to the
   moment the command ran. It must be the release's own date at midnight — `2026-09-02T00:00:00Z`
   is what M6 published and verified inside the jars — not a build instant. This bump had to
   put it back by hand for exactly that reason.
2. Close the CHANGELOG: `## [0.2.0] — <the day it is published>`, and its link at the bottom.
3. Bump the four dependency snippets to `0.2.0` — README (three, plus the BOM block),
   `part-1-tutorial.md` and `part-2-reference.md` — **and only once it is on Central**.
4. Update "Status: `0.1.0`, the first release" in the README and "On Maven Central since
   `0.1.0`" in the reference.
5. Then ADR-0045's own steps: `mvn -Prelease clean deploy`, `autoPublish=false` stops at
   `VALIDATED`, a human presses Publish, verify from an empty local repository, and only then
   tag `v0.2.0` on `main` after the merge.
6. **Create the GitHub release from the tag.** A tag is not a release: the Releases page stays
   on the previous version until one is made, and `--latest` is what moves the badge.
7. **Put `dev` back on the next `-SNAPSHOT`, and reopen `[Unreleased]`.** This list ended at
   the tag until P46, and that omission is why the defect this entry describes came back after
   `0.2.0`: the checklist was followed to the end, and the end was in the wrong place.

**`versions:set` has a side effect worth knowing about.** It rewrote
`project.build.outputTimestamp` from `2026-09-02T00:00:00Z` to the second the command ran.
That property is the reproducible-build stamp every published jar carries, and the comment
above it says to bump it at each release to that release's date. A snapshot bump is not a
release, so it was put back.

**The `0.1.0` in `~/.m2` on this machine is still the overwritten one** and is not repaired by
the bump. Deleting `~/.m2/repository/io/github/maxtrezzi/` makes the next resolution fetch the
real artifacts from Central.

#### Verification

`mvn clean install` green across all seven modules; core is 148 tests, unchanged — every
finding was an assertion that did not hold, not a case that was missing. `ReloadTest` is 21
tests in 6.59 s. No production code and no public API changed, so there is no CHANGELOG
entry.

---

### P37 — What a failed store tells you, and the layers the registry would not name

**Status:** Done — three findings from the consuming application, all reproduced before they
were fixed; ADR-0054 ·
**Raised by:** the consuming application, which re-ran the seven awkward points behind P24–P26
and D5–D6 against a local build of `main` at `68f6695` and reported what was still awkward ·
**Branch:** `task/p37-what-a-failed-store-tells-you`

Three of the seven earlier points were confirmed fixed from that application's own code —
`sources(...)` with `watch(true)` builds and publishes a reload (P24), a failed write and an
invalid text are two unrelated exception types (D6), and a malformed GLM key is refused at load
time in both wordings (P25). What follows is what the same run found instead.

#### A store fails on the directory, and nothing said so

Measured before anything was changed, by driving `WritableFileConfigSource.write` twice:

| The layer | Result |
|---|---|
| file `r--r--r--`, directory writable | **stored** |
| file `rw-r--r--`, directory `r-xr-xr-x` | `ConfigAccessException` |

That is correct and it is the point of the design — `stage()` writes beside the target and
`commit()` renames onto it, so a reader never sees half a write — but **nothing public said
it.** The reasoning lived in an `@implNote` on a package-private class.
`ConfigSource.ofWritableFile` said nothing, and the reference said the opposite:

> If storing itself fails — a read-only file, a database that is down — …

A read-only file does not make a store fail. The sentence was written for
[P20](#p20--writing-a-configuration-layer-back) and has been wrong since; it is the
P19 pattern again, prose that describes a mechanism it was not checked against.

The consequence reported was smaller than the one that matters. The application hit it while
writing a test that had to make a store fail, and `chmod 444` on the file did not. The larger
case is a deployment that mounts its configuration directory read-only: nothing refuses that
at `build()`, and it surfaces at the first `store()`.

#### The message named a file the caller had never seen

[P33](#p33--the-messages-d6-leaves-a-user-and-where-they-are-looked-up) had already fixed half
of this. It changed `e.getMessage()` to `e`, because an `IOException` over a path is usually
just that path again, and got:

    Cannot write the configuration beside /…/conf/runtime.conf: java.nio.file.AccessDeniedException: /…/conf/.modelrack4j-staged-1016….conf

The half it left is that nothing said what the second path *is*. It is the staged temporary
file: the caller never asked for it, it is deleted on the way out of the failure, and the word
`beside` was the only hint that the directory is the thing that could not be written. The
message now carries the fact instead of hinting at it:

    Cannot write the configuration /…/conf/runtime.conf: the new text is written to a temporary
    file in /…/conf and then moved onto the target, so storing needs that directory to be
    writable, not only the file. The failure below names that temporary file rather than your
    configuration: java.nio.file.AccessDeniedException: /…/conf/.modelrack4j-staged-8428….conf

A Java review of this branch caught the first draft of that sentence saying the staged file
"has been removed again". It is removed on every path that created it — but the read-only
directory, which is the case the message exists for, fails *inside* `createTempFile`, so the
path in the cause was never a file at all. Written to be true of both.

`commitStaged` had the same defect on a different axis, and it was not reported — it was found
by reading the other message beside it. It named the *configured* path, and a write follows a
symbolic link rather than replacing it
([ADR-0024](../adr/0024-watch-the-symlink-s-directory-not-its-real-path.md)), so the file that
failed is not always the file that was named. That is not a corner: a target mounted read-only
behind a link is the deployment the link-following exists for. A `describeReplacedFile`
helper now names
both when they differ.

#### `StaleLayerException` did not say what it compares

[ADR-0052](../adr/0052-no-version-token-the-expected-text-is-the-token.md) decided that the
expected text *is* the token, and [P32](#p32--the-recipe-d5s-argument-rests-on) wrote the
recipe. Both are intact. What the report adds is where a reader meets the consequence: an
HTTP client whose `before=$(curl …/config)` drops the layer's final newline gets a `409` on
every attempt, and the exception it holds says somebody else wrote the layer, which nobody
did.

The fact was already documented in three places — the `storeIfUnchanged` javadoc, the
reference's ETag recipe, and a troubleshooting row — and in none of them is it where an
operator is looking. The message now ends by saying the comparison is character for character
and includes the final newline. `StaleLayerException`'s own class javadoc gained the same
point, because its opening sentence — *somebody else wrote the layer in the meantime* — is not
true in this case.

#### The registry would not name its own layers

The application keeps its `WritableConfigSource` reference beside the registry, because there
was no way to ask for it back. That is a field holding something the registry already has, and
it is the first thing anyone writing this code meets.

The argument for withholding it was already void: `ReloadFailure` is a public record whose
first component is `List<ConfigSource>`, so every layer, writable ones included, was being
handed to any failure listener. `LlmRegistry.sources()` is
[ADR-0054](../adr/0054-the-registry-reports-its-own-layers.md), and a test asserts the two
report the same list so they cannot drift.

#### Two points from the same report that produced no work

- **The upstream GLM defect is still there**, verified by the application against
  `langchain4j-community-zhipu-ai` at the current beta: `AuthorizationUtils.generateToken`
  splits the key and takes element `[1]` with no length check, `RetryUtils` treats the
  resulting `ArrayIndexOutOfBoundsException` as retryable, and it is thrown four times.
  P25 listed an upstream issue as its item 3 and the owner declined it on 2026-09-03. Asked
  again on 2026-09-05 with that evidence, and declined again. This library's own defence —
  refusing the key shape at load time — is unaffected and is what makes the upstream state
  survivable.
- `model-name` is still unvalidated and `ConfigSource` still has no `version()`, both by
  decision (P2, [ADR-0052](../adr/0052-no-version-token-the-expected-text-is-the-token.md)),
  and the report confirms the rejected-reload `WARN` still prints the field, the value and the
  available providers and never a credential.

#### What a Java review of the branch changed

Two things beyond the message wording above.

`Layer.sourcesOf(layers)` was called on **three** paths — the new accessor, every
`ReloadFailure`, and `requireOwnLayer` on every store — and each call built a fresh list from
a field that cannot change: the layers are fixed at `build()` and a reload re-reads the same
ones. It is now unwrapped once, in the constructor, into a `sources` field the three paths
share. `Layer.sourcesOf` has one call site again.

`describe` was renamed `describeReplacedFile`. The old name said nothing about what it
answers, on a method whose entire job is to answer one narrow question.

#### Verification

`mvn clean install` green. Core is at **155 tests**, up from 148: four for `sources()` — the
order, the list being unmodifiable, the javadoc example run end to end, and equality with
`ReloadFailure.sources()` — one that pins the read-only file still being stored, and two on
the new message text. **Three tests assert on the text of the two messages this entry
changed**, counting the read-only directory test that already existed. That text was asserted
nowhere before, which is what P33 recorded as missing and as the reason its own defect had
survived.

The change was seen to break something before the tests were written for it. Editing the
source alone turned the suite red at `Tests run: 148, Failures: 1` — the existing read-only
directory test, which asserted `Cannot write the configuration beside` and nothing further.
Four fragments are asserted that no earlier version could produce: `temporary file in …`,
`needs that directory to be writable`, `includes the final newline` and `(resolved to …`. The
table above is a probe run against the old classes, before anything was edited.

`build/check-docs.py` clean at 54 ADRs and 69 tracked markdown files.

**PIT on core, after the branch had stopped moving: 208 mutants, 205 killed, 1 survived,
1 timed out, 1 uncovered, 2 minutes 49 seconds.** Run twice, the second time on a rebuild of
the source as it is committed, and identical both times down to the three line numbers. Three more mutants than the 205
[P36](#p36--housekeeping-a-test-that-raced-its-own-listener-and-the-first-read-of-five-merged-branches)
recorded, and all three of the new ones are killed. The report carries two mutants in
`describeReplacedFile` and two in `sources`, which is also what says it ran against this
branch's classes rather than another build's — `mutationCoverage` compiles nothing and mutates
whatever `target/classes` already holds. The three that are not killed are the same three by
identity. All three line numbers have moved since
[P29](#p29--a-global-check-and-the-eight-things-it-found) last recorded them, which is what a
line number is worth:

| Status | Where | P29's line | What it is |
|---|---|---|---|
| `SURVIVED` | `LlmRegistry.reload` 385 | 339 | `Optional.empty()` replaced by `Optional.empty()` — the equivalent mutant P27 identified |
| `TIMED_OUT` | `LlmRegistry$Builder.chooseNotifier` 845 | 760 | returning `null` starts no notifier, so the watch tests wait out Awaitility's ceiling: detected, not as a failure |
| `NO_COVERAGE` | `WritableFileConfigSource.stage` 149 | 139 | the cleanup branch, which needs a filesystem that fails between `createTempFile` and `writeString`. Untested on purpose |

**`mvn -Pintegration verify`: green, all four providers answered a live call.** This had not
run since [P34](#p34--langchain4j-1200-and-the-jar-the-aggregate-started-bringing) took the
library to LangChain4j `1.20.0`, and P34 says so — it claimed nothing about the live APIs. It
is the only check that a configured model identifier still exists
([P6](#p6--the-integration-tests-against-live-apis)), and two of the four names are outside
upstream's enums, so nothing else could have caught a retirement:

| Provider | `model-name` | Answered in |
|---|---|---|
| OpenAI | `gpt-5-mini` | 3.73 s |
| Anthropic | `claude-sonnet-4-6` | 1.77 s |
| Gemini | `gemini-3.6-flash` | 3.12 s |
| GLM | `glm-5.3` | 3.57 s |

Four paid calls, one per provider. Keys came from the git-ignored `.env`, which is where this
machine keeps them — they are in no shell profile, so an integration run needs them exported
first.

---

### P38 — Running the examples and reading the manual against them

**Status:** Done — five examples run, four defects in the manual, all of them prose that was
true when it was written ·
**Raised by:** the owner, who asked for the examples and the documentation to be checked ·
**Branch:** carried by P37's branch, which had not been pushed

#### The five examples

All five were run, not inspected. `--help` on each was read against
`build/run-example.sh` end to end first.

| Example | Run | Result |
|---|---|---|
| `AtomicSnapshot` | free | 114 million sample pairs, **1 torn pair through two `get()` calls, 0 through `snapshot()`**. A second run tore neither way and said so, which is the behaviour the README describes: the `get()` window is narrow, not absent, and only the `snapshot()` column is guaranteed |
| `DatabaseSource` | free | all six steps, including the rejected `store()` that leaves the row unwritten where the rejected `reload()` does not |
| `ProviderSwap` | 2 calls | `claude-sonnet-5` then `gpt-5.1`, same call site |
| `ThreeModelCouncil` | 3 calls | all three members answered under one `snapshot()` |
| `ConsoleChat` | one session | menu, a moderated turn on `CR`, `/tools` running the `@Tool` clock through an `AiServices` proxy, `/menu`, `/exit`. Not counted in requests: a moderated turn is two calls and the tool turn is a round trip |

**This is the only check that `examples.conf`'s model names still exist.** The four
integration tests use different identifiers — `gpt-5-mini`, `claude-sonnet-4-6`,
`gemini-3.6-flash`, `glm-5.3` — so `claude-sonnet-5` and `gpt-5.1` are covered by nothing else.
Both answered. `javap` also re-confirms the file's own comment at `1.20.0`: `GPT_5_1` is in
`OpenAiChatModelName` and `AnthropicChatModelName` still has no `CLAUDE_SONNET_5`.

Standard error was captured separately for each: **empty in all five**. An earlier run appeared
to show SLF4J no-provider warnings coming from an example; capturing the streams apart shows
they came from a `mvn install` the launcher ran, and `tail` had cut the line that says so.

#### The completeness audit, re-run

[P29](#p29--a-global-check-and-the-eight-things-it-found) dated its audit *"true on
2026-08-31, and stops being true the next time the API grows"*. P37 grew it. Re-run against
the built classes: **20 public types, 63 public members, 2 that no document mentions.**

They are the same two, and they stay open for the same reason: `LlmConfig.fromBlock` and
`MemoryConfig.unknownType` are accidental API surface with no caller outside the package, so
documenting them would make the accident permanent and narrowing them is an API change wanting
its own item. `LlmRegistry.sources()`, the member that grew the surface, is documented in the
API table, in the *Storing a layer back* section and in the README.

#### Four defects, all of them true on the day they were written

**The tutorial printed a line the program has not printed since P21.** Step 3 showed

    /menu for the menu, /exit to quit.

and running the command the page prints gives

    /menu for the menu, /tools to answer through an AiService with a tool, /exit to quit.

`/tools` was added in [P21](#p21--what-the-library-leaves-available-said-out-loud), which also
added the sentence *further down the same page* telling the reader to type it. The transcript
above it was never re-run. `docs/manual/README.md` promises *"every output block is a real
capture"*, which that block had stopped being.

**The council snippet showed the shape the paragraph under it argues against.** Step 9 quoted

```java
for (String name : registry.names()) {
    LlmBundle bundle = registry.get(name);
```

then explained that a council must not see half of one configuration and half of another. The
snippet is P3's, and was accurate the day it was written.
`ThreeModelCouncil` has taken one `snapshot()` per round since
[P27](#p27--a-review-of-all-seven-modules-the-examples-and-the-manual), whose sixth finding was
that the example named after the council round did not use it, and the snippet is exactly the
code
[ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md) says does
*not* get that guarantee — two `get()` calls can straddle a swap. The snippet now matches the
example, and the paragraph says which line is the load-bearing one.

**Two sections of the reference disagreed about a threading guarantee.** *Reload semantics*
said listeners run *"on the watcher thread"* — written in [P3](#p3--the-manual) and true then,
when the watcher was the only reloader. *Threading and lifecycle* says *"on the thread that
caused the reload — the watcher thread, or the caller of `reload()`"*, corrected by
[P19](#p19--configuration-sources-and-a-reload-the-application-can-ask-for) when it made
`reload()` public. P19 fixed one and not the other. The same section's opening sentence still
named the debounce as the only trigger; it now names all three, and says that a `store()` runs
no listener at all.

**`id()`'s list of where it is printed was three releases out of date.** *"The library only
prints it, in parse errors and in `ReloadFailure`"* was written in P19. Since then `id()`
appears in `StaleLayerException.layerId()`, in the refusal of a `store` into a foreign layer,
and in the `watch(true)` refusal that lists the layers. Replaced with the rule rather than a
list, so it does not rot again the same way.

#### Checked and found correct

Verified by running or by reading the code the text describes, not by grepping for its words:

- **Step 4's transcript, live.** A second block appended to the watched file while the console
  ran produced `  [config reloaded: updated=[] added=[SH] removed=[]]` and a two-model menu,
  character for character as the page has them. No request was sent.
- Step 6's three refusal messages, against `SnapshotLoader` and `ConfigLoader`.
- Step 7's `[config rejected, still running the previous one: …]`, against `ConsoleChat`.
- The five `--help` texts against `build/run-example.sh`, including the two P18 defects: the
  council's one-file wording and the free-example line that names both free examples.
- `README.md` and `docs/manual/README.md` end to end. The `0.1.0` in every dependency snippet
  is correct and stays until `0.2.0` is on Central.

#### Verification

`build/check-docs.py` clean. No source changed, so the build is untouched.

Four of the runs sent requests: `ProviderSwap` twice at two requests each, one council round at
three, and one `ConsoleChat` session — a moderated question on `CR`, then a `/tools` turn whose
tool call is a second round trip. The two `ConsoleChat` runs that checked the tutorial's step 3
and step 4 sent nothing, because neither asked a question.

---

### P39 — A relative configuration path loses its sibling includes

**Status:** Done — the path is made absolute and normalised where it is stored, and a second defect in the same record was found on the way ·
**Raised by:** measuring how HOCON text becomes an object, while answering a question about
whether the two parse paths could be collapsed into one

A `Path` with no parent — `Path.of("app.conf")`, not `Path.of("conf/app.conf")` — passed to
`LlmRegistry.Builder.configFiles(...)` or to `ConfigSource.ofFile(...)` makes
`include "sibling.conf"` resolve to nothing.

Proved against the library, with the same two files in both runs:

```
>>> RELATIVO: ConfigValidationException: ... No configuration setting found for key 'model-name'
>>> ASSOLUTO: model-name = dal-fratello
```

**The chain.** `ConfigSource.ofFile(file)` keeps the path exactly as given;
`Layer.of` hands it to `FileLayer`; `FileLayer.parse:45` calls
`ConfigFactory.parseFile(file.toFile(), ...)`; and `new File("app.conf").getParentFile()` is
`null`, so Typesafe Config has no directory against which to resolve a relative include.

**Why it is worse than the run above suggests.** Here it surfaced as an error only because
`model-name` is a required key. Had the included file carried an **optional** key, it would have
gone missing with no error at all: an include is allow-missing by default. That is ADR-0042's
hazard — the one P19 shipped and a review caught — arriving through a different door. P19's
regression test, `ConfigSourceTest`'s *"a file layer still resolves an include relative to
itself"* at line 268, cannot catch it: it builds its paths with `dir.resolve(...)` from a
`@TempDir`, which is absolute.

**The record is already inconsistent with itself.** `FileConfigSource.id():47` returns
`file.toAbsolutePath().normalize().toString()`, so the source reports an absolute path while
parsing through a relative one.

**What is not affected**, checked rather than assumed:

- The watcher. `ConfigWatcher:153` takes `getParent()` of a path already made absolute.
- The write path. `WritableFileConfigSource.destination()` returns `toRealPath()` or
  `toAbsolutePath().normalize()` in every branch.

So it is the parse path alone.

#### What was done, and the second defect

**The fix is in the constructor, not in the factory method**, and that placement is what the
second finding decided. The rule itself lives once, in `FileBacked.stored(Path)`, and all three
file-backed records call it: `FileConfigSource`, `WritableFileConfigSource` and
`StagedFileSource`, whose path already came from `createTempFile` and was therefore already
absolute. `file()` can now state that it is absolute and normalised, and `id()` returns the
stored path.

Looking for where else the un-normalised path leaked found this, measured before the change:

```
id() uguali?     true
record uguali?   false
```

`ConfigSource.ofFile(Path.of("a.conf"))` and `ofFile(Path.of("./a.conf"))` **reported one
identity and compared unequal.** `id()`'s own javadoc claimed the normalisation was there "so
that two spellings of one file are recognised as the duplicate layer they are" — but nothing
compares ids: `requireOwnLayer` uses `sources.contains(target)`, which is record equality. So a
`store()` spelled the other way was refused against a list of sources that looked like it
contained the layer. Normalising in the constructor makes the claim true instead of aspirational,
and lets `id()` become `file.toString()`.

Two regression tests, both confirmed to fail without the change and for the right reason — the
include one loses `SH` and reports `["SL"]`, not merely a different path string. Full build:
157 tests in core, up from 155, and every provider module green.

`destination()` in `WritableFileConfigSource` keeps its own resolution, reduced to `file` with a
comment saying why: the branch that matters is `toRealPath()`, which follows a symbolic link and
which the constructor deliberately does not do (ADR-0024).

#### What the review changed, and the cost it made explicit

**Normalising is lexical, and it changes which file is opened.** Measured, with `link` a symbolic
link to `sub/real`:

```
link/../app.conf   before: sub/app.conf     after: app.conf
```

Two different files. It is accepted rather than avoided — resolving the link instead is what
ADR-0024 forbids, since the watcher must register on the link and not on its target, and dropping
the normalisation would make two spellings two sources again — but nothing said so, which is what
the review objected to. It is now in `FileBacked.stored`'s `@implNote`, beside the two reasons
for the rule.

The rule was also written out twice, once in each record, with the second's javadoc pointing at
the first for the reason. That is the duplication the shared method removes.

**The README's own opening example is the affected shape.** `README.md:20` and `:222` use
`Path.of("llm.conf")`, and the reference uses `ConfigSource.ofWritableFile(Path.of("user.conf"))`
— a path with no parent, so the first snippet a reader copies was the one that lost its includes.
Nothing in those snippets has to change now, but they are the reason to read this defect as
central rather than marginal. The examples were never affected: the launcher passes
`modelrack4j-examples/src/main/resources/examples.conf`, which carries directories, and no
`.conf` under `modelrack4j-examples` contains an `include`.

**`part-2-reference.md:1009` stays true.** It says file ids are the absolute path so two spellings
count as one, and the duplicate check in `ConfigSources` compares `id()`, which was already
normalised. What was not true is the same claim applied to the records themselves.

**Mutation testing, run on this tree** — AMD Ryzen 7 7840HS, Temurin 25: 208 mutants, 206 killed,
line coverage 568/608. Two entries, both answered rather than assumed:

| | |
|---|---|
| `SURVIVED` `LlmRegistry.reload:385` | the line is `return Optional.empty();` and the mutator replaces the return value with `Optional.empty` — an equivalent mutant, the same case as P27 |
| `NO_COVERAGE` `WritableFileConfigSource.stage:155` | the cleanup branch `AGENTS.md` already describes as untested on purpose: it needs a filesystem that fails between `createTempFile` and `writeString` |

The count is 208 against the ~205 `AGENTS.md` describes, which the calls this item adds account
for. The report was checked to contain `FileConfigSource` before being read, because PIT mutates
whatever `target/classes` holds and says nothing about which tree that was (P31).

One comment went with it. `ConfigSourceTest` said that parsing the text instead "looks on the
classpath, finds nothing, and drops SH in silence". Measured: the includer resolves against the
process's working directory as well, so from a working directory holding the sibling it *does*
find it. The silence is real; the "finds nothing" depended on where the process was started, and
the comment now says so.


---

### P40 — Custom properties, carried as text

**Status:** Done — target 0.2.0 ·
**Branch:** `feature/custom-properties-and-a-closed-schema`, shared with P41 and P42: all three
change the same loop in `SnapshotLoader.load` and one depends on another, so they are one piece
of work rather than three batched for convenience ·
**Raised by:** [D7](open-decisions.md#d7--custom-properties-on-a-configuration-block), settled by
[ADR-0055](../adr/0055-custom-properties-are-carried-as-text.md)

An optional `custom-properties` sub-block on each named configuration, carried as text and
interpreted by nobody but the application.

#### What to build

- **`LlmConfig` gains one component**, the rendered text of the merged sub-block. `SnapshotLoader`
  renders it with `ConfigRenderOptions.concise()` before calling `fromBlock`; absent renders as
  `{}`. Nothing else in the record changes, and the reload diff stays a value comparison.
- **`LlmConfig.toString()`** prints `{}` when the text is empty and `***` otherwise. It is a
  hand-written override (ADR-0047), so a new component does not appear in it by itself.
- **A generic functional interface for the handler**, `CustomPropertiesHandler<T>`, whose single
  method is `T handle(LlmConfig config) throws Exception`. Two things about that signature were
  measured rather than chosen. It cannot be `java.util.function.Function`:
  `text -> mapper.readValue(text, X.class)` does not compile against it, because
  `JsonProcessingException` extends `IOException` and is checked. And it takes the whole config
  rather than the text alone, so that a rule can depend on the block's name and on its provider —
  the text is read from `config.customPropertiesText()`.
- **`LlmRegistry.Builder.customPropertiesHandler(...)`**, optional, one per registry. A rule that
  applies to one block branches on `config.name()`.
- **The generic travels with the registry.** `LlmRegistry.builder()` returns `Builder<Void>` and
  `customPropertiesHandler` returns `Builder<U>`, so a caller declares nothing in advance and
  reads `registry.get(name).customProperties()` with no cast and no class token. `LlmRegistry<T>`
  and `LlmBundle<T>` become generic; `LlmConfig` does not.
- **`SnapshotLoader.buildBundle` calls the handler** after `factory.validate` and before
  `createChatModel`: after, so the provider exists and its own rules have passed; before, so a
  rejected configuration does not first build a model that is discarded. Anything thrown is
  wrapped in `ConfigValidationException` naming the block, with the original as the cause.
- **The handler is called even when the sub-block is absent**, with `{}`. This is not a
  formality: a rule of the form "an openai block needs `prompt-id`" is violated exactly when the
  sub-block is missing.
- **`LlmBundle` carries the parsed object** and exposes `customPropertiesText()` — the reading
  path the owner chose — delegating to the config. No accessor throws for a missing handler: a
  registry built without one is an `LlmRegistry<Void>`, whose `customProperties()` can only
  return `null`.

#### What not to do

**Do not put the parsed object in `LlmConfig`.** The reload diff would then depend on whether
the application implemented `equals`; a class without it compares by identity, so every block
looks changed on every reload and every model is rebuilt with nothing to warn about it. This is
the one mistake in this item that fails silently.

**Do not give the library accessors over the text** — no `getInt`, no key enumeration, no rule
about nested objects. That is the two-mechanism shape ADR-0055 rejects.

**Do not implement `customPropertiesHandler` by constructing a fresh `Builder`.** It is a
type-changing method, so the obvious `return new Builder<>(handler)` compiles and silently drops
every field already set — the sources, `watch`, `debounce`, the notifier, the listeners. Set the
field and return `this` behind an unchecked cast instead, so no state can be lost by omission.
The order in which a caller chains the builder's methods must not matter.

#### Tests worth naming

The empty cases first, because they are where the design is: absent sub-block with a handler
registered (called with `{}`), absent without one, present without one. An empty layer among
others must still build, and the handler must be called for the blocks the other layers define
rather than being skipped or called for a block that does not exist. Then that an edit to a
custom property alone rebuilds that bundle and names it in `ReloadChange.updated()`; that a
handler that throws leaves the previous snapshot live and fires one `onReloadFailure`; that a
handler rule reading `config.provider()` sees the provider it expects; that a `store()` carrying
a bad property writes nothing, on a layer that is not a file as well as on one that is; that a
key cleared with `= null` in a higher layer behaves; and that `LlmConfig.toString()` does not
leak a `${?VAR}` substituted into the sub-block.

One test is about the builder rather than the feature: set `watch`, `debounce` and a listener,
then register the handler **last**, and assert they all survived.

#### What building it found

**Rendering keeps a cleared key, as an explicit null.** A test written for the layering case
failed on `{"max-retries":null,"prompt-id":"experimental"}`. `ConfigObject.render` does not drop
a key a higher layer cleared with `= null`, so clearing a custom property would have handed the
application a JSON null rather than an absent key — which is not what clearing means, and
disagrees with the library's own `hasPath`, which already answers false for it. The render now
strips cleared keys at every depth, with a test that clears one inside a nested object so the
recursion is exercised rather than assumed.

**`LlmConfigTest` caught the redaction label by itself.** It reflects over
`LlmConfig.getRecordComponents()` and asserts that each appears in `toString()`, which is exactly
the check a hand-written `toString()` needs; the new component was printed as
`customProperties=` while the component is `customPropertiesText`. That test was written for this
day and worked.

**The examples ended up with no `<Void>` in them at all.** The first sweep put one on every
declaration, which is what a caller has to write and reads badly in code that is documentation.
A parameter that never uses the type takes `LlmBundle<?>` instead, and a local takes `var`, so
the examples show the shape an application would actually write. The cost is still real for a
caller whose own methods pass a registry around: there, `LlmRegistry<Void>` is what they write.

**Result.** `mvn clean install` green on all eight reactor projects. Core is at **193 tests**, up
from 155; the four provider modules unchanged and green. `DatabaseSource` and `AtomicSnapshot`
were run, being the two that need no key.

`mvn -Pintegration verify` was run with all four keys loaded from `.env`, and **all four
integration tests ran rather than being skipped** — the failure mode to watch for, since a
missing key silently disables one. `claude-sonnet-4-6`, `gemini-3.6-flash`, `glm-5.3` and
`gpt-5-mini` all answered, so the four configured identifiers still exist upstream, which is the
only check for that (P6). Nothing in this work touches a provider, but it changes the record
every provider receives, so a live run is the only thing that shows the four modules still build
a model from it.

**And the build was run once against an empty local repository**, which answers a question the
ordinary build cannot: not "does it work here" but "does it work for someone cloning". With
`-Dmaven.repo.local` pointed at a throwaway directory — destroying nothing —
**483 artefacts were downloaded, every one of them from `central`**, with no resolution warning,
and the whole reactor built and tested green. That covers the second BOM the GLM module needs
(`langchain4j-community-bom` at `1.20.0-beta30`, ADR-0022), which is the dependency most likely
to exist only in a developer's cache.

#### Documentation

The reference gained the key, a *Values of your own* section covering the handler and what the
feature is not, and rows in the builder and registry tables. The tutorial gained a section of the
same name — **unnumbered, beside "If your configuration is not in a file"**, because inserting a
numbered step would renumber steps 9 and 10, which the tutorial's own contents table, its
introduction and several entries in this file refer to by number. The README gained a section and
a row, and its snippets now use `var` rather than naming the type. The CHANGELOG carries the
addition and, separately, the three behaviour changes. All of it is user-facing prose under
ADR-0039.

**A sixth example, `CustomProperties`.** The feature's whole argument is that the application's
own rules run *inside* the reload, and unit tests do not demonstrate that to anyone who does not
run them — which is what this project's examples are for (P38). It shows the five steps against a
configuration held in memory: the properties arriving as an object, a block with none of them
still reaching the handler as `{}`, a good edit rebuilding only the block that changed, a
rejected edit leaving the previous configuration live *and* the layer holding the text that was
written before asking, and the same change through `store()` refused before anything is written.
Free, no key, and driven from `./run-properties.sh`.

Counting the wrappers to write the sixth found an older defect: four of the five said the work is
"shared with the other three" when there were four others. All six now say five.

**The documentation was checked by running it, not by reading it.** Strictness can reject the
configurations this project itself ships and prints, and compiling the examples does not notice:
every `.conf` in the repository and every ` ```hocon ` block in the README and the two manual
parts was extracted and loaded through `LlmConfig.fromBlock` over a complete skeleton, so that
only an unknown key or a refused `null` could fail. **21 blocks, one rejection** — the
misspelling the tutorial now shows on purpose. `examples.conf` passes.

That pass also found what a grep would not: the sections that *enumerate* behaviour were left
incomplete rather than wrong. Tutorial step 6 said "three configurations that fail" and a
misspelling is now the failure a beginner meets first; the reload sequence in the reference
listed five steps and did not mention the handler; "names appearing and disappearing" did not
say that the last one may now go; the Concepts table described a bundle without its custom
properties; and Layering documented `= null` without its new limit. All five are additions to
prose that was true, which is the shape this project keeps meeting.

**The generic reaches further than the feature does, and further than this entry first said.**

The correction first. **It is a source break for some existing code**, and the sentence that
stood here — that a raw type keeps everything compiling because generics are erased — is wrong.
A raw type erases *every* generic member of the class, not only the ones mentioning `T`, so
`reload()` and `store()` come back as a raw `Optional`. Measured, compiling code written against
`0.1.0` against the generic registry:

| the shape in existing code | result |
|---|---|
| `Optional<ReloadChange> c = registry.reload();` | compiles, with an unchecked warning |
| `registry.reload().orElseThrow().updated()` | **`cannot find symbol`** — the raw `Optional` yields `Object` |

So a caller who declares the target type is fine, and one who chains inline is not. Binary
compatibility is unaffected, since generics are erased at run time.

ADR-0055 carried the same wrong sentence in its Consequences. Its body is frozen, so the fix is
the mechanism the project has for exactly this:
[ADR-0059](../adr/0059-the-generic-registry-is-a-source-break.md) replaces that consequence and
records the break as accepted rather than absent, and ADR-0055's `Status` points at it. The
decision itself — the type parameter — is unchanged; what was wrong was the claim about what it
costs.

**The reach, measured on 2026-09-06 and swept on 2026-09-07:** 132 declarations of `LlmRegistry`
or `LlmBundle` in Java — 25 in `modelrack4j-core/src/main`, 77 in its tests, 23 in the examples —
and 30 mentions across the README and the two manual parts. 85 lines in the tests and 27 in the
examples took a type argument. The examples take `<Void>` rather than `var` because most of the
mentions are method parameters and fields, where `var` cannot go — which is itself the cost worth
seeing: an application that never uses custom properties still writes `LlmRegistry<Void>` in every
signature that passes one.

---

### P41 — Reject a key the schema does not know

**Status:** Done — target 0.2.0, shipped with [P40](#p40--custom-properties-carried-as-text) ·
**Branch:** `feature/custom-properties-and-a-closed-schema`, shared with P40 and P42 ·
**Raised by:** [D8](open-decisions.md#d8--a-key-the-schema-does-not-know), settled by
[ADR-0056](../adr/0056-an-unknown-key-is-an-error.md)

A key inside a named block that the schema does not know makes the configuration invalid,
reported as one error listing every offending key with its origin.

#### What to build

- **A wrapper that records the paths `fromBlock` asks for.** The known keys are produced by the
  parse; the unknown ones are the leaf paths it never touched. `hasPath` counts as asking, which
  is what makes `description` and `moderation.enabled` known without a special case.
- **Everything under `custom-properties` is known by prefix** (P40).
- **Enumerate with `entrySet()`**, which yields leaf paths — so a misspelling inside `memory` is
  reported as `memory.max-mesages` — and which excludes a key cleared with `= null` in a higher
  layer, so ADR-0032's clearing idiom does not report as unknown.
- **One `ConfigValidationException` listing every offending key**, each with
  `origin().description()`. Measured: that gives `base.conf: 6` for a file layer and
  `db-row:tenant-42: 3` for a text layer, because `ConfigLoader.parse:118` already sets the
  origin description from `ConfigSource.id()`.
- **An empty layer must stay legal.** A file that is empty, or that holds only comments, is a
  normal layer: it contributes nothing and the merge takes the rest. Measured on 2026-09-06 that
  this works today, in any position and more than once — an empty layer below a good one, above
  it, and two empty layers around it, all build the registry. Nothing protects that behaviour,
  and this item adds an enumeration over the merged blocks, which is exactly the kind of change
  that trips on it.

#### What not to do

**Do not declare a `Set<String>` of known keys beside `fromBlock`.** It is the obvious
implementation and it reintroduces the same silent drift with the sign reversed: add a key to
the parse, forget the list, and every file using that key is rejected. `modelrack4j-reference.conf`
cannot serve either — it holds the defaults and deliberately omits the required keys and the ones
whose absence is meaningful.

#### Tests worth naming

A misspelling at the top level and one nested inside `memory`, in the same block, reported
together in one message with both origins. A key cleared with `= null` in a higher layer, which
must not be reported. A key under `custom-properties`, which must not be reported. And the same
rejection through `reload()` and `store()`, since both go through `SnapshotLoader.load`.

Then the empty layers, which are regression tests for behaviour that already works rather than
for anything this item adds: an empty file below a good layer, above it, and two empty ones
around it. A file holding only comments counts as empty.

#### What building it found

**The recorded set has to be complete even when the parse fails, and it was not.** `fromBlock`
read its values as arguments to the record constructor, so a missing required key threw at that
argument and everything after it was never asked for — `timeout`, `streaming`, `log-requests`,
all present from the defaults — and would have been reported as unknown. The parse now collects a
missing required value instead of throwing on it, reaches the end, checks unknown keys, and only
then reproduces the original failure by asking Typesafe Config for the value again.

That ordering is also what makes the useful message possible: a block whose `model-name` is
misspelled as `modle-name` now names the misspelling, where reporting the missing key first would
have said `No configuration setting found for key 'model-name'` and left the reader to spot it.

**The message a user already knows is unchanged**, which matters because the tutorial prints it
three times as real output. Verified by running it: `llm.SL is not a valid configuration block:
String: 1: No configuration setting found for key 'model-name'`.

**The known set is per block, and that is correct rather than a limitation.** `memory.max-tokens`
is not asked for when `memory.type` is `message-window`, so writing both is rejected — which is
what it should be.

**Mutation testing found one real gap and five equivalent mutants.** Run on this tree — AMD
Ryzen 7 7840HS, Temurin 25: **256 mutants, 249 killed**, line coverage 678/718. The report was
checked to contain `BlockReader` before being read (P31).

The real gap was `rethrowFirstMissing`: removing it survived, because the test for a missing
`model-name` asserted only that the message named the key, and the record's own `requireText`
also names it. The assertion now demands the exact `No configuration setting found for key
'model-name'`, which only that call produces — and which is the line the tutorial prints as real
output. Confirmed by deleting the call: the test fails.

The five `BlockReader` survivors all remove a `record(path)` call, and they are **equivalent in
context**: every read is preceded by a `has()` on the same path, so the recording happens twice
and removing either alone changes nothing. Verified rather than assumed — removing the recording
from `has` *and* `string` together fails three tests. The redundancy stays: a future read written
without a guard must still record, or its key silently becomes unknown.

The other two entries are the ones already known. `LlmRegistry.reload` has `Optional.empty()`
replaced by `Optional.empty()`, and `WritableFileConfigSource.stage` keeps the uncovered cleanup
branch `AGENTS.md` describes. A `TIMED_OUT` minion on `Builder.chooseNotifier` is what makes the
run take minutes rather than the two it used to: a mutant returning a null notifier leaves a
watching test waiting out its own timeout.

#### Documentation

This breaks configurations that load under `0.1.0`, so it is a CHANGELOG entry under **Changed**
with the migration — move application values into `custom-properties` — rather than a bullet
among the additions. The reference's *Every key* section states the rule and shows the message.

---

### P42 — An empty configuration, and the layer that empties it

**Status:** Done — target 0.2.0 ·
**Branch:** `feature/custom-properties-and-a-closed-schema`, shared with P40 and P41 ·
**Raised by:** the owner on 2026-09-06: *"se non ho nessuna configurazione, non devo avere
errore. È un problema dell'applicazione non della configurazione in generale"* ·
**Settled by:** [ADR-0057](../adr/0057-an-empty-configuration-is-valid.md) and
[ADR-0058](../adr/0058-null-does-not-remove-a-configuration.md)

Two changes in one method, `SnapshotLoader.load`. An empty result becomes valid, and the two
ways of asking a layer to *remove* a configuration are refused in words that say so.

Remove the two refusals — line 96 for a missing `llm` block, line 126 for one that defines no
names — and replace the accidental NULL rejection with a deliberate one.

#### Why it is not only a preference

Measured on 2026-09-06: a reload that removes the **last** configuration is rejected, and the
registry goes on serving the name the file no longer defines.

```
start            : [SH, SL]
after removing SH: [SL]
after removing SL: ConfigValidationException: The 'llm' block is empty
names afterwards : [SL]
```

ADR-0014 says removed names are honoured. The last one is not, so this is an inconsistency with
an accepted decision rather than a new behaviour being introduced.

The second change is separate and is about a message rather than a capability. Measured against
a base defining `SL` and `SH`:

| in a higher layer | today |
|---|---|
| `llm.SH = null` | `ConfigValidationException: llm.SH must be a configuration block, but is of type NULL` |
| `llm = null` | no `llm` block — an empty registry once the refusals above are gone |
| `llm = {}` | clears nothing: HOCON merges objects, so `[SH, SL]` survive |

`= null` is how this project already clears `description` across layers (ADR-0032), so a reader
will try it one level up. It is refused, and it must keep being refused — but the message
describes an internal value type, and it is reached by accident: the loop walks `root.keySet()`,
which includes a NULL-cleared key, and the check aimed at `llm.SL = "a string"` catches the
removal idiom on the way past.

The `llm = null` row is the one to be careful with. Once an empty registry is legal, nulling the
whole root would become a working back door to the removal the other row refuses, so it is
refused too. Measured that the two are distinguishable: with `llm = null` the root contains `llm`
with value type NULL, while a genuinely absent block is not in the root at all.

#### What to build

- Both checks removed; `load` returns an empty map instead of throwing.
- `names()` empty, `get(anything)` throwing `UnknownConfigurationException` — no new behaviour,
  it is what ADR-0014 already specifies for a name that is not there.
- A reload that empties the configuration swaps, and `ReloadChange.removed()` names everything
  that was there.
- A name whose merged value is NULL gets its own refusal, before the type check, naming the layer
  and line that wrote the null and saying that a configuration cannot be removed from a higher
  layer, that null clears a value inside a block rather than the block itself, and that the way
  to remove one is to remove it from the layer that defines it.
- `llm = null` is refused in the same terms; an `llm` key that is simply absent stays legal and
  gives an empty registry. Tell them apart with `root().containsKey("llm")`, not `hasPath`,
  which answers false for both.
- **Every other non-object value keeps the refusal it has today**, with its message, its type
  name and its origin: `llm.SL = "a string"` is still a mistake.

**Leave the layer rule alone.** `ConfigLoader.load` still throws when there are no configuration
sources at all. Having nowhere to read from is a different thing from reading and finding
nothing, and the two must not be merged.

**Do not switch the loop to `entrySet()` to make the NULL entries disappear.** It excludes them,
which looks like a tidy fix, and it also flattens nested objects into dotted leaf paths — the
loop would stop iterating configurations and start iterating their keys. It would also skip the
refusal silently, which is the behaviour ADR-0058 declined.

#### Tests worth naming

Building from a file that is empty, from one holding only comments, and from one holding
`llm {}` — three inputs, all producing an empty registry rather than an exception. Then the case
that motivated it: a reload that removes the last configuration, asserting both that `names()`
is empty afterwards and that `removed()` carries the name. Then that `get()` on the empty
registry throws `UnknownConfigurationException`, and that a build with **no sources at all**
still throws, so the two rules stay apart.

Then the refusals: `llm.SH = null` in a higher layer, rejected with a message that names
`high.conf` and its line; `llm = null`, rejected in the same terms; an absent `llm`, which must
**not** be rejected; and `llm = {}`, which clears nothing and builds `[SH, SL]`. And a guard that
the repair is narrow — `llm.SL = "a string"` still fails, naming the type and the origin.

Nothing has to be un-asserted: measured that no test names either message today.

#### What building it found

**`llm = 5` escaped as Typesafe Config's own exception.** With the two refusals gone, the next
line reaches `resolved.getObject(ROOT_PATH)`, which throws `ConfigException.WrongType` — a
foreign type out of a method documented to throw this library's. It was already so before this
item and became visible only because the cases around it were being handled deliberately. The
root now gets its own check and its own message, naming the type it found.

#### Documentation

The reference should say that an empty configuration is valid, that checking for a configuration
the application requires is the application's job, with the one-line shape of that check, and
that `= null` does not remove a configuration. The reference already documents that syntax for
`description`, which is exactly why the limit has to be stated: a reader who learned it one level
down will try it one level up. The CHANGELOG entry belongs with the behaviour changes rather than the additions: an
application relying on `build()` to fail will now start.

---

### P43 — What the consuming application found in 0.2.0

**Status:** Done — four findings, three fixed here and one raised as a decision ·
**Branch:** `feature/custom-properties-and-a-closed-schema`, shared with P40, P41 and P42,
because three of the four are about what those items changed ·
**Raised by:** the consuming application, reading the manual against a real upgrade

#### The one that caused a bug, and it is not new

**The manual never said what to do with `ReloadChange.removed()`.** It appeared nowhere in
`part-2-reference.md` except as a component in the `ReloadChange` record — no sentence, no
example. Beside it sits a second true statement, *"a store raises no reload event"*, filed as a
note about listeners inside the store section.

Both facts are correct and both are documented. What is missing is the rule an application needs,
which is the two of them joined: **clean-up written only inside `onReload` runs for a file edit
and not for your own `store()`.** An application that keeps state indexed by configuration name
then deletes a connection through its own editor, the state survives, and reusing the name picks
the old state straight back up. That is what happened: chat histories outlived the connections
they belonged to, and a re-added name resumed a conversation from before its deletion.

**The library is not at fault and needed no change.** Both halves are pinned by tests already —
`ConfigStoreTest` asserts that a store reports the removed name in `removed()`, and that it fires
no reload listener. The failure was entirely one of documentation: two true sentences, in two
places, neither of them about the state the *application* keeps.

Fixed as the application proposed, with no API change: a subsection under Reload semantics —
*The state you keep beside the registry* — with the two-route table, the shape of a clean-up
called from both, and a note that whether `updated()` belongs there is the caller's judgement
while `removed()` is not. The `store()` contract row now leads with "no listener runs" and points
at it, and the README's caching-trap section gains a paragraph, since this is the same trap one
step out.

#### Three that this branch caused, or should have prevented

**The `Records` block was still at `0.1.0`.** `LlmBundle` without its type parameter and without
`customProperties`, `LlmConfig` without `customPropertiesText` — while the prose, the tables and
the examples around it had all been updated. Localised drift, and in the worst possible place:
that block is what a reader copies signatures from. It is P19's lesson again — the diff was read
and the file was not — and this time the fix was checked mechanically, by parsing the record's
components out of `LlmConfig.java` and comparing them to the block, name by name.

**The generic break had no troubleshooting row**, and its symptom does not name generics at all:

```
error: cannot find symbol
        registry.reload().ifPresent(change -> System.out.println(change.added()));
  symbol:   method added()
  location: variable change of type Object
```

Reproduced exactly, compiling code written for `0.1.0` against the new jar. The CHANGELOG
explains it; nobody reads the CHANGELOG while staring at a compiler error. The row now carries
the message, the reason a raw type erases `Optional<ReloadChange>`, and the correction — plus the
part the application supplied and that matters most: **an incremental build hides it.** Maven
does not recompile a source it considers unchanged, so `mvn compile` after the bump can pass
while `clean compile` fails.

**A convenience the documentation asked for and did not provide.** `sources()`'s javadoc told
applications to use it to find the layer to write and offered no way to find the *writable* one —
worse, it carried the five-line `instanceof` filter as its documented example, so the library was
shipping the boilerplate as the recommended usage. Raised as
[D9](open-decisions.md#d9--finding-the-writable-layer), settled the same day and implemented here:
`LlmRegistry.writableSources()` returns a `List<WritableConfigSource>`
([ADR-0060](../adr/0060-the-registry-hands-over-its-writable-layers.md)).

A list rather than an `Optional`, because `sources(...)` allows any number of writable layers and
the library will not pick one of two; the order is `sources()`'s own, which is the only thing
that tells two apart; empty is an ordinary answer. Five tests, of which two are about the parts
a convenience gets wrong: that the order is contract rather than iteration order, and that what
it hands back is the layer object `store()` accepts, since `requireOwnLayer` compares by record
equality and an equal-but-rejected copy would be worse than no method at all.

Writing those tests found something in the test suite rather than the code: `LAYER_WITH_SECOND_MODEL`
in `ConfigStoreTest` changes the *model name* to `"second"` and adds no second block. An assertion
written from the constant's name rather than its body passed the wrong claim, and failed.

#### What this round says about the process

Three of the four were documentation, and none of them would have been caught by any check this
repository runs: the links resolve, the ADRs are consistent, the snippets load, the tests pass.
They were found by someone upgrading a real application against the manual. That is the only
check that finds this class of defect, and it is worth more than another pass by the author.

---

### P44 — The pre-release check of 0.2.0

**Status:** Done — one defect in the code, 43 compiler warnings, three untested error conditions, seven findings in the prose ·
**Branch:** `feature/custom-properties-and-a-closed-schema`, shared with P40, P41, P42 and P43 ·
**Raised by:** the owner on 2026-09-07, as the check before 0.2.0 is released

A pass over the whole branch — review, mutation testing, integration tests against the four
real APIs, the examples, the manual and the rest of the documentation. Everything measured on
this machine: AMD Ryzen 7 7840HS, Temurin 25, Pop!_OS 24.04.

#### What was measured

| | |
|---|---|
| `mvn clean install` | green, 8 modules |
| `mvn -Pintegration verify` | green — 204 core tests (198 before this item's six), 47 provider unit tests, and one live IT per provider: OpenAI, Anthropic, Gemini, GLM. The four configured `model-name` values all still exist upstream, which is the only check that catches a rotted identifier (P6) |
| `mvn -pl modelrack4j-core org.pitest:pitest-maven:mutationCoverage` | 270 mutants, 262 killed, 1 timed out, 6 survived, 1 uncovered. Line coverage 703/741. Run again after the fixes below; the branch as it arrived had 259 |
| `build/check-docs.py` | clean, 60 ADRs and 75 tracked markdown files |
| `./run-atomic.sh`, `./run-database.sh`, `./run-properties.sh` | all three run and print what their `--help` and the README claim |
| the reactor's own `-Xlint:all,-serial` output | **43 warnings**, all new on this branch and all about raw types — see below |

The branch as it arrived was three mutants larger than P41's table, because that run predates
[D9](open-decisions.md#d9--finding-the-writable-layer): `writableAmong` and `writableSources`
contribute three, all killed. This item's own fixes add eleven more — `anyMissing`,
`built(...)`, `requireNotSetForType` and the refusal of a `null` from a handler — and those are
killed too, so the survivor set never moved. It is the one P41 already accounted for — five
redundant `record(path)` calls in `BlockReader` and the equivalent `Optional.empty()` in
`LlmRegistry.reload`, plus the cleanup branch of `WritableFileConfigSource.stage` that
`AGENTS.md` describes as untested on purpose. The report was checked to contain `BlockReader`
before it was read (P31).

#### The defect in the code

**A misspelled key inside `memory` reported the key it hid, not the misspelling.**
`memory { type = message-window, max-mesages = 4 }` answered *"memory.max-messages must be
greater than 0, was 0"*. That is exactly the failure ADR-0056 exists to prevent, and the
reference already promised the opposite in the same words it uses for every other depth —
*"a misspelling inside `memory` is named as `memory.max-mesages`"*.

The cause is one asymmetry: `fromBlock` builds the `LlmConfig` record *after*
`requireNoUnknownKeys`, so a collected placeholder never reaches validation — but `readMemory`
builds a `MemoryConfig` variant *during* the parse, and that record validates its own range in
its constructor. `BlockReader.anyMissing()` and `LlmConfig.built(...)` defer the construction;
the empty variant cannot escape, because `rethrowFirstMissing` throws for the same value a
moment later. Both paths have a test.

The same probe raised a second, smaller thing beside it: `memory.allow-remote-token-counting`
on a `message-window` block was reported as *"a key this library does not know"*, and the
message went on to advise checking the spelling or moving the key into `custom-properties` —
all three untrue of a key the reference lists. It is still refused, because a block that sets
it says two different things; `requireNotSetForType` now asks for the key, which keeps it out
of the closed-schema check, and names the memory type instead.

Both new messages have a troubleshooting row, because every other message this branch
introduced got one and that table is where a reader arrives holding an error. The Memory
section says the two sets of keys do not mix, which is where someone learns the variants in
the first place.

#### Forty-three compiler warnings, starting in the class the generic is about

`-Xlint:all,-serial` is configured in the parent POM, and the build prints its warnings and
carries on, so nothing announced these. Counted on `b211d14` with `mvn clean install
-DskipTests` in a detached worktree, so the figure is the branch's own and not a half-fixed
tree: **43, and 0 afterwards.**

Eight are in `modelrack4j-core/src/main`: raw `Builder` and raw `LlmRegistry` inside
`builder()`, `build()` and `startOrClose`, each a `rawtypes` and three of them an `unchecked`
alongside. ADR-0059 is about what a raw type costs a caller, and the class it is about was
using three of them internally.

The other 35 are in test sources, in all five modules that build a registry — each
`registryFrom` helper, each `List<LlmRegistry>` of registries to close, and the four provider
`*IT.java` files. They are why the count is what it is: a raw receiver makes every
`assertThat(registry.get(...).something())` an unchecked call as well, so one raw declaration
in `AnthropicProviderFactoryTest` produced seven warnings. The tests never need the type
argument, so they take `LlmRegistry<?>` — except `built.forEach(LlmRegistry::close)`, where a
method reference takes no wildcard.

Two javadoc examples taught readers the same thing — `LlmRegistry registry =
LlmRegistry.builder()` in `LlmRegistry`'s own class comment, and `LlmSnapshot models = ...`
twice — while the README, both manual pages and every example had been moved to `var`. A grep
for the type name finds them; a grep for the word "generic" does not.

#### What the prose still had wrong

- **`sources()`'s javadoc was fixed halfway by D9.** The sentence *"Use it to find the layer to
  store into … :"* kept its colon after the `instanceof` example it introduced was deleted, and
  the paragraph below it now said to use `writableSources()` instead. The reference's own row
  had been corrected properly; only the javadoc was left contradicting itself.
- **`writableSources()` had no CHANGELOG entry**, though the README, the reference and ADR-0060
  all carry it. It is a new public method in the release being prepared, and the CHANGELOG is
  what a consumer reads first. The generic entry beside it was also the only one in its section
  citing no ADR.
- **The tutorial printed output its own command does not produce.** Step 6 shows
  `temperatur (llm.conf: 3)`, but the tutorial runs with
  `-Dexec.args=$HOME/modelrack4j-tutorial/llm.conf`, so the origin is the absolute path — as
  the substitution example four paragraphs later correctly shows. P26 again, found the same
  way: by running it.
- **`run-example.sh` said "the five run-\*.sh scripts" and then listed six**, and its two
  enumerations of the examples that cost nothing still named only `run-atomic.sh` and
  `run-database.sh`. Those two lines are the ones `AGENTS.md` warns about by name from P19,
  and a sixth example walked past them again: they sit at lines 101 and 188, far from anything
  the diff touched.
- **`LlmConfig.toString()`'s javadoc still said it hides only the credential**, while the
  method also redacts `customPropertiesText`. The reference described the new behaviour
  correctly; the javadoc — which is the published API documentation — did not.
- **A handler returning `null` was accepted**, leaving `customProperties()` null on a bundle
  whose type parameter says otherwise, while every `null` from a `ProviderFactory` goes through
  `requireProduced`. `LlmBundle`'s own javadoc claimed *"with a handler registered the object is
  always there"*, which nothing enforced. It is now refused, and the reference's list of things
  to know about the handler says so.
- **`gpt-4o-mini` in the README and the reference**, the only two places using a model the rest
  of the documentation does not — and the README explains its choice of `gpt-5.1` alongside
  `claude-sonnet-5` two sections earlier. Plus a `custom-properties` row inserted between two
  `memory.*` rows, and two lines left at 119 and 143 characters by a reflow.

#### Three error conditions nothing exercised

Asked whether every error condition has a test, and answered by counting rather than by
reading: **57 places in the library sources throw**, and the 112 message assertions in the
suite cover 37 of them outright. Most of the rest are asserted by scenario instead, in
`ConfigSourceTest` — *"the source's id, not a file name, is what a parse error names"*, *"a
file source that cannot read names the file and the reason"*. Three were exercised by nothing
at all, proved by deleting the check and watching all 204 tests still pass:

| | |
|---|---|
| `ConfigSources.requireUsableId` | a `ConfigSource` whose `id()` is null or blank |
| `TextLayer.parse` | a `ConfigSource` whose `text()` returns null |
| `ConfigLoader`'s second `catch` | a resolution that fails for a reason other than an unset variable |

They share a shape: all three are the mistakes of somebody writing a `ConfigSource` of their
own, which is what ADR-0042 opened the interface for. Every fake in this suite implements it
correctly, so nothing reached them. The third needed a probe to reach at all — a circular
substitution still raises `UnresolvedSubstitution` and lands in the *first* catch; what
reaches the second is concatenating a string with an object, which fails as `WrongType`
during `resolve()`.

Each of the three tests was checked the way it was found: with the guard removed it fails,
with the guard in place it passes.

**Mutation testing could not have found these**, which is worth writing down. PIT generates no
mutants on a bare `throw` line, and the mutant on the guard above it — `if (id == null ||
id.isBlank())` negated — is killed by any test at all that passes a valid id, because the
negation then throws for every one of them. A survivor list is a question about the tests, but
it is not this question.

#### What this says about the checks

The one code defect was found by a throwaway probe, not by the suite: 198 tests passed over an
error message that contradicted the page describing it. The eight warnings were found by
running `javac` by hand, because the build prints them and goes on. Neither is a gap a test
would have closed on its own — what closed them was asking the code a question the tests were
not asking, which is the same lesson P27 recorded about reading a mutation report.

---

### P45 — 0.2.0 published

**Status:** Done — on Maven Central 2026-09-07 ·
**Branch:** `release/0.2.0` for the version commit, `docs/0.2.0-is-on-central` for this ·
**Follows:** the checklist in [P36](#p36--housekeeping-a-test-that-raced-its-own-listener-and-the-first-read-of-five-merged-branches)

`io.github.maxtrezzi:modelrack4j-*:0.2.0` is on Central. Seven artifacts, each with its
signature; `modelrack4j-examples` is absent, as it was for `0.1.0`, so `skipPublishing` held.
`maven-metadata.xml` reports `0.2.0` as both `latest` and `release`.

**The `versions:set` trap fired exactly as P36 described it.** The command rewrote
`project.build.outputTimestamp` from `2026-09-02T00:00:00Z` to `2026-09-07T19:32:28Z`, the
second it ran. Put back to `2026-09-07T00:00:00Z` by hand, and the published jars carry
`2026-09-07 00:00` on every entry — checked by unzipping one downloaded from Central, because
that is the only place the answer is permanent. Without the correction every jar would have
embedded a build instant, and no downstream reader could verify a jar against the tag.

**Verified from an empty local repository**, with `-Dmaven.repo.local` pointed at a temporary
directory rather than by emptying `~/.m2`: `dependency:get` on
`modelrack4j-provider-openai:0.2.0` resolved and pulled core as its transitive. The provider
jar carries its `META-INF/services/io.github.maxtrezzi.modelrack4j.spi.ProviderFactory`, so
`ServiceLoader` discovery survives the `<resources>` entry that replaces the default; `NOTICE`
and `LICENSE` are both inside. The core jar contains `BlockReader` and
`CustomPropertiesHandler`, which is what proves it is 0.2.0's code and not a rebuild of
something older.

**Propagation took about ten minutes** from the Publish button to the first `200` on
`repo1.maven.org`. A `404` before that says nothing; the check that says something is the same
URL for `0.1.0`, which answers `200` throughout and shows the request is well formed.

The dependency snippets moved to `0.2.0` only here, after the artifacts existed — six of them,
counted: four in the README including the BOM block, one in the tutorial, one in the
reference. The README's status line and the reference's *On Maven Central* sentence changed
with them, and `AGENTS.md`'s Project state names `0.2.0` as the current release.

---

### P46 — `dev` returns to a snapshot, and the checklist gains its last two steps

**Status:** Done ·
**Branch:** `task/p46-dev-returns-to-a-snapshot` ·
**Raised by:** the owner on 2026-09-07, asking whether `dev` still carried the released version

`dev` was cut from `main` after the release commit, so its eight POMs said `0.2.0` — a
published version. Every `mvn install` from `dev` therefore wrote an unpublished build over the
cached copy of a released artifact, and anything else on the machine depending on
`io.github.maxtrezzi:modelrack4j-core:0.2.0` would have silently received `dev` instead of what
Central serves. Now `0.3.0-SNAPSHOT`, with `[Unreleased]` reopened.

**This is P36's finding, returning after the next release.** P36 caught it after `0.1.0`, wrote
it up, and left a checklist — which ended at the tag. Nothing in it said to put the version
back afterwards, so the list was followed to the end and the defect came back anyway. The fix
that matters is step 7, not the bump: a checklist that stops one step early produces this
exactly once per release.

**The damage this time was nothing, and the reason is worth keeping.** The cached
`modelrack4j-core-0.2.0.jar` was compared with the one downloaded from Central and they are
identical byte for byte, `sha256` `6f2ce0b9…`. `D10` had changed only YAML and Markdown, so the
rebuild produced the same bytes — which it could only do because
`project.build.outputTimestamp` holds the release date rather than a build instant. The
property that P45 had to restore by hand is what made an accidental overwrite harmless here.

`versions:set` rewrote that timestamp for the third time today, to the second it ran. Put back
to `2026-09-07T00:00:00Z`: a snapshot bump is not a release, so the value stays at the last
release's date.

**Which number goes on the snapshot is the weakest part of this, and it is worth saying so
rather than dressing it up.** What the version on `dev` has to be is *not a published one* —
that is the whole defect, and the `-SNAPSHOT` suffix is what fixes it. The number in front of
it is a placeholder for a release that does not exist yet: at this moment `git diff v0.2.0 dev`
touches no `.java` file at all, so nothing has happened that could tell a patch from a minor.

`0.3.0` is a default, not a deduction. P36 chose `0.2.0-SNAPSHOT` on an actual argument —
`[Unreleased]` already carried an entry marked *Breaking*, so the CHANGELOG's own policy made a
minor mandatory. Today `[Unreleased]` says *Nothing yet*, so that argument is unavailable and
reusing its conclusion would be borrowing a reason. The default is a minor because this project
is `0.x` and its CHANGELOG reserves the right to break in one, so a minor is the case that
needs no permission; the one release transition there has been, `0.1.0` to `0.2.0`, was
breaking, which is one data point and not a pattern.

**Nothing rests on the guess.** Step 1 of the release checklist runs `versions:set` with the
real number, decided from what `[Unreleased]` says on the day. If the next release turns out to
be a patch, the release commit writes `0.2.1` and the snapshot's number was never anything a
reader saw.

**The other missing step was the GitHub release itself.** The tag existed and the Releases page
still showed `0.1.0` as the latest, because a tag is not a release. Both are now steps 6 and 7
of P36's list.

---

### P47 — The README shows the library beside what it replaces

**Status:** Done ·
**Branch:** `task/p47-the-readme-shows-what-it-replaces` ·
**Raised by:** the owner on 2026-09-08, reading the README

Three findings, all in the first 350 lines, and all of them the same failure: the page argued
for the library without showing it.

**The `Why` section's only Java block was the code the library replaces.** `AnthropicChatModel
.builder()` sat at line 47 under the words *"which means it is code"*, and the nearest
modelrack4j registry example was line 221 — 174 lines later, in `Quick start`. So the one code
block in the section that makes the case read, to anyone skimming, as this library's own API.
The owner said exactly that: *the LangChain4j example seems to be modelrack's*. The section now
carries a labelled pair — the same five values as a builder call, then as a HOCON block with
three lines of Java under it — and both end on the same `ChatModel`, which is the point the
prose was making without a picture.

**The type parameter was invisible where a reader meets the API.** Four examples built a
registry with `var registry = LlmRegistry.builder()`, so `LlmRegistry<Void>` appeared only at
old lines 287 and 298, as a field and a constructor parameter inside `Do not cache the bundle`,
and at 393 as `<SupportProps>`. A reader therefore met the generic first in a section about a
mistake, and never as the result of `builder()` — for the source break of `0.2.0` (ADR-0059)
that is the wrong order. The first fix wrote the type out at all five sites that assign a
registry. It did not survive the owner's next two readings, for the reasons below, and this
paragraph is kept because the finding was right even though its fix was not.

**The owner's second reading turned that into a different requirement: not `Void`.** Writing
the type out had made every example say `LlmRegistry<Void>`, which shows the syntax and hides
the reason — a reader learns that the class takes a parameter and that its value is the empty
one. `Quick start` step 3 now carries a worked example with a real type beside the `Void` one;
before this branch the only one was at old line 393, in `Values of your own`. The header and
`Why` both say that `Void` is the case with no handler rather than the shape of the API.

**Writing that example found a defect in the obvious version of it.** The first draft declared
`record SupportProps(String promptId, int maxRetries)`, which is what a reader would write, and
it does not work: the configuration key is `prompt-id` and Jackson refuses the block —
*"Unrecognized field \"max-retries\" … (2 known properties: \"maxRetries\", \"promptId\")"*,
surfacing as `ConfigValidationException`, *"llm.SUPPORT: the custom-properties handler rejected
this configuration"*. The README's own `custom-properties` example has used kebab-case keys
since P40 and never showed the class on the other side, so the gap was invisible until the two
were written together. The snippet now carries `@JsonProperty` on both components and says why,
and names `PropertyNamingStrategies.KEBAB_CASE` as the whole-class alternative. Both were run:
the annotated record and the kebab-case mapper each yield
`promptId=support-v3, maxRetries=3`.

**The third reading settled the rule: `var` wherever no handler is registered.** Spelling
`LlmRegistry<Void>` out at five sites had taught the syntax while hiding the reason, and `Void`
is the one value of that parameter a reader never needs to name. A snippet now writes the type
only where a handler makes it mean something: the two `SupportProps` registries say theirs, the
five that register none are `var`. `LlmRegistry<Void>` survives in five places and each earns
it — three sentences that explain what the `var` resolves to, and the `Council` example's field
and constructor parameter, where there is no `var` to use. That last pair is worth its own
clause in the README, because a reader who has just been told to use `var` needs to know why
the next example does not.

**The handler runs for every configuration, and the README never said so.** A block with no
`custom-properties` reaches it as `"{}"`, so a `SupportProps` handler gives such a name a
`SupportProps[promptId=null, maxRetries=0]` rather than skipping it — measured on a file
holding one block with the section and one without. It is in `CustomPropertiesHandler`'s
javadoc, with the reason: a rule like *"an openai block must name a prompt id"* is broken by
exactly the block that omits the section. `Values of your own` now carries it, and points at
`config.name()` and `config.provider()` for a handler that should apply to some names only.

**`custom-properties` was reachable only from the schema table**, at old line 343 of 766, and
the `LlmBundle` table listed five components without `customProperties()`. It is now the fourth
point of `Why`, a clause in the opening pitch, and a sixth row in that table.

**One thing not raised, found while fixing the others:** `Quick start` step 2 opened on a
three-block file carrying descriptions, memory, streaming and moderation. The three required
keys now come first, as the smallest file that works, with that file kept as *"a fuller one"*.

**What was checked, rather than read.** The six Java snippets this touched were compiled against
`target/classes` and the resolved LangChain4j classpath. Both new HOCON blocks were loaded through a real `LlmRegistry`
with a dummy key: the `Why` block gives `temperature=Optional[0.2]` and `timeout=PT1M`, which
is what makes the unquoted `60s` in it more than a guess, and the minimal block gives
`Optional.empty` and the same `PT1M` default. `build/check-docs.py` is clean.

**The register question this raises and does not settle.** `docs/manual/part-1-tutorial.md`
still uses `var` throughout and has the same gap the README had. It was left alone because the
owner asked about the README; if the answer is that the type belongs in both, the tutorial is a
separate pass.

### P48 — `api-key` and `base-url`: what a provider permits and requires

**Status:** Done — target 0.3.0, before [P49](#p49--an-ollama-provider) ·
**Branch:** `task/p48-key-requirement-and-base-url` ·
**Raised by:** the owner on 2026-09-20, settled by
[ADR-0062](../adr/0062-a-provider-declares-its-key-requirements.md)

A block gains an optional `base-url`, `api-key` stops being required for every block, and each
provider declares whether a block may and must set either key. It is the schema half of
reaching a server that is not the vendor's; [P49](#p49--an-ollama-provider) is the first
provider that needs it.

#### What to build

- **`KeyRequirement`** in `io.github.maxtrezzi.modelrack4j.spi`: `FORBIDDEN`, `OPTIONAL`,
  `MANDATORY`, with `permitted()` (not `FORBIDDEN`) and `required()` (only `MANDATORY`).
- **`ProviderFactory.apiKeyRequirement()` and `baseUrlRequirement()`**, both abstract. Their
  Javadoc says why there is no default, pointing at ADR-0062.
- **`LlmConfig`**: `apiKey()` becomes `Optional<String>`, and a new component
  `Optional<String> baseUrl()` is read from `base-url`. Both are read through `BlockReader`, so
  ADR-0056 counts them as known keys; `api-key` moves from `requiredString` to an optional
  read. A present but blank value is refused, as `description` already is.
- **`LlmConfig.toString()`** keeps `apiKey=***` when a key is present and says it is absent when
  it is not. It prints `base-url` with any user-info part replaced by `***`: a URL of the form
  `https://user:secret@host` carries a credential, and ADR-0047's reasoning applies to it.
  `equals` is untouched, so a changed `base-url` is a configuration change and reloads the
  bundle.
- **`SnapshotLoader.validateCapabilities`** applies both requirements before
  `factory.validate(config)`, with two messages parameterised by the key:

  ```
  llm.LOCAL sets api-key, but provider 'ollama' does not use one. Remove api-key from this block.
  llm.LOCAL has no base-url, but provider 'ollama' requires one. Set base-url in this block.
  ```

  A factory that returns `null` from either method is refused in the words the `null`
  `tokenEstimation()` case already uses.
- **The four factories** declare `openai` `OPTIONAL`/`OPTIONAL` and `anthropic`, `gemini`,
  `glm` `MANDATORY`/`OPTIONAL` (api-key/base-url). Each passes `base-url` to **every** builder
  it calls for the block — chat, streaming, `OpenAiModerationModel`,
  `AnthropicTokenCountEstimator`, `GoogleAiGeminiTokenCountEstimator` — and `openai` passes the
  key only when present. For a `MANDATORY` provider core has already checked the key, so
  `orElseThrow()` in the factory cannot fire; say so where it is written.
- **`OpenAiProviderFactory.validate()`** gains the one rule core cannot see:

  ```
  llm.X has neither api-key nor base-url. Provider 'openai' calls api.openai.com when base-url
  is absent, and that endpoint requires a key. Set api-key, or set base-url to a server that
  does not need one.
  ```

- **`FakeProviderFactory`** in core test scope takes both requirements as parameters, so core
  tests reach all three values without a real provider.

#### What not to do

- **Do not give either method a default.** ADR-0062 records why: the change breaks every
  implementer anyway, and a default of `MANDATORY` would refuse every block of a keyless
  provider that forgot to override it.
- **Do not check a missing key in a provider's `validate()`.** Core owns the rule and the
  message (ADR-0048). The `openai` rule is the exception because it depends on `base-url`.
- **Do not pass `base-url` to the chat model alone.** A block behind a proxy would send its
  moderation or its remote token count to the vendor's own address.
- **Do not list the known keys by hand.** They come from what `BlockReader` was asked for.

#### Tests worth naming

For each key and each of the three values, a block with the key and one without: six cases per
key, twelve in all, with `FakeProviderFactory`, asserting the two messages name the block, the
provider and the key. A `null` requirement is refused. A blank `base-url` is refused, and
`base-url` is not reported as unknown. A change to `base-url` alone names that bundle in
`ReloadChange.updated()`. `toString()` shows neither the key nor a URL's user-info. For
`openai`: no key and no `base-url` is refused with its own message, and no key with a
`base-url` builds. For each factory, a `base-url` pointing at a closed local port makes the
first call fail to connect instead of reaching the vendor — `ZhipuAiKeyHandlingTest` already
builds a client that way. The 6 direct `new LlmConfig(…)` calls in 5 test files change with
the record.

#### Documentation and guidance

- **The reference** gains `base-url`, and its `api-key` entry says the requirement now depends
  on the provider, with a table. A section says how to reach a local server — LocalAI,
  llama.cpp, vLLM, LM Studio — through `provider = openai`, and that no placeholder key is
  needed. User-facing prose, under ADR-0039.
- **The README** and **the tutorial** name `api-key` too: read both for a sentence that says it
  is always required.
- **The CHANGELOG**, under *Changed*: the source break with its migration, and the binary break
  for a factory compiled against `0.2.0` — `AbstractMethodError` or `NoSuchMethodError` at run
  time — which a reader of a source break does not expect. Under *Added*: `base-url`.
- **`AGENTS.md`**: the paragraph on capabilities says a factory reports two things and "three of
  the four are empty and GLM's is not". After this item a factory reports four things and
  `openai`'s `validate()` is not empty either.

#### What was done, and what was found

Built as specified above; the points below are where the result differs from the plan or adds
to it.

- **The 11 builders were read again with `javap` on 2026-09-22** before any code was written:
  every one of them has `baseUrl(String)`, Gemini's on `GoogleAiGeminiChatModelBaseBuilder` as
  ADR-0062 says. `base-url` is passed with `ifPresent`, never as `null`, so an absent value
  leaves each client's own default untouched.
- **"A closed local port" was not enough for the provider tests, so they do not use one.** A
  call to a closed port fails, and so does a call that ignored `base-url` and went to the
  vendor with a dummy key, offline or not, so a failure proves nothing about where the request
  went. Each provider module has a test-scope `CountingPort`, a loopback listener that accepts,
  counts and closes each connection; a model reached the configured address only if the count
  went up. Probed by deleting the `baseUrl` line from `AnthropicProviderFactory`'s estimator:
  the test failed with `the token count estimator did not connect to http://127.0.0.1:…`. The
  class is copied into the four modules because no provider depends on a core test-jar, and
  one does not seem worth creating for thirty lines.
- **The OpenAI client sends no `Authorization` header without a key — measured, not read.**
  `noKeyMeansNoAuthorizationHeader` reads the request's headers off a loopback socket: `POST
  /v1/chat/completions` and no `authorization:`. That is the fact ADR-0062's "the only thing
  that demands a key is this library" rests on.
- **The binary break is `AbstractMethodError`, and it is the only one a user meets.**
  `modelrack4j-provider-openai:0.2.0` from Central, on a classpath with this branch's core,
  fails `build()` at once with `AbstractMethodError: … OpenAiProviderFactory.apiKeyRequirement()
  … is abstract`. The `NoSuchMethodError` on `config.apiKey()` that ADR-0062 also names is real
  but unreachable through the registry, because the first error fires before any `create…`
  call; the CHANGELOG names only the one that was measured. **Corrected in P49:** as first
  committed, that error escaped a reload and ended the watcher thread; core now translates it
  — see P49's findings.
- **`FakeProviderFactory` takes both requirements through its constructor**, as planned, but
  core's fakes are found by `ServiceLoader` and need a no-argument constructor, so each
  combination is still a class: `fake-keyless` (`FORBIDDEN`/`MANDATORY`),
  `fake-fixed-address` (`MANDATORY`/`FORBIDDEN`, a shape no real provider has, there to reach
  the two values the others leave out) and `fake-null-requirement`. With `fake-local`
  (`OPTIONAL`/`OPTIONAL`) that is every value of both keys; the twelve cases are one
  `@CsvSource`, each asserting the whole message from `llm.LOCAL` on.
- **The null-requirement test covers `api-key` only**, because the check reads `api-key` first
  and one helper serves both keys.
- **A stale sentence the plan did not list.** The reference said `${?VAR}` on a credential
  "defers the failure to the first request". With `api-key` optional it now does one of two
  other things — a refusal at load on a provider that requires a key, or on `openai` with a
  `base-url` a block that sends no key — and the paragraph says so. README's layering example
  also claimed a block was "pointing at a local gateway" while setting no address, which was
  untrue until `base-url` existed; it now sets one.
- **The tutorial needed no change.** Read for a sentence saying `api-key` is always required:
  there is none, and every step it walks through uses `${VAR}`, which stays mandatory.
- **Tests: 254 → 294 offline**, all passing — core 207 → 233, OpenAI 7 → 12, Anthropic 9 → 12,
  Gemini 9 → 12, GLM 22 → 25. `mvn -Pintegration verify` was run at the end of P49, over
  both items — see there.

### P49 — An Ollama provider

**Status:** Done — target 0.3.0 ·
**Branch:** `task/p49-ollama-provider`, branched from P48's branch at the owner's request, so
that a correction to P48 found while doing this lands here rather than on a branch of its own ·
**Raised by:** the owner on 2026-09-20, settled by
[ADR-0062](../adr/0062-a-provider-declares-its-key-requirements.md)

A fifth provider module, and the first whose block takes no credential and needs an address.
It is also the first that can be tested against a live model at no cost.

#### What to build

- **`modelrack4j-provider-ollama`** on `dev.langchain4j:langchain4j-ollama`, which the main BOM
  manages at `${langchain4j.stable.version}`: no `<version>` in the module POM (ADR-0018), and no
  second BOM import.
- **`OllamaProviderFactory`**, provider id `ollama`: `apiKeyRequirement()` `FORBIDDEN`,
  `baseUrlRequirement()` `MANDATORY`, `TokenEstimation.ABSENT`, `supportsModeration()`
  `false`, and an empty `validate()`. Read from `langchain4j-ollama` `1.20.0` on 2026-09-21:
  no estimator and no moderation model in any class, and `OllamaClient` refuses a blank
  `baseUrl`, so there is no default address. The chat and streaming builders take `baseUrl`,
  `modelName`, `temperature`, `logRequests`, `logResponses` and a single `timeout(Duration)`,
  which the schema's `timeout` maps onto directly (ADR-0030).
- **Wiring**: the `META-INF/services` entry, the module in the parent POM's `<modules>`, the
  artifact in `modelrack4j-bom`, and a dependency from `modelrack4j-examples`.
- **The dependency check M0 and P34 ran.** What does `langchain4j-ollama` bring, and does
  `DependencyConvergence` stay green? Record the answer here, not only the build result.
- **`OllamaProviderIT`**, under `-Pintegration`, enabled by `OLLAMA_BASE_URL` the way the others
  are enabled by their key (`@EnabledIfEnvironmentVariable`). It needs a running server and a
  pulled model rather than money; its Javadoc names both.
- **One example** with a development layer on Ollama over a production layer on OpenAI, one
  file apart. It is what layering is for, and no provider could show it before this one.

#### What not to do

- **Do not make Ollama the default of the examples or the tutorial.** Installing a local
  inference server is a longer path to a first run than exporting a key, and P18 worked to
  shorten that path.
- **Do not add a module for LocalAI**, llama.cpp, vLLM or LM Studio. ADR-0062 records why:
  `langchain4j-local-ai` wraps the OpenAI client and is on the beta line, so `provider = openai`
  with a `base-url` is the same thing without the cost.
- **Do not add the PIT plugin to the new module** (ADR-0041).

#### Documentation and guidance

Every table that names GLM for what it lacks names Ollama too, because the two have the same
capabilities. Read on 2026-09-21: the capability matrix, in the README and in the reference;
the token-window table that says *not at all* for GLM, in both; and two rows of the reference's
troubleshooting table, for `ships no moderation model` ("Anthropic, Gemini or GLM") and for
`no token count estimator` ("`token-window` on GLM"). The reference's table of provider modules
gains a row. `AGENTS.md` says "Seven Maven modules, four providers" and lists the provider
modules by name: after this item it is eight and five.

#### What was done, and what was found

- **The builders, read on 2026-09-22 with `javap`**, match what this entry said: `baseUrl`,
  `modelName`, `temperature`, `logRequests`, `logResponses` and a single `timeout`, on
  `OllamaBaseChatModel.Builder`; no `apiKey` method anywhere; `OllamaClient` calls
  `ensureNotBlank(baseUrl, "baseUrl")`; and no `localhost` or `11434` string in the jar.
- **The dependency check.** Core's runtime closure is 9 artifacts; the Ollama module's is 12.
  The three it adds are `langchain4j-ollama` (124 KB), `langchain4j-http-client` (42 KB) and
  `langchain4j-http-client-jdk` (19 KB, runtime scope), and the two HTTP client jars are
  already in the OpenAI module's closure. `jackson-annotations` shows under
  `langchain4j-ollama` in the tree, but core already has it through `jackson-databind`.
  `DependencyConvergence` passes with no exclusion and no new pin.
- **`OllamaProviderIT` skips without `OLLAMA_BASE_URL`**, which was checked; its live run is
  recorded at the end of this entry. The eleven offline tests cover the rest, including a
  `CountingPort` test that both models reach the configured address.
- **The example is `LocalDevelopment`, run by `./run-local.sh`, and it is free.** It rests on
  one property that had no test: a higher layer's `api-key = null` over a lower layer's
  `${OPENAI_API_KEY}` with the variable unset. It loads, and the key is absent, because the
  null replaces the substitution before resolution runs. `LayeredResolutionTest` now pins it.
  Run from `/tmp` through the launcher with no server: step 1 prints the Ollama bundle and a
  `ConnectException` with the hint, step 2 builds the OpenAI bundle with the key from `.env`,
  and without the key step 2 prints the unresolved-substitution message instead.
- **A failed connection is not a `LangChain4jException`, on Ollama or on OpenAI.** Probed with
  both clients against `127.0.0.1:1`: each throws a plain `RuntimeException` whose cause is
  `java.net.ConnectException`. The reference said that catching `LangChain4jException` makes
  error handling survive any provider swap, and that "all four providers throw beneath it";
  that was measured in P6 on errors a server answered with, never on a server that could not
  be reached. With a server of your own, not running is the first error a user meets, so the
  paragraph now says which errors the claim covers and names the other one. GLM and Gemini
  were not probed.
- **Stale counts outside the list above**, all fixed: `docs/manual/README.md` said "two of the
  five are free" while there were six examples and three free ones; the reference's list of
  launcher scripts left out `run-properties.sh`; `DatabaseSource` spoke of "the four other
  examples"; and each `run-*.sh` said "the other five". `AGENTS.md`'s command block also
  omitted `properties`.
- **CI's offline job now blanks `OLLAMA_BASE_URL`** beside the four keys, so a test that
  started depending on a server would fail there.
- **A code review of P48 and P49 together found that P48 let a factory built for `0.2.0`
  stop hot reload in silence**, and it was fixed here, on this branch, as the owner asked for
  corrections to P48. The two requirement methods have no default, so such a factory throws
  `AbstractMethodError` from `validateCapabilities`, and both `LlmRegistry.reload()` and the
  watcher loop catch only `RuntimeException`. Measured with the `0.2.0` OpenAI provider from
  Central, added by a reload to a registry that had started with an empty configuration:
  `reload()` threw the raw error, `onReloadFailure` was called 0 times, and with `watch(true)`
  the `modelrack4j-config-watcher` thread died, so no later edit was ever applied.
  `SnapshotLoader.requirementOf` now turns it into a `ConfigValidationException` naming the
  provider; the same probe then gives a rejected reload, one listener call per attempt and a
  watcher that is still alive. `FakeOutdatedProviderFactory` throws the error itself, since a
  class missing the methods cannot be compiled here, and `anOutdatedFactoryIsARejectedReload`
  pins the path. Translating was preferred to checking every factory at `build()`, which would
  let an outdated provider that no block uses stop the application from starting.
- **The same review's smaller points, also fixed:** the four `orElseThrow()` calls in the
  factories now carry a message for a caller that bypasses the registry, and the loopback
  listeners in the provider tests bind `127.0.0.1` by name, because `getLoopbackAddress()` is
  `::1` under `-Djava.net.preferIPv6Addresses=true` while the URLs said `127.0.0.1` (checked;
  the OpenAI and Ollama tests pass with that flag). Two points were left as they are: `LlmConfig`
  now has `apiKey` and `baseUrl` as adjacent `Optional<String>` components, so a caller of the
  public constructor can swap them and still compile, which changing would mean changing the
  API; and `CountingPort` stays copied into five modules rather than moving to a test-jar.
- **PIT on core, 2026-09-22, over P48, P49 and the review fixes.** The report was checked to
  contain `KeyRequirement` and `SnapshotLoader` before it was read (P31). First run: 296
  mutants, 283 killed, 1 timed out, 11 survived, 1 uncovered; 3 min 48 s. Seven are the set
  P41 accounted for and nothing new joined them — the five redundant `record(path)` calls in
  `BlockReader`, the equivalent `Optional.empty()` in `LlmRegistry.reload`, the uncovered
  cleanup in `WritableFileConfigSource.stage`, and the timeout on `Builder.chooseNotifier`.
  **The five new survivors were all in `LlmConfig.withoutUserInfo`**, P48's redaction of a
  URL's user-info, whose tests had covered the ordinary shapes and no boundary:

  | Line | Mutant | Answer |
  |---|---|---|
  | 201 | `scheme < 0` → `<= 0` | killable: `://user:pw@host` |
  | 205 | `found >= 0` → `> 0` | killable: `/v1/a@b`, no scheme and a path from index 0 |
  | 205 | `found < end` → `<= end` | **equivalent**: two different delimiters never share an index. Checked by making the edit by hand — the suite passes |
  | 209 | `end - 1` → `end + 1` | killable, and the one that mattered: `http://host/@x` treated an `@` just after the authority as user-info |
  | 210 | `at < start` → `<= start` | killable: `http://@host`, empty user-info, which is still replaced |

  Four cases were added to `LlmConfigTest`, and a second run gave 296 mutants, 287 killed,
  1 timed out, 7 survived, 1 uncovered: the known seven and the equivalent one above.
- **A second review, over the whole branch, found two more and fixed both.**
  - **Any `LinkageError` from a factory took the same path as the `AbstractMethodError`
    above**, and that predates this branch: a provider jar built against another LangChain4j
    throws `NoSuchMethodError` or `NoClassDefFoundError` from `createChatModel`, and a reload
    that met one ended the watcher thread the same way. `buildBundleReportingLinkage` now
    wraps the whole build, and `aMismatchedProviderIsARejectedReload` pins it with a factory
    that throws `NoSuchMethodError`. The catch is `LinkageError`, never `Error`.
  - **`withoutUserInfo` could print part of a password.** It ended the authority at the first
    `/`, `?` or `#`, as the URL rules say, so `https://user:pa/ss@host` — a password written
    unencoded — was left as it was. It now replaces everything between the scheme and the last
    `@` of the whole text. An `@` in a path or query now hides the host too, which reverses two
    cases the PIT pass above had pinned as unchanged (`http://host/@x`, `/v1/a@b`); that is
    the trade the record already makes for `custom-properties`. The method is three lines,
    and a targeted PIT run over `LlmConfig` and `SnapshotLoader` killed all 105 mutants.
- **PIT on core again, 2026-09-22, over the whole branch after the second review** — AMD
  Ryzen 7 7840HS, Temurin 25. The report was checked to contain `KeyRequirement`,
  `SnapshotLoader` and `LlmConfig` before it was read. 291 mutants, 284 killed, 1 timed out,
  6 survived, 1 uncovered; line coverage 748/780; 3 min 42 s. Every one of the eight is in the
  set P41 accounted for: the five redundant `record(path)` calls in `BlockReader`, the
  equivalent `Optional.empty()` in `LlmRegistry.reload`, the timeout on
  `Builder.chooseNotifier` and the uncovered cleanup in `WritableFileConfigSource.stage`. The
  equivalent mutant in `withoutUserInfo` is gone with the code it was in, and nothing new
  survives in the three-line version.
- **Tests: 294 → 316 offline**, all passing — core 233 → 243, and 11 in the new module.
- **A documentation review, at the owner's request, made local models visible where a reader
  starts.** Before it, Ollama and the OpenAI-compatible route were described only in the
  Providers sections, halfway down the README and the reference; the tutorial required a paid
  key; and no example but `LocalDevelopment` touched either. Now the README's opening shows a
  local block and names both routes; the tutorial has *A model on your own machine instead*,
  with both forms and the three ways its steps then differ, and step 8 ends with a
  `local.conf` that switches `SL` to Ollama; the reference's section is titled for local models
  and OpenAI-compatible servers, and its contents table says so. A new
  `modelrack4j-examples/src/main/resources/local-models.conf` gives ConsoleChat and
  ThreeModelCouncil one block per route on the same server, and `build/run-example.sh` no
  longer demands the two provider keys when a script is given a file of the caller's own.
  Both scripts were run that way with no key in the environment and `.env` moved aside: both
  blocks answered, streaming included. The review also found the same stale sentence in three
  places — README, tutorial step 2 and `examples.conf` — saying that `${?VAR}` on a key fails
  "at the first request, as an authentication error". Since P48 the block is refused at load
  for a missing `api-key`; all three now say that. Machine-specific notes about where Ollama
  runs were taken out of `AGENTS.md` at the owner's request.
- **A second documentation pass, for consistency across the documents, found eight things.**
  The README and the reference on `dev` described `base-url`, the Ollama provider and optional
  keys while their status lines and dependency snippets said `0.2.0`, which has none of them.
  GitHub shows `dev` (ADR-0061), so a reader would try them against `0.2.0` and meet an
  unknown-key error. Both status lines now say the page is ahead of the release and point at
  `main`; step 4 of P36's release checklist, which already rewrites those two lines, removes the
  note with them. The README's list of launcher scripts left out `run-local.sh`; its layering
  example still showed a fake key and a "local gateway" on Anthropic, while the tutorial and
  `LocalDevelopment` told the same story with Ollama and `api-key = null`, so it now does too;
  its Quick start did not say which artifact a provider needs. Its Providers section still said
  that catching `LangChain4jException` covers a swap, which the reference had already
  corrected for an unreachable server. The two ways to reach a local model were two separate
  paragraphs in the README and a sentence that sent every local server to `provider = openai`
  in the reference; both now open with the same two-row table and say to prefer
  `provider = ollama` for Ollama. The reason was measured against Ollama `0.17.5` through
  `provider = openai`: with moderation enabled the block loads and the first moderation request
  fails with `ModelNotFoundException` (404), and `token-window` is refused by the tokenizer
  message rather than by one about Ollama. The manual's index now says the tutorial can be
  followed with no request at all.
- **`mvn -Pintegration verify`, 2026-09-22, at `c28d54a`: green.** One live request each
  through OpenAI, Anthropic, Gemini and GLM, all passing — so the four configured `model-name`
  values still exist upstream (P6), and the four keyed providers still reach their vendor with
  `base-url` absent and `api-key` read through `Optional`. `OllamaProviderIT` was skipped, as
  expected with no `OLLAMA_BASE_URL`. 49 s for the whole reactor.
- **`OllamaProviderIT` against a live server, 2026-09-22: green.** Ollama `0.17.5` on CPU, with
  `OLLAMA_MODEL=tinyllama`, because that server had not pulled `llama3.2`; 14.7 s for the one
  request. `./run-local.sh` with the same model got a real answer in step 1. Run with the
  default `llama3.2`, it printed Ollama's own `{"error":"model 'llama3.2' not found"}` and the
  hint, which is the failure the IT's Javadoc describes for a model that was never pulled.

- **A third documentation pass, 2026-09-22, read every claim against the code.** Six fixes.
  The tutorial's step 8 ended with a paragraph directly above a `---`, which Markdown renders as
  a second-level heading, so the paragraph showed as a title. The reference said "all four
  providers" were called live in P6, true of P6 and misleading next to a five-row table; it now
  says the four hosted ones. Its reason for a three-valued `tokenEstimation()` still said a
  boolean "would return true almost everywhere", which two providers out of five now
  contradict; the argument is now the one that holds — among the three that estimate, what
  differs is the cost. The README and the CHANGELOG said an OpenAI-compatible server needs no
  key, which is true of Ollama and not of a vLLM started with `--api-key`; both now say "unless
  the server checks one". The CHANGELOG gained a Fixed entry for the `LinkageError` translation,
  a user-visible change — a watcher that used to stop now reports a rejected reload — which it
  had not mentioned. `LocalDevelopment`'s Javadoc named `ConsoleChat` alone as a user of
  `local-models.conf`, which `ThreeModelCouncil` takes too.

### P50 — The pre-release check of 0.3.0

**Status:** Done — green; no defect, nothing changed in the code ·
**Branch:** `task/p50-pre-release-check-0.3.0` ·
**Raised by:** the owner on 2026-10-04, as the check before 0.3.0 is released

P48 and P49 were checked on their own branch on 2026-09-22 — two reviews, two PIT runs, a live
run per provider, three documentation passes. This item re-runs what can change without a
commit on `dev`: the build of the merged tree, and the live calls, because a model identifier
rots upstream (P6). Measured at `8fd4089`, on an AMD Ryzen 7 7840HS, Temurin 25, Pop!_OS 24.04.

| | |
|---|---|
| `mvn clean install` | green, 9 modules — 243 core tests and 72 provider unit tests (OpenAI 12, Anthropic 12, Gemini 12, GLM 25, Ollama 11) |
| `mvn -Pintegration verify` | green, one live IT per provider and none skipped: OpenAI, Anthropic, Gemini, GLM, and Ollama `0.17.5` with `OLLAMA_MODEL=tinyllama`. The four configured hosted `model-name` values still exist upstream |
| `build/check-docs.py` | clean, 62 ADRs and 77 tracked markdown files |

**Why the review and PIT were not repeated.** Between `c28d54a`, where P49's live run was taken,
and `8fd4089` on `dev`, 13 files changed and none is in a library module: the README, the
manual, the CHANGELOG, `AGENTS.md`, `docs/tasks/`, `build/run-example.sh` and the examples
module, which is not published.

**Javadoc prints 12 warnings, and none is new in 0.3.0.** Seven in core — no main description
on `ReloadFailure`, `ReloadChange` and two in `MemoryConfig`, no comment on two
`StaleLayerException` fields and one in `UnknownConfigurationException` — and one per provider
for the implicit default constructor. The five core classes are unchanged since `v0.2.0`, and
the four older factories had no explicit constructor then either; `OllamaProviderFactory`
follows their pattern. Left as they are; they do not fail the build.

**LangChain4j `1.21.0` is on Central since 2026-10-02, and 0.3.0 cannot take it yet.** The
community train, which the GLM module needs, is still at `1.20.0-beta30` (2026-09-04), and the
parent POM requires the two BOMs to move together (ADR-0018, ADR-0022). So 0.3.0 ships on
`1.20.0` unless the owner chooses to wait for the community release; the bump then needs
P34's re-measurement of core's dependencies and the `jspecify` pin re-checked.

### P51 — 0.3.0 published

**Status:** Done — on Maven Central 2026-10-04 ·
**Branch:** `docs/0.3.0-on-central` ·
**Raised by:** the owner on 2026-10-04, after [P50](#p50--the-pre-release-check-of-030)

The version commit landed on `dev` as `a23f455` (#72), and the release pull request squashed it
onto `main` as `383a83d` (#73) with the five checks green on both the push and the pull request.
`mvn -Prelease clean deploy` from `main` uploaded deployment
`a57798d0-36a5-4702-884e-a4823e0ddcae`, which reached `VALIDATED`; the owner pressed Publish.

**What was verified against Central rather than assumed:**

- the POM and its `.asc` for all eight published modules — parent, BOM, core and five
  providers — answer `200` on `repo1.maven.org`, and `modelrack4j-examples` answers `404`;
- `modelrack4j-provider-ollama` and `modelrack4j-provider-glm` resolve with `dependency:get`
  into an empty local repository, bringing core and LangChain4j `1.20.0`;
- the Ollama jar downloaded from Central carries its `META-INF/services` entry, and every entry
  in it is dated `2026-10-04 00:00` — `versions:set` had written `2026-10-04T20:01:37Z`;
- its signature, downloaded from Central, is good for the key below. Before the upload, all 26
  signatures in the bundle verified with `gpg --verify`;
- the core, OpenAI and Ollama jars that `mvn install` on `release/0.3.0` left in `~/.m2` are
  identical byte for byte to the ones Central serves, so the build reproduces.

**The signing key changed.** `0.1.0` and `0.2.0` were signed with
`B9602C495E92406FF5DF24A9336FF7186A35E877`, whose passphrase is lost. `0.3.0` is signed with
`EB71EAD0CD7AEE667D093D309EC2E218A2086E72`, created 2026-09-28 and already on
`keyserver.ubuntu.com` and `keys.openpgp.org`, which is all Central checks. The new key could
not be certified by the old one, for the same reason. With two secret keys in the keyring,
`maven-gpg-plugin` signs with the first unless the release passes `-Dgpg.keyname`. Whether to
revoke the old key is left to the owner; the signatures of the two earlier releases verify
either way.

**`-B` makes signing impossible.** In batch mode `maven-gpg-plugin` passes
`--pinentry-mode error` to gpg, so no dialog opens and the build fails with `No pinentry`. The
signing step runs without `-B`. `AGENTS.md` now says both of these next to the passphrase.

**`build/check-release-bundle.sh` reported signatures as missing that were present.** Its loop
ran `echo "$entries" | grep -qxF` under `set -o pipefail`: `grep -q` exits at the first match,
the `echo` then dies of `SIGPIPE`, and the pipeline fails. Measured on the 0.3.0 bundle, 156
entries: the old script failed 5 runs in 30, while `gpg --verify` found all 26 signatures
present and good. It now reads a here-string, and failed 0 runs in 30; with one `.asc` deleted
from a copy of the bundle, it still names that artifact and fails.

**Documentation moved after the publish:** the six dependency snippets — four in the README
including the BOM block, one in the tutorial, one in the reference — the README's status line,
the reference's current release, and `AGENTS.md`'s Project state. The two "ahead of the
release" notes P49 added to the README and the reference are gone, since `dev` and the release
are the same tree. `AGENTS.md`'s paragraph on `main`'s frozen documentation said `main`'s
`CONTRIBUTING.md` still told a contributor to branch from `main`; `0.3.0` carried `dev`'s copy
across, as ADR-0061 intended, and the paragraph now says so in the past tense.

**After the documentation, the last three steps of the checklist.** The annotated tag `v0.3.0`
on `main` at `383a83d`, created after the publish. The GitHub release from that tag, marked
latest, whose notes name both keys and say to add the new one. And `dev` on `0.4.0-SNAPSHOT`
with `[Unreleased]` reopened, on `release/dev-to-0.4.0-snapshot`: `versions:set` wrote
`2026-10-04T20:52:54Z` into `project.build.outputTimestamp` once more, and it is back at
`2026-10-04T00:00:00Z`. `0.4.0` is a placeholder, as P46 said of `0.3.0`; the release commit
sets the real number.

### P52 — `rapidWritesCollapseIntoOneReload` fails on CI about one run in fourteen

**Status:** Done — this test now has a 1 s debounce of its own; the assertion is unchanged ·
**Branch:** `task/p52-rapid-writes-test-flakes` ·
**Raised by:** the owner on 2026-10-04, after the test failed on #75, the snapshot bump that
followed 0.3.0, and a re-run of the job passed

**Every failed CI run in the repository's history is this one test.** 136 runs of `build`
between 2026-08-20 and 2026-10-04; ten had a failed first attempt, and in all ten the failure is
`ReloadTest.rapidWritesCollapseIntoOneReload`, counting 2 reloads (seven times) or 3 (three
times) where it expects 1. It fails on JDK 17, 21 and 25 and in the offline job alike. Six of
the ten were re-run to green and now show as successes; none was recorded anywhere until now.
Read from the GitHub API's per-attempt job logs, since `gh run view --log-failed` shows only the
latest attempt.

**The library does what it promises; the test asserts more than that.** `ConfigWatcher`'s
debounce is trailing-edge, and `markPending()` stamps the moment the watcher *consumes* an event,
not the moment of the write. A pause of more than the debounce anywhere between two of the five
writes — the test thread descheduled, the JDK's inotify reader thread late — is a real quiet
period, and the reload that follows it is correct behaviour. `ReloadTest` uses a 60 ms debounce,
so a 60 ms stall on a shared runner is enough.

**P9 saw this once and the fix did not hold.** `b60fdaf` (2026-08-26) cut the iteration count of
`snapshotIsInternallyConsistent`, whose comment says its CPU load "made a neighbouring
debounce-timing test flaky". Eight of the ten failures came after it.

**Not reproduced on this machine.** Ten runs of the single test idle, and fifteen pinned to two
cores shared with six busy loops (AMD Ryzen 7 7840HS, Temurin 25, Pop!_OS 24.04): all passed.
CPU load alone does not make the stall; on the runner it may come from the VM or from GC.

**Ways to fix it, for the owner to choose:**

1. **Give this test its own, much longer debounce** — 1 s instead of 60 ms. The assertion stays
   exact; a failure then needs a stall of a second, which none of the ten failures measured
   came close to (the slowest failing run took 0.894 s *in total*). Costs about a second of
   suite time. Recommended.
2. **Assert what scheduling cannot break**: at least one reload, at most five, and the last
   model is `v5`. It never flakes, but it no longer tests the debounce at all — a debounce
   that did nothing would pass it.
3. **Keep the assertion and re-run on failure** (Surefire's `rerunFailingTestsCount`). Hides the
   next real regression in the same place.

**The owner chose 1.** `ReloadTest` gains `BURST_DEBOUNCE` (1 s) and a `watch(Duration, Path...)`
overload; `rapidWritesCollapseIntoOneReload` is the only caller, and every other test keeps 60 ms.
The assertion is still exactly one reload. A throwaway probe that slept 1.2 s after the third of
the five writes made the test fail with 2 reloads, so it still detects a burst the debounce did
not collapse. `ReloadTest` takes 7.7 s instead of 6.6 s on this machine, and core's 243 tests
pass. Whether the fix holds on CI can only be seen over the next runs, since the failure was
never reproduced here.

### P53 — The README's opening sentence leaves out Gemini

**Status:** Done — the sentence names all five providers ·
**Branch:** `task/p53-readme-opening-names-gemini` ·
**Raised by:** the owner on 2026-10-04, after 0.3.0 was published

The README's first sentence, on `dev` at `d3c5118`, says the library builds bundles "for OpenAI,
Anthropic, GLM, a local Ollama, or any OpenAI-compatible server". Gemini is not in it. P49
(`8fd4089`) wrote that list; before it, the sentence named no provider. At line 27, still before
the first section heading, the paragraph that opens with "Hosted and local models, side by
side" names all five, so the page contradicts itself on its first screen. The four names match the four blocks of the
example directly under the sentence — `SL` on Anthropic, `CR` on OpenAI, `GL` on GLM, `LOCAL`
on Ollama — and that example has no Gemini block.

**What to do:** name Gemini in that sentence. A `git grep` of the tracked Markdown outside
`CHANGELOG.md`, `docs/tasks/` and `docs/adr/`, run on 2026-10-04 for `OpenAI, Anthropic, GLM`
and for `four providers`, finds this line and one sentence in `AGENTS.md` that quotes a
miscount as its example. That search finds only these two wordings, so read the opening of each
manual page as well before calling the item done.

**Not on `main`.** `main`'s README is frozen at the `0.3.0` release (ADR-0061, and `AGENTS.md`
on `main`'s documentation); the correction reaches it with the next release.

**What was done.** The sentence now reads "for OpenAI, Anthropic, Gemini, GLM, a local Ollama, or
any OpenAI-compatible server", in the order of the paragraph at line 27. The opening of each
manual page was read as well: `docs/manual/README.md`, `part-1-tutorial.md` and
`part-2-reference.md` name no list of providers there. A wider `grep -i` over the README, the
three manual pages and `CONTRIBUTING.md`, for a provider count and for `OpenAI, Anthropic`,
finds the corrected line, the paragraph at line 27, and three sentences that say *five*:
`part-1-tutorial.md:327`, `part-2-reference.md:1212` and `CONTRIBUTING.md:41`. No `CHANGELOG.md`
entry: the change is to the README's wording, and the released artifacts are unchanged.

### P54 — LangChain4j 1.22.0

**Status:** Done 2026-10-26 — target 0.4.0 · **Branch:** `task/p54-langchain4j-1.22.0` · no ADR ·
**Raised by:** the owner on 2026-10-26, once the community train had caught up

[P50](#p50--the-pre-release-check-of-030) left 0.3.0 on `1.20.0` because the community BOM,
which the GLM module needs, had not reached `1.21.0`. It has now passed it. Read on Maven
Central on 2026-10-26: `langchain4j-bom` has `1.22.0` as `release` (metadata last updated
2026-10-07), `langchain4j-community-bom` has `1.22.0-beta32` (2026-10-10), and
`langchain4j-community-zhipu-ai` `1.22.0-beta32` depends on `langchain4j-core` `1.22.0`. The two
lines are aligned again. Skip `1.21.0`: nothing in this version needs a stop there.

#### What to do

The work of [P34](#p34--langchain4j-1200-and-the-jar-the-aggregate-started-bringing), with the
list P50 left:

- **Both BOMs together** (ADR-0018, ADR-0022): `langchain4j.version` `1.22.0` and
  `langchain4j.community.version` `1.22.0-beta32` in the parent POM.
- **Re-measure core's `compile` scope**, as M0 and P34 did, and record the list here. An
  upstream dependency arrived silently at `1.20.0`; check whether one arrived again.
- **Re-check the `jspecify` pin.** P34 needed it to keep `DependencyConvergence` green, and its
  comment in the parent POM names the versions on both sides. Update the comment or remove the
  pin, whichever the new tree requires.
- **Re-read the capability matrix from the jars, with `javap`.** The reference says it is
  *"read out of the LangChain4j 1.20.0 artifacts"*; it is only true again once someone does it.
- **Re-read the builders the five factories call** — 13 of them, chat, streaming, moderation
  and the two remote estimators — for `baseUrl`, `timeout` and anything renamed or deprecated.
  ADR-0062 passes `base-url` to every builder that talks to a server.
- **Run `mvn -Pintegration verify`.** Model identifiers rot (P6), and a minor bump is when an
  enum moves. It costs money; state the run in the entry.

#### Documentation

`1.20.0` appears outside `docs/tasks/`, `docs/adr/` and the CHANGELOG in these places, found
with `git grep` on 2026-10-26: `README.md` lines 218, 468 and 745,
`docs/manual/part-2-reference.md` lines 212, 1084 and 1405, `examples.conf` line 9, and two
sentences in `AGENTS.md` that tell P34's story and stay as they are. Read each one: some
describe the pin and change, some describe what happened at `1.20.0` and do not. The
CHANGELOG gets an entry under *Changed*, because a new LangChain4j minor changes the
transitive dependencies of every user.

#### What was found

Everything below was read from the `1.22.0` and `1.22.0-beta32` artifacts in the local
repository on 2026-10-26, and compared with `1.20.0` / `1.20.0-beta30` where a comparison
says something.

**Nothing landed in core's compile scope.** `dependency:list -DincludeScope=compile` on core
gives the same nine artifacts as at `1.20.0`, now at `1.22.0` where they are LangChain4j's:
`langchain4j-core`, three Jackson jars, `jspecify` 1.0.1, the aggregate, `mutiny-zero` 1.3.1,
`com.typesafe:config` 1.4.9 and `slf4j-api` 2.0.18. The aggregate's POM declares the same
seven dependencies, `opennlp-tools` among them, still at `2.5.11`, so the ADR-0020 exclusion
is still required. The aggregate's jar grew from 389 KB to 456 KB. M0's verification block
carries the new figure.

**The `jspecify` pin is gone, because the tree no longer needs it.** Guava moved from
`33.6.0-jre` to `33.7.2-jre` in `langchain4j-community-zhipu-ai` `1.22.0-beta32`, and the new
Guava brings `jspecify` 1.0.1 — the version `langchain4j-core` brings. With the pin removed,
`mvn clean install` passes `DependencyConvergence` in all nine reactor projects. JUnit 6.1.3
still brings `jspecify` 1.0.0, five times in every module's tree, but in `test` scope, and
`DependencyConvergence` in `enforcer-rules` 3.6.3 excludes `test` and `provided` by default —
read with `javap -c` from the rule class, where its constructor sets `excludedScopes` to those
two strings. Keeping a pin the tree does not need would also hide the next divergence, since a
managed version always converges. `AGENTS.md` now says the pin is the fix to put back if the
rule names `jspecify` again.

**Every provider artifact only moves its version.** The compile and runtime dependencies
declared by `langchain4j-open-ai`, `-anthropic`, `-google-ai-gemini`, `-ollama`,
`-http-client`, `-http-client-jdk` and `-community-zhipu-ai` are the same artifacts at both
versions. The one change outside LangChain4j is the Guava version above.

| Gated by the pin | Re-checked against | Result |
|---|---|---|
| [Task 0.2](phase-0-verification.md#task-02--verify-the-java-baseline) — Java baseline | bytecode of `langchain4j-core-1.22.0` and `langchain4j-1.22.0` | major **61** on all **847** classes, no `META-INF/versions` overlays — `release` 17 stands |
| [Task 0.5](phase-0-verification.md#task-05--confirm-interface-names) — interface names | both jars' entry listings | all nine types unmoved: six in `langchain4j-core`, `ChatMemoryProvider` and the two window memories in the aggregate; `ChatLanguageModel` still absent |
| [Task 0.6](phase-0-verification.md#task-06--provider-capability-matrix) — capability matrix | `javap` over every class of the five provider jars, for an `implements ModerationModel` or `TokenCountEstimator` | unchanged: `OpenAiModerationModel` and `OpenAiTokenCountEstimator` in `-open-ai`, an estimator and no moderation model in `-anthropic` and `-google-ai-gemini`, neither in `-community-zhipu-ai` nor in `-ollama`. `jtokkit` 1.1.0 is still a compile dependency of `-open-ai`, so its estimator is still local |
| [ADR-0018](../adr/0018-manage-langchain4j-versions-via-bom.md) — the two release lines | `langchain4j-bom-1.22.0.pom` | `langchain4j.stable.version` = `1.22.0`, `langchain4j.beta.version` = `1.22.0-beta32`; `langchain4j-google-genai` is still on the beta line |
| `examples.conf`'s enum claim | `javap` on the two enums | still true: `GPT_5_1` is in `OpenAiChatModelName`, and `AnthropicChatModelName`'s newest Sonnet is `CLAUDE_SONNET_4_6` |

**The builders the factories call changed only by addition.** `javap` on each builder class at
both versions, diffed member by member: the OpenAI chat and streaming builders gained
`promptCacheKey` and `promptCacheOptions`, the Anthropic chat and streaming builders gained
`cacheAutomatically` and `cacheTtl`. Nothing was removed or renamed in any of them, and the
build prints no `[deprecation]` or `[removal]` warning under `-Xlint:all`, so no method a
factory calls is deprecated. `baseUrl` is still on every builder that talks to a server —
OpenAI's chat, streaming and moderation, Anthropic's chat, streaming and estimator, Gemini's
shared chat base builder and estimator, both GLM builders, Ollama's base builder — so ADR-0062
holds. The timeout setters are unchanged too: `timeout` everywhere, and `connectTimeout` with
`readTimeout` on GLM. None of the four new caching options is exposed: they are
provider-builder features the schema does not carry, like Gemini's context cache in P34.

#### Verified

On an AMD Ryzen 7 7840HS, Temurin 25, Maven 3.8.7.

- `mvn clean install`: green on all nine reactor projects, **315 tests** offline: core 243,
  OpenAI, Anthropic and Gemini 12 each, GLM 25, Ollama 11. `dev` at `1.20.0`
  gives the same 315, run in a separate worktree, so the bump changes no test.
  [P49](#p49--an-ollama-provider) recorded 316 over the same test sources, while
  [P50](#p50--the-pre-release-check-of-030) counted 315 there, as here.
- `build/check-docs.py`: clean, 62 ADRs and 77 tracked markdown files.
- PIT on core: **291 mutants, 283 killed, 1 timed out, 6 survived, 1 uncovered; 4 min 6 s**
  of wall time including Maven's start. PIT's own summary says *Killed 284* because it counts
  the timeout as killed, and 284 is the figure the last run in P49 recorded, so the counts
  are the same. The eight are the same eight: the five redundant
  `record(path)` calls in `BlockReader`, the equivalent `Optional.empty()` in
  `LlmRegistry.reload`, the timeout on `Builder.chooseNotifier` and the uncovered cleanup in
  `WritableFileConfigSource.stage`.
- `./run-atomic.sh` and `./run-database.sh` against the new jars: both green, neither
  contacts a provider.
- **`mvn -Pintegration verify`, run on the owner's go-ahead: green, five live tests, one per
  provider.** Four paid calls with the keys from the environment — `gpt-5-mini`,
  `claude-sonnet-4-6`, `gemini-3.6-flash` and `glm-5.3` all answered — and `OllamaProviderIT`
  against a local Ollama 0.17.5 server with `OLLAMA_MODEL=tinyllama`, because `llama3.2` is not
  pulled on it. None of the four configured model identifiers had rotted.

### P55 — Listeners on the models the registry builds

**Status:** Done 2026-10-26 — target 0.4.0, before [P56](#p56--a-mistral-provider) ·
**Branch:** `task/p55-model-listeners` · [ADR-0063](../adr/0063-listeners-are-registered-on-the-registry-and-reach-the-factory-in-a-context.md) ·
**Raised by:** the owner on 2026-10-26

The registry builds every model and rebuilds it on a reload, so an application has no place to
attach a `ChatModelListener`. That rules out the observability LangChain4j already offers —
`langchain4j-micrometer-metrics`, `langchain4j-observation`, or a listener of one's own that
logs requests. No factory passes listeners today: `listeners(` has no match in any
`modelrack4j-provider-*/src/main` on `dev` at `f6050a3`. The only listeners in the project are
`onReload` and `onReloadFailure`, which are about the registry, not about a model call.

#### What the builders accept

Read with `javap` from the `1.22.0` jars (`1.22.0-beta32` for GLM) on 2026-10-26:

| Builder | `listeners(...)` |
|---|---|
| `OpenAiChatModel`, `OpenAiStreamingChatModel` | `List<ChatModelListener>` and varargs |
| `AnthropicChatModel`, `AnthropicStreamingChatModel` | `List<ChatModelListener>` and varargs |
| `GoogleAiGeminiChatModel`, `GoogleAiGeminiStreamingChatModel` | `List<ChatModelListener>`, on the shared `BaseGeminiChatModel.GoogleAiGeminiChatModelBaseBuilder` |
| `ZhipuAiChatModel`, `ZhipuAiStreamingChatModel` | `List<ChatModelListener>` |
| `OllamaChatModel`, `OllamaStreamingChatModel` | raw `List`, declared on `OllamaBaseChatModel.Builder` |
| `OpenAiModerationModel` | `List<ModerationModelListener>` — **a different type** |
| `AnthropicTokenCountEstimator`, `GoogleAiGeminiTokenCountEstimator` | none |

`ModerationModelListener` and `OpenAiModerationModel.listeners(...)` are already in `1.20.0`, so
this item does not depend on [P54](#p54--langchain4j-1220); doing P54 first only avoids reading
the builders twice.

#### What to settle, and write as an ADR

The shape changes the SPI, so this item closes with an ADR, as ADR-0062 did for 0.3.0.

- **Where the listeners are registered.** A listener is an object, not a value, so it cannot
  come from the HOCON file. The natural place is `LlmRegistry.Builder`, and the registry hands
  the same listeners to every model it builds, at the first load and at every reload.
- **How a factory receives them. Not through `LlmConfig`.** The reload diff is record equality
  on `LlmConfig` (ADR-0006), and ADR-0055 kept the parsed custom-properties object out of the
  record for the same reason: an object without a value `equals` would make every block look
  changed on every reload. The alternative is a parameter on `createChatModel` and
  `createStreamingChatModel`, or a small context object passed to every `create*` method so
  that the next such addition is not another break. Either one breaks every `ProviderFactory`
  outside the project, as ADR-0062 did; the CHANGELOG says so, with the `AbstractMethodError`
  that `SnapshotLoader.requirementOf` and `buildBundleReportingLinkage` already translate.
- **Whether a listener can tell which block it is observing.** A listener registered once
  observes every block. Read `ChatModelRequestContext` and its attributes map before deciding
  whether the block name has to be passed in, and how.
- **Whether moderation is covered in the same version.** It needs a second registration
  method, because the type differs. P56 adds a second provider with a moderation model, which
  is an argument for doing both now.

#### What not to do

- **Do not put a listener, or anything else that is not a configuration value, in
  `LlmConfig`.** See above.
- **Do not let a listener that throws break a reload.** LangChain4j calls listeners around a
  model call, not while a model is built, so a listener should never be invoked during staging;
  confirm it in a test rather than assuming it.

#### Tests worth naming

For each factory, a listener registered on the registry sees a request from the chat model and
from the streaming model, against a local port, without a real provider. A reload that rebuilds
a bundle keeps the listeners. Registering listeners changes no `ReloadChange`: two loads of the
same text, with and without listeners, report nothing updated.

#### Documentation

A section in the reference, and one in the README, showing a listener registered on the
builder. The capability rule that *a factory reports and core enforces* (ADR-0048) is
unaffected; the paragraph in `AGENTS.md` that lists what a factory reports gains a line about
what it now receives.

#### What was settled

The owner chose, on 2026-10-26, among the shapes the entry left open; ADR-0063 records the
argument.

| Question | Chosen | Not chosen |
|---|---|---|
| How a factory receives the listeners | `create…(LlmConfig, ModelContext)` overloads **with defaults** that call the one-argument methods, so no factory breaks | the same context as a break, like ADR-0062 |
| How a listener learns its block | a **function from `LlmConfig` to the listeners**, called per bundle built | a fixed list; a fixed list plus a hidden listener writing the name into `attributes()` |
| Moderation | **in 0.4.0**, through `moderationModelListeners(...)` | later |

The defaults are safe because of one check: `SnapshotLoader.requireListeners` compares each
model's `listeners()` with what the factory was given, and refuses the configuration when
any is missing. A factory written before `0.4.0` therefore works until an application
registers listeners, and then fails with a message instead of dropping them.

#### What was read before deciding

With `javap` on the `1.22.0` jars, 2026-10-26:

- Every chat and streaming model of the five providers, and `OpenAiModerationModel`, returns
  from `listeners()` the list its builder was given. That is what makes the check possible.
- `ChatModel.chat(ChatRequest, ChatRequestOptions)` builds the listener `attributes()` map
  from the caller's `ChatRequestOptions.listenerAttributes()`, per call. The registry cannot
  put the block's name there, because the application calls the model directly.
- `ChatModelListenerUtils` builds one context per event and hands it to each listener in list
  order, catching and logging an `Exception` from each. A listener that throws therefore fails
  neither the call nor a reload, and no listener runs while a model is built.

#### What was built

- **`ModelContext`**, a final class in `spi`, with `of(...)` and `empty()`, and three default
  methods on `ProviderFactory`. `createTokenCountEstimator` takes no context: LangChain4j has
  no estimator listener.
- **`LlmRegistry.Builder.chatModelListeners(...)` and `moderationModelListeners(...)`**, each
  a `Function<? super LlmConfig, ? extends List<? extends …Listener>>`. A function that
  throws, returns `null` or returns a list holding `null` fails the build or the reload with a
  `ConfigValidationException` naming the block.
- **All five factories** implement the two-argument forms and pass the listeners to every
  chat and streaming builder; OpenAI also to its moderation builder. The one-argument forms
  call them with `ModelContext.empty()`.

**One defect found in the method this changed.** `buildBundle` called the custom-properties
handler as the last argument of the `LlmBundle` constructor, so it ran after every model of
the block had been built. Its own `@implNote` said it ran *before* `createChatModel` "so that
a rejected configuration does not first build a model that is then discarded", and
`AGENTS.md` said the same; ADR-0055 says only "beside". It now runs before the context is
built and before any model, with a test that counts the chat models a factory built when
the handler rejects the block: zero. No model from a rejected configuration was ever
published, so the effect was work thrown away, not a wrong result. The CHANGELOG records it
under *Fixed*.

#### Verified

On an AMD Ryzen 7 7840HS, Temurin 25, Maven 3.8.7.

- **Core: 16 tests in a new `ModelListenersTest`**, 243 → 259. They cover a listener on the
  chat and the streaming model, two blocks on one model told apart by the function's
  argument, a moderation listener, a reload that rebuilds one bundle and calls the function
  again for that block only, the same text reloaded reporting nothing, a throwing listener
  breaking neither build, reload nor call, listeners kept when `customPropertiesHandler`
  retypes the builder after them, the refusal of `fake-legacy` — which implements only the
  one-argument methods — with listeners and its success without, a factory that passes the
  listeners to its chat model only, refused for its streaming and for its moderation model, a
  factory with only the one-argument methods still building all three models, the three ways
  a function can fail, a rejected reload keeping the previous listeners, and the handler order
  above.
- **Each provider: one test**, `listenersReachEveryModel`, against `CountingPort`: the
  listener is in the model's `listeners()`, sees one request from the chat model and one from
  the streaming model, and the one-argument form builds a model with none. OpenAI's also
  covers moderation. Each run reported `Tests run: 1`.
- **Each new check was made to fail.** Moving the handler back after the models and
  disabling `requireListeners` failed exactly the two tests that name them; removing the
  `listeners(...)` line from the GLM chat builder failed GLM's provider test.
- **PIT on core found three gaps in the first 13 tests, and the last three tests close
  them.** The first run gave 314 mutants with 4 non-killed beyond the known eight: the calls to
  `requireListeners` for the streaming and the moderation model survived removal, because the
  only factory that dropped listeners was refused at its chat model; the two-argument
  `createModerationModel` default survived being replaced by `Optional.empty()`, and the
  `createStreamingChatModel` default was not covered at all, because `fake-legacy` produces no
  moderation model and no test asked it for a streaming one. `fake-partial` and
  `fake-pre-context` exist for those. The last run, on the code as committed: **315 mutants,
  307 killed, 1 timed out, 6 survived, 1 uncovered; line coverage 802/834; 4 min 11 s**, the
  report checked to contain `ModelContext`. The eight are the eight P54 lists, and nothing
  from this item survives.
- `mvn clean install`: green; **336 tests** offline, 315 → 336 — core 259, OpenAI, Anthropic
  and Gemini 13 each, GLM 26, Ollama 12. `build/check-docs.py`: clean.

### P56 — A Mistral provider

**Status:** Done 2026-10-27 — target 0.4.0 · **Branch:** `task/p56-mistral-provider`; the live run
on `task/p58-pre-release-check-0.4.0` · no ADR ·
**Raised by:** the owner on 2026-10-26

A sixth provider module, and the second whose provider has a moderation model.

#### What to build

- **`modelrack4j-provider-mistral`** on `dev.langchain4j:langchain4j-mistral-ai`, which
  `langchain4j-bom` `1.22.0` manages at `${langchain4j.stable.version}`: no `<version>` in the
  module POM (ADR-0018). Read on 2026-10-26.
- **`MistralProviderFactory`**, provider id `mistral`. Read from the `1.22.0` jar on 2026-10-26:
  - `MistralAiChatModel` and `MistralAiStreamingChatModel` builders take `apiKey`, `baseUrl`,
    `modelName`, `temperature`, `timeout(Duration)`, `logRequests`, `logResponses` and
    `listeners(List<ChatModelListener>)`;
  - `MistralAiModerationModel.Builder` takes `apiKey`, `baseUrl`, `modelName`, `timeout`,
    `logRequests`, `logResponses` and `listeners(List<ModerationModelListener>)`, so
    `supportsModeration()` is `true`;
  - the jar has **no** class whose name contains `Estimator` or `Tokeniz`, so
    `TokenEstimation.ABSENT`, like GLM and Ollama;
  - `apiKeyRequirement()` `MANDATORY`, `baseUrlRequirement()` `OPTIONAL`, the same as Anthropic
    and Gemini. `base-url` goes to all three builders (ADR-0062).
- **The moderation model name.** OpenAI's factory deliberately does not pass the chat model's
  name to its moderation builder, because the endpoint takes a different model. Mistral's
  moderation builder has `modelName` too: read what it defaults to, and whether the block's
  chat `model-name` would be wrong there, before writing the factory.
- **Wiring**: the `META-INF/services` entry, the module in the parent POM's `<modules>`, the
  artifact in `modelrack4j-bom`, and a dependency from `modelrack4j-examples`.
- **The dependency check P49 ran**: what `langchain4j-mistral-ai` brings, and whether
  `DependencyConvergence` stays green. Record the answer here.
- **`MistralProviderIT`**, under `-Pintegration`, enabled by `MISTRAL_API_KEY`. **It costs
  money.** Read the price of the model it uses on Mistral's own page on the day, and write the
  estimate for one run in this entry before the first run.

The jar also holds `MistralAiEmbeddingModel`, `MistralAiFimModel` and `MistralAiBatchChatModel`.
None of them is a model a bundle holds; leave them out.

#### What not to do

- **Do not add the PIT plugin to the new module** (ADR-0041).
- **Do not validate `model-name` against `MistralAiChatModelName`.** ADR-0049 forbids checking
  a catalogue of values a vendor controls.

#### Documentation and guidance

Every table that lists the providers gains a row: the capability matrix in the README and in
the reference, and the reference's table of provider modules. Three lines say OpenAI is the
only provider with a moderation model, found with `grep` on 2026-10-26: `part-1-tutorial.md`
lines 272 and 327, and line 1364 of the reference, the `ships no moderation model` row of its
troubleshooting table. Read the rows that name the providers without a token estimator too:
Mistral belongs there, and does not belong in that moderation row. `AGENTS.md` says nine Maven modules and five providers,
and lists the provider modules by name.

#### What was found

Read from `langchain4j-mistral-ai` `1.22.0` with `javap` on 2026-10-26.

**The moderation model has no default name, and the chat name is wrong for it.**
`MistralAiModerationModel`'s constructor passes the builder's `modelName` through
`ValidationUtils.ensureNotBlank`, so a moderation model built without a name throws. OpenAI's
leaves it `null` and its server applies a default, which is why OpenAI's factory can omit it.
The block's `model-name` names a chat model, which the moderation endpoint does not take. So
this factory supplies one: `MistralAiChatModelName.MISTRAL_MODERATION_LATEST.toString()`,
`mistral-moderation-latest`, the only moderation name the jar contains. It is taken from
upstream's enum rather than spelled in the factory, so it changes with a LangChain4j bump and
not by hand. It is not configurable, as OpenAI's is not; a `moderation.model-name` key would be
a schema change for every provider and was left out of this item. A test asserts the name,
and fails with `mistral-small-latest` when the factory passes the block's `model-name`
instead.

**Everything else the entry predicted held.** The chat and streaming builders take `apiKey`,
`baseUrl`, `modelName`, `temperature`, `timeout`, `logRequests`, `logResponses` and
`listeners`; the moderation builder takes all of those but `temperature`, with
`ModerationModelListener`. No class in the jar estimates tokens. `ModelProvider.MISTRAL_AI`
is what the chat model reports.

**Dependencies.** The artifact declares `langchain4j-core`, `langchain4j-http-client`,
`langchain4j-http-client-jdk` (runtime) and three Jackson jars, all at the versions core
already resolves. The module's runtime classpath is core's plus three jars:
`langchain4j-mistral-ai` (182 KB) and the two HTTP client jars (41 KB and 19 KB) — the same
shape as Ollama. `DependencyConvergence` passes in all ten reactor projects.

**What else had to change.**

- **Core's moderation refusal named one provider.** It ended "route moderation through an
  OpenAI-family configuration", which Mistral is not. It now says "through a configuration on
  a provider that has one, such as openai or mistral", and `LlmRegistryTest` asserts the whole
  message, because step 6 of the tutorial prints it word for word.
- **The offline CI job** blanks every provider key so that a test depending on one fails
  there; `MISTRAL_API_KEY` is now among them.
- **Two sentences in `AGENTS.md` were already wrong before this item**, and were corrected
  while adding Mistral to them: the token-estimation list gave `ABSENT` as GLM only, leaving
  out Ollama since P49, and "two of the four `validate()` bodies are empty" had been three of
  five since P49. They now read GLM, Ollama and Mistral, and four of six. The same file's
  "two of the four" model identifiers outside upstream's enums was checked rather than
  carried over: of the five hosted IDs the ITs use, `gemini-3.6-flash` and `glm-5.3` are in no
  enum at `1.22.0` — Gemini's module has no chat model enum at all, and GLM's
  `ChatCompletionModel` goes no further than `glm-5.1` and `glm-5v-turbo` — while `gpt-5-mini`,
  `claude-sonnet-4-6` and
  `mistral-small-latest` are listed.
- The provider tables in the README and the reference, the reference's artifact table, both
  memory tables, the per-provider notes, two troubleshooting rows, the tutorial's two
  OpenAI-only sentences and its list of keys, the README's opening sentences and its list of
  integration keys, the `ProviderFactory` Javadoc, `CONTRIBUTING.md`'s module count and the
  CHANGELOG.

#### The live run, and what it costs

`MistralProviderIT` sends one chat request to `mistral-small-latest` and moderates one
sentence. Read on 2026-10-26 from Mistral's pricing page, `docs.mistral.ai/inference/pricing`:
Mistral Small 4 costs **$0.15 per million input tokens and $0.60 per million output tokens**,
and Moderation 2 is listed as **free**. The page names models, not the `-latest` aliases, so
that `mistral-small-latest` is Small 4 is an assumption. The request is about 20 tokens in and
a few out, so **one run costs about $0.00001**.

**Run on 2026-10-27, in P58: green.** One chat request to `mistral-small-latest` and one
moderation of a harmless sentence through `mistral-moderation-latest`, which came back not
flagged — so the endpoint accepts the one value the factory chose. The key is on Mistral's free
plan; its first run, minutes after the key was created, got HTTP 429 "Rate limit exceeded"
(code 1300) on the chat call, and passed once the owner had checked the account.

#### Verified

On an AMD Ryzen 7 7840HS, Temurin 25, Maven 3.8.7.

- `mvn clean install`: green on all ten reactor projects, **348 tests** offline — the 336 of
  P55 and **12** in the new module. `build/check-docs.py`: clean.
- The new module's tests cover discovery, the two capabilities, the two key requirements,
  `base-url` reaching all three models and the listeners reaching all three against
  `CountingPort`, the moderation model name, a missing key and `token-window` refused through
  the registry, the chat model's parameters, an omitted temperature, and a bundle built end
  to end.

### P57 — A catalogue of providers and compatible services

**Status:** Done 2026-10-26 — target 0.4.0 · **Branch:** `task/p57-provider-catalogue` ·
no ADR ·
**Raised by:** the owner on 2026-10-26

The reference lists the five **modules**, and a section on `base-url` lists the **local servers**
reachable through `provider = openai`. Neither answers the question a new user asks: *"I use
Kimi, or DeepSeek, or Groq — does it work?"* The answer exists, but has to be worked out.

#### What to build

**A manual page**, `docs/manual/providers.md`, linked from the reference's *Providers* section
and from the README. Not a section of `part-2-reference.md`: the reference describes keys and
APIs, and a list of outside services goes stale at a different speed.

**One row per service, and each row says how true it is.** Three levels:

| Level | Meaning | Who stands behind it |
|---|---|---|
| **Module** | a `modelrack4j-provider-*` of its own, covered by its integration test | the project, at every release |
| **Tested** | through `openai` or `anthropic` with a `base-url`; one chat and one streaming call made by hand against the real service, with the date | the project, on that date |
| **Declared** | through `openai` or `anthropic` with a `base-url`; the vendor states compatibility, nobody here has run it | the vendor |

Columns: service, `provider =`, `base-url`, `api-key`, level, date, known limits. Then one HOCON
example per row.

**Candidate rows.** Every value — address, model name, which protocol the vendor speaks — is
read from the vendor's own documentation on the day it is written, with the date in the row.
None of this list is verified:

- Kimi (Moonshot AI), via `openai` and, the vendor says, `anthropic`;
- DeepSeek, Groq, OpenRouter, Together, xAI, via `openai`;
- Mistral, as a **Module** after P56;
- Ollama, LocalAI, llama.cpp, vLLM, LM Studio, already in the reference: the catalogue gives
  them rows and links back to the section that explains `base-url`;
- **Not reachable**: Azure OpenAI, Amazon Bedrock, Vertex AI, watsonx. ADR-0062 records that
  a credential which is not a single key is out of its scope. Say so in the catalogue, because
  it is the question that will be asked.

**The known limits of a row that is not a module**, said once, near the table:

- **Moderation.** `openai` reports `supportsModeration() == true` for the provider, not for the
  block. A block pointed at a service with no `/moderations` endpoint accepts a moderation
  model at load and fails at the first call.
- **`token-window` memory.** `OpenAiTokenCountEstimator` only knows the model names its jtokkit
  shipped with; `OpenAiProviderFactory.createTokenCountEstimator` already refuses an unknown one
  at load with a message that says so.

**The examples stay true on their own.** A `catalog.conf` in `modelrack4j-examples` with one
block per row, and a test that loads it and checks every block passes validation. It calls no
service and costs nothing. No test loads `examples.conf` or `local-models.conf` today (searched
on 2026-10-26). Check first that building the models without a real key does not fail before
the network.

**The cost of "Tested".** One chat and one streaming call per service, by hand, with the
smallest model: a few cents per service, but a key for each. A row with no key stays
"Declared". Not in CI.

#### What not to do

- **Do not add a module for a service that LangChain4j has no module for**, Kimi included. The
  `openai` route already works, and a module would be a name to maintain with nothing inside.
- **Do not mark a row "Tested" on the strength of the vendor's documentation.** That is what
  "Declared" is for.
- **Do not make capabilities per block in this item.** It would close the moderation gap above,
  but it changes the SPI for every provider and needs its own decision. The catalogue
  documents the gap meanwhile.

#### Open for the owner

- Which services can be "Tested", that is, for which ones a key is available.
- Whether the pre-release check of each version re-tests the "Tested" rows, as it re-runs the
  integration tests, or the rows keep their date and age visibly.

#### What the owner settled

Asked on 2026-10-26. **No key for any outside service is available**, so every row that is not
a module is **Declared**, except the one this machine can test for free. **A "Tested" row keeps
its date** and ages visibly; the pre-release check does not re-test it.

#### What was built

- **`docs/manual/providers.md`**, linked from the *Providers* section of the reference and of
  the README, and from the manual's index. Fifteen rows: the six modules, Ollama through its
  OpenAI endpoint, one row for LocalAI, llama.cpp, vLLM and LM Studio together, and seven for
  hosted services — Kimi twice, through `openai` and through `anthropic`, then DeepSeek, Groq,
  OpenRouter, Together and xAI. A section on the two limits of a row that is not a module, one
  on Kimi through `anthropic`, one on the services with no row, and one HOCON block per row.
- **`modelrack4j-examples/src/main/resources/catalog.conf`**, the same fifteen blocks.
- **`CatalogTest`**, the first test in `modelrack4j-examples`. It loads `catalog.conf`, and
  every `hocon` block of the page, under a higher layer that defines each `${VAR}` the text
  uses, so the result does not depend on the keys of whoever runs it. It asserts the fifteen
  names, and that the page and the file give **equal `LlmConfig` records** — the comparison a
  reload uses — so a value changed in one and not the other fails. Changing one model name on
  the page failed it.
- **Gemini and GLM became dependencies of `modelrack4j-examples`**, because the catalogue has
  a block for each.

#### What was read, and where it was not settled

Every hosted row was read from the vendor's own page on 2026-10-26; the page lists the links.

- **The address each provider is given.** `HttpRequest.Builder.url(base, path)` joins the two
  with one `/` whatever the slashes, so a trailing slash does not matter. The OpenAI client
  appends `chat/completions`, the Anthropic client `messages`. So an OpenAI-protocol address
  is the one the vendor documents for the OpenAI SDK, and an Anthropic-protocol address must
  already end in `/v1`, which Anthropic's own SDKs add themselves.
- **Kimi through `anthropic` stays doubtful.** Kimi's Messages API page gives
  `https://api.moonshot.ai/anthropic` and the path `/anthropic/v1/messages`, so the catalogue
  uses `https://api.moonshot.ai/anthropic/v1`. It documents its key in `Authorization: Bearer`,
  and `DefaultAnthropicClient` in `langchain4j-anthropic` `1.22.0` sends `x-api-key`. Whether
  Kimi accepts that header is not documented, and the page says so.
- **DeepSeek** documents `https://api.deepseek.com` for the OpenAI SDK and says nothing about a
  `/v1`, so the row uses it as written. It also has an Anthropic endpoint, which maps
  `claude-*` model names onto its own; it was left out, since it adds nothing the `openai` row
  does not.
- **xAI**'s migration and integrations pages answered 404; its overview gives
  `https://api.x.ai/v1` and `grok-4.7`, and shows the OpenAI SDK without stating
  compatibility in words. A third-party copy of its documentation says Anthropic compatibility
  is deprecated, so the row is through `openai` only.
- **Together** states that `moderations.create` is not implemented, which the row repeats.
  Groq's page does not say either way.
- **Azure OpenAI, Bedrock, Vertex AI and watsonx have no row**, for the reason ADR-0062 gives:
  their builders have not been read, and whether any fits one `api-key` and one `base-url` is
  open. The page makes no claim either way, rather than calling them unreachable.

#### Verified

On an AMD Ryzen 7 7840HS, Temurin 25, Maven 3.8.7.

- **Ollama through `provider = openai` is Tested.** One chat call and one streaming call
  through a registry, `base-url = "http://localhost:11434/v1"`, against Ollama 0.17.5 in the
  local container with `tinyllama`: both answered. Free.
- **Building every block sends nothing.** The fifteen blocks load with placeholder keys and no
  network.
- `mvn clean install`: green on all ten reactor projects, **350 tests** offline — the 348 of
  P56 and the 2 of `CatalogTest`. `build/check-docs.py`: clean.

### P58 — The pre-release check of 0.4.0

**Status:** Done — everything offline is green, all six providers answered live,
Jackson moved off seven advisories, a vulnerability check added to CI and made required; the
rest of the check continued in P59, and 0.4.0 was released in P60 · **Branch:** `task/p58-pre-release-check-0.4.0` · ADR-0064, ADR-0065 ·
**Raised by:** the owner on 2026-10-26, as the check before 0.4.0 is released

P54 to P57 were each checked on their own branch. This item re-runs, on the merged tree, what a
merge or the outside world can change, and closes P56, whose live IT has never run: the owner
decided on 2026-10-26 to run it here rather than before P56 merged. Measured at `f2972fd`, on an
AMD Ryzen 7 7840HS, Temurin 25, Maven 3.8.7, Pop!_OS 24.04.

| | |
|---|---|
| `mvn clean install` | green, 10 modules — 350 offline tests: core 259, OpenAI, Anthropic and Gemini 13 each, GLM 26, Ollama 12, Mistral 12, and 2 in `modelrack4j-examples`. `DependencyConvergence` passes in all ten |
| `build/check-docs.py` | clean, 63 ADRs and 79 tracked markdown files |
| PIT on core | 315 mutants, 307 killed, 1 timed out, 6 survived, 1 uncovered; line coverage 802/834; 4 min 10 s. The report contains `ModelContext`. The eight are the eight P54 lists; the same counts as P55's last run |
| `./run-atomic.sh`, `./run-database.sh`, `./run-properties.sh` | green; none contacts a provider |
| LangChain4j on Central | `1.22.0` and `1.22.0-beta32` are still the latest releases of both BOMs, and of `langchain4j-mistral-ai` |

**Core's public API changed only by addition.** `javap -public` over every class of the
released `modelrack4j-core-0.3.0.jar` and of this build, diffed: two methods on
`LlmRegistry.Builder` (`chatModelListeners`, `moderationModelListeners`), the class
`spi.ModelContext`, and three `default` methods on `ProviderFactory`. Nothing removed, no
signature changed.

**A provider jar from 0.3.0 still works, which is the CHANGELOG's central claim.** The
released `modelrack4j-provider-openai-0.3.0.jar`, loaded by `ServiceLoader` from its own file
beside this build's core and LangChain4j `1.22.0`, built a block with streaming and moderation.
With a chat model listener registered, the same block was refused with the message
`requireListeners` gives — "built a chat model without the listeners this registry was given
… probably because it was built for a modelrack4j older than 0.4.0". The CHANGELOG now says it
was checked this way.

**Javadoc prints 13 warnings: P50's twelve and one new of the same kind**, the implicit default
constructor of `MistralProviderFactory`, which follows the other five factories. None is in a
type added in 0.4.0.

**The CHANGELOG's `[Unreleased]` section, read through as release notes, needed two
corrections.** The LangChain4j bullet said "Nothing in this library's API changes", true of the
bump when P54 wrote it and ambiguous in a version that adds API; it now says the upgrade itself
changes nothing. The rewording of the moderation refusal sat inside the Mistral bullet under
*Added*; it is a change of behaviour that code matching on the text would notice, so it moved
to *Changed*, with that warning.

**Not done here, because it belongs to the release commit:** the `[Unreleased]` and `[0.4.0]`
links at the end of the CHANGELOG, the version in every POM, and the README's status line.

#### Known vulnerabilities, a check the owner added on 2026-10-27

Asked by the owner during this item. Nothing in the project looked for them: Dependabot alerts
and secret scanning were off on the repository, CI had no scanner, and no ADR mentioned it.

**What a first look found.** `dependency:list` over core, the six providers and the examples
gives 41 third-party artifacts in 42 rows (one appears in two scopes): 26 compile, 4 runtime,
12 test. Queried on the OSV database through its batch API with `curl`, two have advisories:
`jackson-core` `2.22.1` (GHSA-7hhh-6rmp-j9qf, GHSA-p6pp-m3f8-5c89) and `jackson-databind`
`2.22.1` (GHSA-cxp5-3px4-pw24, GHSA-gx83-3vf8-gh7j, GHSA-q4xh-88c3-wmh7, GHSA-wjgm-6hv5-3cvf,
GHSA-wv8q-qhhj-9h54). Five are rated high; all seven were published between 2026-09-28 and
2026-10-01 and are fixed in `2.22.3`. Both arrive at compile scope from `langchain4j-core`,
whose own POM names `2.22.1`; the LangChain4j BOM does not manage Jackson. `langchain4j-core`
`1.20.0` names the same version, so **the released `0.3.0` carries it too**, published three
days after the last advisory. OSV lists nothing against `2.22.3` or `2.22.4`.

**What the owner chose, among the options put to them:** for the check, a job in CI, with
osv-scanner, required, plus a weekly run, in this item rather than a new one; for Jackson, a
managed version in the parent POM and in `modelrack4j-bom` with a CHANGELOG note, not a direct
dependency in core; and to tell `0.3.0` users in the CHANGELOG, not through a GitHub advisory.

**What was built.**

- **Jackson** (ADR-0065): `jackson.version` = `2.22.4` in the parent, managing `jackson-core` and
  `jackson-databind` there and in `modelrack4j-bom`. Afterwards every module resolves `2.22.4`,
  `DependencyConvergence` passes in all ten projects, the 350 offline tests pass, and the OSV
  query over the 41 artifacts finds nothing. A throwaway application against this build
  resolves `2.22.4` when it imports the BOM and `2.22.1` when it does not; one on the released
  `0.3.0` with the CHANGELOG's `jackson-bom` block resolves `2.22.4`.
- **The check** (ADR-0064): `.github/workflows/vulnerabilities.yml` and `build/osv-scan.sh`.
  osv-scanner `v2.7.0` is downloaded and checked against the release's SHA256
  (`160c6253…e4218b`, verified here before it was written into the workflow). The script
  fails on a finding, on any error and when the log reports no packages. The job
  `known vulnerabilities` runs on every push and pull request; a weekly job scans `dev` and
  `main`, taking the script from the workflow's own branch because `main` may not have it.
  `AGENTS.md`, `CONTRIBUTING.md` and `build.yml`'s comment now say six required checks.

**The first local run found that scanning the `pom.xml` files checks too little.** The session's
permission classifier refused to run the downloaded binary, so the owner ran the script with
`!`. osv-scanner, resolving from Maven Central, resolved core and failed for the other seven
modules — `modelrack4j-core:0.4.0-SNAPSHOT: not found` — then reported 39 packages and no
vulnerabilities, from direct dependencies only. The first script would have passed that.
At the owner's choice, Maven now resolves the graph and writes a CycloneDX SBOM
(`cyclonedx-maven-plugin` 2.9.3, invoked by coordinates, test scope left out) and osv-scanner
reads the SBOM. Generated after moving this machine's installed `0.4.0-SNAPSHOT` artifacts aside
and running `mvn clean`, as a CI runner starts, it lists 28 third-party components, Jackson
`2.22.4` and the providers' transitive Guava and `langchain4j-mistral-ai` among them. The script
now also fails on a failed resolution in the output and on fewer packages scanned than the SBOM
lists.

**Found on the way, a question for the owner:** `modelrack4j-bom` inherits from
`modelrack4j-parent`, and an imported BOM brings its *effective* `dependencyManagement`. The
effective POM has 225 managed entries, LangChain4j's, JUnit's, AssertJ's and Typesafe Config's
among them, so an application importing the BOM gets this project's versions of all of them,
not only of the modelrack4j artifacts. That has been so since the BOM existed. Whether to
decouple the BOM from the parent is left to the owner; ADR-0065's two Jackson entries are
explicit in the BOM so that they survive if it is.

**Still to do before this item closes:** make `known vulnerabilities` a required check on `dev`
and `main`, once it has passed on the pull request; and the live run of all six providers.

#### The live run of all six providers

`mvn -Pintegration verify` on 2026-10-27, with Ollama 0.17.5 in its local container and
`OLLAMA_MODEL=tinyllama`, after Jackson moved to `2.22.4`: OpenAI (`gpt-5-mini`), Anthropic
(`claude-sonnet-4-6`), Gemini (`gemini-3.6-flash`), GLM (`glm-5.3`) and Ollama passed.
`MistralProviderIT` failed on its chat call with HTTP 429, "Rate limit exceeded", code 1300 —
the key was new, on Mistral's free plan. After the owner checked the account it was run alone
and passed: one chat request and one moderation, not flagged. That closes P56. None of the
five configured hosted model identifiers has rotted.

### P59 — The pre-release check of 0.4.0, part two

**Status:** Done — the three candidates done, two Java reviews applied, every test and example
run again; 0.4.0 was released in P60 ·
**Branch:** `task/p59-pre-release-check-0.4.0-bis` ·
**Raised by:** the owner on 2026-10-27, after P58 merged with its checks unfinished

[P58](#p58--the-pre-release-check-of-040) merged as `52ed737` with the offline checks, the live
run of all six providers, the Jackson fix and the `known vulnerabilities` check. The owner
asked for a second branch for the checks still to do before 0.4.0 is released. P58 stays *In
progress* until this item closes, and closes with it.

#### Candidates found so far

- **GitHub Actions versions.** The runs of `#83` warned that `actions/setup-java@v4` is
  deprecated in favour of `v5`, and that `actions/checkout@v4` and `actions/setup-java@v4` target
  Node.js 20, which GitHub now forces onto Node.js 24. Both workflows use them. Nothing fails
  today.
- **`modelrack4j-bom` exports its parent's `dependencyManagement`.** Found in P58: importing the
  BOM brings 225 managed versions, not only the modelrack4j artifacts — measured with the
  published `0.3.0` BOM, an application that declares JUnit and AssertJ without a version gets
  6.1.3 and 3.27.7. Decoupling the BOM from the parent is a question for the owner; ADR-0065's
  Jackson entries are explicit in the BOM so that they survive it.
- **The weekly job's name** shows unexpanded on a pull request — `known vulnerabilities on
  ${{ matrix.ref }}`, skipped — because a matrix is not expanded for a job that does not run.
  Cosmetic.

#### What was done

The owner asked on 2026-10-27 for all three.

- **GitHub Actions moved to `actions/checkout@v7` and `actions/setup-java@v6`**, in both
  workflows: the newest majors, read from their releases on the day. Both run on Node.js 24,
  read from each tag's `action.yml` (`v4` declared `node20`). `checkout` v7 blocks checking out
  a fork's pull request under `pull_request_target` and `workflow_run`, neither of which this
  project uses; `setup-java` v6's release notes state its move to ESM is not a user-facing
  break.
- **The weekly jobs have fixed names.** The matrix became two jobs, `known vulnerabilities,
  weekly, dev` and `… main`, because GitHub lists a skipped job without expanding its matrix.
  ADR-0064's decision — weekly, over both branches — is unchanged.
- **The BOM no longer exports test libraries** (ADR-0066). The owner chose, among three shapes,
  to remove JUnit, AssertJ and Awaitility from the parent's `dependencyManagement` — they are now
  declared with their versions in the parent's `<dependencies>` and in core — rather than to
  give the BOM no parent, which would duplicate the publishing metadata and the `release`
  profile in it. The BOM's effective `dependencyManagement` went from 225 entries to 209, none
  of them JUnit, AssertJ, Awaitility, opentest4j or apiguardian; LangChain4j, Typesafe Config,
  SLF4J, Jackson and the modelrack4j modules are still in it. A throwaway application importing
  this build's BOM and declaring JUnit and AssertJ without a version now gets Maven's "version is
  missing" for both, where `0.3.0`'s BOM gave it `6.1.3` and `3.27.7`. The CHANGELOG says so,
  under *Changed*. `mvn clean install` stays green, 350 tests, `DependencyConvergence` in all ten
  projects. PIT on core, run because `pitest-junit5-plugin` had worked against the JUnit BOM:
  315 mutants, 307 killed, 1 timed out, 6 survived, 1 uncovered, line coverage 802/834 — the
  same eight as P58.

#### LangChain4j 1.23.0, released 2026-10-28

Read on Central the same day: `langchain4j-bom` `1.23.0`, its beta line named `1.23.0-beta33`;
`langchain4j-community-bom` still `1.22.0-beta32`, whose `langchain4j-community-zhipu-ai`
depends on `langchain4j-core` `1.22.0`. The two BOMs move together (ADR-0018, ADR-0022), so
0.4.0 stays on `1.22.0` unless the owner waits for the community release — P50's situation with
`1.21.0`.

`langchain4j-core` `1.23.0` declares `jackson-core` and `jackson-databind` `2.22.4`, the version
ADR-0065 manages; its release notes list "Bump Jackson to 2.22.4 and 3.2.4 to fix DoS
advisories". So the bump that follows 0.4.0 can remove the Jackson entries, as ADR-0065 point 5
says. The notes also change `OpenAiStreamingChatModel` to fail on provider errors sent inside
the stream, which that bump's live run should cover. The OSV query over the 41 third-party
artifacts, repeated the same day on the current tree: nothing.

#### A Java review of what changed since 0.3.0

Asked by the owner on 2026-10-28, over every `.java` file in `git diff v0.3.0..HEAD`, against
the Java 17 profile.

**One defect, in the SPI: the two `create` methods could call each other.** ADR-0063's
defaults make `createChatModel(LlmConfig, ModelContext)` call `createChatModel(LlmConfig)`,
and the Javadoc of the one-argument method tells an implementor to write it as a call to the
two-argument one. A factory that does that and forgets to override the two-argument method
compiles — the default has a body — and recurses. A `jshell` probe with such a factory gave
`StackOverflowError`. That is an `Error`: `build()` let it through, and on the watcher thread a
reload would have ended the thread in silence, the trap `AGENTS.md` already describes for
`AbstractMethodError`. `buildBundleReportingLinkage` translates only `LinkageError`.

**Fixed with a guard in `spi.DefaultCreate`**, package-private: each of the three defaults
runs the one-argument method through it, and a second entry on the same thread throws an
`IllegalStateException` naming the factory and the method. The thread-local flag is removed in
`finally`. `FakeRecursiveProviderFactory` reproduces the mistake; three tests in
`ModelListenersTest` cover `build()`, the streaming and moderation defaults, a reload onto such
a factory that leaves the previous bundles live, and the flag cleared afterwards on the same
thread. Disabling the guard failed exactly those three. Core's tests: 259 → 262. PIT on core
afterwards: 322 mutants, 314 killed, 1 timed out, 6 survived, 1 uncovered, line coverage
811/845. All seven new mutants — four in `DefaultCreate`, three in the defaults — are killed,
including the one that removes `ACTIVE.remove()`; the eight not killed are P58's eight.

**Two minor findings, left as they are.** `requireListeners(chatModel.listeners(), …)`
evaluates `listeners()` even when no listener is registered, harmless with LangChain4j's
models; and `ModelContext.of` rejects a `null` element through `List.copyOf`'s message-less
`NullPointerException`, which its Javadoc states and the registry pre-empts with a message of
its own.

#### Kimi tested, 2026-10-28

The owner created a key on Kimi's international platform. One chat call and one streaming call
through each route of the catalogue, with `kimi-k3.1-pro`: through `openai`
(`https://api.moonshot.ai/v1`) both answered; through `anthropic`
(`https://api.moonshot.ai/anthropic/v1`) the chat answered, which settles the doubt P57 left —
Kimi accepts the `x-api-key` header LangChain4j's Anthropic client sends — and the streaming
call was refused with `rate_limit_reached_error` at the account's limit of three requests a
minute, then answered when run alone 25 seconds later. Both rows are now **Tested**, dated
2026-10-28, and the page's section on the `anthropic` route says the header works and that a new
account's limit is low. `catalog.conf` is unchanged: the blocks were already the ones tested.

#### A consistency pass over the documentation and the examples, 2026-10-28

Asked by the owner. Checked mechanically, then the hits read in context:

- **Counts.** Every "four / five / six / seven" before a noun in the README, the manual,
  `CONTRIBUTING.md`, `AGENTS.md`, the examples and the workflows. One was stale: `AGENTS.md`
  said the listener check matters although "the five factories here all pass them"; six now.
- **Lists of providers that leave Mistral out.** Four, all written before P56 and missed by it:
  the README's list of `provider =` values beside the module names, the README's sentence on
  which providers require `api-key`, and in the reference the `api-key` row of *Every key* and
  the `has no api-key` row of *Troubleshooting*. All four now name Mistral.
- **The exception guarantee.** The reference said the four hosted providers of P6 throw beneath
  `LangChain4jException`. Mistral does too — its 429 in P58 arrived as
  `dev.langchain4j.exception.RateLimitException` — and the sentence now says so.
- **The capability tables** of the README and the reference are identical row for row, and each
  row matches what its factory reports in code: estimation, moderation, both key requirements.
- **Every message the documentation quotes** — the *Troubleshooting* symptoms, and the
  unlabelled output blocks of the tutorial, the reference, the README and the catalogue — was
  matched against the library's string literals, joined across `+` and `append`. What did not
  match is either built at run time (a key, a block, a provider), or not this library's: Typesafe
  Config's, the Java compiler's, Anthropic's API. Nothing is stale.
- **The examples.** The README's and the reference's tables of examples agree on which four of
  the seven send no request and on the keys the other three need; seven `run-*.sh` scripts for
  seven programs. `CatalogTest` passes, so the catalogue page and `catalog.conf` agree.

#### The integration tests cover what 0.4.0 adds, 2026-10-28

Asked by the owner. Each `*IT` made one chat call, Mistral's a moderation too; none streamed,
none moderated on OpenAI, and none checked a listener against a real provider — the offline
tests show a listener sees the request before it is sent, not that it sees a real response.
They had also last run before `DefaultCreate` changed how core builds every model.

Each `*IT` now builds its registry with a `ChatModelListener` from `chatModelListeners(...)`,
makes one chat call and one streaming call, and asserts the listener saw exactly `request`,
`response`, `request`, `response`. OpenAI's and Mistral's also moderate one sentence, not
flagged, through a `ModerationModelListener` that must see `moderation request` and
`moderation response`. A short bounded wait covers a streamed response reported to listeners
after the handler completes.

`mvn -Pintegration verify` on the branch, with Ollama 0.17.5 and `OLLAMA_MODEL=tinyllama`: all
six green. OpenAI 7.4 s, Anthropic 3.7 s, Gemini 4.3 s, GLM 5.6 s, Ollama 18.7 s, Mistral 2.7 s.
That is the first live evidence that a listener on the registry sees a real provider's responses,
streamed ones included, and that OpenAI's moderation still answers.

#### A Java review of the whole code base, 2026-10-28

Asked by the owner after the review of what changed since 0.3.0. All production code read —
core, the six providers, the seven examples, about 8 300 lines — against the Java 17 profile
and the skill's five questions; the tests, about 10 000 lines, searched for the defects this
project has met before: a discarded `Future`, an assertion inside `finally`, `sleep` used to
synchronise, a registry not closed. None of those turned up. Three defects did, each confirmed
by a probe before it was fixed, and each fix has a test that fails without it.

- **An `Error` from a reload listener stopped hot reload.** `LlmRegistry.notify` and
  `ConfigWatcher.reloadIfQuiet` caught `RuntimeException` only. A `jshell` probe with
  `watch(true)` and an `onReload` listener that throws `AssertionError`: the first edit
  reloaded, the watcher thread then ended — `Exception in thread "modelrack4j-config-watcher"`
  on `System.err` and nothing in SLF4J — and the second edit was never reloaded. The README
  promised that a listener which throws cannot break reloading. Both catches now also take
  `LinkageError` and `AssertionError`, the errors application code raises, while a
  `VirtualMachineError` still propagates; the watcher thread has an uncaught-exception handler
  that logs if it dies anyway. Two tests in `ReloadTest`: a throwing listener registered before
  the counting one, after which two edits are both reloaded and counted; and a
  custom-properties handler that throws `AssertionError` for one value, after which the next
  edit is reloaded. With the old catches both failed, on their two-second and ten-second
  waits.
- **`store()` missed an `include` that does not start a line.** The pattern was
  `(?m)^\s*include\s`. Tested on the regex: it did not match `llm { include "a.conf" }` or
  `x = 1, include "a.conf"`, which Typesafe Config parses. For a layer reached through a
  symbolic link such a text skipped the refusal and was validated against a different sibling
  than the one it is read with — the hazard the refusal exists for. The pattern now looks for
  `include` followed by what an include names, a quoted file or `required(`, `file(`, `url(`,
  `classpath(`, anywhere in the text. Two tests in `ConfigStoreTest`: an include after an
  opening brace is refused, which failed with the old pattern; and a `description` containing
  the word, which is still stored.
- **An unknown `memory.type` did not say where it was.** Every other validation message names
  the block and the layer with the line; this one said only "Unknown memory.type 'x'". It now
  reads `llm.SL.memory.type is 'x' (<layer>: <line>). Supported values are …`, and
  `MemoryConfig.unknownType`, no longer used, is gone. `LlmRegistryTest` asserts the prefix,
  the file and the ending; the old message failed it.

Read and found sound: the reload lock and the single-write swap; `FileChangeNotifier`'s state
under one lock with the join outside it; the staged write, its cleanup on an `Error`, its
permissions; every `ConfigException` translated with its cause; the records validating in their
constructors and copying their collections; the examples closing every registry, shutting their
pool down and keeping every `Future`. One minor item left as it is: the private
`apiKey(config)` helper is the same in five provider modules, which share no code but core.


PIT on core over the three fixes, AMD Ryzen 7 7840HS, Temurin 25: **321 mutants, 313 killed, 1
timed out, 6 survived, 1 uncovered**, line coverage 810/844. The eight are the eight P54 lists.
The run has one mutant fewer than the last, the one in the removed `MemoryConfig.unknownType`;
the new message in `LlmConfig` is killed, and the two catches give PIT nothing to mutate.
`ConfigWatcher` is excluded from mutation, so its handler is covered by `ReloadTest` only.

#### A second Java review of the whole code base, and every test again, 2026-10-28

Asked by the owner once the three fixes above were committed: review everything again, fix,
re-run every test, check the documentation and run the examples. All production code read
again, about 8 300 lines, against the Java 17 profile. One defect in the library, two in an
example, and twelve passages that later code had made untrue.

- **A `store()` whose `write()` threw an `Error` left the new snapshot live with nothing
  stored.** `storeHoldingTheLock` publishes before it commits, and put the previous snapshot
  back in a `catch (RuntimeException)`. An `AssertionError` or a `LinkageError` from an
  application's own `WritableConfigSource.write()` skipped it, which breaks the contract the
  method's name states. The rollback is now in a `finally` guarded by a flag, the idiom
  `WritableFileConfigSource.write` already uses. `ConfigStoreTest` gained
  `store_whenTheWriteThrowsAnError_rollsBack`; with the old catch it failed on
  `expected: "first"`.
- **Two `@implNote`s in `SnapshotLoader` said the watcher loop catches only
  `RuntimeException`**, which the fix above made false. They now say that `reload()` does, and
  what that still costs: no WARN line and no failure listener. `AGENTS.md` said the same, and
  its P59 paragraph had been inserted between a sentence and the `ConfigValidationException` it
  referred to; both are fixed, and the paragraph names the `finally` in `storeHoldingTheLock`.
  Its `DefaultCreate` paragraph called a `StackOverflowError` "the same trap as
  `AbstractMethodError`", which the watcher now survives; it says `VirtualMachineError` instead.
- **Three providers said moderation is refused by `validate()`.** Anthropic, Gemini and GLM:
  `createModerationModel` was "unreachable through the registry, which calls validate()
  first", true before P27 moved the rule to core. They now say what Ollama's already said.
- **Four passages written when there were fewer modules or examples.** `GlmProviderFactory` and
  its test compared GLM with "the other three modules" (five now); `GeminiProviderIT` said it
  was the only module without a model-name enum, and Ollama has none either; and
  `AtomicSnapshot` said it and `DatabaseSource` were "the two examples that run anywhere ...
  the other three call a paid API", written when there were five.
- **`ConsoleChat`: a moderation request that failed ended the session**, outside the `try`
  that keeps one failed answer from doing so. It is now caught, and the question is not sent
  unchecked. **And an empty configuration printed "choose 1-0"**: the menu now says to add a
  block and press Enter.

Left as they are, both minor: a reload whose own code throws an `Error` is logged by the
watcher but reaches no failure listener, because `ReloadFailure.cause` is an `Exception` and
changing that is an API change; and the examples that write a temporary directory leave it
behind, as they always have.

Everything run again after these fixes, on AMD Ryzen 7 7840HS, Temurin 25, Maven 3.8.7:

| Run | Result |
|---|---|
| `mvn clean install` | green, 358 offline tests: core 267, OpenAI, Anthropic and Gemini 13 each, GLM 26, Ollama 12, Mistral 12, examples 2 |
| `mvn -Pintegration verify`, keys from `.env`, Ollama in its container with `tinyllama` | green; all six `*IT` ran, none skipped, each with a chat call, a streaming call and the listener events, OpenAI and Mistral also moderating |
| `build/check-docs.py` | clean, 66 ADRs and 82 tracked markdown files |
| The released `modelrack4j-provider-openai-0.3.0.jar` beside this core | builds a block with streaming and moderation through the guarded defaults; with a chat model listener registered it is refused with `requireListeners`' message |
| `./run-atomic.sh`, `./run-database.sh`, `./run-properties.sh` | green; output as the README and the reference describe it. Atomic: no tear either way, one reload of `[SH, SL]` |
| `./run-local.sh`, `OLLAMA_MODEL=tinyllama` | both steps; the development layer answered from Ollama, the production layer built with the key from `.env` and sent nothing |
| `./run-swap.sh` | Anthropic, then OpenAI after the edit; two requests |
| `./run-council.sh`, piped, with `examples.conf` and with `local-models.conf` | three answers from the paid file, two from the local one |
| `./run-chat.sh`, piped | a moderated block, a streamed block, and `/tools` calling `now()` through an `AiServices` proxy |
| `./run-chat.sh` over `llm {}`, and over a moderated block whose `base-url` is a closed port | the new empty-menu prompt; `[moderation failed, question not sent: …]` twice and a clean exit. With the old `ConsoleChat` the second run ended at the first question, `exec:java` reporting the exception |

PIT was not run again: the only code change to core is the rollback in `storeHoldingTheLock`, a
`finally` with a flag, and `ConfigStoreTest` covers both of its branches.

### P60 — 0.4.0 published

**Status:** Done — on Maven Central 2026-10-28 · **Branch:** `docs/0.4.0-on-central` ·
ADR-0067 · **Raised by:** the owner on 2026-10-28, after [P59](#p59--the-pre-release-check-of-040-part-two)

The version commit landed on `dev` as `440422d` (#85): ten POMs, the CHANGELOG heading
`[0.4.0] — 2026-10-28` and its link, and `project.build.outputTimestamp` back at
`2026-10-28T00:00:00Z` after `versions:set` had written `2026-10-28T22:22:08Z`.

**The release pull request from `dev` conflicted, and ADR-0067 is the answer.** #86, `dev` →
`main`, came back `CONFLICTING` on 36 files. `main` held `383a83d`, the squash of `0.3.0`, which
is not in `dev`'s history; `383a83d`'s tree equals `dev`'s `a23f455`, so nothing on `main` was
missing from `dev`, but the merge base was still `af58c81` from `0.2.0`. `0.3.0` never met this,
because `main` then had no commit of its own. The owner chose a branch from `dev` with
`git merge -s ours origin/main`: `release/0.4.0-main` at `92f373f`, whose tree was checked equal
to `dev`'s and whose merge into `main` was checked clean with `git merge-tree`. #86 was closed,
and #87 from that branch squashed onto `main` as `088c64a` with the six checks green. `main`'s
tree then equalled `dev`'s.

**Published from `main` at `088c64a`**, with Maven 3.9.16 and
`-Dgpg.keyname=EB71EAD0CD7AEE667D093D309EC2E218A2086E72`, without `-B`:

- a dry run with both Central URLs at `127.0.0.1:1` failed at the upload, as intended, and the
  log names no other address. `build/check-release-bundle.sh` passed: nine modules, no
  `modelrack4j-examples`, every `.jar` and `.pom` signed. All 30 signatures verified with
  `gpg --verify`, by the release key;
- `mvn -Prelease clean deploy` uploaded deployment `efc6e976-061f-44d5-9258-654fb2dc0417`,
  which reached `VALIDATED`; the owner pressed Publish.

**Verified against Central rather than assumed**, within minutes of the Publish:

- the POM of all nine published modules answers `200` on `repo1.maven.org`, and
  `modelrack4j-examples` answers `404`;
- `modelrack4j-provider-mistral` and `modelrack4j-provider-openai` resolve with
  `dependency:get` into an empty local repository, bringing core and LangChain4j `1.22.0`;
- the core, Mistral, OpenAI and Ollama jars from Central carry a good signature by the release
  key, and are identical byte for byte to the ones the release build left in `~/.m2`;
- the Mistral jar carries its `META-INF/services` entry, and every entry in it is dated
  `2026-10-28 00:00`.

**Documentation moved after the publish:** the six dependency snippets — four in the README
including the BOM block, one in the tutorial, one in the reference — the README's status line,
the reference's current release, and `AGENTS.md`'s Project state, which also no longer says
Mistral is unreleased. `AGENTS.md`'s release paragraph names the `release/<version>-main` step.

**After the documentation, the last three steps of the checklist.** The annotated tag `v0.4.0`
on `main` at `088c64a`, created after the publish. The GitHub release from that tag, marked
latest, with an upgrade note on the BOM's test libraries and the 0.3.0 provider jars. And `dev`
on `0.5.0-SNAPSHOT` with `[Unreleased]` reopened, on `release/dev-to-0.5.0-snapshot` (#89):
`versions:set` wrote `2026-10-28T23:00:21Z` into `project.build.outputTimestamp` once more, and
it is back at `2026-10-28T00:00:00Z`.

### P61 — LangChain4j 1.25.0, which fixes GHSA-3465-jj5v-v897

**Status:** Done — target 0.5.0; live run green on 2026-12-20 without GLM, whose account has no tokens left · **Branch:** `claude/busy-cori-uvmtan` · ADR-0068 ·
**Raised by:** the owner on 2026-12-19, as a release to make soon

#### Why now

LangChain4j published GHSA-3465-jj5v-v897 on 2026-12-11: server-side request forgery and local
file read through media URLs, rated High, CVSS 7.7, no CVE. Read on the advisory's page on
2026-12-18. Two of the artifacts this project ships depend on affected modules:

| Module | Affected | Fixed in |
|---|---|---|
| `langchain4j-ollama` (in `modelrack4j-provider-ollama`) | `< 1.11.14`, `>= 1.12.1 < 1.19.7`, `>= 1.20.0 < 1.24.1` | `1.24.1` |
| `langchain4j-google-ai-gemini` (in `modelrack4j-provider-gemini`) | the same ranges | `1.24.1` |

So every published version brings an affected module by default: `0.1.0` (LangChain4j
`1.19.0`) and `0.2.0` (`1.20.0`) through Gemini, `0.3.0` (`1.20.0`) and `0.4.0` (`1.22.0`)
through Gemini and Ollama. The versions come from the CHANGELOG.

The library does not build messages, so it is not exposed by itself. An application is
exposed when it puts a URL that comes from its own users into an `ImageContent` or a
`PdfFileContent` and sends it to an Ollama or Gemini model. The fix, #7267 in `1.24.1`
(*"Pass media URLs to the provider instead of downloading them"*), changes behaviour: Ollama
now rejects an image or a PDF given by URL with `UnsupportedFeatureException`, and Gemini
passes the URL to the service instead of downloading it.

The other ten advisories LangChain4j published on 2026-12-04 and 2026-12-11 are about
embedding stores, metadata filters, MCP, guardrails and the GraalVM code engine. None of those
modules is in this project's tree.

**The `known vulnerabilities` check (ADR-0064) did not see it.** Its weekly run on `dev` was
green on 2026-12-15, four days after the advisory. Before that the last run was on
2026-11-30, with none in between. Both read from the API on 2026-12-19. Probably OSV had not
imported an advisory without a CVE yet, but this is not established. Find out why, and say
in this entry what the check can and cannot promise.

#### Versions

Read on Maven Central on 2026-12-18:

| LangChain4j | Community | Date |
|---|---|---|
| `1.23.0` | `1.23.0-beta33` | 2026-10-28 |
| `1.24.0` | `1.24.0-beta34` | 2026-11-18 |
| `1.24.1` | `1.24.1-beta34` | 2026-11-27 |
| `1.25.0` | `1.25.0-beta35` | 2026-12-10 |

The two lines are aligned: `langchain4j-community-zhipu-ai` `1.25.0-beta35` depends on
`langchain4j-core` `1.25.0`. Go straight to `1.25.0`. `1.24.1` is the smallest step that
fixes the advisory, but it already changes behaviour (#7267), so it is not a release without
surprises either. And it would leave the project one minor behind on the day it ships.

#### What to do

The work of [P54](#p54--langchain4j-1220), with two differences: Jackson and SLF4J.

- **Both BOMs together** (ADR-0018, ADR-0022): `langchain4j.version` `1.25.0` and
  `langchain4j.community.version` `1.25.0-beta35`.
- **Remove the Jackson entries** from the parent POM and from `modelrack4j-bom`, as ADR-0065
  point 5 says. This is now required, not only tidying: `langchain4j-core` `1.25.0` declares
  `jackson-core` and `jackson-databind` `2.23.0` (read from its POM on 2026-12-18). If the
  entries stay at `2.22.4`, they move Jackson *down*, below the version LangChain4j is tested
  with. `2.23.1` is on Central. The `known vulnerabilities` check says whether `2.23.0` is
  clean.
- **`slf4j.version` to `2.0.20`.** `langchain4j-core` `1.25.0` declares `slf4j-api` `2.0.20`.
  The comment in the parent POM says the pin must equal that version, or
  `DependencyConvergence` fails.
- **Re-measure core's `compile` scope**, as M0, P34 and P54 did, and record the list here.
- **Re-check `jspecify`.** `langchain4j-core` `1.25.0` still declares `1.0.1`. If
  `DependencyConvergence` names it, the pin goes back.
- **Re-read the capability matrix and the builders the six factories call with `javap`**:
  `baseUrl`, `timeout`, `listeners`, and anything removed or deprecated.
- **Read the release notes of `1.23.0`, `1.24.0`, `1.24.1` and `1.25.0`** for what changes for
  a user, and put those changes in the CHANGELOG. The candidates, read on 2026-11-15 for
  `1.23.0` and on 2026-12-18 for the others:
  - #7106 (`1.25.0`): an invalid request on `StreamingChatModel.chat(request, handler)` no
    longer throws; it goes to `onError`, sometimes on the calling thread. All six factories
    build a streaming model.
  - #7267 (`1.24.1`): media given by URL, above.
  - #6942 (`1.24.0`): constants removed from `OpenAiChatModelName`. No code here uses that
    enum.
  - #6722 (`1.23.0`): `OpenAiStreamingChatModel` fails when the provider sends an error inside
    the stream.
  - #6660 (`1.23.0`): `JdkHttpClient` uses HTTP/1.1 by default for `http://` URLs, which is
    the usual `base-url` of a local Ollama.
- **Prove that `0.4.0` works on `1.25.0`**, as P58 proved that a `0.3.0` provider jar still
  works. The recipe below depends on it.
- **Run `mvn -Pintegration verify`.** Model identifiers rot (P6). It costs money; state the run
  here.

#### Already measured

On 2026-12-18, in a throwaway copy of `dev` at `c7c1a0b` (not on any branch): both BOMs at
`1.25.0`/`1.25.0-beta35`, `slf4j.version` `2.0.20`, the Jackson entries removed from the
parent POM and from the BOM, no Java change. `mvn -B verify`: `BUILD SUCCESS` in 1 min 44 s,
**358 tests**, no failure, 2 skipped. `DependencyConvergence` passed in all 20 executions of
the enforcer, with no `jspecify` pin. Under `-Xlint:all`, no deprecation warning. The tree
after the bump: `langchain4j-core`, `langchain4j-ollama` and `langchain4j-google-ai-gemini` at
`1.25.0`, `jackson-core` and `jackson-databind` `2.23.0` from LangChain4j, `slf4j-api`
`2.0.20`, `langchain4j-http-client-jdk` `1.25.0`.

`javap` on the `1.25.0` jars, 2026-12-19: `MistralAiChatModelName.MISTRAL_MODERATION_LATEST`,
the one enum constant a factory uses, is present and not deprecated. `OpenAiChatModelName.GPT_5_1`
and `AnthropicChatModelName.CLAUDE_SONNET_4_6`, which `examples.conf` line 9 names, are present
and not deprecated.

Not done there: the integration tests, the capability matrix, core's full compile scope, the
OSV scan.

**What an application gets today, measured on 2026-12-19** with four throwaway projects that
depend on `modelrack4j-provider-ollama` `0.4.0` from Central:

| The application | `langchain4j-ollama` resolved |
|---|---|
| declares the dependency, nothing else | `1.22.0` |
| imports `modelrack4j-bom` `0.4.0` | `1.22.0` |
| imports `langchain4j-bom` `1.25.0` **before** `modelrack4j-bom` | `1.25.0` |
| imports `langchain4j-bom` `1.25.0` **after** `modelrack4j-bom` | `1.22.0` |

The last row is a trap. `modelrack4j-bom` brings the LangChain4j BOMs through its parent
(ADR-0066), and between two imported BOMs Maven takes the first. The obvious fix, "import the
new LangChain4j BOM", does nothing when it is written second, and nothing says so.

#### CHANGELOG and announcement

The owner ruled on 2026-12-19 that **the announcement says the default changes**, to avoid
alarm. So the CHANGELOG entry for `0.5.0`:

- says that the LangChain4j version the modelrack4j artifacts bring by default is now `1.25.0`,
  and that this version carries the fix for GHSA-3465-jj5v-v897;
- says when an application is exposed: only if it sends a media URL that comes from its users
  to an Ollama or Gemini model. It does not call the earlier releases vulnerable without that
  condition;
- names the releases that bring an affected module by default, and for which provider;
- gives the recipe for an application that stays on `0.1.0`–`0.4.0`: import both LangChain4j
  BOMs, `langchain4j-bom` `1.25.0` and `langchain4j-community-bom` `1.25.0-beta35`, **before**
  `modelrack4j-bom`, or manage `langchain4j-ollama` and `langchain4j-google-ai-gemini` itself.
  It says that the order matters, with the trap above;
- says that Jackson is no longer managed by `modelrack4j-bom`, because LangChain4j brings
  `2.23.0` itself, so after the upgrade the Jackson recipe in the `0.4.0` entry is not needed.
  An application that stays on `0.3.0` or `0.4.0` without the BOM still needs it;
- lists the behaviour changes from the release notes (#7106, #7267 and any others found).

The GitHub release of `0.5.0` carries the same note. Whether to also publish a security
advisory on this repository, pointing to LangChain4j's, is a question for the owner:
Dependabot would show it to applications that depend on modelrack4j. The owner answered no on
2026-12-20; see *The owner's answers*.

#### Documentation

`1.22.0` appears outside `docs/tasks/`, `docs/adr/` and the CHANGELOG in these places, found
with `git grep` on 2026-12-19: `README.md` lines 219, 469 and 753,
`docs/manual/part-2-reference.md` lines 213, 1140 and 1507, `examples.conf` line 9, a comment
in `MistralProviderFactory.java` line 78, and four lines in `AGENTS.md` (21, 305, 464, 466).
Read each one: some describe the pin and change, some tell what happened at `1.22.0` and stay.
The `AGENTS.md` paragraph on Jackson (ADR-0065) changes with the entries it describes.

#### What was found

Measured on 2026-12-20 in a cloud container — Intel Xeon at 2.30 GHz, 4 cores, Linux 6.18,
OpenJDK 21.0.13, Maven 3.9.11 — against the `1.25.0` and `1.25.0-beta35` artifacts from
Central, compared with `1.22.0` / `1.22.0-beta32` where a comparison says something. One
machine is not a benchmark: a time below says only how long it took there. The container runs
as root, which is why two of core's tests skip themselves (below).

**The bump is three properties and one removal.** `langchain4j.version` `1.25.0`,
`langchain4j.community.version` `1.25.0-beta35` and `slf4j.version` `2.0.20` in the parent POM;
`jackson.version` and the two Jackson entries removed from the parent POM and from
`modelrack4j-bom`. `langchain4j-core` `1.25.0`'s POM names `jackson-core` and
`jackson-databind` `2.23.0`, `jackson-annotations` `2.23`, `slf4j-api` `2.0.20` and `jspecify`
`1.0.1`. With it, `slf4j-simple` in the unpublished `modelrack4j-examples` moved from `2.0.18`
to `2.0.20`, and the GLM POM's comment, which named the Jackson version LangChain4j resolves,
now names `2.23.0`. No Java line changed apart from the Mistral comment below.

**The SLF4J pin's comment was wrong, and this entry repeated it.** Both said a pin that differs
from `langchain4j-core`'s version makes `DependencyConvergence` fail. It does not: with
`slf4j.version` put back to `2.0.18` against `1.25.0`'s `2.0.20`, `mvn -o validate` passes the
rule in all ten projects, because a managed version always converges — the reason P54 gave for
removing a `jspecify` pin the tree did not need. The pin still moves, so that SLF4J stays where
LangChain4j has it, and `modelrack4j-bom` passes it on to applications. The comment now says
that, and that nothing checks it; so does `AGENTS.md`.

**Core's compile scope is the same nine artifacts.** `dependency:list -DincludeScope=compile`
on core: `langchain4j-core` 1.25.0, `jackson-annotations` 2.23, `jackson-core` and
`jackson-databind` 2.23.0, `jspecify` 1.0.1, the aggregate `langchain4j` 1.25.0, `mutiny-zero`
1.3.1, `config` 1.4.9 and `slf4j-api` 2.0.20. The aggregate's POM declares eight dependencies
rather than seven: `jspecify` 1.0.1 is new, and `langchain4j-core` already brings it.
`opennlp-tools` is still declared, at `2.5.13`, and still referenced by one class,
`DocumentBySentenceSplitter`, so the ADR-0020 exclusion still holds. **The aggregate's jar grew
from 456 KB to 779 KB** (466,630 to 797,394 bytes) and from 224 to 327 classes, nearly all of it
under `dev/langchain4j/service`: `service/tool` from 349 KB to 979 KB, `service/guardrail` from
48 KB to 214 KB. That is `AiServices` code, which ADR-0020's argument already accepts. M0's
verification block carries the figure.

**`jspecify` needs no pin.** Guava is still `33.7.2-jre` in `langchain4j-community-zhipu-ai`
`1.25.0-beta35` and still brings `jspecify` 1.0.1, as `langchain4j-core` does; JUnit's `1.0.0`
is test scope. `DependencyConvergence` passed in all 20 enforcer executions of
`mvn clean install`.

**The builders changed only by addition, and only Mistral's.** `javap` on the public members of
every `*Builder` class in the six provider jars, `1.22.0` against `1.25.0`, diffed: the Mistral
chat, streaming and batch builders gained `reasoningEffort(String)` and
`customParameters(Map)` (#7460); nothing else changed in any builder. One class was removed,
`LogProb$Builder` in `-open-ai`, which no factory uses. The sixteen builders the factories call
all still have `baseUrl` — Gemini's and Ollama's through their shared base builders — so
ADR-0062 holds; the fourteen that build a model still take `listeners`, and the two remote
estimators never did. The timeouts are unchanged: `timeout` everywhere, `connectTimeout` and
`readTimeout` on GLM. `OpenAiTokenCountEstimator`'s four constructors are unchanged. Under
`-Xlint:all,-serial` the build prints no compiler warning at all, so no method a factory calls is
deprecated. The two Mistral options are not exposed, like the caching options in P54.

| Gated by the pin | Re-checked against | Result |
|---|---|---|
| [Task 0.2](phase-0-verification.md#task-02--verify-the-java-baseline) — Java baseline | bytecode of `langchain4j-core-1.25.0` and `langchain4j-1.25.0` | major **61** on all **1,072** classes (745 and 327), no `META-INF/versions` overlays — `release` 17 stands |
| [Task 0.5](phase-0-verification.md#task-05--confirm-interface-names) — interface names | both jars' entry listings | all nine types unmoved: six in `langchain4j-core`, `ChatMemoryProvider` and the two window memories in the aggregate; `ChatLanguageModel` still absent |
| [Task 0.6](phase-0-verification.md#task-06--provider-capability-matrix) — capability matrix | `javap` over every top-level class of the six provider jars, for an `implements ModerationModel` or `TokenCountEstimator` | unchanged: a moderation model and an estimator in `-open-ai`, an estimator in `-anthropic` and `-google-ai-gemini`, a moderation model in `-mistral-ai`, neither in `-ollama` nor in `-community-zhipu-ai`. `jtokkit` 1.1.0 is still a compile dependency of `-open-ai`, so its estimator is still local |
| [ADR-0018](../adr/0018-manage-langchain4j-versions-via-bom.md) — the two release lines | `langchain4j-bom-1.25.0.pom` | `langchain4j.stable.version` = `1.25.0`, `langchain4j.beta.version` = `1.25.0-beta35`; `langchain4j-google-genai` is still on the beta line; `langchain4j-community-zhipu-ai` `1.25.0-beta35` depends on `langchain4j-core` `1.25.0` |
| `examples.conf`'s enum claim | `javap` on the two enums | still true: `GPT_5_1` is in `OpenAiChatModelName` and not deprecated, and `AnthropicChatModelName`'s only Sonnet is `CLAUDE_SONNET_4_6`, so `claude-sonnet-5` is still absent |

**A model one IT uses has been shut down, if the enum is right.** At `1.25.0`
`OpenAiChatModelName` deprecates `GPT_5`, `GPT_5_MINI` and `GPT_5_NANO` for removal (#7461), and
the sources jar's Javadoc says *"OpenAI shuts this model down on 2026-12-11"*, naming
`GPT_6_1_TERRA` (`gpt-6.1-terra`) as the replacement for `gpt-5-mini`. `gpt-5-mini` is the model
of `OpenAiProviderIT` and of the OpenAI row in `catalog.conf` and `docs/manual/providers.md`.
The first commit left it alone without a live run; the owner then chose the replacement, and the
three places now name `gpt-6.1-terra` (see *The owner's answers*). The other IT models are fine by
the enums: `claude-sonnet-4-6` and `mistral-small-latest` are present and not deprecated,
`glm-5.3` is still not in `ChatCompletionModel`, and the Gemini module ships no enum.
`AnthropicChatModelName.CLAUDE_OPUS_4_5_20251101` is deprecated, retiring on 2027-01-22, and
nothing here uses it. `MISTRAL_MODERATION_LATEST`, the one constant a factory uses, is present
and not deprecated.

**The release notes**, read from the four GitHub release pages on 2026-12-20. The five
candidates are where the entry put them: #6660 and #6722 in `1.23.0`, #6942 in `1.24.0` (listed
as breaking), #7267 in `1.24.1` (breaking) and again in `1.25.0`, #7106 in `1.25.0` (breaking).
#6722 is confirmed in the source: an error inside the stream goes to `handler.onError` as an
`InternalServerException`. Three more reach this project. #7353 (`1.25.0`) removes
`CLAUDE_SONNET_4_5_20250929` and deprecates `CLAUDE_OPUS_4_5_20251101`; #7461 (`1.25.0`)
deprecates the constants of retired OpenAI and Mistral models; #7460 adds the Mistral options
above. No factory uses a removed or deprecated constant. The other breaking changes — Milvus
filters and two agentic changes in `1.24.0`, the Tika, PDFBox and SQL-filter limits in
`1.24.1`, embedding stores refusing filters in `1.25.0` — are in modules this project does not
depend on. #6894 in `1.24.0` is the SLF4J `2.0.20` bump. The CHANGELOG lists the four
behaviour changes that reach a bundle's models, and the enum changes.

**Why the `known vulnerabilities` check did not see the advisory: OSV does not have it, because
GitHub has not put it in the GitHub Advisory Database.** Established on 2026-12-20:

- The check was green on `dev` at `1.22.0` not only on 2026-12-15 but also on 2026-12-19 at
  18:36 UTC, on the push of #90: 28 third-party components in the SBOM, 36 packages scanned,
  *"No issues found"* in the job log. So it is not a question of when the weekly run happened.
- OSV's own export has no record of it. `osv-vulnerabilities.storage.googleapis.com/Maven/GHSA-3465-jj5v-v897.json`
  answers `404`, where the same path for GHSA-7hhh-6rmp-j9qf, one of ADR-0065's Jackson
  advisories, answers `200`. The Maven `all.zip` of that bucket, downloaded the same day — its
  newest record modified on 2026-12-18 at 23:30 UTC — holds one advisory against any
  `dev.langchain4j` artifact, GHSA-2mfg-cc43-9pcj from June, and none of the eleven LangChain4j
  published in December.
- GitHub's global page, `github.com/advisories/GHSA-3465-jj5v-v897`, answers `404`, while
  LangChain4j's repository page for the advisory answers `200` and shows it published on
  2026-12-11. The global page of GHSA-7hhh-6rmp-j9qf answers `200`, marked *GitHub Reviewed*,
  *"Published Sep 22, 2026 in FasterXML/jackson-core"* and *"Published to the GitHub Advisory
  Database Oct 1, 2026"* — and OSV's record of it gives `published` = `2026-10-01T15:20:27Z`,
  equal to its `github_reviewed_at`.

So an advisory a project publishes on GitHub reaches OSV only when GitHub reviews it into its
Advisory Database, and OSV dates it from then. That took nine days for the Jackson one and has
taken at least nine for this one. The missing CVE is not the reason: the Jackson advisory had
one and waited all the same.

**What the check can promise, then**: that nothing this build ships matches an advisory OSV
holds. It cannot see an advisory a project published on GitHub until GitHub has reviewed it,
and nothing bounds how long that takes. Dependabot alerts read the GitHub Advisory Database
itself, so turning them on would not have helped. Only LangChain4j's own advisories show one earlier — for
example, watching that repository's security alerts on GitHub; that is the owner's choice and
not something this item sets up. When this advisory does reach OSV, the weekly run on `main`
turns red, because `main` holds `0.4.0`, and stays red until `0.5.0` replaces it: ADR-0064
already says that is a report, not a request to change `main`.

**The scan of this branch, run here.** The pinned osv-scanner `v2.7.0`, checked against its
SHA256, in offline mode with that day's database, over the SBOM `cyclonedx-maven-plugin` 2.9.3
writes, as `build/osv-scan.sh` does: no issues on this branch (28 third-party components,
36 packages, Jackson `2.23.0`, SLF4J `2.0.20`), and none on `dev`. A control SBOM with
`jackson-databind` set to `2.22.1` reports five advisories, so the offline scan does find what
the database holds. `2.23.0` is clean as far as OSV knows.

**What an application on an earlier release gets, and the recipe, measured.** Throwaway Maven
projects against Central, outside the repository, each resolved and then run with a probe —
Scala 3 through scala-cli, on the classpath Maven resolved — that builds one block per provider
of that release; for `0.4.0` it also sends requests to a stub HTTP server on the same machine:
a chat, a streaming chat, a listener count, and an image given by URL to the Ollama and Gemini
models.

| The application | `langchain4j-core` / `-ollama` / `-google-ai-gemini` | Jackson | Probe |
|---|---|---|---|
| `0.4.0`, `modelrack4j-bom` only | 1.22.0 / 1.22.0 / 1.22.0 | 2.22.4 | all six build; chat, streaming and listeners work; **the Ollama and Gemini models download the image** — the stub logs `GET /img.png` |
| `0.4.0`, both LangChain4j BOMs before `modelrack4j-bom` (the recipe) | 1.25.0 / 1.25.0 / 1.25.0 | 2.22.4 | all six build; chat, streaming and listeners work; Ollama refuses the image with `UnsupportedFeatureException`, and neither model fetches it |
| the recipe, plus `jackson-bom` 2.23.0 first | 1.25.0 / 1.25.0 / 1.25.0 | 2.23.0 | the same |
| `0.4.0`, the two LangChain4j BOMs, no `modelrack4j-bom` | 1.25.0 / 1.25.0 / 1.25.0 | 2.23.0 | the same |
| `0.4.0`, `modelrack4j-bom`, `langchain4j-ollama` and `-google-ai-gemini` managed at 1.25.0 one by one | 1.22.0 / 1.25.0 / 1.25.0 | 2.22.4 | builds, chats and refuses the Ollama image, but **the Gemini image fails with `NoSuchMethodError`** on `CustomMimeTypesFileTypeDetector.probeContentTypeFromName(URI)`, a `langchain4j-core` method `1.22.0` does not have |
| `0.4.0`, no BOM, the same two entries | 1.22.0 / 1.25.0 / 1.25.0 | 2.22.1 | the same `NoSuchMethodError` |
| `0.1.0`, `0.2.0`, `0.3.0`, `modelrack4j-bom` only | 1.19.0, 1.20.0, 1.20.0 | 2.22.1 | every provider of the release builds |
| the same three with the recipe | 1.25.0 | 2.23.0 | every provider of the release builds |

The Gemini request itself never reached the stub's handler: the JDK's `HttpServer` refused its
URI with a 400 on both versions. So the probe shows what Gemini *downloads*, not what it then
sends. For `0.1.0`–`0.3.0` the probe only built models and sent nothing. Three consequences for
the CHANGELOG, which differ from what this entry planned:

- **The second route the entry planned — "or manage `langchain4j-ollama` and
  `langchain4j-google-ai-gemini` itself" — is not offered.** It mixes trains, which ADR-0018
  exists to prevent, and the mix breaks on exactly the path the advisory is about. The
  CHANGELOG warns against it instead, because it is the obvious smaller change.
- **With `0.4.0`, the recipe leaves Jackson at the BOM's `2.22.4`**, below the `2.23.0`
  LangChain4j `1.25.0` declares, because the LangChain4j BOMs do not manage Jackson and
  `modelrack4j-bom` `0.4.0` does. Nothing failed on it, and it has no known advisory; the
  CHANGELOG says how to get `2.23.0` with `jackson-bom`.
- **Without `modelrack4j-bom`, the two LangChain4j BOMs alone work**, and the CHANGELOG says so.

**Documentation.** The places the entry listed, read one by one:

- moved to `1.25.0`, because they describe the pin or a fact re-read from the `1.25.0` jars:
  `README.md` 469 (the enum lag) and 753 (the capability matrix), `part-2-reference.md` 213 and
  1140 (the same two) and 1507 (the pin, which now says that it starts after `0.4.0`),
  `examples.conf` line 9, and the comment in `MistralProviderFactory`, whose fact was re-read
  from the `1.25.0` artifact;
- **`README.md` 219 kept `1.22.0` on purpose**, against P54's precedent. It sits under the
  dependency snippet that installs `0.4.0`, on the default branch that GitHub shows as the
  repository's home page; "built against 1.25.0" there would tell a `0.4.0` user that they have
  the fix. It now says that `0.4.0` is built against `1.22.0` and the next release moves to
  `1.25.0`, and points to the CHANGELOG. **It changes at the release, with the snippets.**
- `AGENTS.md`: line 21 stays — it tells what `0.4.0` shipped — and a sentence after it says
  `dev` is on `1.25.0`; line 305 now says `1.25.0`, still true for both models, and adds the
  `gpt-5-mini` finding, and later its replacement; the `jspecify` sentence adds that the two
  still agree at `1.25.0`; the
  Jackson paragraph is rewritten, because the entries it described are gone, and the SLF4J
  sentence is corrected as above. M0's block carries the new measurement.

ADR-0065 is not touched: its point 5 already says to remove the entries when LangChain4j brings
a fixed Jackson, so this is the decision carried out, not changed. Its status stays `Accepted`.

#### Verified

- `mvn clean install`: green on all ten reactor projects in 1 min 31 s, **358 tests**, no
  failure, 2 skipped: core 267, OpenAI, Anthropic and Gemini 13 each, GLM 26, Ollama and Mistral
  12 each, examples 2. The two skipped are core's read-only tests,
  `store_ontoAReadOnlyDirectory_failsAsAccessNotValidation` and
  `store_ontoAReadOnlyFile_succeedsBecauseTheDirectoryIsWhatIsWritten`, which abort themselves
  as root. `dev` at `9200eb2`, built in a separate worktree, gives the same 358 and the same
  two skips, and the same 13 javadoc warnings, so the bump changes no test.
- `DependencyConvergence`: passed in all 20 enforcer executions, with no `jspecify` pin.
- `build/check-docs.py`: clean, 68 ADRs and 84 tracked markdown files.
- PIT on core: **322 mutants, 314 killed, 1 timed out, 6 survived, 1 uncovered**, line coverage
  808/845, 5 min 24 s. The eight not killed are the eight P54 lists. `dev` at `9200eb2`, run the
  same way on the same machine, gives the same counts, the same coverage and the same eight, so
  the bump moves nothing. The coverage is two lines below P59's last run (810/844, Ryzen,
  Temurin 25); the two read-only tests that skip as root are the likely reason. Both trees give
  322 mutants here, one more than P59's 321, so that difference belongs to the machine too.
- `./run-atomic.sh` and `./run-database.sh` against the new jars: both green, neither contacts a
  provider.
- **`mvn -Pintegration verify`, run on the owner's machine on 2026-12-20: green, five of the six
  ITs.** GLM's was skipped on purpose, with `ZHIPU_API_KEY` unset, because the owner's z.ai
  account has no tokens left; a run with the key set would fail on the account, not on the
  code. Ollama 0.17.5 in its local container, `OLLAMA_MODEL=tinyllama`. OpenAI 6.9 s,
  Anthropic 3.2 s, Gemini 56.1 s, Ollama 0.6 s, Mistral 2.5 s; the log shows no retry and no
  error for Gemini, so the time is the service's. The offline tests in the same run: 358, none
  skipped, because the read-only tests skip only as root. **OpenAI answers on `gpt-6.1-terra`**,
  so the name the deprecation Javadoc gave is a real model. `glm-5.3` is unchecked by this run,
  and GLM's row in `docs/manual/providers.md` keeps its date of 2026-10-27; the other five move
  to 2026-12-20.

#### The owner's answers (2026-12-20)

- **The pull request waits until the item is finished**, live run included.
- **`gpt-5-mini` is replaced by `gpt-6.1-terra`**, the name the deprecation Javadoc gives, in
  `OpenAiProviderIT`, `catalog.conf` and `docs/manual/providers.md`. The CHANGELOG's enum item
  says so, because an application's own configuration can name the same model. `gpt-6.1-terra`
  is in `OpenAiChatModelName` at `1.25.0` and not deprecated, so the count of IT models outside
  the enums stays two. `mvn -pl modelrack4j-provider-openai,modelrack4j-examples -am verify` is
  green: it compiles the IT, and `CatalogTest` validates the new block, which shows the block is
  well formed and nothing more. The owner continues on this branch locally, for the live run.
- **`gpt-5.1-mini` is replaced by `gpt-6.1-terra` too.** It is not a model: OpenAI's
  `/v1/models`, read with the owner's key on 2026-12-20, lists `gpt-5.1` and `gpt-5.1-2025-11-13`
  and no `gpt-5.1-mini`, and `OpenAiChatModelName` has no such constant at `1.22.0` or at
  `1.25.0`. It came in with P19 and P20 and stayed through #59, in `README.md`, the reference's
  *Custom properties* example, `CustomProperties` and `DatabaseSource`. The two examples send no
  request, so there it was only wrong; the README and the reference show it as a block a reader
  copies, and that block would fail on its first call. The same listing confirms every other name
  the ITs and examples use against OpenAI, Anthropic, Gemini and Mistral (`gpt-5.1`,
  `gpt-6.1-terra`, `claude-sonnet-5`, `claude-sonnet-4-6`, `gemini-3.6-flash`,
  `mistral-small-latest`). After the change `./run-database.sh` and `./run-properties.sh` are
  green, and so were `./run-atomic.sh`, `./run-swap.sh` (two real requests), `./run-local.sh`
  (Ollama, `tinyllama`) and `./run-council.sh` (one question, three answers) on the new jars;
  `./run-chat.sh` was not run, being an interactive menu over the same `examples.conf`.
- **No security advisory on this repository**, now or after `0.5.0`. The CHANGELOG and the
  GitHub release of `0.5.0` carry the notice. The reasons weighed:
  - the vulnerable code is LangChain4j's, not this library's. `langchain4j-ollama` and
    `langchain4j-google-ai-gemini` are in the dependency tree of every application that uses
    those providers, so once GitHub reviews LangChain4j's advisory, Dependabot and OSV report it
    to those applications anyway. A second advisory would give them two alerts for one problem;
  - it would not arrive sooner: a repository advisory reaches the GitHub Advisory Database, and
    with it Dependabot, only after a GitHub review, the step LangChain4j's has been waiting on
    since 2026-12-11;
  - until `0.5.0` there is no fixed modelrack4j version to name; the fix before it is the BOM
    recipe in the CHANGELOG;
  - `0.4.0` did the same for Jackson's seven advisories (ADR-0065): the CHANGELOG, no advisory.
    `gh api repos/maxtrezzi/modelrack4j/security-advisories` returned an empty list on
    2026-12-20, so this repository has never published one.

  The argument on the other side, weighed and not taken: an advisory reaches a user who does not
  read the CHANGELOG. Publishing it after `0.5.0`, with `0.5.0` as the fixed version, was offered
  for that reason and declined. GitHub's own documentation was not re-read for this: this
  session's network does not reach `docs.github.com`.

  The owner then asked what the open-source recommendation is. Search results — the pages
  themselves were out of the network's reach — gave the same answer from the CVE program, the
  Eclipse Foundation and the Apache Software Foundation: the advisory belongs to the package with
  the vulnerable code, and a project that only depends on it cites that advisory. The owner made
  it a rule for every later case: **[ADR-0068](../adr/0068-publish-no-advisory-of-our-own-for-a-vulnerability-in-a-dependency.md)**,
  with three exceptions — shading, this project's code making the flaw reachable, a fix that
  needs this project's code. None of the three holds here: no POM uses the shade or assembly
  plugin, and no class under `src/main` of core or a provider builds a message or a content
  object, both checked on 2026-12-20. The CHANGELOG's *Security* item already has the four parts
  point 2 asks for.

#### Waiting on the owner

- **The live run** — done on 2026-12-20, see *Verified*. GLM's IT runs again when the z.ai
  account has tokens; until then `glm-5.3` is checked only by the run of 2026-10-27.
- **The release** — done on 2026-12-20 in [P62](#p62--050-published); `README.md` line 219 moved with the dependency snippets.

### P62 — 0.5.0 published

**Status:** Done — on Maven Central 2026-12-20 · **Branch:** `docs/0.5.0-on-central` · no ADR ·
**Raised by:** the owner on 2026-12-20, after [P61](#p61--langchain4j-1250-which-fixes-ghsa-3465-jj5v-v897)

The version commit landed on `dev` as `1a8f90d` (#92): ten POMs at `0.5.0`, the CHANGELOG
heading `[0.5.0] — 2026-12-20` and its link at the bottom, and `project.build.outputTimestamp`
at `2026-12-20T00:00:00Z`.

Following [ADR-0067](../adr/0067-a-release-pull-request-records-main-as-a-parent.md),
`release/0.5.0-main` was created from `dev` (`1a8f90d`) with `git merge -s ours origin/main`.
`git diff origin/dev HEAD` was empty and `git merge-tree --write-tree origin/main HEAD` produced
a clean tree with no conflicts. #93 squashed onto `main` as `9e1e217` with all six checks green,
and `git diff origin/dev main` was empty.

**Published from `main` at `9e1e217`**, with Maven 3.9.16 and
`-Dgpg.keyname=EB71EAD0CD7AEE667D093D309EC2E218A2086E72`, without `-B`:

- a dry run with both Central URLs at `127.0.0.1:1` failed at the upload as intended, and the
  log names no other address. `build/check-release-bundle.sh` passed: nine modules, no
  `modelrack4j-examples`, every `.jar` and `.pom` signed. All 30 signatures verified with
  `gpg --verify` against the release key;
- `mvn -Prelease clean deploy` uploaded deployment `6a26e92d-c980-4815-a71e-aa132049e560`,
  which reached `VALIDATED`; the owner pressed Publish.

**Verified against Central** once the Portal reached `PUBLISHED`:

- the POM of all nine published modules answers `200` on `repo1.maven.org`, and
  `modelrack4j-examples` answers `404`;
- `modelrack4j-provider-gemini:0.5.0` and `modelrack4j-provider-ollama:0.5.0` resolve with
  `dependency:get` into an empty local repository, bringing `modelrack4j-core:0.5.0`,
  `langchain4j-core:1.25.0`, `langchain4j-google-ai-gemini:1.25.0`, `langchain4j-ollama:1.25.0`,
  `jackson-databind:2.23.0` and `slf4j-api:2.0.20`;
- the core, Gemini, Ollama and OpenAI jars from Central carry a valid signature by the release
  key, match byte for byte the ones the release build left in `~/.m2`, have all entries dated
  `2026-12-20 00:00`, and the three provider jars carry their `META-INF/services` entry.

**Tag, GitHub release, documentation and snapshot return:**

- annotated tag `v0.5.0` created on `main` at `9e1e217` after the publish and pushed;
- GitHub release `v0.5.0` created as latest, carrying the `0.5.0` CHANGELOG notes including the
  *Security* section for GHSA-3465-jj5v-v897 (ADR-0068);
- the six dependency snippets — four in the README including the BOM block, one in the tutorial,
  one in the reference — the README's status line and LangChain4j line, the reference's current
  release and pin note, and `AGENTS.md`'s Project state move to `0.5.0`;
- `dev` returns to `0.6.0-SNAPSHOT` with `[Unreleased]` reopened in `CHANGELOG.md` and
  `project.build.outputTimestamp` kept at `2026-12-20T00:00:00Z`.

### P63 — Key rules: reject, ignore, force or default a configuration key

**Status:** Done — target 0.6.0 · **Branch:** `task/p63-key-policy` · [ADR-0069](../adr/0069-key-rules-are-declared-in-code-and-run-on-the-raw-block.md) (Accepted, amends ADR-0006) · [ADR-0070](../adr/0070-warn-when-an-edit-is-overridden-even-if-nothing-is-rebuilt.md) (Accepted, amends ADR-0069)
**Raised by:** the owner on 2026-12-18

#### Why

An application sometimes needs to say what its configuration files may not contain, or what to
use when they are silent. The owner gave two cases. A model rejects a `temperature` other than
its default, and today the error arrives at the first request. An application needs request
logging off, whatever a file says, because the requests hold personal data.

The only way to refuse a value today is a custom properties handler. It receives the finished
`LlmConfig` and cannot tell a value the file wrote from a default. ADR-0069 decides the shape:
rules are declared in code, they run on the raw block before the library's defaults, and their
effects are visible on the bundle. This entry plans the work.

#### What is already known

Read on `dev` at `d7f9f8b` on 2026-12-21:

- `SnapshotLoader` builds each block as `LlmConfig.fromBlock(name, block.toConfig().withFallback(defaults))`,
  at about line 160. The rules must run before `withFallback(defaults)`.
- `LlmBundle` is a public record with six components. The repository constructs it in one place,
  `SnapshotLoader`, at about line 271.
- `LlmRegistry.Builder` has no policy method. `keyPolicy(KeyPolicy)` is new.
- No code converts a Java value to a HOCON value yet. The conversion is new code.
- The reuse check is `carried.config().equals(config)`. After this work it must also compare the effects.

#### What to do

1. **Decide ADR-0069.** The owner accepts it, or changes it. On acceptance its status becomes
   `Accepted`, and ADR-0006 gets an `Amends` line.
2. **Add the types** to the core package: `KeyPolicy` with its `Builder`, `PolicyRule`,
   `BlockScope`, `KeyRule`, `ConfigKey`, `PolicyEffect` and `Effect`. The names are provisional.
   Check them against the package and the glossary before writing.
3. **Apply the policy** to each raw block in `SnapshotLoader`, before `withFallback(defaults)`.
4. **Add `policyEffects()` to `LlmBundle`.** This changes the canonical constructor of a public
   record. Record the break under *Changed* in the CHANGELOG, and check whether any test or
   example builds a bundle by hand.
5. **Add `LlmRegistry.Builder.keyPolicy(KeyPolicy)`**, with `KeyPolicy.none()` as the default.
6. **Convert rule values** with `ConfigValueFactory`. A `Duration` becomes a HOCON duration in
   milliseconds, not `java.time` text. Test each type.
7. **Reject an unreachable rule in `build()`** (ADR-0069, point 5). Test it.
8. **Test offline, with no provider.** One test per action per scope. A `REJECT` on a reload
   leaves the previous snapshot live. A `store` of a text that violates `REJECT` is refused. A
   registry with no policy gives the same bundles as before. A reload that changes only an effect
   rebuilds the bundle. The existing tests pass without edits, except where one names the bundle
   constructor.
9. **Document it.** A section on key rules in part 2 of the manual. The `temperature is deprecated
   for this model` row of the error table gets the `REJECT` rule as its prevention. One paragraph
   in the architecture section of this file, pointing to ADR-0069.
10. **Run the mutation tests by hand** on core, on a tree that has stopped moving (ADR-0043).
11. **No live run.** Nothing in this entry calls a model, so the integration tests do not change.

#### The owner's answers, 2026-12-21

- **Secrets in messages:** never printed, for `api-key` and `memory`. As proposed.
- **When effects are recorded:** as proposed. `FORCED` whenever the rule applies, `IGNORED` only
  when the file set the key, `DEFAULTED` only when it did not.
- **Level of `DEFAULTED`:** `DEBUG`.
- **`memory`:** all four actions in the first version, not only `REJECT` and `IGNORE`. The value
  is the existing public `MemoryConfig`, so no new type is needed. A `force` replaces the file's
  whole `memory` block; it does not merge, because fields of two variants cannot be mixed.
- **The names:** `KeyPolicy`, `KeyRule`, `ConfigKey`, `BlockScope` and `PolicyEffect` stay.

ADR-0069 is `Accepted` with these answers, and ADR-0006's status line names the amendment.

#### What was done

- **Five public types** in the core package: `KeyPolicy` (with `Builder`), `KeyRule` (with
  `Action`), `ConfigKey`, `BlockScope`, `PolicyEffect` (with `Effect`). `PolicyRule` is a
  package-private record inside `KeyPolicy`, so the plan's eight public types became five.
- **The builder has `forAll`, `forProvider`, `forBlock` and `forModel`**, plus
  `rule(BlockScope, ConfigKey, KeyRule)`. An unreachable rule is refused when it is added, with
  an `IllegalArgumentException`, not at `build()`: the stack trace then points at the line that
  added it. An identical model-name glob counts as the same scope.
- **`SnapshotLoader`** applies the policy to `block.toConfig()` before `withFallback(defaults)`.
  The log lines are written only after the whole snapshot is built.
- **`LlmBundle`** has `policyEffects` as its last component. The six-argument constructor is
  kept and gives an empty list, so the break the plan expected for callers who build a bundle by
  hand does not happen. No test or example built one by hand.
- **`ReloadChange.between` also compares the effects.** The plan did not list this. Without it,
  a file that stops setting an ignored key parsed to the same configuration, the rebuilt bundle
  was dropped because the reload saw no change, and the old `IGNORED` report stayed live. A
  test covers it.
- **A `Duration` is written in nanoseconds**, not milliseconds as the plan said, so that
  `Duration.ofMillis(1500)` or a sub-millisecond value is not rounded. Every rule value carries
  the rule as its origin, so a validation error names the rule.
- **Documentation:** a *Key rules* section in part 2 of the manual, a builder row, the bundle and
  `PolicyEffect` in *Records*, two `KeyPolicy` rows in *Logging*, and three rows in
  *Troubleshooting*, including the `REJECT` prevention on the `temperature is deprecated` row.
  The architecture paragraph went to `AGENTS.md`, where that section is, not to this file.
- **CHANGELOG** under *Unreleased*: *Added* for the rules, *Changed* for the bundle component and
  for the reload report.

- **`KeyPolicy.isEmpty()` was removed before merge.** Nothing used it, and the mutation run
  showed that no test could tell its answer apart.
- **An eighth example, `KeyRules`** (`./run-rules.sh`), added on 2026-12-22 at the owner's
  request. It is free and sends no request: an unreachable rule refused, all four actions on two
  blocks with `policyEffects()` printed, a reload refused by a `reject`, and a reload whose only
  change is an effect reported as `updated`. Its output was checked by running it. `mvn -q`, which
  the run scripts use, hides the log of a program run by `exec:java`, so the three `WARN` lines
  appear only without `-q`; the Javadoc, the `--help` and the manual say so. The README, the
  manual's *Examples* table, `AGENTS.md` and the other seven scripts now count eight.

- **Review fixes, 2026-12-23:**
  - **`base-url` user-info redaction:** `KeyPolicy.replaced` now passes string `base-url` values
    through `LlmConfig.withoutUserInfo`, and prints only the HOCON type name if a malformed
    non-string `base-url` is replaced, so credentials in a URL never reach a `WARN` log.
  - **Rule attribution on validation failures (ADR-0069, point 7):** `LlmConfig`'s constructor
    and `SnapshotLoader`'s capability checks operate on Java values after `ConfigOrigin` is
    gone, so `ConfigKey.toHocon`'s origin never appeared in most validation errors. `Applied`
    now attributes validation failures from `LlmConfig.fromBlock`, `validateCapabilities`,
    `factory.validate` and `requireProduced` to the applied rule(s) whose key path the message
    names (with word-boundary matching after stripping the `llm.<name>` prefix). `ConfigKey`
    now also uses the two-argument `ConfigValueFactory.fromAnyRef`/`fromMap(..., origin)`
    overloads, and catches `Duration.toNanos()` overflow as a `ConfigValidationException`
    naming the rule.
  - **`Double.NaN` temperature validation:** `LlmConfig` now checks `Double.isNaN` explicitly
    (`KeyRule.force(Double.NaN)` previously bypassed `< 0.0 || > 2.0`), and `KeyPolicy.sameValue`
    compares doubles with `Double.compare`.
  - **Semantic `memory` comparison in `sameValue`:** `KeyPolicy.sameValue` now parses the raw
    `memory` sub-block through a package-private `LlmConfig.parseMemory` helper instead of
    `unwrapped().equals`, so a `token-window` omitting `allow-remote-token-counting`, a cleared
    `= null` field from a lower layer, or a HOCON coercion no longer emits a false `WARN`.
  - **Malformed dotted-key parents and `= null` under `ignore()`:** verified via `javap` on
    Typesafe Config `1.4.9` that `SimpleConfig.hasPath("moderation.enabled")` returns `false`
    rather than throwing when `moderation = true`, making the old `catch (ConfigException)`
    unreachable and letting `force`/`defaultTo` overwrite `moderation = true` silently.
    `applyOne` now refuses a non-object parent explicitly, and `IGNORE` always calls
    `block.withoutPath(key.path())` so a `= null` cleared in a higher layer does not shadow
    the library's defaults.
  - **Deferred logging on `store()` rollback:** `SnapshotLoader.load` now returns a
    package-private `Loaded<T>` holding the staged map and `toLog`; `LlmRegistry` calls
    `logEffects()` only after publish (and, for `store()`, after `staged.commit()`).
  - **Glob `Pattern.DOTALL`, value equality on `KeyRule`/`KeyPolicy`, raw-type guard, and docs
    alignment:** `BlockScope.compile` uses `Pattern.DOTALL`; `KeyRule` and `KeyPolicy`
    implement `equals`/`hashCode`; `KeyPolicy.Builder.rule` rejects raw-type value mismatches;
    `KeyPolicy.Message` uses an explicit `Level` enum; stale pre-ADR-0069 diff wording in
    `LlmRegistry`, `SnapshotLoader`, `part-2-reference.md`, `README.md` and the missing `rules`
    entry at `AGENTS.md:246` were updated.

- **Second review, 2026-12-23.** An independent pass over the branch after the fixes above. Each
  finding was reproduced by running the branch, and the owner approved the changes the same day:
  - **The rule named in an error could be the wrong one.** The attribution added by the first
    review searched the whole message for the key, and a message holds file paths: with a rule on
    `timeout`, a wrong `temperature` in a file called `timeout.conf` was reported as "set by key
    rule #1". `memory/app.conf` did the same. `ConfigValidationException` now carries the key it
    is about, package-private, and the rule is found by that. Only a provider's refusal is still
    searched, because a factory receives an `LlmConfig` and never sees a path.
  - **A refusal while the bundle is built did not name the rule.** `defaultTo` a `TokenWindow` on
    an OpenAI model the tokenizer does not know failed inside `createTokenCountEstimator`, about a
    `memory` the file does not have. The four `create` calls now go through the same step as
    `validate`. A malformed forced `base-url` is not such a case: all six providers accept it when
    they build the model.
  - **`reject` named the wrong line for a substitution.** `api-key = ${VAR}` was reported at
    `env variables`, and `temperature = ${shared.t}` at the line of `shared.t`, with the advice to
    remove it. Resolving replaces the origin, so it is now read from the merged layers before
    they are resolved. A block that is itself a substitution still cannot be read, and the
    message then says `value from …`.
  - **An edit that a `force` overrides at run time was silent.** ADR-0070 decides it: a reload
    that keeps the bundle now warns about a value that was not there at the last accepted load.
    This includes a new value of an ignored key.
  - **No test noticed when the log lines were not written.** With the three calls to
    `logEffects()` removed from `LlmRegistry`, all 309 core tests passed, and the class was not
    among those the mutation run covered. Core's tests now have an SLF4J binding of their own,
    `RecordingLogs`, which adds no dependency.
  - **`temperature = NaN` in a file was accepted by `0.5.0`**, measured with the artifact from
    Central, and is refused since the first review. The CHANGELOG said that nothing changes
    without a policy; it now has a *Fixed* entry. The comment in `LlmConfig` said only a rule can
    bring a `NaN`, and a file can too.
  - **A misspelled scope does nothing, in silence**, for example `forProvider("opnai", ...)`. It
    stays that way, because a reload may add the block later, and the manual now says so.

- **Third review, 2026-12-23:**
  - **`docs/manual/README.md` still said "four of the seven are free"** and omitted `KeyRules`;
    updated to five of the eight.
  - **Two `javac` unused-resource warnings** in `KeyPolicyTest` (`buildWritesTheLines` and
    `aNestedKeyAndAWarningAreFoundTheSameWay`) cleared so core compiles with zero warnings.
  - **Stale pre-ADR-0069 diff wording** updated in `LlmConfig` and `ReloadChange` Javadoc and in
    `docs/manual/part-2-reference.md` (*Records*, *Exceptions*, and *Troubleshooting* for forced
    secret keys); ADR-0069 and ADR-0070 citations linked in `CHANGELOG.md` and
    `part-2-reference.md`.
  - **Forced `timeout` formatting and overflow path:** `KeyPolicy.replaced` now prints a forced
    `Duration` with `Duration.toString()` (e.g. `PT1M`) instead of nanoseconds, and
    `ConfigKey.durationValue` includes `llm.<name>.timeout` when `toNanos()` overflows.

- **Fourth review, 2026-12-23**, of the third one's commit:
  - **`PT1M` in the log could not be copied into the file.** HOCON refuses it with `Could not
    parse time unit 'M'`, while the nanoseconds it replaced were accepted. The `WARN` now prints
    the forced value as `"60s"`, `"1500ms"` or, below a millisecond, `"1500ns"`, and a test puts
    the printed value back in the file. The value given to the parse stays in nanoseconds, as
    ADR-0069 point 7 says.
  - **`ConfigKey` had a second constructor and an interface of its own only for the overflow
    message.** `toHocon` now catches the `ArithmeticException` and has the path already. The
    message ends in `(set by key rule #1 …)`, like the others. The interface also took
    `durationValue` out of the mutation run: the total stayed at 351 because `replaced` gained one
    mutant while `durationValue` lost its only one.
  - **"Always something about the text"** was said of `ConfigValidationException` in the manual and
    in its Javadoc. A rule can give an invalid value, or remove a key the provider needs, and then
    the text is correct. Measured with `force(3.0)` on `TEMPERATURE` and a `store()` of a valid
    text. Both places now name the exception.
  - **The fifth survivor of the second review was dated wrong**, as found before that review. It
    was in `attributeProviderRefusal`, which that review added.

- **README and tutorial, 2026-12-23:** added a *Key rules* section with a `KeyPolicy` example and
  an opening pointer in `README.md` (plus the logging link), and an offline *Key rules* section in
  `docs/manual/part-1-tutorial.md` with the captured output of `./run-rules.sh`.
- **A check of those documents, 2026-12-23**, against the code and a run of the example, found seven
  things. No code changed:
  - **README and tutorial said that every rule that can never apply is refused.** The builder
    refuses one only when an earlier rule on the same key covers every block or has the same scope,
    as ADR-0069 and the reference say. Measured: `ignore()` on `claude-*` and then `reject()` on
    `claude-sonnet-5*` is accepted, and the `reject` never applies. Both now use the reference's
    wording, and the reference names the pattern case.
  - **Nothing said that key rules are not in `0.5.0`**, while the dependency snippets install it.
    P49 met the same problem and added a note. The README, the reference and the tutorial's section
    now have one. It does not point at `main`, as P49's did, because `main`'s README still says
    `0.4.0`. **The `0.6.0` release has to remove these three notes** when it updates the snippets.
  - **"Without secret values"** suggested that `policyEffects()` lists the other values. A
    `PolicyEffect` has a key and an effect, and never a value.
  - **The README did not say that the first rule that covers a block decides.**
  - **The README's *Why* had no point about key rules**, but called its four points "the whole
    library" and said that each example demonstrates one of them. Key rules are now the fifth.
  - **The README's table of `LlmBundle` components left out `policyEffects()`.**
  - **The tutorial's contents said "three deliberate failures"** for step 6, which has had four
    since `1460d10` (2026-09-07).

#### Mutation tests, 2026-12-21 and 2026-12-23

PIT on the new and changed classes with the module's own configuration and `-DtargetClasses`
narrowed to them:

- **2026-12-21 first run (8 classes): 33 mutants not killed** — 25 survived, 8 with no coverage.
  Almost all were in the log messages. Adding 9 tests (7 calling `KeyPolicy.apply` directly in
  `Messages`, plus `theKeys` and `scopesHaveValueEquality`) brought the second run to 170
  mutants, 166 killed (98%). That run misclassified `BlockScope.stringAt` returning `""` as
  equivalent: `BlockScope.modelName("*")` is non-blank and its glob matches `""`, so a block
  with a non-text `model-name` would falsely match.
- **2026-12-23 post-review run (9 classes: `KeyPolicy*`, `KeyRule*`, `ConfigKey*`,
  `BlockScope*`, `PolicyEffect*`, `LlmBundle*`, `ReloadChange*`, `SnapshotLoader*`,
  `LlmConfig*`):** **254 mutants, 249 killed, test strength 98%, 0 without coverage.**
  `BlockScope.stringAt` is now killed by `forModel("*")` against missing/non-text `model-name`.
  The five survivors are accepted:
  - `SnapshotLoader$Loaded.logEffects` (`forEach`) and `KeyPolicy$Applied.log` (`Level.WARN`
    branch): they write to SLF4J, which core's tests do not bind. What is written and when
    `toLog` is populated are tested; delivery to a binding is SLF4J's part.
  - `BlockScope.hashCode`, `KeyRule.hashCode` and `KeyPolicy.hashCode` returning `0`: legal
    hashes; equality is tested for all three.
- **2026-12-23, after the second and third reviews (the nine classes, plus `LlmRegistry*`,
  `ConfigLoader*` and `ConfigValidationException*`):** **351 mutants, 347 killed (99%), 0 without
  coverage.** The four survivors are the three `hashCode` above and `Optional.empty()` replaced by
  itself in `LlmRegistry.reload`, an equivalent mutant. The two that wrote to SLF4J are killed now,
  and the new `Duration` branch in `KeyPolicy.replaced` is killed by
  `KeyPolicyTest.Messages.eachTypedComparisonNoticesADifference`. The first run of the second
  review had a fifth survivor that was a real gap: nothing tested a provider's refusal of a block
  named like a key.
- **2026-12-23, after the fourth review (the same 12 classes):** **361 mutants, 357 killed (99%),
  0 without coverage**, with the same four survivors. The new `inHoconUnits` has nine, all killed.

#### Verified

On 2026-12-23, on this branch, after the fourth review and README/tutorial additions:

- `mvn clean verify` from the root (non-root user): BUILD SUCCESS across all 10 modules, 423 tests,
  0 failures, 0 skipped, 0 compiler warnings in core. Core runs 332 tests, of which 61 are in
  `KeyPolicyTest`.
- `./run-rules.sh` ran against the installed artifacts and its captured output matches the block
  in `docs/manual/part-1-tutorial.md`.
- `build/check-docs.py`: checked 70 ADRs and 86 tracked markdown files, no problems found.

Before it, after the third review:

- `mvn clean verify` from the root (non-root user): BUILD SUCCESS across all 10 modules, 419 tests,
  0 failures, 0 skipped, 0 compiler warnings in core. Core runs 328 tests, of which 57 are in
  `KeyPolicyTest` and 45 in `LlmConfigTest`.
- PIT on the 12 new/changed classes: 351 mutants, 347 killed (99%), 0 uncovered.
- `./run-rules.sh` and `mvn -pl modelrack4j-examples exec:java` without `-q` ran and printed all
  four steps and the three `WARN` lines as expected.
- `build/check-docs.py`: checked 70 ADRs and 86 tracked markdown files, no problems found.

Before it, after the second review:

- `mvn clean verify` from the root: BUILD SUCCESS across all 10 modules, 419 tests, 0 failures. Two
  were skipped, because the run was made as `root`, which ignores the file permissions they rely
  on. Core runs 328 tests, of which 57 are in `KeyPolicyTest`.
- The findings of the second review were run again as a separate program against the fixed
  classes, with a real SLF4J binding: each message and log line is as described above.
- The `KeyRules` example ran and printed all four steps as before.
- `build/check-docs.py`: 70 ADRs, no problems found.

Before it, after the first review:

- `mvn clean verify` from the root: BUILD SUCCESS across all 10 modules (400 tests total, 0
  failures, 0 skipped). Core runs 309 tests, of which 39 are in `KeyPolicyTest` and 44 in
  `LlmConfigTest` (including `Double.NaN` and infinities); the six provider modules (89 tests)
  and the examples (2 tests) pass unchanged.
- `./run-rules.sh` ran against the installed artifacts and printed all four steps as expected.
- `mvn -pl modelrack4j-core javadoc:javadoc`: no warning on the new or changed types (the 7
  pre-existing warnings are on `ReloadFailure`, `MemoryConfig`, `ReloadChange`,
  `StaleLayerException` and `UnknownConfigurationException`).
- `build/check-docs.py`: checked 69 ADRs and 85 tracked markdown files, no problems found.
- No live run. Nothing in this entry calls a model.

### P64 — Core validation and edge-case fixes

**Status:** Done — target 0.6.0 · **Branch:** `task/p64-core-validation-and-edge-fixes`
**Raised by:** audit of `modelrack4j-core` on 2026-12-23

#### What was found and fixed

1. **`moderation` set to a non-block value (`LlmConfig.fromBlock`).** Reading
   `reader.has("moderation.enabled")` alone let Typesafe Config return `false` when a block
   wrote `moderation = true`, so without a `KeyPolicy` rule on `MODERATION_ENABLED` it fell
   through to `requireNoUnknownKeys` and reported `moderation` as an unknown key. Added
   `readModeration(name, reader)`: when `moderation` is present and not a `ConfigObject`, it
   throws `ConfigValidationException` (`llm.<name>.moderation must be a block, but is of type
   ... (...)`), matching `KeyPolicy` and `readCustomProperties`. `moderation = {}` and
   `moderation = null` disable moderation cleanly, and `moderation { typo = true }` is still
   caught by `requireNoUnknownKeys`.
2. **`MemoryConfig` range validation context and ordering (`LlmConfig.readMemory`, `fromBlock`,
   `parseMemory`).** `readMemory` previously built `MessageWindow` / `TokenWindow` before
   `requireNoUnknownKeys` ran, which dropped `llm.<name>` and the value origin from range
   errors and let `max-messages = 0` shadow an unknown key in the same block. Construction is
   now deferred through `Supplier<Optional<MemoryConfig>>` until after `requireNoUnknownKeys`
   and `rethrowFirstMissing` in both `fromBlock` and `parseMemory`, removing the `anyMissing`
   / `built` workaround from `BlockReader` and `LlmConfig`. Range errors from parsed blocks
   now report `llm.<name>.memory.max-messages must be greater than 0, was ... (<origin>)`
   (and the equivalent for `max-tokens`); direct `MemoryConfig` constructors are unchanged.
3. **`Duration.toNanos()` overflow on `debounce` (`LlmRegistry.Builder.debounce`,
   `FileChangeNotifier.of`).** A large positive duration (such as `Duration.ofDays(300_000)`)
   passed both doors and later failed with an undocumented `ArithmeticException` in
   `ConfigWatcher.<init>`. Both methods now validate `debounce` through package-private
   `FileChangeNotifier.validateDebounce`, catching `ArithmeticException` and throwing
   `IllegalArgumentException("debounce is out of range, was " + debounce, overflow)`. Javadoc
   on both methods was updated.
4. **`LlmRegistry.storeIfUnchanged` when `target.text()` returns `null`.** Re-reading the
   layer previously threw a bare `NullPointerException` on `current.equals(expected)`. It now
   guards `current == null` and throws `ConfigValidationException("Configuration source '" +
   target.id() + "' returned no text")`, with Javadoc updated.
5. **`LlmConfig` compact constructor null-handling documentation.** Inspected `LlmConfig` and
   `LlmConfigTest`: `LlmConfigTest.nullRequiredValuesAreRejected` explicitly expects
   `ConfigValidationException` for `null` `modelName` (matching `provider`), while `name`,
   `timeout`, `customPropertiesText` and the `Optional` wrappers throw `NullPointerException`.
   Preserved this runtime contract for compatibility and updated the compact constructor
   Javadoc (and `fromBlock`) to document both `@throws NullPointerException` and
   `@throws ConfigValidationException` accurately.

#### Tests added

- Regression tests for all five fixes in `LlmConfigTest`, `KeyPolicyTest`, `ConfigSourceTest`,
  and `ConfigStoreTest` (including `LlmConfig` null-component matrix, `moderation = true` /
  `{}` / `null` / `{ typo = true }` / unrelated `KeyPolicy` rule, `memory` range errors and
  unknown-key/missing-key precedence in both `fromBlock` and `parseMemory`, `debounce`
  overflow and `Long.MAX_VALUE` nanos boundary, and `storeIfUnchanged` with a `null`-returning
  `WritableConfigSource`).
- Empty `memory {}` without `memory.type` in `LlmConfigTest`.
- Strengthened `hashCode()` assertions for `BlockScope`, `KeyRule`, and `KeyPolicy` in
  `KeyPolicyTest` using deterministically distinct pairs, killing all three
  `PrimitiveReturnsMutator` survivors noted in P63.
- `FakeNullTokenEstimationProviderFactory` and tests in `LlmRegistryTest` for
  `factory.tokenEstimation() == null` under `token-window`, plus package-private
  `SnapshotLoader.indexFactories(Iterable<ProviderFactory>)` tested directly for `null`/blank
  and duplicate `providerId`.

#### Verified

On 2026-12-23, on this branch:

- `mvn clean install` across all 10 modules: BUILD SUCCESS, 435 tests (344 in core, 89 across
  the 6 provider modules, 2 in examples), 0 failures, 0 errors, 0 skipped, 0 compiler warnings,
  0 new Javadoc warnings.
- Targeted PIT mutation run on the changed classes: all 3 `hashCode()` `PrimitiveReturnsMutator`
  survivors killed (`PrimitiveReturnsMutator` 5/5), 0 uncovered mutants; a surviving
  `rethrowFirstMissing` mutant in `LlmConfig.parseMemory` was caught and killed by adding a
  missing-key assertion on `parseMemory` in `LlmConfigTest`.
- `python3 build/check-docs.py`: checked 70 ADRs and 86 tracked markdown files, no problems
  found.
- No live run. Nothing in this entry calls a model.

### P65 — Watcher deadline arithmetic and coverage

**Status:** Done — target 0.6.0 · **Branch:** `task/p65-watcher-timing-and-coverage`
**Raised by:** audit of `modelrack4j-core` watcher and file-source code on 2026-12-23

#### What was found and fixed

1. **`ConfigWatcher.waitMillis()` wraparound, `Long.MAX_VALUE` sentinel, and rounding overflow.**
   `waitMillis()` previously initialised `long deadline = Long.MAX_VALUE`, merged the retry
   deadline with `Math.min(deadline, retryAt)`, and checked `deadline == Long.MAX_VALUE` to
   detect "no deadline". When both a debounce and a re-registration retry were active across
   `System.nanoTime()` wraparound (positive to negative), `Math.min` chose the wrapped negative
   timestamp instead of the earlier positive one; a real deadline equal to `Long.MAX_VALUE` was
   misclassified as no deadline; and `(remaining + 999_999) / 1_000_000` overflowed to a
   negative number for `remaining > Long.MAX_VALUE - 999_999` (reachable since P64 permits
   `Duration.ofNanos(Long.MAX_VALUE)`). Extracted package-private
   `ConfigWatcher.waitMillis(long now, boolean pending, long debounceDeadline, boolean hasLost, long retryAt)`
   called by the instance method: it compares signed remaining durations (`debounceDeadline - now`
   and `retryAt - now`) using the boolean flags rather than a sentinel, preserves the `<= 0 -> 1`
   anti-spin invariant, and rounds positive remainders up via division and remainder
   (`remaining / 1_000_000L` plus `1` when `remaining % 1_000_000L != 0`) without overflow.
   Verified against JDK `AbstractWatchService.poll` / `LinkedBlockingDeque.pollFirst` /
   `TimeUnit.toNanos` bytecode that `awaitEvent()` handles the maximum returned value
   (`9_223_372_036_855L` ms) cleanly because `TimeUnit.MILLISECONDS.toNanos` saturates at
   `Long.MAX_VALUE`.
2. **Parent-directory symlink caveat (`ConfigWatcher.group`).** Documented in `group`'s
   `@implNote` that `parent.toRealPath()` resolves symbolic links on the parent or any ancestor
   directory (needed to deduplicate registrations), so swapping a symlink on a parent or
   ancestor directory itself is not detected — only changes or symlink swaps inside the watched
   directory (such as a Kubernetes ConfigMap's `..data` link) are observed.
3. **Redundant path normalisation (`WritableFileConfigSource`).** Removed the redundant
   `.toAbsolutePath().normalize()` calls on `file` in `requireIncludeCanBeValidated` and
   `describeReplacedFile`; the compact constructor already stores `FileBacked.stored(file)`,
   matching `destination()`.

#### Tests added

- `ConfigWatcherTest` (8 tests): deterministic unit tests for `ConfigWatcher.waitMillis(...)`
  covering neither deadline active (`-1`), single active deadline (ignoring the inactive one),
  both active (debounce earlier and retry earlier), expired/due deadlines (`0`, negative,
  `Long.MIN_VALUE` -> `1`), ceiling millisecond rounding (`1`, `999_999`, `1_000_000`,
  `1_000_001`, `2_000_000`, `2_000_001` ns), `System.nanoTime()` wraparound across
  `Long.MAX_VALUE` to `Long.MIN_VALUE` in both directions, valid deadlines equal to
  `Long.MAX_VALUE`, and huge remaining durations up to `Long.MAX_VALUE`
  (`9_223_372_036_855L` ms).
- `ConfigSourceTest` (2 tests): `FileChangeNotifier.start` throwing `UncheckedIOException` when
  a watched file's parent directory is missing (verifying `state` stays `NEW` on retry,
  `close()` succeeds safely, and a subsequent `start()` reports `CLOSED`) and when a configured
  path has no parent directory (filesystem root).
- `ReloadTest` (1 test): `lostDirectoryRetriesUntilRecreated`, deleting a watched directory,
  waiting via `RecordingLogs` until `ConfigWatcher.reregisterIfDue` logs a failed retry
  (`cannot re-register`) while absent, atomically moving a replacement directory into place,
  and verifying both the recovery reload and a follow-up edit reload.

#### Verified

On 2026-12-23, on this branch:

- `mvn clean install` across all 10 modules: BUILD SUCCESS, 446 tests (355 in core, 89 across
  the 6 provider modules, 2 in examples), 0 failures, 0 errors, 0 skipped, 0 compiler warnings in
  core, 0 new Javadoc warnings.
- `ReloadTest` and `ConfigWatcherTest` run 3 consecutive times: 3/3 BUILD SUCCESS (32 tests per
  run, 0 failures, 0 flakes).
- JaCoCo on `modelrack4j-core` (before -> after):
  - `FileChangeNotifier.java`: line 40/43 (93.0%) -> 43/43 (100.0%), branch 9/10 (90.0%) ->
    10/10 (100.0%), instruction 154/163 (94.5%) -> 163/163 (100.0%).
  - `ConfigWatcher.java`: line 125/141 (88.7%) -> 137/146 (93.8%), branch 50/56 (89.3%) ->
    56/60 (93.3%), instruction 488/535 (91.2%) -> 529/554 (95.5%).
  - Overall `modelrack4j-core`: line 1316/1358 (96.9%) -> 1331/1363 (97.7%), branch 486/512
    (94.9%) -> 493/516 (95.5%), instruction 6080/6252 (97.2%) -> 6126/6267 (97.8%).
- `python3 build/check-docs.py`: checked 70 ADRs and 86 tracked markdown files, no problems
  found.
- No live run. Nothing in this entry calls a model.

### P66 — Provider SPI contract, test coverage and warning cleanup

**Status:** Done — target 0.6.0 · **Branch:** `task/p66-providers-contract-and-tests`
**Raised by:** audit of `ProviderFactory` and the six provider modules on 2026-12-23

#### What was found and fixed

1. **`ProviderFactory.createStreamingChatModel` Javadoc (both overloads).** Both
   `createStreamingChatModel(LlmConfig)` and `createStreamingChatModel(LlmConfig, ModelContext)`
   documented `@return the streaming model, or empty when streaming is false`. In fact
   `SnapshotLoader` invokes `createStreamingChatModel` only when `config.streaming()` is `true`,
   and all six provider factories unconditionally return `Optional.of(...)` regardless of that
   flag. Updated both overloads to state the real contract: core calls the method only when
   `config.streaming()` is `true`, so factories do not need to check the flag and return empty
   only when the provider does not support streaming. Checked `docs/manual/part-2-reference.md`;
   it lists only the signatures and contains no contradicting prose.
2. **Six `javac` warnings in `CountingPort.java:116`.** All six provider test helpers opened
   `try (Socket ignored = socket.accept())`, triggering `-Xlint:try` (*auto-closeable resource
   ignored is never referenced in body of corresponding try statement*). Replaced across all six
   copies with an explicit `try { accepted.incrementAndGet(); } finally { client.close(); }`,
   preserving the count-before-close ordering and closing the socket without `@SuppressWarnings`.
3. **Wraparound-unsafe deadline comparison in all six `*ProviderIT.java` files.** Replaced
   `System.nanoTime() < deadline` with `System.nanoTime() - deadline < 0` in `awaitEvents`
   across `OpenAiProviderIT`, `AnthropicProviderIT`, `GeminiProviderIT`, `GlmProviderIT`,
   `OllamaProviderIT` and `MistralProviderIT`.

#### Tests added and LangChain4j 1.25.0 inspectability check

- `OllamaProviderFactoryTest` (3 tests): `directCallWithoutBaseUrlThrows` (covering
  `baseUrl(config)` `orElseThrow` on `createChatModel` and `createStreamingChatModel`),
  `ordinaryConfigurationValidates` (`validate(config)`), and `capabilitiesMatchTheMatrix`
  (`createStreamingChatModel` present, `createModerationModel` and `createTokenCountEstimator`
  empty).
- `AnthropicProviderFactoryTest`, `GeminiProviderFactoryTest` and `GlmProviderFactoryTest`
  (2 tests each): `directCallWithoutApiKeyThrows` (covering `apiKey(config)` `orElseThrow` on
  all direct entry points) and `omittedTemperatureIsNotInvented` (`Optional.empty()` leaves
  `defaultRequestParameters().temperature()` `null` on both chat and streaming models, matching
  OpenAI, Ollama and Mistral).
- `MistralProviderFactoryTest` (1 test): `directCallWithoutApiKeyThrows` (covering
  `apiKey(config)` `orElseThrow` on `createChatModel`, `createStreamingChatModel` and
  `createModerationModel`).
- `OpenAiProviderFactoryTest`: verified already at 100.0% line, branch and instruction coverage.
- **Public inspectability of `timeout`, `logRequests` and `logResponses` in LangChain4j
  `1.25.0`:** checked all 16 model classes (`*ChatModel`, `*StreamingChatModel`,
  `*ModerationModel`, `*TokenCountEstimator`) and all 6 `*ChatRequestParameters` classes via
  `javap -public`. Public APIs expose `provider()`, `defaultRequestParameters().modelName()`,
  `defaultRequestParameters().temperature()`, `listeners()` and moderation `modelName()`, while
  `baseUrl` and OpenAI's omitted `Authorization` header are verified locally against loopback
  sockets. None of the 16 model classes exposes public getters for `timeout`, `logRequests` or
  `logResponses` (they live inside private internal HTTP client wrappers). Provider modules also
  carry no SLF4J test provider (SLF4J defaults to NOP), and stalling-socket timeout probes would
  contend with upstream default `maxRetries` backoff across six HTTP stacks. No `setAccessible`
  reflection hacks were added.

#### Verified

On 2026-12-23, on this branch:

- `mvn clean install` across all 10 modules: BUILD SUCCESS, 456 tests (355 in core, 99 across
  the 6 provider modules — 13 OpenAI, 15 Anthropic, 15 Gemini, 28 GLM, 15 Ollama, 13 Mistral —
  and 2 in examples), 0 failures, 0 errors, 0 skipped, **0 `javac` warnings** across all 10
  modules, 0 new Javadoc warnings.
- JaCoCo across all 6 provider modules (before -> after):

  | Module | Line | Branch | Instruction |
  |---|---|---|---|
  | `modelrack4j-provider-openai` | 44/44 (100.0%) -> 44/44 (100.0%) | 4/4 (100.0%) -> 4/4 (100.0%) | 197/197 (100.0%) -> 197/197 (100.0%) |
  | `modelrack4j-provider-anthropic` | 39/40 (97.5%) -> 40/40 (100.0%) | 0/0 (n/a) | 151/158 (95.6%) -> 158/158 (100.0%) |
  | `modelrack4j-provider-gemini` | 39/40 (97.5%) -> 40/40 (100.0%) | 0/0 (n/a) | 161/168 (95.8%) -> 168/168 (100.0%) |
  | `modelrack4j-provider-glm` | 41/42 (97.6%) -> 42/42 (100.0%) | 4/4 (100.0%) -> 4/4 (100.0%) | 164/171 (95.9%) -> 171/171 (100.0%) |
  | `modelrack4j-provider-ollama` | 28/31 (90.3%) -> 31/31 (100.0%) | 0/0 (n/a) | 118/135 (87.4%) -> 135/135 (100.0%) |
  | `modelrack4j-provider-mistral` | 43/44 (97.7%) -> 44/44 (100.0%) | 0/0 (n/a) | 164/171 (95.9%) -> 171/171 (100.0%) |

- `python3 build/check-docs.py`: checked 70 ADRs and 86 tracked markdown files, no problems
  found.
- No live run. The `*ProviderIT` deadline fix is compiled offline; no model was called.

### P67 — API ergonomics for 0.6.0

**Status:** Done — target 0.6.0 · **Branch:** `task/p67-api-ergonomics` ·
**Produced:** [ADR-0071](../adr/0071-a-sealed-common-base-for-library-exceptions.md),
[ADR-0072](../adr/0072-reload-listeners-unsubscribe-through-a-registration-handle.md)
**Raised by:** API ergonomics audit for `0.6.0` on 2026-12-23 (all 6 items approved by owner)

#### What changed

1. **Non-throwing lookup and registry/snapshot symmetry (`LlmRegistry`, `LlmSnapshot`).** Added
   `Optional<LlmBundle<T>> find(String)` to both `LlmSnapshot` and `LlmRegistry` (null-checked;
   on `LlmRegistry`, a single volatile read of `bundles` avoiding TOCTOU between `contains` and
   `get`) and `boolean contains(String)` to `LlmRegistry` mirroring `LlmSnapshot.contains`.
2. **Varargs overloads on `LlmRegistry.Builder`.** Added `configFiles(Path...)` and
   `sources(ConfigSource...)` delegating to the existing `List` overloads via `List.of(...)`
   after null-checking the array, rejecting `null` arrays and `null` elements with
   `NullPointerException`.
3. **Type-safe `Builder.customPropertiesHandler` and `withoutCustomPropertiesHandler()`.**
   Changed `customPropertiesHandler(CustomPropertiesHandler<U>)` to reject `null` with
   `NullPointerException` and return a new `Builder<U>` copying all 7 other builder fields via a
   private copy constructor (removing the `@SuppressWarnings("unchecked")` aliasing cast on
   `this` and leaving the original `Builder<T>` unchanged). Added
   `withoutCustomPropertiesHandler()` returning a new `Builder<Void>` copying all other fields
   with `customPropertiesHandler = null`.
4. **Reload listener unsubscription via `ListenerRegistration` ([ADR-0072](../adr/0072-reload-listeners-unsubscribe-through-a-registration-handle.md)).**
   Added public `ListenerRegistration extends AutoCloseable` with non-throwing `close()`.
   Changed `LlmRegistry.onReload` and `LlmRegistry.onReloadFailure` to return
   `ListenerRegistration` backed by a unique internal `Registration` entry (identity equality +
   `AtomicBoolean`) in each `CopyOnWriteArrayList`, ensuring duplicate `Consumer` registrations
   stay independent, repeated `close()` is idempotent, closing from inside a reload or failure
   callback is safe, and closing another registration during a reload skips it immediately.
5. **Public `LlmConfig.builder()` and `toBuilder()`.** Added `LlmConfig.builder()`,
   `LlmConfig.toBuilder()`, and `LlmConfig.Builder` with defaults matching
   `modelrack4j-reference.conf` (`timeout = 60s`, boolean flags `false`, optional fields empty,
   `customPropertiesText = "{}"`), ergonomic nullable setters for optional fields, and `build()`
   delegating directly to the canonical record constructor.
6. **Sealed common base `ModelrackException` ([ADR-0071](../adr/0071-a-sealed-common-base-for-library-exceptions.md), amending [ADR-0053](../adr/0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md)).**
   Added `public abstract sealed class ModelrackException extends RuntimeException` with
   package-private constructors permitting `ConfigAccessException`, `ConfigValidationException`,
   `StaleLayerException`, and `UnknownConfigurationException`. Preserved ADR-0053's disjointness:
   `ConfigAccessException` and `ConfigValidationException` remain unrelated siblings.

#### Tests added

24 new unit tests in `modelrack4j-core`:

- `LlmRegistryTest` (+6): `NonThrowingLookup` (3 tests: present/absent on registry and
  snapshot, `null` rejection, reload add/remove with frozen snapshot) and `ExceptionHierarchy`
  (3 tests: sealed hierarchy and permitted subclasses, `ConfigAccessException`/
  `ConfigValidationException` sibling disjointness, catching all four real failures as
  `ModelrackException`).
- `ConfigSourceTest` (+11): `VarargsOverloads` (4 tests: single/multiple precedence and array
  mutation isolation for `configFiles(Path...)` and `sources(ConfigSource...)`, empty varargs
  failing at `build()`, `null` array and `null` element rejection) and `ListenerUnsubscription`
  (7 tests: closing reload and failure handles including try-with-resources, duplicate `Consumer`
  isolation and idempotent double `close()`, closing self inside reload and failure callbacks,
  closing another registration inside a callback skipping it immediately, `null` listener
  rejection, concurrent multi-threaded close during reloads).
- `CustomPropertiesTest` (+3): `null` rejection on `customPropertiesHandler`, non-aliasing
  across intermediate `Builder<Void>` / `Builder<SupportProps>` / `Builder<String>`, and
  `withoutCustomPropertiesHandler()` preserving all 7 other builder fields (`sources`, `watch`,
  `debounce`, `notifier`, `chatModelListeners`, `moderationModelListeners`, `keyPolicy`).
- `LlmConfigTest` (+4): `BuilderApi` (defaults verified equal to `modelrack4j-reference.conf`
  via `LlmRegistry`, all 14 fields matching canonical constructor, `toBuilder()` round-trip and
  clearing every optional field with `null`, and full validation delegation to `LlmConfig`).

#### Documentation updated

- `docs/adr/0071-a-sealed-common-base-for-library-exceptions.md`,
  `docs/adr/0072-reload-listeners-unsubscribe-through-a-registration-handle.md`,
  `docs/adr/0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md` (`Status:` line
  only), and `docs/adr/README.md`.
- `docs/manual/part-2-reference.md`, `CHANGELOG.md`, `AGENTS.md`, `docs/tasks/README.md`, and
  this entry.

#### Verified

On 2026-12-23, on this branch:

- `mvn clean install` across all 10 modules: BUILD SUCCESS, 480 tests (379 in core, 99 across
  the 6 provider modules — 13 OpenAI, 15 Anthropic, 15 Gemini, 28 GLM, 15 Ollama, 13 Mistral —
  and 2 in examples), 0 failures, 0 errors, 0 skipped, **0 `javac` warnings** across all 10
  modules, **0 new Javadoc warnings**.
- `python3 build/check-docs.py`: checked 72 ADRs and 88 tracked markdown files, no problems
  found.
- No live run. Nothing in this entry calls a model.

---

### P68 — Javadoc cleanup, documentation drift fixes and audit closeout

**Status:** Done — target 0.6.0 · **Branch:** `task/p68-javadoc-docs-and-audit-closeout` ·
**Raised by:** final verification and closeout pass of the 0.6.0 audit (following P64–P67) on
2026-12-23

#### What changed

1. **Javadoc warnings cleared across all 10 modules (0 `javadoc` warnings, 0 `javac` warnings).**
   - `modelrack4j-core`: added main descriptions to the compact constructor Javadocs in
     `ReloadFailure`, `MemoryConfig.MessageWindow`, `MemoryConfig.TokenWindow`, and
     `ReloadChange`; documented the private serialized fields in `StaleLayerException`
     (`layerId`, `current`) and `UnknownConfigurationException` (`configurationName`) with main
     descriptions and `@serial` tags.
   - All 6 provider factories (`OpenAiProviderFactory`, `AnthropicProviderFactory`,
     `GeminiProviderFactory`, `GlmProviderFactory`, `OllamaProviderFactory`,
     `MistralProviderFactory`): added explicit public no-arg constructors with concise Javadoc
     comments for `ServiceLoader` instantiation, clearing the default-constructor warnings.
2. **Unused import removed.** Removed unused `java.nio.charset.StandardCharsets` from
   `modelrack4j-examples`'s `CatalogTest`.
3. **Three minor documentation drifts fixed.**
   - `docs/tasks/open-decisions.md`: updated `D1 to D9 are all settled` to `D1 to D10 are all
     settled` (D10 was settled on 2026-09-07 under ADR-0061).
   - `docs/adr/README.md`: moved ADR-0069 and ADR-0070 from **Process** into **Structure and
     configuration**.
   - `modelrack4j-examples` `AtomicSnapshot`: included `{@link KeyRules}` in the `@implNote`
     list of free examples.
4. **Real P67 test gap closed (caught by PIT).** Full mutation testing on `modelrack4j-core`
   uncovered a surviving `NegateConditionalsMutator` mutant in `LlmRegistry$Registration.close`
   (`if (closed.compareAndSet(false, true)) { list.remove(this); }`): because `notify()` skips
   closed entries via `isClosed()`, existing tests passed even when `list.remove(this)` did not
   run on the first `close()`, silently retaining closed registrations in the list (defeating
   ADR-0072's leak-prevention guarantee). Added package-private `reloadListenerCount()` and
   `failureListenerCount()` on `LlmRegistry`, added
   `ConfigSourceTest.ListenerUnsubscription.closeRemovesRegistrationFromInternalLists()`, and
   asserted zero remaining reload listeners at the end of
   `concurrentCloseDuringReloadsIsThreadSafe()`.

#### Verified

On 2026-12-23, on this branch (OpenJDK 21.0.13.0.3, Maven 3.9.15):

- `mvn clean install` across all 10 modules: BUILD SUCCESS, **481 tests** (380 in core, 99
  across the 6 provider modules — 13 OpenAI, 15 Anthropic, 15 Gemini, 28 GLM, 15 Ollama, 13
  Mistral — and 2 in examples), 0 failures, 0 errors, 0 skipped, **0 `javac` warnings** and
  **0 `javadoc` warnings** across all 10 modules.
- **PIT mutation testing on `modelrack4j-core`** (on fresh `target/classes` after `clean
  install`; `mutations.xml` confirmed to cover all 44 mutated classes including P67's
  `LlmConfig$Builder` and `LlmRegistry$Registration`):
  - Full core run (before closing the `Registration.close` gap): **522 mutations**, **514
    killed (98%)** — 513 `KILLED` + 1 `TIMED_OUT` (`LlmRegistry$Builder.chooseNotifier`, the
    expected watcher-disable timeout) — **7 `SURVIVED`**, **1 `NO_COVERAGE`**; line coverage
    1260/1288 (98%), test strength 99%.
  - Classification of all 9 non-`KILLED` mutants:
    - 1 real P67 test gap: `LlmRegistry$Registration.close:792` (`NegateConditionalsMutator`) —
      closed and killed in the re-run below.
    - 6 known equivalent mutants (baseline since P41/P48/P49/P54): `LlmRegistry.reload:506`
      (`EmptyObjectReturnValsMutator`, `Optional.empty()` → `Optional.empty()`) and the 5
      redundant `BlockReader.record` calls in `scoped`, `has`, `string`, `dbl`, and `value`
      (lines 69, 75, 80, 109, 119; every call site already records the path via its paired
      check/read).
    - 1 expected timeout: `LlmRegistry$Builder.chooseNotifier:1212` (`NullReturnValsMutator`,
      counted as killed by PIT).
    - 1 intentionally uncovered line (baseline documented in `AGENTS.md`):
      `WritableFileConfigSource.stage:159` (`VoidMethodCallMutator` removing `discardStaged` in
      the `finally` cleanup branch for an I/O failure between `createTempFile` and
      `writeString`).
  - Targeted re-run on `io.github.maxtrezzi.modelrack4j.LlmRegistry*` after adding the leak
    test (`LlmRegistry`, `LlmRegistry$Builder`, `LlmRegistry$Registration`): **76 mutations**,
    **75 killed (99%)** — 74 `KILLED` + 1 `TIMED_OUT` (`chooseNotifier:1220`) — **1 `SURVIVED`**
    (the equivalent `Optional.empty()` in `reload:506`), **0 `NO_COVERAGE`**, line coverage
    217/217 (100%). Zero non-equivalent survivors remain anywhere in `modelrack4j-core`.
- **JaCoCo coverage** (`org.jacoco:jacoco-maven-plugin:0.8.12`, run after PIT):

  | Module | Line | Branch | Instruction |
  |---|---|---|---|
  | `modelrack4j-core` | 1426/1458 (97.8%) | 497/520 (95.6%) | 6515/6656 (97.9%) |
  | `modelrack4j-provider-openai` | 45/45 (100.0%) | 4/4 (100.0%) | 197/197 (100.0%) |
  | `modelrack4j-provider-anthropic` | 41/41 (100.0%) | 0/0 (n/a) | 158/158 (100.0%) |
  | `modelrack4j-provider-gemini` | 41/41 (100.0%) | 0/0 (n/a) | 168/168 (100.0%) |
  | `modelrack4j-provider-glm` | 43/43 (100.0%) | 4/4 (100.0%) | 171/171 (100.0%) |
  | `modelrack4j-provider-ollama` | 32/32 (100.0%) | 0/0 (n/a) | 135/135 (100.0%) |
  | `modelrack4j-provider-mistral` | 45/45 (100.0%) | 0/0 (n/a) | 171/171 (100.0%) |

- **Free examples** (against freshly installed `0.6.0-SNAPSHOT` jars): `KeyRules`,
  `DatabaseSource`, `CustomProperties`, `AtomicSnapshot` (0 torn pairs via `snapshot()`), and
  `LocalDevelopment` (gracefully handles absent local Ollama server and demonstrates refusal
  of `production.conf` alone without `OPENAI_API_KEY`) — all 5 exited 0.
- `python3 build/check-docs.py`: checked 72 ADRs and 88 tracked markdown files, no problems
  found.
- No live API run. Nothing in this entry calls a paid provider.

### P69 — Review after the refactorings

**Status:** Done — target 0.6.0 · **Branch:** `task/p69-review-after-the-refactorings` ·
**Raised by:** the owner, on 2026-12-23, asking for a general check of the code after P63–P68;
then *"Correggi tutto"* on its findings

One branch for the whole batch, as `docs/tasks/README.md` allows: every item came out of one
review.

#### What was found

P64–P68 had introduced no wrong behaviour. Items 1 to 9 below were already in `0.5.0`;
each was reproduced by running code before it was fixed.

1. **A credential in `toString()`.** `FixedConfigSource` is a record, so its generated `toString()`
   printed the whole text of the layer, and `registry.sources()` and `ReloadFailure` print their
   layers. ADR-0047 had covered `LlmConfig` only. `0.1.0` to `0.5.0` are affected.
2. **Hot reload ended in silence when the watched directory was renamed away and replaced.** The
   registration follows the inode. The related limit, a `current` link that changes target, was
   documented; this one was not. Both are closed by ADR-0073.
3. **An interrupt flag ended the watcher thread with no log.** A listener calling
   `Thread.currentThread().interrupt()` was enough, and `SnapshotLoader` restores the flag itself
   when a handler throws `InterruptedException`.
4. **A false `ERROR`, *"config watcher stopped"*, on a normal close** that met a directory being
   registered: `ClosedWatchServiceException` was caught around `take()` and `poll()` only.
5. **The `include` guard of a store missed `include"a.conf"`** and an include with a comment before
   the name. The expression had been corrected once already, so it is gone: `IncludeDetector` asks
   the parser. It also stops refusing an include inside a comment.
6. **A staged file was always `.conf`**, so HOCON was validated and written into an `app.json` or an
   `app.properties`, which the next reload could not read. Found while fixing item 5.
7. **`DefaultCreate` refused a factory that wraps another one** when both are of the one-argument
   kind. Its flag was per thread, and its `@implNote` said a second entry could only be the loop.
8. **`build()` closed the caller's notifier on a `RuntimeException` only.** An `AssertionError` from
   a handler left it open. So did a builder refused before any layer was read, such as
   `watch(true)` together with `notifier(...)`. One `catch` around the whole method covers both.
9. **An unknown key was hidden by a value of the wrong type**, and by a missing `memory.type`:
   `memory { tpye = message-window }` said that `memory.type` was missing. `BlockReader` now
   collects every failure, not only the missing values. `memory = 5` gets a message like the one of
   `moderation`.
10. **Smaller things.** An assertion inside a `finally` in `ConfigSourceTest`, added by P67.
    `ModelrackException`'s Javadoc promised an exhaustive `switch` without saying Java 21, also P67.
    `GlmProviderFactory` credited its 16-byte minimum to RFC 7518, which asks for 32: the number is
    the Zhipu client's, whose `AuthorizationUtils` declares its algorithm with 128 bits.
    `LlmConfig.buildMemory` dropped the cause. The reference did not name `BlockScope`'s methods or
    `LlmConfig.fromBlock`.

**ADR-0049 repeats the RFC 7518 sentence and stays as it is**, because an accepted ADR's body is
frozen. The threshold it decides is right: 15 bytes are refused by the provider and 16 pass.

#### The user documentation, checked against the code

The owner then asked for an assessment of the documentation, and for its findings to be corrected on
this branch. The README, the manual, the catalogue, `CONTRIBUTING.md` and the CHANGELOG were read end
to end; every `hocon` block was loaded through the library, every complete Java snippet compiled, and
the offline tutorial steps run. Those agreed with the pages. What did not was prose:

- **Moderation on the `AiServices` streaming path does run.** The README and the reference said it
  does not, on the strength of upstream issue #2779. A probe on `1.25.0`, with a streaming model and a
  moderation model of its own and a method marked `@Moderate`: `moderate` is called once, the flagged
  answer is ignored, and the reply completes; the blocking path throws `ModerationException`. So the
  user's text is sent, which the old sentence denied. Upstream closed the issue as *not planned* on
  2026-03-06. `milestones.md` (M2) keeps the old wording, as the record of that day.
- **A rejected `store()` neither logs nor calls `onReloadFailure`.** The README's logging section and
  the reference's reload guarantees said or implied that it does both. The Javadoc was right.
- **The tutorial's Jackson line failed as written**: its record has no `@JsonProperty`, so
  `prompt-id` is an `UnrecognizedPropertyException`.
- **The notes on what `0.5.0` lacks were incomplete**, and this branch had made the README's one
  false. The one that mattered said that `ConfigSource.of(...)` hides its text, which `0.5.0` prints.
  **At the release of `0.6.0`, remove these notes**: the README's status box, the tutorial's box under
  *Key rules*, and the reference's box at the top. The sentence about `0.5.0` beside
  `LlmConfig.toString()` stays.
- **The catalogue promised a live test "at every release"** for a provider module, and GLM's was not
  run for `0.5.0` (P61). It now says "on the date shown".
- Two wrong counts in the reference, and a sentence saying that five exception types were all the
  library throws, on a page that names three JDK ones.

Added: `SECURITY.md`; the reference's contents table now reaches *Key rules*, *Storing a layer back*
and the other sections it left out; the factory methods of `ConfigSource` in one table; the watcher's
two limits in the README and in *Troubleshooting*; links to the Javadoc on javadoc.io. Nine table
cells of the reference held more than 60 words, and now none does. Notes meant for whoever maintains
the code, and links to `P6` and `P58`, left the user pages.

**Not done, and each its own item if the owner wants it:** a shorter README (about 7,500 words, of
which 23% stand word for word in the reference, counted in runs of seven words or more), and a page
on testing an application without calling a provider.

**`SECURITY.md` relies on a repository setting**, *Private vulnerability reporting*, which the owner
turned on on 2026-12-23. With it off, the link in that page leads nowhere. To read it:
`gh api repos/maxtrezzi/modelrack4j/private-vulnerability-reporting`.

#### Verified

On 2026-12-23 (Temurin 25.0.3, Maven 3.9.16, AMD Ryzen 7 7840HS, Pop!_OS 24.04):

- `mvn clean install`, ten modules: BUILD SUCCESS, **525 tests** (424 in core, 380 before), none
  failed or skipped, no `javac` or Javadoc warning.
- **The new tests against the old code** (`dev`'s sources, the new test classes): 32 failures and
  errors, and every one is a new test. The test of item 4 cannot fail there, because the old watcher
  registered at another moment; it was checked by moving the new `catch` back around the wait, and
  it failed five times out of five.
- **The four classes of tests that watch or write files, six more times**, three at once: all green.
- **PIT on core**: 548 mutants, 537 killed or timed out, 10 survived, 1 not covered. Known from P68:
  `reload:506`, two `BlockReader.record` calls, the uncovered cleanup in
  `WritableFileConfigSource.stage`. New and equivalent: five values that `LlmConfig` returns after
  refusing a block, which nobody reads because `rethrowFirstFailure` throws first. New and real: the
  condition that decides when `DefaultCreate` clears its thread-local, now covered by
  `ModelListenersTest.theGuardOutlivesANestedCall`; a second run on that class kills it. The last
  one removes the `ThreadLocal.remove()` itself, which only leaves an empty queue on the thread.
- **One directory check costs about 10 µs** (`toRealPath` and one read of attributes, three rounds
  of 200,000, on ext4 on NVMe). One machine is not a benchmark.
- The five free examples exit 0. `python3 build/check-docs.py`: no problems.
- Not run: `-Pintegration` and the examples that call a paid API. Nothing here changes what is sent
  to a provider. Windows and macOS were not tried either; ADR-0073 says what that leaves open.

---

### P70 — An advisory against `jjwt-impl`, with no fixed version

**Status:** Done — target 0.6.0 · **Branch:** `task/p70-jjwt-advisory` · **Raised by:** the
`known vulnerabilities` check, which failed on `dev` on 2026-12-23, on the push that merged P69

#### What was found

- **GHSA-j78m-9g88-c867 (CVE-2026-142242), High, 8.2**: `DefaultJwtParser` decompresses a token with no
  limit. GitHub reviewed the advisory at 21:34 UTC. The check on P69's pull request had run a few
  minutes before; the push to `dev`, at 21:48, met it. Nothing in P69 touches the dependency.
- **Where it comes from**: `langchain4j-community-zhipu-ai`, so the GLM provider only. The client's POM
  names `jjwt` `0.13.0` in each version that `0.1.0` to `0.5.0` used.
- **Not reachable here.** Of the 80 classes in the client's jar, `AuthorizationUtils` alone names
  JJWT; it calls `Jwts.builder()` to sign a token and names no parser. Nothing under this
  repository's `src/main` uses the library.
- **There is nothing to move to.** `0.13.0` is the latest `jjwt-impl` on Central and every earlier
  version is affected; `1.25.0-beta35` is the latest Zhipu client. The fix is proposed in
  [jwtk/jjwt#1093](https://github.com/jwtk/jjwt/pull/1093), open since 2026-12-15 and not merged.
  Excluding the jar is not an option: the client signs with it.

#### What was done

ADR-0064 point 4 and ADR-0068 already decide both halves, so there is no new ADR:

- `osv-scanner.toml`, the first entry this project has needed, with a reason and
  `ignoreUntil = 2027-01-31`.
- A notice under *Security* in the CHANGELOG: who is exposed, the releases that bring the library, and
  a way to be safe without a fixed version. ADR-0068 asks that the GitHub release of `0.6.0` carry it too.

**When a fixed version is published**, manage `jjwt-impl` in the parent POM as ADR-0065 did for
Jackson, delete the entry, and say so in the CHANGELOG.

**The weekly run on `main` will fail until `0.6.0`**, because `main` has no such file. ADR-0064
expects that, and `main` is not to be touched for it.

#### Verified

On 2026-12-23:

- `build/osv-scan.sh`, with the versions the workflow pins: exit 0, 36 packages scanned, one finding
  filtered with its reason. With the same entry dated 2026-12-01 the scanner exits 1, so the expiry
  works.
- The parser setting in the CHANGELOG, on `0.13.0`: a token of 6,623 characters holding 5,000,000 is
  read by a default parser and refused after `zip().clear()`; an uncompressed one is read by both.

---

### P71 — 0.6.0: the pre-release check and the release

**Status:** Done — on Maven Central 2026-12-23 · **Branches:** `release/0.6.0`,
`docs/0.6.0-on-central` · no ADR ·
**Raised by:** the owner on 2026-12-23

`0.6.0` carries P63 to P70. It is a minor and not `0.5.1` because it adds API (key rules, `find`,
`LlmConfig.builder()`) and breaks some: the CHANGELOG marks three changes as breaking.

#### What the check changed

- **The CHANGELOG did not say that `LlmBundle`'s seventh component breaks record patterns.** The old
  constructor is kept, so the entry read as compatible. A six-part pattern on `LlmBundle`, possible in
  an application on Java 21 or later, compiles against `0.5.0` and not against this version: *"incorrect
  number of nested patterns"*. The entry now says so, with the migration.
- **The note on the JJWT advisory listed the releases up to `0.5.0`.** `0.6.0` brings `jjwt-impl`
  `0.13.0` too, so it now names itself.

#### Verified

On 2026-12-23, Temurin 25.0.3, Maven 3.9.16:

- `mvn -Prelease -Dgpg.skip=true clean verify` at `0.6.0`: BUILD SUCCESS in the ten projects, **525
  tests**, no Javadoc or compiler warning. Every module but the BOM has its jar, sources and Javadoc,
  every entry dated `2026-12-23 00:00`, `NOTICE` in each jar, and the `META-INF/services` entry in the
  six providers. `verify` and not `install`, so that no unsigned `0.6.0` enters `~/.m2`.
- **The public API of core**, `javap -public` over the published `0.5.0` jar and this build: apart from
  additions, only `onReload` and `onReloadFailure` (now returning `ListenerRegistration`) and the
  superclass of the four exceptions changed. A class compiled against `0.5.0` that calls `onReload`
  fails with `NoSuchMethodError`, as the CHANGELOG says.
- **The six provider jars of `0.5.0`, from Central, work with this core**: loaded by `ServiceLoader`,
  they build one block each, with moderation on for OpenAI.
- `run-atomic.sh`, `run-database.sh`, `run-properties.sh` and `run-rules.sh`: exit 0.
- `build/osv-scan.sh`: exit 0, 36 packages, the recorded JJWT finding filtered.
  `python3 build/check-docs.py`: no problems.
- LangChain4j `1.25.0` and `1.25.0-beta35` are still the latest. Typesafe Config `1.4.10` came out on
  2026-11-06 and is not taken here: it changes the parser (it refuses text after an array or an
  object), so it needs an item of its own.

**Not run: `-Pintegration`.** It passed on 2026-12-20 for five of the six providers, GLM's account
having no tokens (P61). Since then no provider's `src/main`, no model name and no LangChain4j version
has changed.

#### Published

The version commit is `e703018` on `dev` (#106). `release/0.6.0-main` was made from it with
`git merge -s ours origin/main` (ADR-0067): `git diff origin/dev HEAD` was empty and
`git merge-tree` reported no conflict. #107 squashed onto `main` as `aa49489`, with the six checks
green and the same tree as `dev`.

**From `main` at `aa49489`**, with Maven 3.9.16, the second signing key and no `-B`:

- the dry run, with both Central URLs at `127.0.0.1:1`, failed at the upload as intended.
  `build/check-release-bundle.sh` passed, and all 30 signatures verified against the release key;
- `mvn -Prelease clean deploy` uploaded deployment `cdfe0314-079b-4011-aa14-2e0e03fa2084`, whose 30
  artifacts were the dry run's byte for byte. It reached `VALIDATED`, and the owner pressed Publish.

**The Portal stayed in `Publishing` for more than an hour**, against about ten minutes for `0.3.0`,
with no incident on its status page. `maven-metadata.xml` is dated 23:47:48 UTC on 2026-12-23. While
waiting, `repo1.maven.org` serves a cached `404` for an address asked before; a query string on the
URL avoids it.

**Verified against Central** on 2026-12-24:

- the POM of all nine published modules answers `200`, and `modelrack4j-examples` answers `404`;
- the 30 artifacts carry a valid signature by the release key and match the release build byte for
  byte;
- a new application that imports `modelrack4j-bom` `0.6.0` and declares the six providers resolves
  into an empty local repository, compiles, and builds one block for each provider.

**After the publish:** the tag `v0.6.0` on `aa49489` and the GitHub release, marked latest, with the
CHANGELOG's notes, the JJWT one included (ADR-0068). The six dependency snippets, the README's status
line, the reference's current release and `AGENTS.md`'s Project state name `0.6.0`, and the three
"ahead of the release" boxes are gone, as P69 asked. `dev` returns to a snapshot in its own pull
request.

**The credential in `toString()` has an advisory of this repository**, published on 2026-12-24:
[GHSA-5ch6-985w-ccvr](https://github.com/maxtrezzi/modelrack4j/security/advisories/GHSA-5ch6-985w-ccvr),
Medium 4.7, CWE-532, no CVE by the owner's choice. ADR-0068 does not apply, because the flaw is in
this project's own code. Run against the jars on Central, one version at a time:

| Version | `ConfigSource.of` layer | `registry.sources()` | `ReloadFailure` | `LlmConfig`, `LlmBundle` |
|---|---|---|---|---|
| `0.1.0` | prints the key | no such method | prints the key | print the key |
| `0.2.0` to `0.5.0` | prints the key | prints the key | prints the key | hidden |
| `0.6.0` | hidden | hidden | hidden | hidden |

The last column in `0.1.0` is the flaw ADR-0047 fixed in `0.2.0`, which had a CHANGELOG entry and no
advisory. It shows the resolved value, so there a key from an environment variable is printed too; the
other columns show `${VAR}` as written. One advisory covers both flaws, since `0.6.0` fixes both.

### P72 — Typesafe Config 1.4.10

**Status:** Done — target 0.7.0 · **Branch:** `claude/wonderful-cray-vll0ef`, shared with P74 and P75 ·
**Raised by:** [P71](#p71--060-the-pre-release-check-and-the-release), which left it out of 0.6.0 on
purpose; taken on by the owner on 2026-12-25 ·
[ADR-0074](../adr/0074-report-a-refused-join-without-its-values.md)

`1.4.10` came out on 2026-11-06 and is the latest on Central. The parent POM is on `1.4.9`. It is a
patch release that changes what the parser accepts, so it can refuse a file an application uses today.

#### What changes

Both versions run on the same texts, on 2026-12-25:

| Text | `1.4.9` | `1.4.10` |
|---|---|---|
| `a = {b=1} foo`, `a = [1,2] foo`, `a = [1,2]foo` | accepted, `foo` dropped in silence | refused |
| `a = {b=1};` | accepted, `;` dropped in silence | refused |
| `a = -.33` | the number `-0.33` | the string `"-.33"` |
| `{b=1} {c=2}`, `[1] [2]`, a comment after `}` | accepted | accepted, same result |

The four `.conf` files in this repository parse with both. Two more changes, read in the upstream pull
requests and not run here: a `null` in one key's history no longer reaches another key through a
substitution ([lightbend/config#864](https://github.com/lightbend/config/pull/864)), and
`ConfigObject.values()` no longer drops equal values
([lightbend/config#877](https://github.com/lightbend/config/pull/877)).

#### What to do

- Move `typesafe-config.version` in the parent POM and run the whole build.
- **The refusal must reach the caller in this library's words.** Upstream throws
  `ConfigException.WrongType`, at parse time or, for `[1] ${x}`, at resolve time. Check that both become
  a `ConfigValidationException` that names the layer, at `build()`, `reload()` and `store()`, and that a
  rejected reload keeps the old snapshot. Add the tests that are missing.
- **Read #864 against what this library does with `null`**: `llm = null` and `llm.<name> = null`
  (ADR-0058), a custom property a higher layer clears (ADR-0055), and `ConfigLoader.Merged.written`,
  which key rules use to say where a key is set (ADR-0069).
- Check that `IncludeDetector` still sees every form of `include`: it depends on the parser's hooks.
- Check that `temperature = -.33` still loads: `getDouble` converts the string.
- Re-measure core's `compile` scope and run `build/osv-scan.sh`, as on every bump.

The CHANGELOG entry goes under *Changed*, with the text that is now refused and how to correct it: a
file with a stray `;` after a block loads today and will stop the application at its next start.

#### What was found

On 2026-12-25, through the registry and not only through the parser: the same 18 texts, and six layered
cases, with each version of the jar.

- **The refusal printed the whole block, API key included**, in the exception and in the `WARN` line of a
  rejected reload. This was not in the list above and is the main result of the item: ADR-0074. The
  message is now this library's own, with the file and the line and no value, and the exception has no
  cause.
- **The refusal arrives as it should**: a `ConfigValidationException` at `build()`, `reload()` and
  `store()`, while parsing and while resolving. The snapshot stays, the failure listener is called once,
  and `store()` leaves the file alone.
- **`a = {b=1};` in the table above is right only with the `=`.** `SL { ... };` was already refused by
  `1.4.9`. The CHANGELOG says so.
- **`temperature = -.33` still becomes the number `-0.33`**, and this library then refuses it, because it
  is below `0.0`. The change is visible in `custom-properties`, where a number becomes a string.
- **[#864](https://github.com/lightbend/config/pull/864) fixes a case here.** `base = null`, then
  `base { ... }`, then `SL = ${base}` failed for a missing `timeout`: the copy carried "take nothing from
  below", so the library's defaults did not reach it. It also changes what a copied block merges with.
- **The same failure without a substitution is still there, and is a question for the owner:**
  [D11](open-decisions.md#d11--a-block-that-was-null-before).
- `null` refusals (ADR-0058), cleared custom properties (ADR-0055) and the place a key rule prints
  (ADR-0069) give the same answers with both versions.
- `IncludeDetector` answers the same for all the forms of `include`. It differs on a text that `1.4.10`
  refuses before it reaches the `include`, which `store()` refuses anyway.

#### Verified

On 2026-12-25, in a cloud container (OpenJDK 21.0.13, Maven 3.9.11):

- `RefusedConcatenationTest`, 12 tests. Without the change in `ConfigLoader`, 10 fail; with `1.4.9`, 6.
- PIT on `ConfigLoader`: 13 mutants, all killed.
- Core's `compile` scope: the only line that changes is `config` itself.
- `build/osv-scan.sh` **did not run**: `api.osv.dev` is not reachable from that container. The
  `known vulnerabilities` check of the pull request is the one that answers.

### P73 — A fixed jjwt-impl, by 2027-01-31

**Status:** Blocked — on a fixed release of `jjwt` upstream; the date holds either way · target 0.7.0 ·
**Raised by:** [P70](#p70--an-advisory-against-jjwt-impl-with-no-fixed-version); taken on by the owner on
2026-12-25

`osv-scanner.toml` ignores GHSA-j78m-9g88-c867 until 2027-01-31. After that date the
`known vulnerabilities` check fails on every pull request, so this item has a deadline that does not
depend on when 0.7.0 ships.

**Looked at on 2026-12-25: nothing to move to.** `0.13.0` is still the latest `jjwt-impl` on Central and
`1.25.0-beta35` the latest Zhipu client. Two fixes are proposed,
[jwtk/jjwt#1093](https://github.com/jwtk/jjwt/pull/1093) and
[jwtk/jjwt#1096](https://github.com/jwtk/jjwt/pull/1096); no maintainer has answered on either, and the
`0.14.0` milestone has no due date. `0.12.6` and `0.12.7` came out almost fourteen months apart.

#### What to do

Look again around 2027-01-20.

- **If a fixed version is on Central**: manage it in the parent POM's `dependencyManagement`, as ADR-0065
  did for Jackson, for `jjwt-api`, `jjwt-impl` and `jjwt-jackson` together, because the client depends on
  the `jjwt` artifact that brings all three. The entry reaches applications through `modelrack4j-bom`.
  Check that the GLM client still signs a token with it, delete the entry in `osv-scanner.toml`, and
  name the fixed version in the CHANGELOG.
- **If there is none**: read the advisory again, confirm that the client still names no parser, and move
  `ignoreUntil` forward by a few months. Do it before 2027-01-31.

### P74 — A guide to testing an application without a provider

**Status:** Done — target 0.7.0 · **Branch:** `claude/wonderful-cray-vll0ef`, shared with P72 and P75 ·
**Raised by:** the documentation review in [P69](#p69--review-after-the-refactorings); taken on by the
owner on 2026-12-25

No page says how to test an application that uses this library without calling a paid API. A search of the
README, the manual and `CONTRIBUTING.md` for the subject finds nothing. This project's own answer,
`FakeProviderFactory`, is in core's test sources and is not published.

#### What an application can use today

- **A `ProviderFactory` of its own in its test sources**, with a `META-INF/services` entry. The registry
  finds it with `ServiceLoader`, so a test configuration says `provider = fake` and everything else runs
  for real: layers, key rules, reload, `store()`. This is what core's tests do.
- **An `LlmBundle` built by hand.** It is a public record, and `LlmConfig.builder()` gives its first
  component. Enough for a class that takes a bundle and not the registry, since `LlmRegistry` is final.
- **A local HTTP server behind `base-url`**, for the request itself. The provider tests here do it with a
  local port.
- **Ollama**, for a real answer at no cost.

#### What to do

A page in `docs/manual/`, linked from its index, the README and the reference. It opens with which of the
four to choose, then one complete example for each of the first two. **The examples must compile and run
in the build**, in `modelrack4j-examples`, so that they do not go stale. Cover a reload in a test: wait
for the `onReload` callback and not for `get()`, because the swap comes first.

#### Open for the owner

Whether to publish the fake provider as a module, for example `modelrack4j-test`. It would save each
application about one class, and it is one more artifact that can never be withdrawn. The guide comes
first, and shows whether the module is needed.

#### What was done

[`docs/manual/testing.md`](../manual/testing.md), linked from the manual's index, the reference, the
tutorial and the README. `SupportDesk`, `FakeProvider`, `SupportDeskTest` and `support.conf`, in the test
sources of `modelrack4j-examples`, hold its code, and `TestingGuideTest` fails when the page and the
sources differ. It was checked by changing one Java line and one HOCON line of the page.

- **There is a fifth way, and it comes first on the page**: the file the application ships, with a layer
  of placeholder keys above it. It builds the real model objects and sends nothing, which is what
  `CatalogTest` already does for `catalog.conf`. It finds a misspelled key, a missing provider module and
  a capability the provider does not have.
- **For a reload, the page says to call `reload()`**, which returns when the reload is finished. The
  callback matters only in a test of the watcher.
- **The class under test takes `Function<String, LlmBundle<Void>>`**, given as `registry::get`, because
  the registry is final. A bundle in the constructor would be the caching trap of ADR-0009.

**On the module, the guide says no.** The fake is one class with 11 methods of the provider interface.
Five of them say only what it does not have, and those are the ones an application changes to match its
own file. A published fake would need an option for each. The question stays with the owner.

### P75 — A shorter README

**Status:** Done — target 0.7.0 · **Branch:** `claude/wonderful-cray-vll0ef`, shared with P72 and P74 ·
**Raised by:** the documentation review in [P69](#p69--review-after-the-refactorings); taken on by the
owner on 2026-12-25

The README answers *"What is this, do I need it, and how do I start?"*, in the words of the manual's
index. It has 7,543 words by `wc -w`, and about half of it is a second reference.

Measured on 2026-12-25, in words, code included, without the Markdown signs. *Repeated* is the share in
runs of eight or more words that the manual also has:

| Part | Words | Repeated |
|---|---|---|
| The opening, *Why*, *Should you use this?*, *Quick start*, *Do not cache the bundle*, *Documentation* | 3,065 | 0–16% each |
| *Configuration reference*, *Hot reload*, *Providers*, *Memory*, *Listeners on the models* | 3,776 | 23–49% each |
| *What you still write yourself*, *Out of scope*, *Building from source*, *License* | 561 | 0–45% each |

Over the whole file it is 20%. The figure depends on the length of the run: 27% at six words, 13% at
twelve.

#### What to do

- Keep the first row and the last one. Reduce each section of the middle row to a few lines and a link to
  the reference.
- **Before a passage goes, find its content in the reference; if it is not there, move it.** Up to 77% of
  a section in the middle row is not a copy, so this is the work, and the cut is the easy half.
- **The warning about caching a bundle stays where it is and as visible as it is** (ADR-0009).
- Keep the headings other pages link to: *Why*, *Runnable examples*, *Out of scope*, *What you still
  write yourself*. `build/check-docs.py` finds a broken link between Markdown files.

#### Open for the owner

How short. The parts to keep already add up to about 3,600 words.

#### What was done

From 7,543 words to 4,737 by `wc -w` in a UTF-8 locale; the same command in the `C` locale gave 7,412
for the old file. The owner's one instruction, on 2026-12-25, was that the README stays the most
attractive page.

| Part | Before | After |
|---|---|---|
| *Configuration reference*, now *Configuration* | 1,661 | 684 |
| *Hot reload* | 1,047 | 260 |
| *Providers*, *Memory* and *Listeners on the models* | 1,242 | 354, with *Memory* moved under *Configuration* |
| *Quick start* | 1,319 | 1,101 |

- **The opening, *Why*, *Should you use this?*, the examples table and the caching warning are as they
  were**, except for one sentence of the opening: it said the quick start has the full schema, which it
  never had.
- **Each section of the middle keeps its code and loses its explanation.** One block with every key,
  commented, replaces the table of keys. Two of the sixteen keys are not in it, and the text says so.
- **The type parameter was explained twice, with the same code.** It is explained once now, in *Values of
  your own*, and the quick start has two lines.
- **Two things were only in the README and moved to the reference**: that editing a `description` alone
  rebuilds its bundle (ADR-0032), and why the `@JsonProperty` names are needed. The rest was compared
  section by section with the reference and was there already.
- **The watcher's latency is no longer in the README.** The reference has the figures and the machine.

**Verified:** each of the 8 HOCON blocks builds a registry, with placeholder keys. `local.conf` over the
block with every key, as *Layers* shows them, builds with no `ANTHROPIC_API_KEY` in the environment. The
Java of the rewritten sections compiles with `javac --release 17`. `build/check-docs.py` finds no broken
link.

### P76 — More services in the catalogue, and more of them tested

**Status:** In progress — llama.cpp, LocalAI and Xinference done on 2026-12-25; Cohere, Qwen and
OpenRouter wait for a key, LM Studio for the owner's machine · the three are in 0.7.0, and the rest has
no target release since 2026-12-28 (P81) · **Branch:**
`claude/wonderful-cray-vll0ef`, shared with P72, P74 and P75 · **Raised by:** the owner on 2026-12-25

[The catalogue](../manual/providers.md) (P57) has fifteen rows: six **Module**, three **Tested** and six
**Declared**. This item adds three services, Cohere, Xinference and Qwen, and tests four that are
already there: OpenRouter, llama.cpp's server, LM Studio and LocalAI. All of them go through
`provider = openai` and a `base-url`.

**Groq is out for good**, by the owner's ruling of 2026-12-25: it is not tested here, and is not to be
proposed again. This item does not touch the row it already has.

#### Where to start

Read on 2026-12-25. **These are not verified values.** The llama.cpp and LocalAI ones come from their
READMEs, the others from the results of a web search, without opening the vendor's page. Each value is
read again from the vendor's own page on the day its row is written, as P57 did.

| Service | `base-url` to check | `api-key` | To know before the calls |
|---|---|---|---|
| Cohere | `https://api.cohere.ai/compatibility/v1` | required | a trial key has a monthly limit and is not for commercial use |
| Xinference | `http://localhost:9997/v1` | leave it out | `model-name` is the UID of the model that was launched |
| Qwen (Alibaba Cloud Model Studio) | `https://dashscope-intl.aliyuncs.com/compatible-mode/v1` | required | the address and the key depend on the region, and some pages give one address per workspace |
| OpenRouter | already in its row | required | the `:free` models have a limit per minute and one per day |
| llama.cpp's `llama-server` | `http://localhost:9931/v1` | leave it out | `9931` is the default port; its Docker examples set `8080` |
| LM Studio | `http://localhost:1234/v1` | leave it out | |
| LocalAI | `http://localhost:8080/v1` | leave it out | the README gives the port, not the path |

#### What the two calls send

Measured on 2026-12-25 with `0.6.0` from Central and a local HTTP server that prints what it receives:

- both calls are `POST <base-url>/chat/completions`;
- without an `api-key` there is no `Authorization` header;
- the chat call sends `model`, `messages`, `stream: false`, and `temperature` when the block sets it;
- **the streaming call also sends `stream_options: { include_usage: true }`.** A server that refuses a
  field it does not know can answer the first call and refuse the second. Cohere's page has to be read
  for this one: the search did not settle it.

#### What to do

- Give llama.cpp, LM Studio and LocalAI a row each. vLLM keeps a **Declared** row of its own.
- For each service, one chat call and one streaming call through a registry, by hand, with a small
  model. The row becomes **Tested** with the date, and the page names the version of a local server and
  the model used. A service whose calls were not made is **Declared**.
- One block per row in `catalog.conf` and on the page, and its name in `CatalogTest`, which compares the
  two. `LOCAL-SERVER` stays, for a server with no row.
- If a call fails, write down the answer of the server: it is what P77 and P78 need.
- Find the sentences that list the services: the README, the reference, the manual's index, the tutorial
  and `local-models.conf`.

Nothing here changes a published artifact, and none of the calls goes in CI.

#### Open for the owner

For which of Cohere, Qwen and OpenRouter there is a key, and whether LM Studio can run on the owner's
machine. It is a desktop application, and the site it is installed from cannot be reached from the cloud
session that did the rest.

#### What was found

Three servers ran in a cloud container on 2026-12-25, with SmolLM2 360M Instruct from Docker Hub
(`ai/smollm2`), and a registry made the calls through `provider = openai`:

| Server | Chat and streaming | Moderation, first call |
|---|---|---|
| llama.cpp build 13636, from conda-forge | both answered, with no key | `ModelNotFoundException`, 404 |
| LocalAI 5.3.1, its Docker image and its `cpu-llama-cpp` backend | both answered, with no key | `ModelNotFoundException`, 404 |
| Xinference 5.1.0, from PyPI, with its llama.cpp engine | both refused without a key, and both answered with one | `InvalidRequestException`, *Method Not Allowed* |

- **The table above was wrong about Xinference's key.** Authentication is on by default, and
  `XINFERENCE_AUTH_ADVANCED=false` turns it off; both calls answered that way too.
- **All three accept `stream_options`** in the streaming call.
- **llama.cpp does not check `model-name`** with one model loaded: a name that does not exist answered.

The page now has eighteen rows: six **Module**, six **Tested** and six **Declared**.

### P77 — Cohere: a row or a module

**Status:** Blocked — on [P76](#p76--more-services-in-the-catalogue-and-more-of-them-tested), whose two
calls say whether `provider = openai` is enough · no target release since 2026-12-28 (P81) · **Raised by:** the owner on 2026-12-25

LangChain4j has a module, `langchain4j-community-cohere`, on the beta line. Cohere also documents an
address that speaks the OpenAI protocol. ADR-0062 refused a module for LocalAI because
`provider = openai` was the same client on the stable line. Here the client is a different one, so the
question is open.

#### What was read

From the sources and the POM of `1.25.0-beta35`:

- **It is light**: `langchain4j-core` and `langchain4j-http-client-jdk`. In a project with only this
  dependency and the two BOMs, `dependencyConvergence` passes.
- **The chat and streaming builders take what a factory here sets**: `apiKey`, `baseUrl`, `modelName`,
  `temperature`, `timeout`, `logRequests`, `logResponses` and `listeners`.
- **There is a token estimator, and it calls the service**, so it would be `REMOTE` and opt-in
  (ADR-0027). There is no moderation model.
- **The two default addresses differ**: `https://api.cohere.com/v2/` for chat and streaming,
  `https://api.cohere.com/v1` for the estimator. A block has one `base-url`, and ADR-0062 point 5 sends it
  to every builder, so with a `base-url` that ends in `/v2` the estimator would call `/v2/tokenize`.

#### What a module would add

With the keys the schema has today, two things. `token-window` memory would work, with a billed call to
count. And `moderation { enabled = true }` would be refused when the file loads, where the `openai` route
accepts it and fails at the first call. Cohere's own settings, such as the safety mode, have no key here
(ADR-0030).

#### How to close it

- **If both calls of P76 answer**, the row is enough, and the owner decides whether the two things above
  are worth one more artifact, which can never be withdrawn.
- **If one of them fails for a reason that Cohere's own client avoids**, the module has its reason.
- A module needs an ADR for the address of the estimator, and the same work as Mistral's (P56).

### P78 — Xinference: a row or a module

**Status:** Done — a row and no module, 2026-12-25 · target 0.7.0 · **Raised by:** the owner on
2026-12-25

**Both calls of [P76](#p76--more-services-in-the-catalogue-and-more-of-them-tested) answered through
`provider = openai`**, so this closes with the row, as *How to close it* says.

Xinference serves models on the user's own machine. LangChain4j has a module for it,
`langchain4j-community-xinference`, on the beta line. **What was read points to a row and no module.**

#### What was read

From the sources and the POM of `1.25.0-beta35`:

- **It speaks the protocol `provider = openai` already speaks.** `XinferenceApi` posts to
  `v1/chat/completions`. This is close to the case of LocalAI in ADR-0062, which refused the module.
- **It does not pass this build's rules as it is.** In a project with only this dependency and the two
  BOMs, `dependencyConvergence` fails twice: `okhttp` `3.14.9` against `4.12.1`, and `jackson-databind`
  `2.19.0` against `2.23.0`. Exclusions would be needed, as for GLM.
- **It brings Retrofit, OkHttp, Okio and the Kotlin standard library** to an application that has none of
  them. They have not been checked against the OSV database.
- There is no moderation model and no token estimator.
- Its `baseUrl` is written without `/v1`, because the client adds it. Through `openai` it is written with
  it.

#### What a module would add

With the keys the schema has today, one thing: `moderation { enabled = true }` would be refused when the
file loads, and not at the first call.

#### How to close it

- **If both calls of P76 answer**, close this item with the row and no module.
- **If one of them fails for a reason that Xinference's own client avoids**, run `build/osv-scan.sh` with
  the module first, and take the result to the owner.

### P79 — The parser's refusals, in this library's words

**Status:** Done — target 0.7.0 · **Branch:** `claude/wonderful-cray-vll0ef`, shared with P80 because the
owner asked for one pull request · **Raised by:** the owner on 2026-12-25, after P72 ·
[ADR-0075](../adr/0075-say-what-the-parser-refused-in-our-own-words.md)

ADR-0074 covered one message of Typesafe Config and promised nothing about the others. The question was
whether to cover them one at a time or with one rule.

#### What was found

47 texts, 45 of them with a mistake in the syntax or in a substitution, were given to
`LlmRegistry.builder().build()` with Typesafe Config `1.4.10`, on 2026-12-25.

- **The parser quotes the text in many of its messages**: after a key, after a block, in JSON, in a path, in
  an `include`. So one rule: `ParserRefusal` never passes a message on. Fixed words of the message select
  one of this library's sentences, and a message it does not know gets a general one.
- **Some of the parser's messages are hard to read anyway.** For a quote that is not closed, it writes the
  same explanation twice in one message.
- **The line can be the one after the mistake.** For a missing `=` the parser goes on to the next line
  before it stops, so the sentence says "or just above it".
- **A name inside `${ }` is still printed** when it cannot be resolved. The reader needs it.
- **The example in the reference had a shorter path than the real message**, since P72. It is now the
  output of a run.
- **Not changed here:** a `.properties` layer with a wrong `\u` escape throws the JDK's
  `IllegalArgumentException` from `build()`, and not a `ConfigValidationException`. Its message holds no
  text of the file.

#### Verified

On 2026-12-25, in a cloud container (OpenJDK 21.0.13, Maven 3.9.11):

- `ParserRefusalTest`, 31 tests: each sentence, a cycle of includes from a layer that is not a file, and the
  log line of a rejected reload.
- PIT on `ParserRefusal` and `ConfigLoader`: 21 mutants, all killed.

### P80 — A block that follows a `null`

**Status:** Done — target 0.7.0 · **Branch:** `claude/wonderful-cray-vll0ef`, shared with P79 · **Raised
by:** P72, as [D11](open-decisions.md#d11--a-block-that-was-null-before), which the owner settled on
2026-12-25 · [ADR-0076](../adr/0076-a-block-after-a-null-starts-from-nothing.md)

`llm.SL = null` and then a whole `llm.SL { ... }` is accepted, in one file or in two layers. The block has the
keys written after the `null` and the library's defaults.

#### What was found

- **Copying the keys needs a plain map.** `ConfigValueFactory.fromMap` returns a `ConfigObject` as it is, mark
  included, so the first version of the change did nothing. The test found it.
- **The origin has to be put back.** Without it, a message about a missing key does not name the file and the
  line of the block.

#### Verified

Two tests in `LayeredResolutionTest`: three layers and one file with both lines give the same configuration,
with no key from below the `null` and with the default `timeout`; and a block that is not complete is refused
with its file and line.

### P81 — The parser's messages, as a security note

**Status:** Done — target 0.7.0 · **Branch:** `task/p81-security-note-for-0.7.0` · **Raised by:** a review of
[P72](#p72--typesafe-config-1410) and [P79](#p79--the-parsers-refusals-in-this-librarys-words) on
2026-12-28; taken on by the owner the same day

P79 stopped the parser's messages from repeating the text of a file. The CHANGELOG described that as a
message that changes, and did not say that the published versions print a key. The owner also moved what is
left of P76, and P77, out of 0.7.0, because they wait for keys that are not there.

#### What was found

Run on 2026-12-28 with the jars from Maven Central and a false key.

- **All six published versions print the key** for `api-key "sk-..."`, without the `=`: in the message and
  in its cause.
- **All six also log it by themselves.** With `watch(true)`, the `WARN` line of a refused reload has it. The
  message of `reload()` and the `cause()` of a `ReloadFailure` have it too, and so does the message of
  `store()`, tried on `0.6.0`.
- **A key from an environment variable can be printed as well.** On `0.6.0`, seven of ten texts did it, all
  while substitutions were resolved: `api-key = ${VAR} []`, for example, or another `${VAR}` beside the
  block that holds the key.
- **One wrong character is enough on `0.6.0` and not on `dev`.** Every text one character away from three
  sample files, 14,102 in all, went through `build()`: the key was printed for 464 of them on `0.6.0`, and
  for none on `dev` at `a96196c`.
- **Two mistakes on one line can still print it.** `api-key "sk-..." model-name = m` parses, as one long
  key name, and the message about an unknown key prints that name. The message about an unknown provider
  does the same with `provider = openai api-key "sk-..."`. ADR-0075 leaves the messages about parsed text
  as they are, and the CHANGELOG says so.
- **Two published texts are wrong about this.** The `0.6.0` notes say that the library never logs the text
  of a layer. GHSA-5ch6-985w-ccvr advises printing `failure.cause()` in place of the `ReloadFailure`, and
  up to `0.6.0` that can print the key.

#### What was done

A *Security* section in the CHANGELOG, which also corrects the `0.6.0` sentence. No code changed.

#### The advisory

Published on 2026-12-28, once 0.7.0 was on Central, because it names a fixed version:
[GHSA-v6vj-g8w4-vm2p](https://github.com/maxtrezzi/modelrack4j/security/advisories/GHSA-v6vj-g8w4-vm2p),
Medium 4.7, CWE-532, no CVE. ADR-0068 does not apply, because the flaw is in this project's own code. The
workaround in GHSA-5ch6-985w-ccvr no longer advises printing `failure.cause()`.

### P82 — LangChain4j 1.25.1

**Status:** Blocked — on `langchain4j-community-bom` `1.25.1-beta35`, which was not on Central on
2026-12-28 · 0.7.0 does not wait for it · **Raised by:** the owner's go-ahead for P81 on 2026-12-28

`1.25.1` came out on 2026-12-28. ADR-0022 moves both BOMs together, always, and the community one is still at
`1.25.0-beta35`. For `1.24.1`, it came out seven days after the other.

#### What was read

From the release notes and the comparison of the two tags, on 2026-12-28:

- **No main source changes in the five stable provider modules used here.** In what they share, the JDK
  HTTP client gets a `followRedirects` option, and keeps its own default when nobody sets it.
- **What reaches an application is in `AiServices`**: `TokenStream.cancel()`, and fixes to the loop that
  runs tools.
- The breaking changes are in MCP, document parsers and embedding stores, and none of those is in this
  project's tree.

#### Already measured

On 2026-12-28, in a copy of `dev` at `a96196c` with only `langchain4j.version` changed: `mvn verify` passes
with 577 tests, `DependencyConvergence` included, and core's `compile` scope differs only in the version of
the two LangChain4j artifacts. The community BOM stayed at `1.25.0-beta35` there, which is the mix that
ADR-0022 forbids in a commit.

#### What to do

When the community BOM is on Central: move both properties, check SLF4J, Jackson and `jspecify` as
[P61](#p61--langchain4j-1250-which-fixes-ghsa-3465-jj5v-v897) did, and find the sentences that name
`1.25.0`.

### P83 — An external review before 0.7.0

**Status:** Done — target 0.7.0 · **Branch:** `task/p83-review-before-0.7.0` · **Raised by:** the owner, who had
another tool review `v0.6.0..dev` on 2026-12-28

The review found nothing that blocks the release. Each point was run against `dev` at `89370c8` before anything
was changed.

#### What was found

- **A defect the review did not name, met while checking its point about `include url(...)`.** When the server
  of an included address does not answer, or answers 401, the parser says *"Cannot load config from URL"*.
  `ParserRefusal` had no sentence for it, so the reader was told that the text could not be read. `0.6.0` gave
  the right reason. The message now says that the address cannot be loaded.
- **The address of an include can hold a secret, and it is printed**: see
  [P84](#p84--secrets-in-the-address-of-an-include-url).
- **`api-key` was "optional" for `openai` in two tables**, and it is required without a `base-url`. The text
  around the tables said so already.
- **A cycle of `${ }` needs no sentence of its own.** The review expected `ConfigException.BadValue`. The five
  cycles tried that cannot be resolved give `UnresolvedSubstitution`, whose message names the cycle.
- **`describe()` needs no guard on `substring`.** In `1.4.10`, every constructor of `ConfigException` that takes
  an origin starts the message with it.
- **A value in the wrong field is printed**, for example `timeout = "sk-..."`. ADR-0075 decided that.

#### Verified

A test with a server that answers 403, and with the same address once the server is closed. It failed before the
change.

### P84 — Secrets in the address of an include url

**Status:** Not started — no target release · **Raised by:** [P83](#p83--an-external-review-before-070)

`include url("https://host/llm.conf?token=...")` works, and the address is part of the origin of every value read
from it. So it is printed wherever this library prints an origin.

#### What was found

Run on 2026-12-28 with a local server, on `0.6.0` and on `dev`. Both print the address for a syntax mistake in
the included file, for an unknown key, for a bad value, and for an `include required(url(...))` that is not there.
`0.6.0` also prints it when the server does not answer; `dev` does not.

**`user:password@` in the address does not work anyway**: Java sent no `Authorization` header. The query is the
form that matters, and `LlmConfig.withoutUserInfo` does not hide it.

#### What to do

- Hide the query and the user of an address in one place, and use it wherever an origin is printed:
  `ParserRefusal`, `BlockReader`, `LlmConfig`, `KeyPolicy` and `SnapshotLoader` all do.
- The parser's own messages about a value that was read start with the origin too, and are passed on.
- The reader still has to know which file to correct, so the host and the path stay.

### P85 — 0.7.0: the pre-release check and the release

**Status:** Done — on Maven Central 2026-12-28 · **Branches:** `release/0.7.0`, `docs/0.7.0-on-central` · no ADR ·
**Raised by:** the owner on 2026-12-28

`0.7.0` carries P72, P74, P75, P78 to P81, P83, and the part of P76 that is done. It is a minor and not `0.6.1`
because Typesafe Config `1.4.10` refuses files that load with `0.6.0`, and because `getCause()` is now `null` for
a file that cannot be parsed. The CHANGELOG has the migration for both.

#### Verified

On 2026-12-28, Temurin 25.0.3, on copies of the tree at `0.7.0`:

- `mvn -Prelease -Dgpg.skip=true clean verify` with Maven 3.9.16: BUILD SUCCESS, **578 tests**, no warning. The
  eight modules with code have their jar, sources and Javadoc, every entry of the eight jars is dated
  `2026-12-28 00:00`, `NOTICE` is in each, and the `META-INF/services` entry is in the six providers.
- **The public API of core has not changed**: `javap -public` over the published `0.6.0` jar and this build
  differs only in `ParserRefusal`, which is not public.
- **The six provider jars of `0.6.0`, from Central, work with this core**: one block each, with streaming, and
  with moderation on for OpenAI and Mistral.
- `mvn -Pintegration verify`: OpenAI, Anthropic, Gemini, Ollama and Mistral answered, chat and streaming. **GLM did
  not**: its account has no credit, as in P61, and the service said so.
- **Gemini was slow and not always there**: 178 s for the run that passed, and a 503, *"high demand"*, on a second
  one. Three calls with `curl`, without this library, took 21 s, 50 s and more than 60 s.
- `run-atomic.sh`, `run-database.sh`, `run-properties.sh` and `run-rules.sh`: exit 0.
- `build/osv-scan.sh`: exit 0, 36 packages, the recorded JJWT finding filtered. `python3 build/check-docs.py`: no
  problems.

#### Published

The version commit is `048220b` on `dev` (#117). `release/0.7.0-main` was made from it with
`git merge -s ours origin/main` (ADR-0067): `git diff origin/dev HEAD` was empty and `git merge-tree` gave the
tree of `dev`. #118 squashed onto `main` as `8a97051`, with the six checks green and the same tree as `dev`.

**From `main` at `8a97051`**, with Maven 3.9.16, the second signing key and no `-B`:

- the dry run, with both Central URLs at `127.0.0.1:1`, failed at the upload as intended.
  `build/check-release-bundle.sh` passed, and all 30 signatures verified against the release key;
- `mvn -Prelease clean deploy` uploaded deployment `2545ba35-6eff-4345-8e6e-0e2e6cbcd333`, whose 30 artifacts were
  the dry run's byte for byte. It reached `VALIDATED`, and the owner pressed Publish. `maven-metadata.xml` is dated
  17:53:07 UTC.

**Verified against Central**, the same evening:

- the POM of all nine published modules answers `200`, and `modelrack4j-examples` answers `404`;
- the 30 artifacts carry a valid signature by the release key and match the release build byte for byte;
- a new application that imports `modelrack4j-bom` `0.7.0` and declares the six providers resolves into an empty
  local repository, compiles, and builds one block for each provider. Given `api-key "sk-..."` without the `=`,
  the message does not have the key, and `getCause()` is `null`.

**After the publish:** the tag `v0.7.0` on `8a97051` and the GitHub release, marked latest, with the CHANGELOG's
notes. The six dependency snippets, the README's status line, the reference's current release and `AGENTS.md`'s
Project state name `0.7.0`.

The advisory of [P81](#p81--the-parsers-messages-as-a-security-note) was published the same evening.
