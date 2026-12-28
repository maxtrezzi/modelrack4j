# Part 2 — Reference

What every key means, what every method promises, and what the library does when things go
wrong. [Part 1](part-1-tutorial.md) is the way in; this is the page you come back to.

**Contents**

| | |
|---|---|
| [Concepts](#concepts) | six terms, used precisely |
| [Dependencies](#dependencies) | what to put in your POM |
| [Examples](#examples) | eight runnable programs, one claim each |
| [Configuration](#configuration) | file format, layering, every key |
| [Memory](#memory) | the two variants and the cost rule |
| [Values of your own](#values-of-your-own) | `custom-properties`, as text or as an object of yours |
| [Java API](#java-api) | [builder](#building-a-registry), [registry](#using-it), [records](#records), [exceptions](#exceptions) |
| [Listeners on the models](#listeners-on-the-models) | logging and metrics on every model the registry builds |
| [Key rules](#key-rules) | what a file may set, decided in your code |
| [Configuration that is not a file](#configuration-that-is-not-a-file) | a database row, a configuration service, and [`reload()`](#asking-for-a-reload) |
| [Storing a layer back](#storing-a-layer-back) | `store()`, and [more than one writer](#more-than-one-writer) |
| [One lookup, or several that must agree](#one-lookup-or-several-that-must-agree) | `get()` and `snapshot()` |
| [Reload semantics](#reload-semantics) | exactly what is guaranteed |
| [The watcher](#the-watcher) | what it sees, and how fast |
| [Logging](#logging) | what is reported where |
| [Providers](#providers) | the capability matrix, local models through Ollama or any OpenAI-compatible server, and adding your own |
| [Threading and lifecycle](#threading-and-lifecycle) | threads, closing, in-flight requests |
| [What you still write yourself](#what-you-still-write-yourself) | `AiServices`, tools and RAG on top of a bundle |
| [Testing your application](testing.md) | a page of its own: a fake provider, a bundle built by hand, a reload in a test |
| [Out of scope](#out-of-scope) | what this will never do |
| [Troubleshooting](#troubleshooting) | symptom, cause, fix |
| [Versioning](#versioning) | what 0.x means here |

---

## Concepts

| Term | Meaning |
|---|---|
| **Name** | A key under `llm` in the configuration — `SL`, `CR`, `summariser-eu`. You invent it, your code asks for it, and it is the registry's only key. Two names may use the same provider and the same model, differing only in parameters. |
| **Bundle** | Everything built from one name: a `ChatModel`, and optionally a `StreamingChatModel`, a `ModerationModel` and a `ChatMemoryProvider`. It also carries that block's `custom-properties`, as text and — if you registered a handler — as an object of yours, and what any [key rules](#key-rules) changed (`policyEffects()`). Immutable. |
| **Snapshot** | The complete map of name to bundle at one instant. There is exactly one live snapshot, and a reload replaces it wholesale. |
| **Layer** | One piece of configuration text, given as a `ConfigSource`. Usually a file, but it can be a row in a database or anything else that produces text. Layers merge into one snapshot; they do not each produce their own. |
| **Notifier** | What tells the registry that a layer changed, as a `ChangeNotifier`. Files get one built in; a layer nothing can watch has none, and the application calls `reload()` instead. |
| **Provider** | A LangChain4j integration, wrapped in a `ProviderFactory` and discovered on the classpath. Never a registry key. |

---

## Dependencies

**Java 17 or newer.** Built and tested on 17, 21 and 25.

**On Maven Central** since `0.1.0`; the current release is `0.6.0`. Import the BOM once, then
declare artifacts without versions:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.maxtrezzi</groupId>
      <artifactId>modelrack4j-bom</artifactId>
      <version>0.6.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>io.github.maxtrezzi</groupId>
    <artifactId>modelrack4j-core</artifactId>
  </dependency>
  <dependency>
    <groupId>io.github.maxtrezzi</groupId>
    <artifactId>modelrack4j-provider-anthropic</artifactId>
  </dependency>
</dependencies>
```

| Artifact | Take it when |
|---|---|
| `modelrack4j-core` | always |
| `modelrack4j-provider-openai` | you configure `provider = openai` |
| `modelrack4j-provider-anthropic` | `provider = anthropic` |
| `modelrack4j-provider-gemini` | `provider = gemini` |
| `modelrack4j-provider-glm` | `provider = glm` |
| `modelrack4j-provider-ollama` | `provider = ollama` |
| `modelrack4j-provider-mistral` | `provider = mistral` |
| `modelrack4j-bom` | to version all of the above from one coordinate |

**Core knows no providers.** It contains no provider artifact and never will: each provider
module registers itself through `ServiceLoader`, and a name whose `provider` has no module on
the classpath is a configuration error that lists the providers actually available. An
application configuring only Anthropic therefore never carries OpenAI's dependencies.

What core brings with it, and nothing else:

```
modelrack4j-core
+- dev.langchain4j:langchain4j-core     (+ jackson, jspecify — transitive)
+- dev.langchain4j:langchain4j          (for ChatMemoryProvider, which is not in -core)
+- com.typesafe:config
\- org.slf4j:slf4j-api
```

**Add an SLF4J binding.** Core logs through the API and ships no implementation, so without
one, SLF4J prints its no-provider notice and the [warnings](#logging) — including every
rejected reload — are discarded.

---

## Examples

Each program in [`modelrack4j-examples`](../../modelrack4j-examples) demonstrates a single
claim rather than the library in general.

| Example | Demonstrates | Needs |
|---|---|---|
| `AtomicSnapshot` | [Snapshot-wide atomicity](#reload-semantics). A single save changes two models at once, while four threads keep reading both. Two separate `get()` calls sometimes return one model already updated and the other not; two lookups on one `snapshot()` never do. | **nothing** — reads configuration only, sends no request |
| `DatabaseSource` | [Configuration that is not a file](#configuration-that-is-not-a-file). A layer held in memory stands in for a database row. It shows the four answers of `reload()`: a name added, a name updated, nothing changed, and a rejection. Then [`store()`](#storing-a-layer-back) refuses the same bad text before the row is written. | **nothing** — sends no request |
| `CustomProperties` | [Values of your own](#values-of-your-own). A handler turns a block's `custom-properties` into the application's own object, *inside* the reload. A good edit rebuilds only its block; an edit the application's rules reject changes nothing; and [`store()`](#storing-a-layer-back) refuses that edit before writing it. | **nothing** — sends no request |
| `KeyRules` | [Key rules](#key-rules). All four actions on two blocks, with `policyEffects()` printed for each. An edit that breaks a `reject` rule is refused, with the file and line. An edit that only removes an ignored value changes no model, but the reload still reports the block, because its effects changed. | **nothing** — sends no request. Run without `mvn -q` to see the `WARN` lines too |
| `LocalDevelopment` | [Layering](#layering) with [`base-url`](#local-models-and-openai-compatible-servers-base-url). `production.conf` names OpenAI and reads `${OPENAI_API_KEY}`; `development.conf`, listed after it, moves the block to Ollama and clears the key. The unset variable is then never read. The production file alone is refused on a machine without the variable. | **nothing** — its one request goes to your own Ollama server (`OLLAMA_BASE_URL`, default `http://localhost:11434`; `OLLAMA_MODEL`, default `llama3.2`), and without one it says so and carries on |
| `ProviderSwap` | The provider as configuration: the same method, called twice around a file edit, answered by `AnthropicChatModel` and then `OpenAiChatModel`. The method names no provider and has no branch. | `ANTHROPIC_API_KEY` + `OPENAI_API_KEY`, two requests |
| `ConsoleChat` | Everything interactively: a menu of configured models, streaming where configured, moderation on input where configured, memory across turns, and reload while you watch. `/tools` switches the answering path to an `AiServices` proxy with a `@Tool` method — see [What you still write yourself](#what-you-still-write-yourself) — built on the bundle that turn fetched. | `ANTHROPIC_API_KEY` + `OPENAI_API_KEY` with the shipped `examples.conf`, which configures both providers; **nothing** with the shipped `local-models.conf`, which reaches a local Ollama server through `provider = ollama` and through `provider = openai` with a `base-url` |
| `ThreeModelCouncil` | The multi-model scenario: three names, the questions you type, capabilities read from the bundle, all read from one `snapshot()` per round so the members answer under the same configuration. A model that fails does not end the round: its exception is printed beside the others — a different type per provider, as [Exceptions](#exceptions) describes — and the round says how many answered. | two provider keys and three requests per question with `examples.conf`; **nothing** with `local-models.conf`, one request per local model |

Run them with `exec:java` after `mvn install` — the plugin resolves `modelrack4j-core` from
`~/.m2` rather than from the reactor, so a stale local install is the usual cause of a
`NoSuchMethodError` here:

```bash
mvn install
mvn -q -pl modelrack4j-examples exec:java \
    -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.AtomicSnapshot
```

`./run-atomic.sh` from the repository root does the same thing, and installs first if it has
to. There is one script per example — `run-atomic.sh`, `run-database.sh`,
`run-properties.sh`, `run-rules.sh`, `run-local.sh`, `run-swap.sh`, `run-chat.sh`, `run-council.sh` — and
each `--help` gives what that example shows, what it
costs, which keys it needs and the plain `mvn` command to use on Windows, since there are no
`.bat` counterparts.

---

## Configuration

HOCON, parsed by [Typesafe Config](https://github.com/lightbend/config). Every named block
lives under the `llm` root.

```hocon
llm {
  <name> {
    description = "..."          # optional
    provider    = anthropic      # required
    api-key     = ${SOME_VAR}    # depends on the provider — see Providers
    base-url    = "..."          # depends on the provider — see Providers
    model-name  = "..."          # required
    ...
  }
}
```

### Every key

| Key | Type | Default | Notes |
|---|---|---|---|
| `description` | string | *none* | Human-readable. Nothing in the library reads it. Blank is rejected; `null` in a higher layer clears a description set in a lower layer. |
| `provider` | string | *required* | Must match a `ProviderFactory` on the classpath. An unknown value is an error that lists the providers actually available. |
| `api-key` | string | *depends on the provider* | Use `${VAR}`. Blank is rejected. Required by `anthropic`, `gemini`, `glm` and `mistral`; optional on `openai`; refused by `ollama` — see [Providers](#providers). On GLM it must have the form `id.secret`. |
| `base-url` | string | *the provider's own address* | The server a block calls. Every model the block builds uses it. Blank is rejected. Required by `ollama`, optional on the others — see [Providers](#providers). |
| `model-name` | string | *required* | The provider's own identifier. **Not validated** — see below. |
| `temperature` | number | *provider's own* | 0.0–2.0. Omitted means "do not set it", which is different from setting a default. Some models reject a non-default value — see [Providers](#providers). |
| `timeout` | duration | `60s` | HOCON durations: `30s`, `2m`, `500ms`. Must be positive. |
| `streaming` | boolean | `false` | Builds a `StreamingChatModel` alongside the chat model. |
| `log-requests` | boolean | `false` | The provider logs requests. **Puts prompts, and therefore user data, in your logs.** |
| `log-responses` | boolean | `false` | Same caveat. |
| `memory.type` | string | *no memory* | `message-window` or `token-window`. |
| `memory.max-messages` | int | — | Required by `message-window`, greater than zero. |
| `memory.max-tokens` | int | — | Required by `token-window`, greater than zero. |
| `memory.allow-remote-token-counting` | boolean | `false` | See [Memory](#memory). |
| `moderation.enabled` | boolean | `false` | Builds a `ModerationModel`. Rejected on providers that ship none. |
| `custom-properties` | block | *empty* | Values of your own. The library carries them and never reads them — see *[Values of your own](#values-of-your-own)*. |

Defaults live in
[`modelrack4j-reference.conf`](../../modelrack4j-core/src/main/resources/modelrack4j-reference.conf)
inside the core jar. It is deliberately not named `reference.conf`: HOCON merges that
automatically only for fixed paths, and your configuration names are not fixed, so the loader
merges the defaults into each named block explicitly.

**A key this list does not contain is an error.** A misspelling such as `temperatur` or
`timeuot` is caught rather than quietly doing nothing, and the message names every offending key
with the layer and line it came from:

```
llm.SL has 2 keys this library does not know:
  temperatur (base.conf: 5)
  timeuot (overrides.conf: 2)
Check the spelling. Values your own application reads belong in the block's custom-properties
section, which this library carries without reading.
```

It applies at every depth, so a misspelling inside `memory` is named as `memory.max-mesages`.
When the block has another mistake too, such as a missing `model-name` or `timeout = soon`, the
unknown keys are reported first, because a misspelling is often the cause of the other error.
A key a higher layer clears with `= null` is not reported, and neither is anything inside
`custom-properties`.

A key that belongs to the *other* memory type gets its own message, because it is a key this
library knows rather than one it does not:

```
llm.SL.memory.allow-remote-token-counting does not apply to memory.type = message-window
(llm.conf: 6). Remove it, or change the memory type.
```

It is still refused. A block that sets `max-messages` beside `type = token-window` says two
different things, and the one it does not mean is the one that would be ignored.

**Model names are not validated.** `model-name` goes straight to the provider's builder.
LangChain4j ships model-name enums, but they are a convenience rather than a whitelist, and
being compiled at release time they lag the providers — a model released after LangChain4j
1.25.0 works fine here. The cost is that a typo surfaces as the provider's own error on the
first request rather than at load time.

### Layering

Files are given **lowest precedence first**; the last one wins on conflict.

```java
.configFiles(List.of(
        Path.of("/etc/myapp/defaults.conf"),   // baseline
        Path.of("/etc/myapp/prod.conf"),       // environment
        Path.of("./local.conf")))              // developer override
```

Every layer is parsed **without resolution**, merged, and resolved **exactly once** at the
end. Two things follow:

1. A `${VAR}` in a lower layer that a higher layer replaces is never evaluated. You can ship a
   baseline demanding `${ANTHROPIC_API_KEY}` and override that key entirely on a machine where
   the variable does not exist.
2. A substitution can refer to a key that only a higher layer defines.

Substitutions fall back to environment variables, so `${VAR}` reads the environment and fails
loudly when unset. `${?VAR}` is the optional form: when the variable is unset, the key is left
out. For a credential that is usually the wrong tool. A provider that requires `api-key`
refuses the block anyway, with a message about the key rather than about the variable. And on
`openai` with a `base-url`, a missing key is allowed, so the block calls that server with no
key at all. That is right for a local server and a mistake for a hosted one.

To clear a value a lower layer set, rather than override it, use `null` — HOCON removes the
key outright:

```hocon
llm.SL.description = null                       # the description is gone
llm.SL.custom-properties.max-retries = null     # so is that property
```

It works at any depth, inside `custom-properties` too, and a key cleared this way is not
reported as a misspelling. What it does **not** do is remove a whole configuration:
`llm.SL = null` is refused, and says so — see
[Missing and malformed files](#missing-and-malformed-files).

To write a configuration **again from nothing**, put the `null` before a whole block. No key of the
lower layers is left, so the block has to be complete:

```hocon
llm.SL = null
llm.SL { provider = openai, api-key = ${OPENAI_API_KEY}, model-name = "gpt-6.1-terra" }
```

This is useful to change the provider of a block, when a `base-url` or a `temperature` from the layer
below would not fit the new one. The defaults of the table above still apply. `0.6.0` and earlier
refused it, with a message about a missing `timeout`.

### Missing and malformed files

A layer that does not exist, or cannot be read, is a `ConfigAccessException` naming the path.
A layer that is there but malformed is a `ConfigValidationException`. The two are separate
types because the answer is different: the first has to be retried or fixed on the machine,
the second has to be corrected in the text.

**A mistake in the syntax is reported with the file, the line and the kind of mistake, and without the
text.** Here line 3 has no `=`:

```
Configuration source /etc/myapp/prod.conf could not be parsed: /etc/myapp/prod.conf: 3: a key
has no '=' or ':' after it, on this line or just above it. A value that continues on a second
line gives the same error. The text is not shown, because it can contain an API key.
```

The line is where the reading stopped, so the mistake is there or a little above. The exception has no
cause. The same is true for a rejected reload and its log line.

**Nothing may stand beside a block or a list.** A `;` or a word after the closing bracket, as in
`SL = { ... };`, is refused. The message says "a { } block or [ ] list that starts here cannot be
joined to the value next to it", and there the line is the one where the block starts. A comma or a
comment after the bracket is fine. `0.6.0` and earlier dropped the extra text in silence.

There is no "skip what is missing" mode. The reason: an operator expects every listed file to
be read, and a file that was silently skipped is a worse outcome than a start that fails
immediately.

**A file with nothing in it is not an error.** Neither is a configuration that defines no
names at all: the registry starts, `names()` is empty, and `get(...)` throws
`UnknownConfigurationException` for anything you ask it. Whether that is a problem depends on
what your application needs, which the library cannot know — so if you require a particular
configuration to exist, check for it:

```java
if (!registry.names().contains("SL")) {
    throw new IllegalStateException("no SL configuration was loaded");
}
```

This is also what lets a reload remove the last configuration, and what lets a registry start
before the file that will fill it arrives.

**A higher layer cannot remove a configuration.** `llm.SL = null` is refused, and so is
`llm = null`:

```
llm.SL is set to null (overrides.conf: 3). A configuration cannot be removed from a higher
layer: null clears a value inside a block, not the block itself. Remove it from the layer
that defines it instead.
```

`= null` clears a *value* — `description`, or one of your own custom properties — at any depth
inside a block. It does not remove the block. An `llm` section that no layer mentions at all is
a different thing and is perfectly legal: that is the empty configuration above.

---

## Memory

Memory is built only when a `memory` block is present. The bundle then carries a
`ChatMemoryProvider`; the library never stores conversations itself.

**`message-window`** counts messages. It needs nothing from the provider and works everywhere.

```hocon
memory { type = message-window, max-messages = 20 }
```

**`token-window`** counts tokens, which requires the provider to supply a
`TokenCountEstimator` — and what that costs varies by provider:

| The provider counts | Behaviour |
|---|---|
| **locally** (OpenAI, via a bundled tokenizer) | built, with no extra configuration |
| **remotely** (Anthropic, Gemini) | **rejected unless** `allow-remote-token-counting = true` |
| **not at all** (GLM, Ollama, Mistral) | rejected outright; the flag does not apply |

```hocon
memory { type = token-window, max-tokens = 2000, allow-remote-token-counting = true }
```

The middle row is the one that matters. `TokenWindowChatMemory` calls the estimator on
eviction, so on a remote counter every ordinary conversation turn can make a billed,
rate-limited, network-dependent HTTP call inside what your application treats as in-memory
bookkeeping. That is a decision, so it is opted into explicitly rather than discovered on a
bill.

On a local counter the flag has no effect rather than being an error, because one
configuration layer commonly spans several providers.

**The two sets of keys do not mix.** `max-messages` belongs to `message-window` and
`max-tokens` to `token-window`, and writing one beside the other type is refused rather than
ignored: a block that sets both says two different things, and the one it does not mean is the
one that would be dropped in silence. `allow-remote-token-counting` is a `token-window` key
for the same reason.

---

## Values of your own

A named configuration describes one connection to one model. Applications usually have a few
values that belong to that connection but that this library has no business understanding:
which prompt template to use, how many times to retry, when to escalate. Put them in a
`custom-properties` block.

```hocon
llm {
  SUPPORT {
    provider   = openai
    api-key    = ${OPENAI_API_KEY}
    model-name = "gpt-6.1-terra"

    custom-properties {
      prompt-id      = "support-v3"
      max-retries    = 3
      escalate-after = 45s
    }
  }
}
```

The library never reads what is inside. It renders the block as JSON and hands you the text:

```java
String json = registry.get("SUPPORT").customPropertiesText();
```

Always available, and always a JSON object: a configuration whose file has no such block gives
`{}`, so you can pass the result straight to a parser without checking first. The block above
becomes:

```json
{"escalate-after":"45s","max-retries":3,"prompt-id":"support-v3"}
```

**HOCON's own conveniences do not survive the trip.** `45s` and `10MB` are interpretations
HOCON applies when *it* is asked for a duration or a size; JSON has no such types, so they
arrive as the strings `"45s"` and `"10MB"`. Numbers, booleans and nested blocks come through as
themselves. If you want a `Duration`, parse that string in your own code — which is where the
meaning of the value belongs anyway.

A key a higher layer cleared with `= null` is not there at all, at any depth: clearing removes,
it does not set a JSON `null`.

### Turning it into an object

Register a handler and the registry keeps your object beside the models:

```java
record SupportProps(@JsonProperty("prompt-id")      String promptId,
                    @JsonProperty("max-retries")    int maxRetries,
                    @JsonProperty("escalate-after") String escalateAfter) {}

LlmRegistry<SupportProps> registry = LlmRegistry.builder()
        .configFiles(List.of(base, local))
        .customPropertiesHandler(config -> mapper.readValue(
                config.customPropertiesText(), SupportProps.class))
        .build();

SupportProps props = registry.get("SUPPORT").customProperties();
```

The names in `@JsonProperty` are needed because the key is `prompt-id` and the component is
`promptId`. A mapper set to `PropertyNamingStrategies.KEBAB_CASE` does the same for a whole class.

The handler is the reason to use this rather than a configuration file of your own. **Parsing
is validation**: if your handler cannot produce its object it throws, and the configuration is
rejected in the same swap as the model it belongs to. A reload that carries a broken property
changes nothing, keeps the previous configuration live and reports through `onReloadFailure`,
exactly as a broken `model-name` does. A `store()` that carries one writes nothing.

Five things to know about the handler:

- **It receives the whole `LlmConfig`**, so a rule can depend on the block's name or on its
  provider — `config.provider()`, `config.name()` — not only on the block's own text.
- **It is called for every configuration**, including one whose file has no `custom-properties`
  block, which arrives as `{}`. A rule such as "an openai block needs a prompt id" is broken
  exactly in that case, so skipping it would skip the rule.
- **It runs while a reload holds the registry's lock.** Keep it quick: no I/O, no network, no
  blocking. That is the same contract a `ProviderFactory` works under.
- **Whatever it throws becomes a `ConfigValidationException`** naming the block, with yours as
  the cause. Its method declares `throws Exception` so that a lambda calling a binding library
  needs no `try`/`catch`.
- **It must return an object.** Returning `null` is refused like any other rejection, because
  the type says the object is there and a `null` would instead reach your code much later, far
  from the handler that produced it. To say "nothing here", return a value of your own that
  means it — an empty record, or an `Optional` as your `T`.

The type parameter travels with the registry, so nothing is declared twice and nothing is cast.
A registry built without a handler is an `LlmRegistry<Void>`, which still gives you
`customPropertiesText()`.

### What it is not

It is a small, stable set of values that belong to *this model configuration* — not a data
channel and not a cache. Every property is part of the configuration's identity: editing one
rebuilds that bundle and reports the name in `ReloadChange.updated()`, exactly as editing
`temperature` would. If you have a value that must not cause a rebuild, it does not belong
here.

Layering works inside the block as it does everywhere else: a higher layer overrides a property,
and `= null` clears one, at any depth.

**Values are not printed.** `LlmConfig.toString()` shows `customPropertiesText={}` when the
block is empty and `customPropertiesText=***` otherwise — never the contents, and not even the
key names. A substitution such as `${?SLACK_TOKEN}` resolves inside the block, so the library
has to assume a property may be a credential, exactly as it does for `api-key`.

---

## Java API

### Building a registry

```java
var registry = LlmRegistry.builder()
        .configFiles(path, higherPrecedencePath)   // required, lowest first
        .watch(true)                               // default false
        .debounce(Duration.ofMillis(300))          // default 300 ms
        .build();
```

| Method | Contract |
|---|---|
| `configFiles(List<Path>)` / `configFiles(Path...)` | The layers, as files, lowest precedence first. At least one. Rejects a `null` list/array or any `null` element with `NullPointerException`. |
| `sources(List<ConfigSource>)` / `sources(ConfigSource...)` | The layers, from anywhere: see *[Configuration that is not a file](#configuration-that-is-not-a-file)*. Replaces `configFiles`; the last of the two calls wins. Rejects a `null` list/array or any `null` element with `NullPointerException`. |
| `watch(boolean)` | Off by default. On, the registry starts one daemon thread and watches the layers that are files, whichever of the two methods above supplied them. Layers that are not files are ignored; at least one must be a file. |
| `notifier(ChangeNotifier)` | Something of your own that tells the registry when the configuration changed. Cannot be combined with `watch(true)`. The registry closes it in `close()`, and a `build()` that fails closes it too. |
| `debounce(Duration)` | How long the files must be quiet before a reload runs. Must be positive and fit in a nanosecond `long` (`<= Long.MAX_VALUE` ns), or `IllegalArgumentException` is thrown. |
| `customPropertiesHandler(...)` | Turns each block's `custom-properties` into an object of yours, and fixes the registry's type: see *[Values of your own](#values-of-your-own)*. Rejects `null` with `NullPointerException`, returns a new `Builder<U>` copying all other settings, and leaves the previous builder unchanged. Optional; without it the registry is an `LlmRegistry<Void>`. |
| `withoutCustomPropertiesHandler()` | Clears any registered `CustomPropertiesHandler` and returns a new `Builder<Void>` copying all other settings, leaving the previous builder unchanged. |
| `chatModelListeners(...)` | Gives each configuration's chat model and streaming chat model their `ChatModelListener`s: see *[Listeners on the models](#listeners-on-the-models)*. Optional. |
| `moderationModelListeners(...)` | The same for the moderation model, which takes a `ModerationModelListener`. Optional. |
| `keyPolicy(KeyPolicy)` | Rules, in code, on what the files may set: see *[Key rules](#key-rules)*. Optional; the default is `KeyPolicy.none()`. |
| `build()` | Parses, validates and builds everything, then starts the notifier if there is one. What it throws is listed below. |

`build()` is all-or-nothing: one bad block means no registry, not a registry missing one name. It
throws:

- **`ConfigValidationException`** when the builder is wrong: no layer was given, two layers share an
  id, `watch(true)` was set and no layer is a file, or `watch(true)` and `notifier(...)` were both
  set.
- **`ConfigValidationException`** when the configuration is wrong: a block is invalid, has a key the
  schema does not know, or breaks a `reject` key rule; or a configuration is set to `null`.
- **`ConfigValidationException`** when code of yours or a provider fails: a custom-properties
  handler, a listener function, or a provider that does not attach the listeners.
- **`ConfigAccessException`** when a layer cannot be read.
- **`UncheckedIOException`** when a directory cannot be watched.

A configuration that defines no names is **not** an error.

### Using it

| Method | Returns |
|---|---|
| `get(String name)` | The current bundle. Throws `UnknownConfigurationException` if the name is not configured *now*. The bundle carries the models, `policyEffects()`, and also `customPropertiesText()` and — when a handler was registered — `customProperties()`. |
| `find(String name)` | `Optional<LlmBundle<T>>` for that name, or empty if it is not configured *now*. Reads the live snapshot once, so there is no race between checking presence and fetching the bundle. |
| `contains(String name)` | Whether a bundle is bound to that name *now*. Do not guard `get()` with `contains()`: a reload can remove the name between the two calls. Use `find()` instead, or `snapshot()` for several lookups. |
| `snapshot()` | The current generation, held still, as an `LlmSnapshot`. Every lookup on it belongs to that one generation. |
| `names()` | The configured names, sorted. |
| `sources()` | The layers the registry was built from, lowest precedence first, unmodifiable. The list never changes: a reload re-reads the same layers. |
| `writableSources()` | The layers among those that can be written, in the same order; empty when none is. Code that receives only the registry finds the layer to write here. A registry may have several, so it is a list; almost every application has one and takes the first. Write it through [`store()`](#storing-a-layer-back), never through its own `write(String)`. |
| `onReload(Consumer<ReloadChange>)` | Registers a listener for successful reloads and returns a `ListenerRegistration` (`AutoCloseable`, non-throwing `close()`). Call `close()` to unregister only that registration, or ignore the return value to keep it registered for the lifetime of the registry. |
| `onReloadFailure(Consumer<ReloadFailure>)` | Registers a listener for rejected reloads and returns a `ListenerRegistration`, with the same unsubscription rules. |
| `reload()` | Re-reads every layer now. Returns `Optional<ReloadChange>` — empty when nothing changed. Throws if the new configuration is rejected; the old one stays live. |
| `close()` | Stops the notifier. Idempotent. A closed registry keeps serving its last snapshot. |

`get()` is a volatile read, one small wrapper object, and a map lookup. It is meant to be
called per request — that is the primary API, and listeners are secondary.

### Listeners on the models

The registry builds every model, and builds it again when a reload changes its
configuration. So a LangChain4j `ChatModelListener` — for logging, for metrics, or one of
LangChain4j's observability modules — is registered on the builder, not on a model:

```java
var registry = LlmRegistry.builder()
        .configFiles(List.of(path))
        .chatModelListeners(config -> List.of(new RequestLogger(config.name())))
        .moderationModelListeners(config -> List.of(new ModerationLogger()))
        .build();
```

`RequestLogger` and `ModerationLogger` stand for your own classes, which implement
`ChatModelListener` and `ModerationModelListener`.

Each method takes a function from the configuration to its listeners. The registry calls it
each time it builds a bundle: at `build()` for every configuration, and at a reload for each
configuration that changed. A configuration that did not change keeps its bundle, and its
listeners with it. The chat listeners go to both the chat model and the streaming chat model
of the bundle; the moderation listeners go to the moderation model, when the block has one.

**Why a function and not a list.** A listener is told the provider and the request, but not
the configuration name, and two configurations can use the same provider and the same
model. If the listener needs the name — for a metric per configuration, for example — the
function gives it, as above. A listener that does not need it can be one instance returned
for every configuration: `config -> List.of(logger)`.

What is guaranteed:

- **Listeners change nothing in the configuration.** They are not part of `LlmConfig`, so they
  never make a block look changed, and a reload with the same text still reports nothing.
- **A listener cannot break a reload.** LangChain4j calls listeners only around a model call,
  never while a model is built, and it catches and logs what a listener throws, so the call
  itself still succeeds. The *function* can fail a reload: if it throws, returns `null`, or
  returns a list with `null` in it, the build or the reload is rejected with a
  `ConfigValidationException` that names the configuration, and the previous bundles stay
  live.
- **A listener is never dropped without a message.** After building each model, the registry
  checks that the model reports the listeners it was given. A provider written for a version
  before 0.4.0 does not pass them on, and the configuration is refused with a message that
  says so, instead of a listener that is never called.

### Key rules

An application can say, in code, what its configuration files may not set, and what to use when
they are silent. The rules are given to the builder, so a file cannot change them
([ADR-0069](../adr/0069-key-rules-are-declared-in-code-and-run-on-the-raw-block.md)):

```java
KeyPolicy policy = KeyPolicy.builder()
        .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
        .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
        .forBlock("SUPPORT", ConfigKey.TEMPERATURE, KeyRule.ignore())
        .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30)))
        .build();

var registry = LlmRegistry.builder()
        .configFiles(List.of(path))
        .keyPolicy(policy)
        .build();
```

A rule has a scope, a key and an action.

| Action | If the file sets the key | If the file does not set it | Effect on the bundle |
|---|---|---|---|
| `reject()` | Loading fails with a `ConfigValidationException` that names the key, the file and line, and the rule | Nothing | — |
| `ignore()` | The key is removed, and the default applies. `WARN` | Nothing | `IGNORED`, only if the file set it |
| `force(v)` | The key gets `v`. `WARN` if the file's value was different | The key gets `v` | `FORCED`, always |
| `defaultTo(v)` | The file's value is kept | The key gets `v`. `DEBUG` | `DEFAULTED`, only if the file did not set it |

| Scope | Covers |
|---|---|
| `forAll(...)` | Every block. |
| `forProvider("openai", ...)` | The blocks whose `provider` is that id. |
| `forBlock("SUPPORT", ...)` | The block with that name. |
| `forModel("claude-sonnet-5*", ...)` | The blocks whose `model-name` matches the glob. `*` matches any characters, and every other character matches itself. |

`rule(BlockScope, ConfigKey, KeyRule)` takes a scope made with `BlockScope` directly:
`allBlocks()`, `provider(id)`, `blockName(name)` or `modelName(glob)`, in the order of the table.

**A scope that covers no block is not an error.** A reload may add the block later, so the
library cannot tell a rule that waits for one from a misspelled name:
`forProvider("opnai", ...)` does nothing, and nothing says so. If a rule protects something, such
as `force(false)` on `LOG_REQUESTS`, prefer `forAll(...)`, or check `policyEffects()` on the
bundles in a test of your application.

The keys are the constants of `ConfigKey`: `TEMPERATURE` (`Double`), `TIMEOUT` (`Duration`),
`LOG_REQUESTS`, `LOG_RESPONSES`, `STREAMING` and `MODERATION_ENABLED` (`Boolean`), `BASE_URL` and
`API_KEY` (`String`), and `MEMORY` (`MemoryConfig`). The compiler checks the type of a value:
`KeyRule.force("0.2")` on `TEMPERATURE` does not compile. `provider`, `model-name`,
`description` and `custom-properties` have no constant, because a rule cannot touch them.

What is guaranteed:

- **The rules see the file, not the library's defaults.** They run on each block after the
  layers are merged and before the defaults are added. So `timeout = 60s`, the library's
  default, does not count as set by the file, and a key cleared with `= null` in a higher layer
  is not set either.
- **For each key, the first rule that covers the block decides.** The order is the order of the
  builder calls. A rule that can never apply, because an earlier rule on the same key covers
  every block or has the same scope, is refused with an `IllegalArgumentException` when it is
  added. The builder does not compare patterns: after a rule on `claude-*`, a rule on
  `claude-sonnet-5*` for the same key is accepted, and never applies.
- **A rule changes what the file says, not what the library accepts.** A forced or default value
  goes through the same validation as a written one, and the error names the rule: `force(3.0)`
  on `TEMPERATURE` fails with `temperature must be between 0.0 and 2.0`, naming the rule. This
  includes a value that the provider refuses only when it builds the model.
- **The file and line are those of the key.** For `api-key = ${OPENAI_API_KEY}` the message names
  the line where `api-key` is written, not the variable. There is one exception. When the whole block is a
  substitution, such as `SH = ${llm.SL}`, the message says `value from …` and names the place the
  value comes from.
- **A forced `memory` replaces the whole block.** It does not merge with the file's block.
- **The rules are fixed at `build()`.** Every reload and every [`store()`](#storing-a-layer-back)
  is checked against the same policy. A text that a `reject` rule forbids is refused like any
  invalid text, and the previous configuration stays live.
- **What a rule changed is on the bundle.** `bundle.policyEffects()` lists a `PolicyEffect` for
  each key, with the key and `IGNORED`, `FORCED` or `DEFAULTED`. An effect has no value. A
  reload that changes only an effect rebuilds the bundle and reports its name as updated.
- **The values of `api-key` and `memory` are never printed** in a log line or in an error the
  rules write, and user-info in `base-url` (such as `user:password@`) is hidden as in
  `LlmConfig.toString()`.

The log lines are written when a bundle is built, and only once the whole snapshot is published
(and, for a `store()`, committed). A reload that keeps a bundle writes a `WARN` only for a value
that a rule overrides and that was not in the file at the last load. So if someone adds
`log-requests = true` while the application runs and a rule forces `false`, `reload()` returns
empty because nothing changed, but the log says why. While the bundle is kept, the same value is
not reported again.

### Configuration that is not a file

A layer does not have to be a file. It can be a row in a database, a value from a
configuration service, or text your program builds. A layer is a `ConfigSource`, which has
two methods:

```java
public interface ConfigSource {
    String id();      // a label for error messages
    String text();    // the HOCON text of this layer
}
```

```java
ConfigSource row = new ConfigSource() {
    public String id()   { return "llm_config#42"; }
    public String text() { return jdbc.readConfigText(42); }   // your query
};

var registry = LlmRegistry.builder()
        .sources(List.of(ConfigSource.ofFile(basePath), row))   // base file, then the row
        .build();
```

Files and other sources mix freely, in the same order rule: lowest precedence first.

You do not always have to write the class. `ConfigSource` has three methods that give you one:

| Method | Gives |
|---|---|
| `ConfigSource.of(String id, String text)` | A layer with a fixed text, for defaults your program builds, or for a test. The text is captured once, so a reload always finds the same one. |
| `ConfigSource.ofFile(Path)` | A file, read again at every reload. `configFiles(...)` makes these for you. |
| `ConfigSource.ofWritableFile(Path)` | The same, for a file your application also writes: see *[Storing a layer back](#storing-a-layer-back)*. |

**`include` works in a file layer and not in the others.** HOCON's
`include "other.conf"` looks for the file next to the one that contains the line, so it keeps
working for `configFiles(...)` and for `ConfigSource.ofFile(...)`. A layer that is not a file
has no directory of its own, so an include in it is looked up on the classpath instead —
and a HOCON include that finds nothing is **not an error**, it simply adds nothing. If you
store configuration in a database, assemble the text yourself rather than relying on
`include`.

Three things to know about writing one.

**`text()` is called again on every reload.** A source that runs its query each time works
correctly. A source that reads its text once and keeps it will never report a change.

**`id()` is a label, not an address.** The library never resolves it — it prints it, wherever
it has to say which layer it is talking about: a parse error, a layer it could not read,
`ReloadFailure`, the refusal when `watch(true)` finds no file among the layers, the refusal of
a `store` into a layer that is not this registry's, and `StaleLayerException.layerId()`. Give
it something a person reading a log can recognise. Do not put a secret in it, because it is
written to the log. Two sources of one registry must have different ids, and `build()` refuses
them if they do not.

**A layer that is not a file is not watched.** The library can watch files, because the
operating system tells it when a file changes. It cannot know when a database row changes.

`watch(true)` is still allowed in the example above, and it watches `basePath`. It watches
every layer that is a file and ignores the others, and it only refuses to start when no layer
is a file at all. So a mixed configuration is watched over its file half, and you have two
ways to tell the registry about the rest.

### Asking for a reload

Call `reload()` when your program knows the configuration changed:

```java
jdbc.updateConfigText(42, newText);
Optional<ReloadChange> change = registry.reload();
```

It returns what changed, or an empty `Optional` when the new configuration turns out to be
the same as the one already in effect. If the new configuration is invalid it throws, and
the previous configuration stays live in full — exactly as it does for a file that was saved
with a mistake in it.

You can call it from any thread and at any time. Reloads run one at a time, so a call may
wait for a reload that is already running. Do **not** call it from inside a reload listener:
listeners run inside the reload itself.

The other way is to give the registry something that knows when the configuration changed:

```java
public interface ChangeNotifier extends AutoCloseable {
    void start(Runnable onChange);
    void close();
}
```

The registry calls `start` once, and your code calls `onChange` whenever the configuration
may have changed. A call that turns out to change nothing costs one re-read and publishes
nothing, so call rather than stay silent when you are not sure. `close()` is called by
`LlmRegistry.close()`.

**`close()` must not wait forever.** It can be called while a reload is running, and a thread
your notifier waits for may itself be waiting for that reload to end. So if `close()` waits
for a thread, give the wait a timeout, the way `FileChangeNotifier` does. A plain `join()`
with no timeout makes the two threads wait for each other, and neither one ever returns.

Use it for a mechanism the library does not provide — a database `LISTEN`/`NOTIFY`, a
Kubernetes informer, a message from a queue. For files, `watch(true)` already builds the
right notifier, and the two cannot both be set.

The one the library ships is `FileChangeNotifier`, described under
[The watcher](#the-watcher). `watch(true)` builds it for you, and that is the usual way to get
one — including for layers passed to `sources(...)`.

Build it yourself only for a file the library cannot recognise as one: your own `ConfigSource`
that reads a file. `watch(true)` sees the file layers this library made,
`ConfigSource.ofFile(...)` and `ConfigSource.ofWritableFile(...)`, and it cannot see inside
an implementation you wrote.

```java
ConfigSource own = new MyFileSource(ownPath);   // your class, reading a file

LlmRegistry.builder()
        .sources(List.of(ConfigSource.ofFile(basePath), own))
        .notifier(FileChangeNotifier.of(List.of(basePath, ownPath), Duration.ofMillis(300)))
        .build();
```

Keep the two lists in step. Nothing compares the paths you pass to `sources(...)` with the
paths you pass to `FileChangeNotifier.of(...)`, so a path you forget in the second list is a
layer that is never reloaded, with no error and no log line.

| Method | Contract |
|---|---|
| `FileChangeNotifier.of(List<Path>, Duration)` | A notifier for those files, not yet started. An empty list throws `ConfigValidationException`; a duration that is zero, negative, or too large to express in nanoseconds (`> Long.MAX_VALUE` ns) throws `IllegalArgumentException`, as `debounce(...)` does. |
| `start(Runnable)` | Called once by `build()`. Starting twice, or starting one that was closed, throws `IllegalStateException` — a closed notifier is spent. |
| `close()` | Called by `LlmRegistry.close()`. Stops the daemon thread, waiting up to five seconds for a reload it had already started. |

The registry owns whatever notifier it was given, from a successful `build()` until
`close()`.

### Storing a layer back

An application that lets its users change the configuration has to save that change
somewhere. Saving it yourself and then calling `reload()` works, but the two steps are in the
wrong order: if the new text is invalid, the reload rejects it and the layer is left holding
text that does not load. The next start then fails.

`store` puts them in the right order:

```java
WritableConfigSource userLayer = ConfigSource.ofWritableFile(Path.of("user.conf"));

var registry = LlmRegistry.builder()
        .sources(List.of(ConfigSource.ofFile(basePath), userLayer))
        .watch(true)                                 // both layers are files, so both are watched
        .build();

Optional<ReloadChange> change = registry.store(userLayer, newText);
```

The example above keeps `userLayer` in a variable, which is fine when the code that builds the
registry is the code that writes it. When it is not — a controller, an editor screen, anything
that receives the registry and nothing else — ask the registry:

```java
WritableConfigSource userLayer = registry.writableSources().get(0);
```

It returns a list because a registry may be built with any number of writable layers, in
`sources()` order, and the library will not guess which of two you meant. Almost every
application configures one.

`watch(true)` and `store` work together: the registry saves the change your application made,
and still picks up an edit someone makes in an editor.

It validates the whole configuration against the new text, applies it, and only then stores
it. A text that would not load is refused, with nothing written and nothing changed. If
storing itself fails — a directory that cannot be written, a database that is down — the
previous configuration comes back and the call throws.

**For a file layer, it is the directory that has to be writable, not the file.** The new text
is written to a temporary file beside the target and then moved onto it, so that no reader
ever sees the layer half written. A file that is itself read-only is therefore still stored;
a writable file in a read-only directory is not. Nothing checks this when the registry is
built, so a deployment that mounts the configuration read-only finds out at the first
`store()`, as a `ConfigAccessException`.

**Only a `WritableConfigSource` can be the target.** Whether a layer can be read says nothing
about whether it can be written, so a base layer you ship stays read-only because you never
made it one. `ConfigSource.ofWritableFile(Path)` gives you one for a file; implement the
interface for anything else.

**The text replaces the layer's whole content.** To change one value, start from `text()` and
give back the result. Write only what belongs to this layer. If you copy in the values it
inherits from the layers below, those values are frozen there, and a later change to a lower
layer stops reaching your application — silently, because the result is still valid.

**The text is stored as you give it, and is never resolved.** A `${VAR}` in it stays a
`${VAR}`, so no resolved secret is written into the layer.

**A store raises no reload event.** The caller made the change and gets it back as the return
value, so no listener runs. A file watcher that wakes up afterwards re-reads, finds what is
already live, and publishes nothing.

| Method | Contract |
|---|---|
| `store(WritableConfigSource, String)` | Validates, applies, stores. **Returns what changed, and no listener runs**: see *[The state you keep beside the registry](#the-state-you-keep-beside-the-registry)*. Empty when the new text means what was already live; it is stored all the same. Throws `ConfigValidationException` for a text that does not validate and `ConfigAccessException` for a layer that cannot be written; both leave the previous configuration live. |
| `storeIfUnchanged(WritableConfigSource, String, String)` | The same, but only while the layer still holds the text passed as `expected`. Otherwise throws `StaleLayerException`, which carries the text the layer holds now. |
| `ConfigSource.ofWritableFile(Path)` | A file layer that can also be written. It writes through a temporary file beside the file it will replace, so a reader never sees half a write — which is why the **directory** is what needs write permission, not the file. It follows a symbolic link instead of replacing it, and it keeps the permissions the file already had. |
| `WritableConfigSource.write(String)` | What the library calls to store the text. Implement it for a layer of your own: make it one statement, make sure it stores nothing at all if it throws, and throw `ConfigAccessException` when the medium fails. |

#### More than one writer

A store is atomic against reloads and against other stores. It does not hold your *read* and
your *store* together: two threads that both call `text()` and then `store(...)` lose one of
the two changes. Where that can happen, pass the text you started from:

```java
String base = userLayer.text();
while (true) {
    try {
        registry.storeIfUnchanged(userLayer, base, withMyChangeApplied(base));
        break;
    } catch (StaleLayerException stale) {
        base = stale.current();   // somebody else wrote it: apply your change to that
    }
}
```

The comparison is on the text, character for character, not on what it means. A layer that
somebody reformatted or added a comment to is a layer that moved, and the store is refused.
That is the point of the check: a comment is a change a person made on purpose.

A trailing newline is one of those characters. `text()` gives the layer's content back as it is,
final newline included, so anything that drops it produces an `expected` that no longer matches —
a shell `expected=$(cat layer.conf)` drops it, and the refusal then looks like a bug in the check.
Pass the text on as you received it.

`StaleLayerException` carries two things: `current()`, the text the layer holds now, and
`layerId()`, the `id()` of the layer that moved — useful when one retry loop serves more than
one layer.

**When the other writer is not in your process.** Behind an HTTP `PUT` the two writers are two
clients, and the condition arrives as a header. The library needs nothing new for this: the
server that answers the request has already read the layer, so it can build the token itself.

```java
// GET: hand the client the text, and a token over that text
String text = userLayer.text();
response.header("ETag", etagOf(text));       // any stable digest of those exact bytes
response.body(text);

// PUT: apply the change only if the layer still holds what that client was given
String current = userLayer.text();
if (!etagOf(current).equals(request.header("If-Match"))) {
    return status(412);                      // somebody else wrote it first
}
try {
    registry.storeIfUnchanged(userLayer, current, request.body());
    return status(204);
} catch (StaleLayerException stale) {
    return status(412);                      // it moved between the check above and the write
}
```

The client sends a short token; the document itself never travels in a header. The `request`,
`response` and `status` calls stand for whatever your web framework provides — the two library
calls are `text()` and `storeIfUnchanged`.

**The `catch` is not a repeat of the `if`.** The header check compares against a read that is
already in the past. `storeIfUnchanged` reads the layer again inside the registry's lock and
compares it there, so it closes the gap between your check and your write — which no header
comparison can close. A store from another writer placed between those two lines passes the
`if` and is still refused.

`etagOf` is yours, and the library never sees it. Any stable function of the exact bytes will
do. Use the same string for the token and for `expected`: if you strip the trailing newline
before hashing but pass the original text to `storeIfUnchanged`, the two stop describing the
same layer.

#### Three limits

**`include` in a layer you store.** It keeps working: the include is resolved during
validation next to the file itself, exactly as it will be resolved afterwards. The one case
that is refused is a layer reached through a symbolic link into another directory, because
the include would be checked in one directory and read in another.

**The file's extension decides the syntax.** A layer in an `app.json` is read as JSON and one in
an `app.properties` as Java properties; any other name is read as HOCON. A text you store is
checked with the syntax of the file it goes into, so HOCON text for an `app.json` is refused.

**A dropped `include` is not caught.** The library cannot tell a deliberate removal from an
accidental one. If your new text leaves out an `include` the configuration did not strictly
need, the store succeeds and the values it brought are gone. Validation is the only guard
here, and it only asks whether the result loads.

### One lookup, or several that must agree

`get()` reads the live configuration on every call. That is what makes a reload visible, and
it means **a reload can land between two consecutive calls**, so the two calls return bundles
built from two different generations of the configuration. It is rare — measured at roughly
two per million pairs of reads while a reload ran every few milliseconds, on an AMD Ryzen 7
7840HS running Temurin 25 — but it is reproducible, and where several models have to agree it is a correctness problem rather than
a cosmetic one.

`snapshot()` reads the published generation once and hands it back:

```java
var models = registry.snapshot();           // one read of the current generation
var fast = models.get("SL");
var deep = models.get("SH");                // same generation as fast, guaranteed
```

| Method on `LlmSnapshot` | Returns |
|---|---|
| `get(String name)` | The bundle for that name in this generation. Throws `UnknownConfigurationException` if this generation has no such name. |
| `find(String name)` | `Optional<LlmBundle<T>>` for that name in this generation, or empty if absent. |
| `names()` | The names in this generation, sorted. |
| `contains(String name)` | Whether this generation has that name, without throwing. |

A snapshot **never updates**. Take one per unit of work — per request, per council round —
and drop it afterwards. Holding one for the lifetime of the application is the caching trap
in a different shape. See
[ADR-0038](../adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md).

### Records

```java
record LlmBundle<T>(LlmConfig config,
                    ChatModel chatModel,
                    Optional<StreamingChatModel> streamingChatModel,
                    Optional<ModerationModel> moderationModel,
                    Optional<ChatMemoryProvider> chatMemoryProvider,
                    T customProperties,
                    List<PolicyEffect> policyEffects) {
    String name();                    // == config().name()
    String customPropertiesText();    // == config().customPropertiesText()
}

record LlmConfig(String name, Optional<String> description, String provider,
                 Optional<String> apiKey, Optional<String> baseUrl,
                 String modelName, Optional<Double> temperature, Duration timeout,
                 boolean logRequests, boolean logResponses, boolean streaming,
                 Optional<MemoryConfig> memory, boolean moderationEnabled,
                 String customPropertiesText) {
    static LlmConfig.Builder builder();
    LlmConfig.Builder toBuilder();
}

sealed interface MemoryConfig {
    record MessageWindow(int maxMessages) implements MemoryConfig { }
    record TokenWindow(int maxTokens, boolean allowRemoteTokenCounting) implements MemoryConfig { }
    String typeName();
}

record PolicyEffect(ConfigKey<?> key, Effect effect) {
    enum Effect { IGNORED, FORCED, DEFAULTED }
}

record ReloadChange(Set<String> updated, Set<String> added, Set<String> removed) {
    boolean isEmpty();
}

record ReloadFailure(List<ConfigSource> sources, Exception cause) { }
```

`T` is what a registered
[`CustomPropertiesHandler`](#values-of-your-own) returns, and `Void` when none was registered —
in which case `customProperties()` can only be `null` and `customPropertiesText()` is what you
read. It is the one component of `LlmBundle` that may be null, because `null` is the only value
`Void` has.

`policyEffects` is what the [key rules](#key-rules) changed in this configuration, and is
empty with no rules. The six-argument constructor of earlier versions is still there, and gives
an empty list.

`LlmConfig` validates in its compact constructor, so an instance that exists is valid. For
`ProviderFactory` tests and programmatic construction, `LlmConfig.builder()` starts from the
defaults in `modelrack4j-reference.conf` (`timeout = 60s`, boolean flags `false`, optional
values empty, `customPropertiesText = "{}"`), and `toBuilder()` copies an existing `LlmConfig`
so you can change selected fields without repeating all 14 components. Passing `null` to any
optional setter (`description`, `apiKey`, `baseUrl`, `temperature`, `memory`) clears that value
back to empty, and `build()` delegates to the record constructor so every validation check runs
identically. `LlmConfig.fromBlock(name, block)` is the parse the registry itself uses: it reads a
Typesafe `Config` that already holds the defaults and has its substitutions resolved. Your
application rarely needs it.
`MemoryConfig` is sealed with a record per variant rather than one record carrying unused
fields — `max-messages` and `max-tokens` cannot both be set, because no type has both.

**`LlmConfig.toString()` prints `apiKey=***`.** `apiKey()` holds the key after substitution —
the real credential, not the `${VAR}` your file was written with — so the generated
`toString()` of a record would put it in any log line that prints a config or a bundle. Only
`toString()` is redacted: `equals` and `hashCode` still compare the key, because a rotated
credential has to count as a changed configuration and trigger a reload. If you log
configuration yourself, print the fields you want rather than the record. A layer made with
`ConfigSource.of(id, text)` hides its text in the same way from `0.6.0`, because
`registry.sources()` and a `ReloadFailure` print their layers. **Up to `0.5.0` it prints the whole
text**, so do not log those objects there.

When a block has no key, `toString()` prints `apiKey=Optional.empty`, so you can tell the two
cases apart. `baseUrl` is printed, with one part hidden: in an address such as
`https://user:secret@gateway.example`, the part before `@` is a credential too, and it is
printed as `***`.

Value equality on `LlmConfig`, together with `LlmBundle.policyEffects()`, is how a reload decides
what changed. Every component participates, including `description`: editing only that rebuilds the
one bundle it belongs to
([ADR-0032](../adr/0032-description-is-part-of-the-config-record.md)).

### Exceptions

| Exception | When |
|---|---|
| `ConfigValidationException` | A block is malformed, a value is out of range, a substitution is unresolved, a `reject` [key rule](#key-rules) forbids a key, or a provider rejects its configuration. The text is what has to change, unless the message says `set by key rule` or `removed by key rule`: then the cause is a rule in your code. Extends `ModelrackException`. |
| `ConfigAccessException` | A layer cannot be reached: a file that is missing or unreadable, a directory that cannot be written, a full disk, a database that is down. Nothing is wrong with the configuration — it could not be read or stored. **Not** a subclass of `ConfigValidationException`. Extends `ModelrackException`. |
| `UnknownConfigurationException` | `get()` on a name that is not in the current snapshot. Extends `ModelrackException`. |
| `StaleLayerException` | `storeIfUnchanged()` on a layer that no longer holds the text the change was based on. Carries that layer's current text, to apply the change to instead. Extends `ModelrackException`. |
| `UncheckedIOException` | Watching was requested and a directory cannot be watched. JDK type. |

The four library-defined exceptions all extend the sealed unchecked base class
`ModelrackException` ([ADR-0071](../adr/0071-a-sealed-common-base-for-library-exceptions.md)),
which permits only those four types. Catch `ModelrackException` when you want one boundary over
every failure this library defines. With Java 21 or later you can also write a `switch` over the
four subtypes that needs no `default` branch.
`ConfigAccessException` and `ConfigValidationException` remain unrelated siblings beneath it:
catching one still never catches the other.

Those five are what the library throws about a configuration, and they arrive identically
whichever provider a block names. Four of them are its own types; `UncheckedIOException` is the
JDK's. A mistake in the calling code is different and gets the usual JDK exception: a `null`
argument is a `NullPointerException`, a `debounce` of zero or a key rule that can never apply is an
`IllegalArgumentException`, and a notifier started twice is an `IllegalStateException`.

**Everything a model call throws belongs to the provider instead**, and those types are not
portable between providers. These three were met on the live APIs:

| Provider | Condition | Type thrown |
|---|---|---|
| OpenAI | account out of credit | `dev.langchain4j.exception.RateLimitException` |
| Gemini | model ID retired upstream | `dev.langchain4j.exception.ModelNotFoundException` |
| GLM | resource package out of credit | `dev.langchain4j.community.model.zhipu.ZhipuAiException` |

Read rows one and three together: the *same* real condition arrives as two different types
depending on which provider the configuration names. GLM's message is in Chinese, and its
detail code is reachable only via a provider-specific `getCode()`.

So the swap guarantee covers exactly this much. **Which objects exist, who builds them, with what
credentials, model, timeout and memory — all config-shaped, all swap freely. What a failing
call throws does not.** Catch `dev.langchain4j.exception.LangChain4jException` and your
handling of an error the server *answers* with survives any swap: OpenAI, Anthropic, Gemini, GLM
and Mistral all throw beneath it. A server that cannot be reached at all is different: OpenAI and
Ollama both throw a plain `RuntimeException` whose cause is `java.net.ConnectException`, which is not
a `LangChain4jException`. With a server of your own, which may simply not be running, that is
the error you meet first, so catch it too. Catching anything more
specific is provider-specific code, which is fine as long as it is deliberate — after a swap
it does not fail loudly, the catch block simply stops matching.

**The guarantee covers a failing call, not a failed attempt to make one.** A provider may use
your API key before it sends anything. GLM does: it splits the key on `.` and signs a token
with the two halves, so a key of another shape fails while the request is being assembled, and
throws a plain JDK or JWT exception that is not a `LangChain4jException` at all. This library
refuses such a key when the configuration loads, as a `ConfigValidationException`
([ADR-0049](../adr/0049-validate-a-credentials-shape-when-the-provider-requires-it.md)), so
you meet it at startup instead of at the first request. A provider module this library does
not ship can still surprise you in the same way.

The library does not translate these, and
[ADR-0033](../adr/0033-provider-exceptions-pass-through-untranslated.md) records why:
translating means proxying every model call, which would stop the registry handing back
genuine LangChain4j objects.

---

## Reload semantics

A reload runs when a watched file has been quiet for the debounce period, when your code
calls [`reload()`](#asking-for-a-reload), and as the first half of a
[`store()`](#storing-a-layer-back). Whichever started it, it then:

1. re-parses every layer, merges, resolves once;
2. applies any [key rules](#key-rules) to each raw block before adding the library's defaults,
   then parses it into an `LlmConfig`, rejecting any key the schema does not know;
3. compares each against the live one **by record equality** on the parsed configuration and on
   `policyEffects()`, and rebuilds only what differs;
4. builds each changed bundle in a staging area — the provider's models, and your
   [custom-properties handler](#values-of-your-own) if you registered one;
5. assembles a complete new snapshot;
6. swaps one reference.

**What is guaranteed:**

- **All or nothing, snapshot-wide.** Any failure at any step means nothing swaps, and the previous
  snapshot stays live in full. A half-applied configuration never exists, even briefly.
- **A rejected reload is reported once.** `onReloadFailure` fires exactly once and a `WARN` is
  logged. A rejected `store()` does neither: it throws, and its caller has the exception.
- **One callback per reload, never one per name.** `onReload` fires once with `updated`,
  `added` and `removed`. Per-name notifications are derivable from that object; firing them
  separately would let an application observe a new `SL` beside an old `SH`, which is a
  correctness hazard for multi-model flows rather than a cosmetic one.
- **Unchanged bundles are the same object.** Not merely equal — identical. Editing one block
  does not rebuild the others.
- **A callback means something changed.** A save that resolves to an identical snapshot swaps
  nothing and notifies nobody. It is not a heartbeat.
- **Listeners cannot break reloading.** An exception from a listener is caught and logged; the
  other listeners still run, and so do later reloads.
- **Listeners run after the swap**, so `get()` inside one already sees the new snapshot. They
  run on whichever thread started the reload — the watcher thread, or your own caller of
  `reload()`; see [Threading and lifecycle](#threading-and-lifecycle). A `store()` runs none of
  them at all: its caller made the change and is given it back.

**Names appearing and disappearing.** A name added to the file appears in the registry; a name
removed from it is removed, and `get()` on it then throws. Long-running code holding a name
must be ready for that — the console example catches it and returns to its menu. This includes
the *last* name: a reload may leave the registry with nothing in it, which is a valid state and
not a failure. What a higher layer cannot do is remove a name with `= null`; see
[Missing and malformed files](#missing-and-malformed-files).

**Superseded bundles are not closed.** An in-flight request may still hold one. They become
eligible for garbage collection when nothing references them.

### The state you keep beside the registry

If your application keeps anything of its own **indexed by configuration name** — a chat
history, a cache, a rate limiter, an open session — then a name disappearing has to reach that
state too. The library will not do it for you: it manages bundles, and knows nothing about the
map you keep next to it.

**A change arrives by one of two routes, and they are not interchangeable.**

| what changed the configuration | how you learn |
|---|---|
| a watched file, or your own `reload()` | `onReload(change)` fires |
| your own [`store()`](#storing-a-layer-back) or `storeIfUnchanged()` | the **return value**. No listener runs |

A store notifies nobody on purpose: the caller made the change and is handed the result, so
firing a listener would tell it something it already knows. But if your clean-up is only in the
listener, a name deleted through your own editor leaves its state behind, while a name deleted by
editing the file cleans up correctly. If you use the deleted name again later, it finds the old
state.

Write the clean-up once and call it from both:

```java
void applyChange(ReloadChange change) {
    change.removed().forEach(histories::remove);      // and updated(), if a changed
    change.updated().forEach(histories::remove);      // configuration invalidates yours
}

registry.onReload(this::applyChange);                 // the watcher's path, and reload()'s
registry.store(layer, newText).ifPresent(this::applyChange);   // the store path
```

Whether `updated()` belongs there is yours to decide: it means the model behind that name was
rebuilt, which may or may not invalidate what you hold. `removed()` is not a choice — the name
is gone, and `get()` on it now throws.

---

## The watcher

The watcher is `FileChangeNotifier`, the `ChangeNotifier` the library ships for layers held in
files. `watch(true)` builds one over the layers that are files, whether they were given to
`configFiles(...)` or to `sources(...)`; everything below describes what that one does, and
none of it applies to a layer that is not a file.

`WatchService` registers on **directories**, not files, so the watcher registers the
deduplicated set of parent directories and filters events by filename.

| Case | Handling |
|---|---|
| In-place rewrite | `ENTRY_MODIFY`, one or two events. |
| Temp-file-then-rename | Arrives as `ENTRY_CREATE`; the `.tmp` events are filtered out by name. |
| Burst from one save | Collapsed by the debounce, which is trailing-edge: each event pushes the deadline out. |
| Symlinked config path | The **symlink's own directory** is watched, not the resolved target's. |
| Kubernetes ConfigMap swap | Seen. No event in that swap is named after your config file, so filename filtering is switched off for symlinked paths. |
| Watched directory deleted | Re-registration is retried once a second until it succeeds. |
| Watched directory renamed away and replaced | No event announces this. Once a second the watcher checks that each path still leads to the directory it registered, and registers the new one if not. If nothing has taken its place, one reload runs and fails, so you see the missing file reported. |
| Symbolic link on the way to the directory | The same check notices when it leads elsewhere, for example `/srv/app/current/llm.conf` when `current` moves from `v1` to `v2`. |
| `OVERFLOW` | Treated as "something changed": a reload is scheduled. |

Two limits remain. When your configured file is itself a symbolic link into *another* directory,
editing the file it points at produces no event in the watched directory, so replace the link, or
configure the real path. And the check for a replaced directory uses the file system's own
identifier for a directory. Windows does not offer one to Java, so there a directory renamed away
and replaced is not noticed, while a link that changes target still is.

### Latency

Measured on one Linux machine — AMD Ryzen 7 7840HS, ext4 on NVMe, Pop!_OS 24.04 (kernel
7.0.11), Temurin 25 — over inotify, write to event observed, 20 samples:

| min | median | max |
|---|---|---|
| 0.37 ms | **0.50 ms** | 0.63 ms |

One machine is not a benchmark. What the numbers say is that the notification is push-based
and costs well under a millisecond there; a slower disk or a busy machine moves them, and no
part of the design depends on the value.

Add the debounce, so a saved file is live roughly 300 ms later by default. Events for one
logical write arrived within ~2.5 ms on the same machine, which is the burst the default is
chosen to cover. Lowering it below the time your writer takes to finish produces reloads of
half-written files, which are rejected as failures rather than applied.

> **macOS is not measured.** The JDK's `WatchService` there is polling-based internally, so
> latency is expected to be substantially higher — seconds, not sub-milliseconds. Nothing in
> the design depends on the figure, but if you deploy on macOS, measure it rather than trusting
> this page.

---

## Logging

Core logs through **`slf4j-api`** and ships no binding. Add one, or SLF4J prints its
no-provider notice and everything below is discarded.

| Logger | Level | Event |
|---|---|---|
| `io.github.maxtrezzi.modelrack4j.LlmRegistry` | `WARN` | A reload was rejected, with the cause. **Logged whether or not you registered `onReloadFailure`.** A rejected `store()` is not logged: it throws. |
| `io.github.maxtrezzi.modelrack4j.LlmRegistry` | `ERROR` | An `onReload` or `onReloadFailure` listener threw. The reload itself is unaffected. |
| `dev.langchain4j.model.chat.ChatModelListenerUtils` | `WARN` | A [model listener](#listeners-on-the-models) threw during a call. This is LangChain4j's own log line, not the library's; the call itself is unaffected. |
| `io.github.maxtrezzi.modelrack4j.KeyPolicy` | `WARN` | A [key rule](#key-rules) ignored a key the file set, or forced a value different from the file's. Written when the bundle is built, and when a reload finds a new value that a rule overrides. |
| `io.github.maxtrezzi.modelrack4j.KeyPolicy` | `DEBUG` | A `defaultTo` rule gave a value to a key the file did not set. |
| `io.github.maxtrezzi.modelrack4j.ConfigWatcher` | `ERROR` | A reload callback threw. Watching continues. |
| `io.github.maxtrezzi.modelrack4j.ConfigWatcher` | `WARN` | The watcher's thread was interrupted, usually by a listener or a handler of yours that set the thread's interrupt flag. Watching continues; only `close()` stops it. |
| `io.github.maxtrezzi.modelrack4j.ConfigWatcher` | `DEBUG` | A watched directory cannot be re-registered yet; the watch service did not close cleanly. |
| `io.github.maxtrezzi.modelrack4j.WritableFileConfigSource` | `WARN` | A store ended — applied or rejected — and its temporary file could not be removed. A `.modelrack4j-staged-*` file is left beside the layer, which nothing reads. Whether the layer changed is what the store itself returned or threw, not what this line says. |
| `io.github.maxtrezzi.modelrack4j.WritableFileConfigSource` | `DEBUG` | A layer's path could not be resolved to a real file; the permissions of the file being replaced could not be copied. |

Successful reloads are **not** logged. If you want that, register `onReload` and log what it
gives you.

The unconditional `WARN` is deliberate. A typo in a config file does not delay one reload — it
makes every later edit to that file fail identically, so without the log the only symptom is a
model that quietly stops reflecting the file.

**One case where it does not arrive: running an example through Maven.** `exec:java` runs
inside Maven's own process, and `mvn -q` sets the system property
`org.slf4j.simpleLogger.defaultLogLevel` to `error` there. The examples bind `slf4j-simple`,
which reads that same property, so the library goes quiet with Maven. Setting the level for one
logger — `-Dorg.slf4j.simpleLogger.log.io.github.maxtrezzi.modelrack4j.LlmRegistry=warn` — brings
it back and leaves `-q` in place.

---

## Providers

Each provider is a separate module. Core takes **no** provider artifact, so an application
configuring only Anthropic never has OpenAI's dependencies on its classpath.

**Using a service that is not in this table** — Kimi, DeepSeek, Groq, OpenRouter, and others?
Many are reached through `openai` or `anthropic` with a `base-url`.
[Providers and compatible services](providers.md) lists them, with the address, an example,
and how sure each row is.

| Module | `provider =` | Chat | Streaming | Moderation | Token estimation | `api-key` | `base-url` |
|---|---|---|---|---|---|---|---|
| `modelrack4j-provider-openai` | `openai` | ✅ | ✅ | ✅ | **local** | required without `base-url` | optional |
| `modelrack4j-provider-anthropic` | `anthropic` | ✅ | ✅ | ❌ | remote | required | optional |
| `modelrack4j-provider-gemini` | `gemini` | ✅ | ✅ | ❌ | remote | required | optional |
| `modelrack4j-provider-glm` | `glm` | ✅ | ✅ | ❌ | none | required | optional |
| `modelrack4j-provider-ollama` | `ollama` | ✅ | ✅ | ❌ | none | **not allowed** | required |
| `modelrack4j-provider-mistral` | `mistral` | ✅ | ✅ | ✅ | none | required | optional |

Read out of the LangChain4j 1.25.0 artifacts rather than from documentation. Gemini is the
stable `langchain4j-google-ai-gemini` module; GLM comes from `langchain4j-community-zhipu-ai`,
which is released on the community cycle, separately from the stable modules. Ollama and
Mistral are the stable `langchain4j-ollama` and `langchain4j-mistral-ai` modules.

The last two columns are checked when the configuration loads, like the capabilities. A block
that leaves out a required key, or sets one its provider does not use, is refused with a
message that names the block, the provider and the key:

```
llm.SL has no api-key, but provider 'anthropic' requires one. Set api-key in this block.
```

### Local models and OpenAI-compatible servers: `base-url`

Without `base-url`, each provider calls the vendor's own address. With it, the block calls the
address you give. That address is passed to **every** model the block builds: the chat model,
the streaming model, the moderation model and a remote token counter. So a block behind a
proxy or a gateway sends nothing to the vendor directly. A change to `base-url` is a change to
the configuration, so a reload rebuilds that bundle.

**A model on your own machine or network is reached in one of two ways**, and neither needs a
key:

| Your server | `provider` | `base-url` | `api-key` |
|---|---|---|---|
| Ollama | `ollama` | `http://localhost:11434` | not allowed |
| Anything that speaks the OpenAI protocol — llama.cpp's server, LocalAI, Xinference, vLLM, LM Studio, and Ollama too | `openai` | its OpenAI-compatible address, for Ollama `http://localhost:11434/v1` | leave it out, unless the server checks one |

```hocon
llm {
  LOCAL      { provider = ollama, base-url = "http://localhost:11434",    model-name = "llama3.2" }
  OPENAI-API { provider = openai, base-url = "http://localhost:11434/v1", model-name = "llama3.2" }
}
```

**For Ollama, prefer `provider = ollama`**: it refuses what Ollama cannot do — moderation and
`token-window` memory — when the file loads, with a message that says why. Through
`provider = openai` the block keeps OpenAI's options instead, as the second point below
explains. For every other server, `provider =
openai` is the way: the OpenAI client adds an `Authorization` header only when it has a key,
so a server that does not check keys needs none. The shipped
[`local-models.conf`](../../modelrack4j-examples/src/main/resources/local-models.conf) has both
blocks above, ready for `./run-chat.sh`; the per-provider notes below cover Ollama's own.

Some guides for these servers show a placeholder key such as `"ollama"` and call it required.
That requirement comes from the OpenAI libraries for Python and JavaScript, not from the Java
client this library uses. Writing a placeholder here does no harm, but it is not needed.

Two things to know:

- **An `openai` block with neither `api-key` nor `base-url` is refused.** Without an address
  it calls `api.openai.com`, which always needs a key:

  ```
  llm.LOCAL has neither api-key nor base-url. Provider 'openai' calls api.openai.com when
  base-url is absent, and that endpoint requires a key. Set api-key, or set base-url to a
  server that does not need one.
  ```

- **The OpenAI capabilities are still OpenAI's.** `moderation.enabled = true` builds OpenAI's
  moderation model pointed at your server, and whether the server answers a moderation
  request depends on the server. Ollama does not: the block loads, and the first moderation
  request fails with `ModelNotFoundException` and a 404. `token-window` memory counts with OpenAI's own tokenizers,
  which know only OpenAI model names, so a block with `model-name = "llama3.2"` and
  `token-window` is refused when it loads. Use `message-window`.

**Per-provider notes:**

- **OpenAI** — the moderation endpoint takes its own model, not your chat model, so
  `model-name` is deliberately not forwarded to it. Local token counting needs a model the
  bundled tokenizer recognises; an unknown one is reported as a configuration error naming the
  model, rather than surfacing later during memory eviction.
- **Anthropic** — some models reject a non-default `temperature`. `claude-sonnet-5` answers
  one with HTTP 400, because the model's adaptive thinking controls its own sampling;
  `claude-sonnet-4-6` still accepts one. The schema takes any value from 0.0 to 2.0, so this
  is the provider's rule rather than this library's, and you meet it on the first request.
- **GLM** — has no whole-call timeout. Its client's `callTimeout` and `writeTimeout` are
  deprecated and marked for removal upstream, so `timeout` maps to connect and read only. Its
  `ChatModel.provider()` returns `OTHER`, so an application routing on that cannot tell GLM
  from any other community model — the registry name is the reliable discriminator. Its
  `api-key` is the one credential in this library with a required shape: `id.secret`, with a
  secret of at least 16 bytes. The provider signs a token with the two halves rather than
  sending the key, so any other shape is refused when the configuration loads.
- **Ollama** — takes no key and needs an address: a block that sets `api-key` is refused, so
  the key is never silently ignored, and a block without `base-url` is refused too, because
  the client has no default address. `base-url` is the server's own address, such as
  `http://localhost:11434`, without the `/v1` that its OpenAI-compatible endpoint uses. The
  schema's `timeout` maps to the client's single timeout directly. A local model can take
  much longer to answer than a hosted one, especially the first time it is loaded, so a
  longer `timeout` than the default `60s` is often needed.
- **Mistral** — has a moderation model, and it is called with Mistral's moderation model,
  `mistral-moderation-latest`, never with your `model-name`: the endpoint takes a moderation
  model, and the client has no default. The name comes from LangChain4j's own list, so it
  changes only with a LangChain4j upgrade. There is no token counter, so `token-window` memory
  is refused; use `message-window`.
- **All providers except OpenAI and Mistral** — moderation is unavailable, and enabling it is
  a configuration error.

**One upstream limitation to know: moderation blocks nothing on the `AiServices` streaming
path.** With `streaming = true`, `moderation.enabled = true` and an AiService method marked
`@Moderate`, LangChain4j 1.25.0 calls the moderation model and then ignores its answer. A flagged
message is still answered, and the user's text has still been sent to the moderation service. The
same method on the blocking path throws a `ModerationException`. This library only builds the
objects, so it cannot change that, and LangChain4j closed the report as *not planned*
([#2779](https://github.com/langchain4j/langchain4j/issues/2779)). To moderate a streamed chat, ask
the moderation model yourself before you send the message:

```java
boolean flagged = bundle.moderationModel()
        .map(model -> model.moderate(question).content().flagged())
        .orElse(false);
```

### Adding a provider

Implement `io.github.maxtrezzi.modelrack4j.spi.ProviderFactory` and register it in
`META-INF/services/io.github.maxtrezzi.modelrack4j.spi.ProviderFactory`.

```java
public interface ProviderFactory {
    String providerId();                                              // matched against `provider =`
    TokenEstimation tokenEstimation();                                // ABSENT | LOCAL | REMOTE
    KeyRequirement apiKeyRequirement();                               // FORBIDDEN | OPTIONAL | MANDATORY
    KeyRequirement baseUrlRequirement();                              // FORBIDDEN | OPTIONAL | MANDATORY
    default boolean supportsModeration() { return true; }             // can it build a ModerationModel?
    void validate(LlmConfig config);                                  // anything core cannot see
    ChatModel createChatModel(LlmConfig config);
    default ChatModel createChatModel(LlmConfig config, ModelContext context) { … }
    Optional<StreamingChatModel> createStreamingChatModel(LlmConfig config);
    default Optional<StreamingChatModel> createStreamingChatModel(LlmConfig config, ModelContext context) { … }
    Optional<ModerationModel> createModerationModel(LlmConfig config);
    default Optional<ModerationModel> createModerationModel(LlmConfig config, ModelContext context) { … }
    Optional<TokenCountEstimator> createTokenCountEstimator(LlmConfig config);
}
```

**Each model has two `create` methods, and core calls the one with a `ModelContext`.** The
context carries the [listeners](#listeners-on-the-models) the application registered for this
block. Build the model in that method, and pass `context.chatModelListeners()` — or
`context.moderationModelListeners()` for the moderation model — to its builder. Implement the
one-argument method as a call to it with `ModelContext.empty()`:

```java
@Override
public ChatModel createChatModel(LlmConfig config) {
    return createChatModel(config, ModelContext.empty());
}

@Override
public ChatModel createChatModel(LlmConfig config, ModelContext context) {
    return MyChatModel.builder()
            .modelName(config.modelName())
            .listeners(context.chatModelListeners())
            .build();
}
```

The two-argument methods have a default that calls the one-argument method and ignores the
context. That keeps a factory written before 0.4.0 working. Such a factory builds models
without the listeners, so when an application registers some, core sees that the model does
not report them and refuses the configuration with a message that names your provider.

**Override the two-argument method whenever you write the one-argument method as a call to
it.** Otherwise each calls the other through the default. The compiler does not see it,
because the default has a body; the registry stops it with an `IllegalStateException` that
names the factory and the method, instead of a `StackOverflowError`.

The smallest complete provider is the fake one in *[Testing your
application](testing.md#a-provider-of-your-own)*: it compiles, it runs, and it can be a starting point.

**Report a capability; do not enforce it.** `tokenEstimation()`, `supportsModeration()`,
`apiKeyRequirement()` and `baseUrlRequirement()` say what your provider can do and needs, and
core turns each into the rejection and the message. So
every provider that cannot moderate refuses the same configuration in the same words, and a
new rule is written once instead of once per module. Do not repeat these checks in
`validate()`.

`tokenEstimation()` is three-valued rather than boolean on purpose. A boolean would say only
whether an estimator exists, and three of the six providers have one. What differs between
those three is the *cost*: OpenAI counts on your machine, while Anthropic and Gemini send a
billed request for every count. A boolean would treat them alike, and the opt-in for the
billed kind could not exist.

`supportsModeration()` defaults to `true`, which is not a claim that most providers moderate.
It is what keeps a factory written before this method existed working unchanged: it does not
override the method, core lets the configuration through, and the missing model is still
caught a moment later when `createModerationModel` returns empty. Override it and the user
gets a better message, earlier.

`apiKeyRequirement()` and `baseUrlRequirement()` have **no default**. Any default would be
wrong for some provider: `MANDATORY` for `api-key` would refuse every block of a server that
takes no key. Choose each one:

- `FORBIDDEN` — the provider does not use the key, so a block that sets it is refused.
- `OPTIONAL` — a block may set it or leave it out. Use this for `base-url` when the client
  has a default address, such as the vendor's own.
- `MANDATORY` — a block that leaves it out is refused. Use this for `base-url` when there is
  no default address.

Core checks both before it calls `validate()`, so if you declare `api-key` `MANDATORY`,
`config.apiKey()` is always present there and in every `create…` method. Pass `base-url`, when
present, to every builder you call, not only to the chat model. Core calls
`createStreamingChatModel` only when `config.streaming()` is `true`, so a factory does not need
to check that flag itself and returns `Optional.empty()` only when the provider does not support
streaming. In provider unit tests, use `LlmConfig.builder()` (and `toBuilder()`) rather than
repeating the 14-argument record constructor.

`validate()` is for what core cannot see — a rule specific to your provider. Throw
`ConfigValidationException` with a message naming the block and the way out. Four of the six factories in this
repository have an empty `validate()`: Anthropic and Gemini used to reject moderation here,
and that is reported through `supportsModeration()` instead, and Ollama and Mistral have
nothing core does not already check. The other two each check one rule that belongs to their
own code. GLM checks the *shape* of the API key, because its own code splits
the key and signs a token with the halves before any call. OpenAI refuses a block with neither
`api-key` nor `base-url`, because only the OpenAI factory knows that no address means
`api.openai.com`. An empty body is the normal case, not a sign of an unfinished provider.

---

## Threading and lifecycle

- **One daemon thread**, named `modelrack4j-config-watcher`, and only when `watch(true)`. With
  watching off, the library starts nothing of its own.
- **Publishing is one assignment.** The live snapshot is a single volatile field, so a reader
  needs no lock and never waits.
- **Reloads run one at a time.** A reload can now be started by the watcher thread or by your
  call to `reload()`, so the registry holds a lock while it reloads. Two reloads at once would
  both read the same old snapshot, both build, and the later one would quietly throw the
  earlier one away after its listeners had already announced it.
- **`get()`, `find()`, `contains()`, `snapshot()` and `names()` are safe from any thread**,
  during a reload included, and never take that lock. A reader either sees the whole old
  snapshot or the whole new one.
- **Reload listeners — `onReload` and `onReloadFailure` — run on the thread that caused the
  reload**: the watcher thread, or the caller of `reload()`. Long work in a listener delays
  the next reload; hand it off to your own executor if it is not quick. A listener must not
  call `reload()`, because it is already running inside one.
- **A [custom-properties handler](#values-of-your-own) runs on the same thread, and while the
  lock is held** — earlier than a reload listener, since it is part of building the snapshot
  rather than of announcing it. Keep it to parsing and checking: no I/O, no network, no
  blocking. It is the contract a `ProviderFactory` already works under, for the same reason.
- **A [model listener](#listeners-on-the-models) runs on the thread that calls the model**,
  inside the call, so a slow listener makes every call slower. The *function* that gives the
  listeners runs while the bundle is built, on the reload thread and while the lock is held,
  like the custom-properties handler: keep it quick.
- **A store takes the same lock, and holds it across the layer's own write.** So
  `store()` and `storeIfUnchanged()` are serialised against reloads and against each other,
  and a slow `WritableConfigSource.write` — a database that is not answering — delays the
  next reload for as long as it runs. Readers are unaffected: they never take that lock.
- **Reload listeners may be registered and unregistered at any time, from any thread.** The
  registration lists are copy-on-write, so adding a listener or calling
  `ListenerRegistration.close()` during a reload — including from inside a listener itself —
  is safe and does not block it
  ([ADR-0072](../adr/0072-reload-listeners-unsubscribe-through-a-registration-handle.md)).
  `ListenerRegistration.close()` is idempotent and removes only that registration, even if the
  same consumer was registered twice. Model listeners are different: they are fixed at
  `build()`.
- **Registering a reload listener does not replay anything.** It is called on the next reload, never
  for one that already happened; the current state is `get()`, not a callback.
- **`close()` does not wait for a reload another thread is running.** That reload finishes
  on its own and its listeners run, so a listener can still be called after `close()` has
  returned. If your application must not be called back after closing, check for that in the
  listener itself.
- **Do not call `LlmRegistry.close()` from a reload listener.** The listener runs inside the
  reload, which holds the reload lock, and closing the registry waits for the notifier's own
  thread — which may be waiting for that same lock. With `FileChangeNotifier` the call returns
  after its five-second timeout instead of at once; a notifier of your own that waits without a
  timeout never returns at all. Close the registry from the code that owns it. (Closing a
  `ListenerRegistration` from inside a listener is safe.)
- **Bundles are never closed by the library**, including superseded ones.

---

## What you still write yourself

The library configures models. Everything LangChain4j offers on top of a model — `@Tool`
methods, RAG retrievers, guardrails — is registered on an `AiServices`, and an `AiServices` is
built from a `ChatModel`. That is what an `LlmBundle` holds, together with the
`StreamingChatModel`, the `ModerationModel` and the `ChatMemoryProvider` an AiService can also
take. So none of this is affected by the library, and you write it as you would on plain
LangChain4j:

```java
interface Assistant {
    @SystemMessage("You are terse.")
    String ask(String question);
}

var bundle = registry.get("SL");

AiServices<Assistant> building = AiServices.builder(Assistant.class)
        .chatModel(bundle.chatModel())
        .tools(new ClockTool());
bundle.chatMemoryProvider()
        .ifPresent(provider -> building.chatMemory(provider.get(userId)));   // your own id

String answer = building.build().ask(question);
```

Three things to know about that code:

- **Build the AiService where you use it, not once at start-up.** It captures the objects it
  is given, so an assistant built at start-up holds that snapshot's `ChatModel` for the life
  of the process, and a reload never reaches it. An AiService is a proxy over the objects passed
  in, so building one per request is affordable.
- **Moderation blocks nothing on the `AiServices` streaming path.** Upstream behaviour, described
  under [Providers](#providers).
- **RAG needs an `EmbeddingModel`, and the library does not configure one** — it is
  [out of scope](#out-of-scope) for v1. Build it in code and pass it to your retriever. The
  chat model in the same AiService still comes from the bundle.

`ConsoleChat` runs exactly this: `/tools` during a chat sends the following questions through
an AiService with a clock tool, rebuilt each turn on the bundle that turn fetched.

---

## Out of scope

Deliberate and permanent:

- **Configuring `AiServices`, `@Tool` methods, RAG retrievers or guardrails from a file.**
  Code-shaped, not config-shaped: no configuration file can express an interface or a method
  body. Using them is not restricted — this library builds the inputs you pass to
  `AiServices`, and [What you still write
  yourself](#what-you-still-write-yourself) shows how.
- **Provider pools, fallback, retry, circuit breaking.** Resilience4j owns that.
- **Generic reloadable configuration.** Apache Commons Configuration owns that.
- **`EmbeddingModel`** — not in v1.
- **A `ReloadableChatModel` hot-swap wrapper** — designed for, deferred. Hot *reload* is here
  today; only the wrapper that would hide `registry.get()` is deferred.

---

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Edits to the file change nothing, and no error appears | A bundle or model was cached in a field at startup | Call `registry.get(name)` per use. Inject the registry, not a `ChatModel`. |
| Edits change nothing, and no log line either | `watch(true)` was never set, or no SLF4J binding is on the classpath | Enable watching; add a binding. |
| Edits change nothing, watching is on, and the configured path is a symbolic link | The link points into another directory, and you edit the file it points at. Only the link's own directory is watched | Replace the link instead of editing its target, or configure the real path. |
| Edits stop being noticed after the configuration directory was replaced | On Windows, Java gets no identifier for a directory, so a replaced one is not noticed. On other systems this happens only up to `0.5.0` | Call `reload()` after replacing the directory, and restart the application to watch the new one. Better, replace the files inside the directory. |
| A rejected reload logs nothing, running an example with `mvn -q … exec:java` or a `run-*.sh` script | `-q` makes Maven set the SLF4J level to `error` for its own process, and `exec:java` runs the example inside it. The launchers pass `-q` too | Add `-Dorg.slf4j.simpleLogger.log.io.github.maxtrezzi.modelrack4j.LlmRegistry=warn`, or drop `-q`. Your own application is not affected. |
| `cannot be joined to the value next to it` | A `;`, a word or a `${VAR}` stands beside a `{ }` block or a `[ ]` list, often after its closing bracket | Remove it, or put it on a line of its own if it is another key. The line in the message is where the block starts. Up to `0.6.0` a `;` or a word there was ignored. |
| `could not be parsed`, and a line number | A mistake in the syntax of the file: a missing `=`, a bracket or a quote that is not closed, a special character outside double quotes | The message says which of them it is. Look at that line and just above it. The text itself is not shown, because it can contain an API key. |
| `A mandatory substitution is unresolved` | `${VAR}` with the variable unset | Export it, or override the key in a higher layer. Do not switch to `${?VAR}`. |
| `has no api-key, but provider '…' requires one` | `api-key` left out on `anthropic`, `gemini`, `glm` or `mistral`, or a `${?VAR}` whose variable is unset | Set `api-key`. Use `${VAR}` rather than `${?VAR}`, so that an unset variable is reported by name. |
| `sets api-key, but provider '…' does not use one` | `api-key` on `ollama`, which takes no key | Remove the key from the block. If a lower layer sets it, clear it with `api-key = null`. |
| `has no base-url, but provider '…' requires one` | An `ollama` block without an address | Set `base-url` to your server, for example `http://localhost:11434`. |
| `has neither api-key nor base-url` | An `openai` block with no key and no address, which would call `api.openai.com` without a key | Set `api-key`, or set `base-url` to a server that does not need one. |
| `ships no moderation model` | `moderation.enabled = true` on Anthropic, Gemini, GLM or Ollama | Only OpenAI and Mistral have one. Route moderation through a configuration on one of them. |
| `counts tokens by calling its API` | `token-window` on a remote counter | Add `allow-remote-token-counting = true`, or use `message-window`. |
| `no token count estimator` | `token-window` on GLM, Ollama or Mistral | Use `message-window`. No flag helps. |
| `is not shaped like a GLM key` | `api-key` on GLM is not `id.secret`, or its secret half is under 16 bytes | GLM signs a token with the two halves instead of sending the key, so a wrong shape fails before any call. Copy the key again in full. |
| `` `temperature` is deprecated for this model `` | A non-default `temperature` on a model that rejects one, such as `claude-sonnet-5` | Remove the key. The model then uses its own sampling settings. To catch it at load time next time, add `forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())`: see *[Key rules](#key-rules)*. |
| `` llm.SL.temperature is set (…), but key rule #1 … forbids it `` | A `reject` [key rule](#key-rules) of your application covers a key the file sets | Remove the key from the file. The rule is in your code, not in a file, so it cannot be turned off from the configuration. |
| An edit changes nothing, and the log says `is replaced … by key rule #1` or `is ignored by key rule #1` | A `force` or `ignore` [key rule](#key-rules) of your application decides that key | Nothing to correct in the file. If the value has to change, change the rule in the code. |
| `` Key rule #2 (…) can never apply `` | An earlier rule on the same key covers every block, or has the same scope | Move the narrower rule before the wider one, or remove it. |
| `UnknownConfigurationException` at runtime | The name was removed from the configuration while running | Use `find(name)` if absence is expected, or catch it and re-read `names()`. The exception's `configurationName()` gives the name that was asked for. |
| `watch(true) watches configuration files, and none of these layers is one` | `watch(true)` where no layer is a file — every one is a database row, or your own `ConfigSource` | There is nothing the library can watch. Call `reload()` when the configuration changes, or pass a `ChangeNotifier`. One file layer among the others is enough to watch that file. |
| `Configuration source … cannot be read` | A layer's file is missing or unreadable, at `build()` or at any reload. Calling `text()` on the source yourself says `Configuration file does not exist or is not readable` instead | Check the path and the permissions. This is a `ConfigAccessException`, not a validation failure: nothing was found wrong with the text, because the text could not be read. |
| `Cannot write the configuration …`, `Cannot replace the configuration file …` | A `store` could not write the layer — the directory is not writable, the disk is full. The message names that directory; the cause after the last colon, for example `java.nio.file.AccessDeniedException`, names the temporary file the write goes through rather than your configuration — and when it is the directory that refused, that file was never created | The previous configuration is still live and the layer still holds its old text; nothing was half-applied. Also a `ConfigAccessException`. Making the **file** writable does not help — it is the directory that is written. |
| Something escapes a `catch (ConfigValidationException)` that used to catch it | A layer that cannot be reached now throws `ConfigAccessException`, which is deliberately not a subclass | Catch both types where you want the previous behaviour, or catch `ModelrackException` if you want one boundary over all four library-defined exceptions. The split is what lets an application answer `400` for a text it cannot accept and `503` for a disk it cannot write. |
| `Configuration sources must have distinct ids` | Two layers with the same id — often one file listed twice | Remove the repeat. File ids are the absolute path, so two spellings of one file count as one. |
| `` llm.SL has a key this library does not know `` | A misspelling — `temperatur` for `temperature` — or a value your own application reads, written directly in the block | Fix the spelling, or move the value into that block's `custom-properties`, which is never checked. The message names every offending key with its layer and line. |
| `` does not apply to memory.type `` | A memory key belonging to the other variant — `allow-remote-token-counting` or `max-tokens` on a `message-window` block, `max-messages` on a `token-window` one | Remove the key, or change `memory.type`. The library knows the key; only this block's type makes it wrong, which is why it is not reported as a key it does not know. |
| `` llm.SL is set to null `` , `` llm is set to null `` | An attempt to remove a configuration from a higher layer | `= null` clears a *value* inside a block, not the block. Remove the configuration from the layer that defines it. To replace it instead, write a whole block after the `null`. |
| `` llm.SL.moderation must be a block ``, `` llm.SL.memory must be a block `` | `moderation` or `memory` set to a single value, such as `moderation = true` | Write a block instead: `moderation { enabled = true }`. |
| `` llm.SL.custom-properties must be a block of values `` | `custom-properties` set to a number, a string or a list | It has to be a block: `custom-properties { … }`. |
| `` the custom-properties handler rejected this configuration `` | Your own `CustomPropertiesHandler` threw | The message continues with yours, and the cause is the exception you threw. The previous configuration is still live. |
| `` the custom-properties handler returned null `` | Your own `CustomPropertiesHandler` returned `null` instead of an object | Return a value. `null` is refused because the registry's type parameter says the object is there, so it would reach your code much later. To mean "nothing here", return an empty record of your own, or use `Optional` as your type. |
| `` built a chat model without the listeners this registry was given `` | Listeners are registered, and a provider module was built for a version before 0.4.0, so its factory does not pass them to the model | Use the provider versions the modelrack4j BOM manages. A provider of your own needs the two-argument `create` methods: see *[Adding a provider](#adding-a-provider)*. Or register no listeners: the provider then works as before. |
| `` listener function failed ``, `` listener function returned null ``, `` returned a list holding null `` | Your own function given to `chatModelListeners` or `moderationModelListeners` threw, or did not return a list of listeners | Return a list, empty for none. The cause is the exception you threw. The previous configuration is still live. |
| `` cannot find symbol: method added() `` — `` location: variable change of type Object `` | Code that mentions no generics, after upgrading. `LlmRegistry` now takes a type parameter, and a **raw** `LlmRegistry` erases every generic member of the class — including the `Optional<ReloadChange>` that `reload()` and `store()` return, which is why the error names a method of `ReloadChange` and blames `Object` | Write `LlmRegistry<Void>`, or `var` for a local. Assigning the result to a declared `Optional<ReloadChange>` also compiles, with an unchecked warning. **Build clean before you conclude anything**: Maven does not recompile a source file it thinks is unchanged, so an incremental build after the upgrade can pass while `clean compile` fails |
| `names()` is empty and every `get(...)` throws | No layer defines a configuration — an empty file, or one whose `llm` block has no names | Not an error in itself: check for the names your application requires. See *[Missing and malformed files](#missing-and-malformed-files)*. |
| An `include` in a layer adds nothing, and nothing is logged | The layer is not a file, so the include is looked up on the classpath, and a HOCON include that finds nothing is not an error | Includes work in file layers. For a layer from a database, assemble the text before handing it over. |
| `StaleLayerException` on an edit nobody else made | The `expected` text lost the layer's trailing newline on the way in — a shell `expected=$(cat layer.conf)` strips it, and the comparison is byte for byte | Carry the layer's text without reshaping it: start from `text()`, or read the file in a way that keeps the last byte. |
| Reloads fire constantly | Something else writes into a watched directory | Only the configured filenames are matched, but a symlinked path matches any event in its directory by design. |
| Half-written files are rejected as failures | The debounce is shorter than your writer takes | Raise `debounce(...)`. |
| `provider '…' does not implement the api-key requirement` | A provider jar built for `0.2.0` or earlier | Rebuild it against this version: every `ProviderFactory` now declares `apiKeyRequirement()` and `baseUrlRequirement()`. |
| `provider '…' cannot run against the classes on the classpath` | A provider jar built against another version of modelrack4j or LangChain4j. The message ends with the `NoSuchMethodError` or `NoClassDefFoundError` behind it | Import `modelrack4j-bom` and let it choose every modelrack4j and LangChain4j version. The previous configuration is still live. |
| `NoSuchMethodError` running an example | A stale `modelrack4j-core` in `~/.m2` | `mvn install` from the checkout root. |
| The default build fails asking for an API key | An integration test escaped its guard | ITs run only under `-Pintegration` and skip themselves without their key. Report it: the default build must pass offline. |

---

## Versioning

**`0.x`, and pre-1.0 rules apply.** The API may change in a minor release while the version
starts with `0`. Breaking changes are called out in
[CHANGELOG.md](../../CHANGELOG.md) under **Changed**, with the migration, but they are not held
back for a major bump until the API settles at `1.0.0`.

**Published to Maven Central** under `io.github.maxtrezzi`, signed, with a sources jar and a
javadoc jar for each artifact. `modelrack4j-examples` is not published: it is demo code, and
you read it in the repository rather than depending on it.

**LangChain4j is pinned** at 1.25.0, imported through both its stable and community BOMs. The
capability matrix on this page is a fact about that version, not a permanent property — it is
re-verified against the artifacts on every bump.

---

## See also

- **[Part 1 — Tutorial](part-1-tutorial.md)** — the guided path from nothing to a running
  console chat.
- **[Javadoc](https://javadoc.io/doc/io.github.maxtrezzi/modelrack4j-core)** — of the published
  releases, on javadoc.io.
- **[`docs/adr/`](../adr/README.md)** — why each of these decisions was made, and what was
  rejected. Every rule on this page has an ADR behind it.
