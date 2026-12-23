# modelrack4j

Turn layered HOCON configuration into **named, ready-to-use bundles of LangChain4j
objects** — for OpenAI, Anthropic, Gemini, GLM, Mistral, a local Ollama, or any
OpenAI-compatible server — with validated hot reload.

Declare `SL`, `CR`, `GL` and `LOCAL` in a config file; ask the registry for each by name and get a
consistent `ChatModel` + `StreamingChatModel` + `ModerationModel` + `ChatMemoryProvider`
per name. Edit the file and the registry picks the change up atomically, validated, without
a restart.

```hocon
# llm.conf
llm {
  SL    { provider = anthropic, api-key = ${ANTHROPIC_API_KEY}, model-name = "claude-sonnet-5" }
  CR    { provider = openai,    api-key = ${OPENAI_API_KEY},    model-name = "gpt-5.1" }
  GL    { provider = glm,       api-key = ${ZHIPU_API_KEY},     model-name = "glm-5.3" }
  LOCAL { provider = ollama, base-url = "http://localhost:11434", model-name = "llama3.2" }
}
```

```java
var registry = LlmRegistry.builder().configFiles(List.of(Path.of("llm.conf"))).build();
String answer = registry.get("SL").chatModel().chat("Why is the sky blue?");
```

**Hosted and local models, side by side.** The providers are OpenAI, Anthropic, Gemini, GLM,
Mistral and **Ollama**, which runs models on your own machine with no key and no cost. Any
other server that speaks the **OpenAI protocol** — LocalAI, llama.cpp's server, vLLM, LM
Studio — is reached
through `provider = openai` and a `base-url`, with no key unless the server asks for one. See
[Providers](#providers).

That is the whole idea. A block can also carry [values of your own](#values-of-your-own), and
**your code can put [rules on what the files may set](#key-rules) whenever there is a
configuration value you do not want changed from a file**. [Quick start](#quick-start) has the
dependencies and the full schema.

> **Unofficial and independent.** modelrack4j is not affiliated with, endorsed by, or part
> of the LangChain4j project. It depends on LangChain4j; it does not speak for it. That is
> also why no artifact here uses the `langchain4j-` prefix.

📖 **[The manual](docs/manual/README.md)** — a [tutorial](docs/manual/part-1-tutorial.md) that
starts from nothing, and a [reference](docs/manual/part-2-reference.md) for everything else.

**Status: `0.5.0`, on Maven Central.** The API is 0.x and may still
change in a minor release; see [CHANGELOG.md](CHANGELOG.md).

> **Two parts of this page are ahead of the release.** They arrive in `0.6.0`, which is not
> published yet, and they are not in `0.5.0`:
>
> - [Key rules](#key-rules) — `KeyPolicy`, `policyEffects()` and the `KeyRules` example;
> - in [What the watcher handles](#what-the-watcher-handles), the row about a watched directory
>   that is replaced, or a link to it that is switched.

---

## Why

LangChain4j is already provider-agnostic where it counts: `ChatModel` is an interface and
every provider implements it, so the code you write against it does not care who answers.

What is *not* agnostic is the act of **choosing**. Picking a provider, naming a model,
setting a temperature and a timeout is a constructor call — which means it is code:

```java
// plain LangChain4j — this is the code modelrack4j replaces, not code you write with it
ChatModel model = AnthropicChatModel.builder()
        .apiKey(System.getenv("ANTHROPIC_API_KEY"))
        .modelName("claude-sonnet-4-6")
        .temperature(0.2)
        .timeout(Duration.ofSeconds(60))
        .build();
```

Changing the provider means editing that, recompiling and redeploying. So does raising a
temperature by 0.1. The abstraction is real, but the decision it was supposed to free you
from is tied to the build.

**modelrack4j moves that decision into a file.** The same five values, given a name:

```hocon
# llm.conf
llm.SL {
  provider    = anthropic
  api-key     = ${ANTHROPIC_API_KEY}
  model-name  = "claude-sonnet-4-6"
  temperature = 0.2
  timeout     = 60s
}
```

```java
// modelrack4j — the code asks for the name, and the file decides everything else
var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .build();

ChatModel model = registry.get("SL").chatModel();
```

Both Java blocks end on the same `ChatModel`, and whatever your application does with it
afterwards is unchanged. What moved is the choosing: those five values now live in the file,
and the code names only `SL`.

Five things follow, and they are the whole library:

1. **The provider becomes configuration.** `provider = anthropic` → `provider = openai` is an
   edit, not a release. Nothing in your code selects a provider, and nothing needs to know
   which one answered.

2. **Several setups of the same model cost nothing.** `SL` and `SH` below are one provider and
   one model, one bounded by memory and the other streamed. In code that is two near-identical
   builder blocks that drift apart over time; here it is two named blocks, and adding a third
   is four lines in a file.

3. **Configuration changes while the process runs.** Edit the file and the registry rebuilds
   what changed and swaps it — validated, and in one step across every configured model, so a
   half-applied configuration never exists. A flow that uses `SL` and `SH` together gets both
   from the same version of the file by asking for a [snapshot](#hot-reload). If the new file
   is broken, nothing swaps and the previous configuration keeps serving.

4. **A block can carry values of your own.** A prompt identifier, a retry count, a routing
   rule — settings the library has no business understanding — go in a `custom-properties`
   block and come back as text, or as an object of yours once you register a handler. The
   registry is then typed to what that handler produces — `LlmRegistry<SupportProps>` — which
   is why the examples above, registering none, are plain `var`. See
   [Values of your own](#values-of-your-own).

5. **Your code can limit what a file may set.** Some values belong to the application: a
   `temperature` that the model refuses, or request logging that must stay off in production. A
   rule in Java refuses such a key, ignores it, forces its value or gives it a default, and no
   file can change the rule. See [Key rules](#key-rules).

One more thing makes all five safe to rely on: **mistakes fail when the file loads, not at
the first request.** Providers differ in what they can actually do — of the six here, only
OpenAI and Mistral moderate, and token counting is local, remote or absent depending
on the provider — so the configuration is validated against the provider's real capabilities.
Enabling moderation on Anthropic is a startup error naming the block, not an empty `Optional`
you discover in production. A handler of your own runs in the same step, so a block your
application cannot use is rejected there too.

It configures models, and nothing else. Prompt templating, `AiServices`, `@Tool` methods and
RAG stay in your code, where they keep working on the models it hands you —
[What you still write yourself](#what-you-still-write-yourself) has the code. Retries and
fallback belong to a library built for them; see [Out of scope](#out-of-scope).

> That is the case against building this yourself on top of plain LangChain4j. If you are on
> Spring Boot or Quarkus, the comparison is a different one — read on.

---

## Should you use this?

Often the answer is no, and it is cheaper to find that out here than three days into the
project.

**If you are on Spring Boot or Quarkus, start with their LangChain4j starters.** They already
configure models from properties at startup, and for most applications that is the whole job.
Neither needs this library:

| | Spring Boot starter | Quarkus LangChain4j | modelrack4j |
|---|---|---|---|
| Models configured from properties at startup | ✅ | ✅ | ✅ |
| Several models, keyed by a name you choose | ❌ one namespace per provider, wired by bean name | ✅ `quarkus.langchain4j.openai.my-model.…` | ✅ |
| **Two** configurations of the **same** provider, from configuration alone | ❌ needs a hand-written `@Bean` | ✅ | ✅ |
| Configuration reloaded **without a restart** | ❌ | ❌ | ✅ |
| Requires a framework | Spring | Quarkus | ❌ plain Java |

So there are exactly two reasons to reach for this instead:

1. **You are not on one of those frameworks**, or you do not want your model configuration
   coupled to the one you are on. This is plain Java with no container, no annotations and no
   classpath scanning.
2. **You need configuration to change while the process runs.** Neither starter documents a
   way to do that, and it is the thing this library is built around — validated, atomic across
   every configured model at once, and with the previous configuration left running if the new
   one does not parse.

If neither applies, use the starter for your framework. It will be less code than this.

> Checked against the [Spring Boot](https://docs.langchain4j.dev/tutorials/spring-boot-integration/)
> and [Quarkus](https://docs.quarkiverse.io/quarkus-langchain4j/dev/models.html) documentation
> in August 2026, for LangChain4j 1.19.0. Both projects move quickly — if one of them has
> added reload since, this table is out of date and the comparison above is the part to
> distrust first.

---

## Quick start

### 1. Add the dependencies

Core knows no providers. Add core **plus** each provider module you actually configure —
each one registers itself through `ServiceLoader`. The module for `provider = x` is
`modelrack4j-provider-x`: `openai`, `anthropic`, `gemini`, `glm`, `mistral` or `ollama`.

```xml
<dependency>
  <groupId>io.github.maxtrezzi</groupId>
  <artifactId>modelrack4j-core</artifactId>
  <version>0.5.0</version>
</dependency>
<dependency>
  <groupId>io.github.maxtrezzi</groupId>
  <artifactId>modelrack4j-provider-anthropic</artifactId>
  <version>0.5.0</version>
</dependency>
<dependency>
  <groupId>io.github.maxtrezzi</groupId>
  <artifactId>modelrack4j-provider-openai</artifactId>
  <version>0.5.0</version>
</dependency>
```

Or import the BOM once and drop the versions:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.maxtrezzi</groupId>
      <artifactId>modelrack4j-bom</artifactId>
      <version>0.5.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

Requires **Java 17+**. Built against **LangChain4j 1.25.0**.

### 2. Write the configuration

`provider` and `model-name` are always required. `api-key` is required by the Anthropic,
Gemini, GLM and Mistral providers, and by OpenAI unless you point it at a server of your own;
Ollama does not accept one (see [Providers](#providers)). Everything else is optional, so the smallest file
that works is this:

```hocon
# llm.conf
llm.SL {
  provider   = anthropic
  api-key    = ${ANTHROPIC_API_KEY}
  model-name = "claude-sonnet-5"
}
```

A fuller one, with three names on two providers:

```hocon
# llm.conf
llm {
  SL {
    description = "short, cheap — the everyday answer, twenty turns of memory"
    provider    = anthropic
    api-key     = ${ANTHROPIC_API_KEY}
    model-name  = "claude-sonnet-5"
    memory { type = message-window, max-messages = 20 }
  }

  SH {
    description = "the same model, streamed for long answers"
    provider    = anthropic
    api-key     = ${ANTHROPIC_API_KEY}
    model-name  = "claude-sonnet-5"
    streaming   = true
  }

  CR {
    description = "the critic, and the only one that moderates"
    provider    = openai
    api-key     = ${OPENAI_API_KEY}
    model-name  = "gpt-5.1"
    temperature = 0.7
    moderation { enabled = true }
  }
}
```

Note `SL` and `SH`: **two names, one provider, one model, different parameters.** Registry
keys are configuration names, never provider names, which is what makes that work. Neither
sets `temperature`: `claude-sonnet-5`'s adaptive thinking controls its own sampling, and the
API rejects a non-default value with a 400. The `gpt-5.1` block above still accepts one, and
so does `claude-sonnet-4-6` — which is why the pair of examples in [Why](#why) uses that
model to show one temperature moving out of a builder call and into a file.

> **Use `${VAR}`, not `${?VAR}`, for secrets.** The mandatory form fails at load time when the
> variable is unset, and the message names the variable. The optional form leaves the key out
> instead: a provider that needs a key then refuses the block for a missing `api-key`, which
> does not tell you which variable you forgot.

### 3. Use it

```java
try (var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .watch(true)
        .build()) {

    var sl = registry.get("SL");
    String answer = sl.chatModel().chat("In one sentence: why merge before resolving?");

    registry.get("SH").streamingChatModel()
            .orElseThrow()
            .chat("Now at length.", handler);
}
```

`LlmBundle` is a record:

| Component | Type | Present when |
|---|---|---|
| `config()` | `LlmConfig` | always |
| `chatModel()` | `ChatModel` | always |
| `streamingChatModel()` | `Optional<StreamingChatModel>` | `streaming = true` |
| `moderationModel()` | `Optional<ModerationModel>` | `moderation.enabled = true` |
| `chatMemoryProvider()` | `Optional<ChatMemoryProvider>` | a `memory` block is configured |
| `customProperties()` | `T` | a handler is registered; `null` otherwise |
| `policyEffects()` | `List<PolicyEffect>` | always; empty when no [key rule](#key-rules) changed the block |

**The type parameter.** `LlmRegistry`, `LlmBundle` and `LlmSnapshot` all carry one, and it
holds whatever your handler makes of a block's [`custom-properties`](#values-of-your-own).
The examples so far register no handler, so there is nothing of yours to hand back: the `var`
above is an `LlmRegistry<Void>`, which is where `LlmRegistry.builder()` starts. Register one
and the same chain is typed to your own class:

```java
record SupportProps(@JsonProperty("prompt-id") String promptId,
                    @JsonProperty("max-retries") int maxRetries) { }

LlmRegistry<SupportProps> registry = LlmRegistry.builder()
        .configFiles(files)
        .customPropertiesHandler(config -> mapper.readValue(
                config.customPropertiesText(), SupportProps.class))
        .build();

SupportProps props = registry.get("SUPPORT").customProperties();
```

One call retypes the whole chain — the builder, the registry, its bundles
(`LlmBundle<SupportProps>`) and its snapshots (`LlmSnapshot<SupportProps>`). The
`@JsonProperty` names are needed because a configuration key is `prompt-id` while a record
component is `promptId`; without them Jackson refuses the block, and the library reports
*"llm.SUPPORT: the custom-properties handler rejected this configuration"* with Jackson's own
message as the cause. A mapper set to `PropertyNamingStrategies.KEBAB_CASE` does the same job
for a whole class. [Values of your own](#values-of-your-own) has the configuration block this
reads, and what a refusal does to a reload.

`var` carries the type without showing it, which is what the examples here use wherever no
handler is registered — the alternative reads `LlmRegistry<Void>`, which is more to type and
says less. A field or a method parameter has no `var`, so those write the name out: the
`Council` example below is `LlmRegistry<Void>` for that reason, not because a field is
special.

### Runnable examples

Eight, in [`modelrack4j-examples`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples).
Each one demonstrates a single claim from [Why](#why) rather than the library in general:

| Example | Shows | Cost |
|---|---|---|
| [`AtomicSnapshot`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/AtomicSnapshot.java) | A single save changes two models at once, while four threads keep reading both; reading through `snapshot()` never catches a mix of old and new, reading through two `get()` calls can, though a single run often catches none | **free, no API key** |
| [`DatabaseSource`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/DatabaseSource.java) | Configuration held in memory instead of a file, standing in for a database row, driven by the application: all four answers `reload()` can give, then the same rejected change through `store()`, which refuses it before the row is written | **free, no API key** |
| [`CustomProperties`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/CustomProperties.java) | Values the application owns, carried inside the block they belong to and checked by the application's own rules **inside** the reload: a good edit applied, one the rules reject leaving the whole previous configuration live, and the same change through `store()` refused before the layer is written | **free, no API key** |
| [`KeyRules`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/KeyRules.java) | Rules the application declares in code about what its files may set: `temperature` refused on `claude-sonnet-5*`, ignored on one block, `log-requests` forced off, a timeout and a memory given by default, all visible in `policyEffects()`; an edit that breaks a rule refused by the reload, with the file and line, and the previous configuration left live | **free, no API key** |
| [`LocalDevelopment`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/LocalDevelopment.java) | One production file on OpenAI, unchanged, and a development file above it that moves the same model to a local Ollama server and removes the key; then the production file alone, which on a machine without `OPENAI_API_KEY` is refused and says why | **free, no API key**; one request to your own Ollama server, if one is running |
| [`ProviderSwap`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/ProviderSwap.java) | The same call site answered by Anthropic, then by OpenAI, after a file edit | two requests |
| [`ConsoleChat`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/ConsoleChat.java) | An interactive menu of every configured model; edit the file while it runs and the menu changes; `/tools` answers through an `AiServices` proxy with a `@Tool` method, rebuilt on the current bundle each turn | a conversation; **free** with [`local-models.conf`](modelrack4j-examples/src/main/resources/local-models.conf) |
| [`ThreeModelCouncil`](modelrack4j-examples/src/main/java/io/github/maxtrezzi/modelrack4j/examples/ThreeModelCouncil.java) | Several models used together: every configured model answers the questions you type, no provider branch in the code | one request per model per question; **free** with `local-models.conf` |

**No key at all?** Start Ollama, pull a model (`ollama pull llama3.2`), and give ConsoleChat or
ThreeModelCouncil the file of local models. It has two blocks for the same server: one through
the Ollama provider, one through the OpenAI protocol, which is how any OpenAI-compatible server
is reached:

```bash
./run-chat.sh modelrack4j-examples/src/main/resources/local-models.conf
```

Set `OLLAMA_MODEL` to use a model you already have instead of `llama3.2`.

Start with `AtomicSnapshot` if you want to see the least obvious guarantee at no cost:

```bash
./run-atomic.sh
```

One script per example — `run-atomic.sh`, `run-database.sh`, `run-properties.sh`,
`run-rules.sh`, `run-local.sh`, `run-swap.sh`, `run-chat.sh`, `run-council.sh` — each with a `--help` that says
what it shows and what it costs. They install the project first if they have to, because `exec:java` resolves `modelrack4j-core`
from `~/.m2` rather than from the reactor. There are no `.bat` counterparts: on Windows,
run the command `--help` prints.

```bash
mvn install
mvn -q -pl modelrack4j-examples exec:java \
    -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.AtomicSnapshot
```

---

## ⚠️ Do not cache the bundle

**Ask the registry for the bundle at the point of use. Every time.**

```java
// ✅ correct — always the current bundle
class Council {
    private final LlmRegistry<Void> registry;

    String ask(String q) {
        return registry.get("SL").chatModel().chat(q);
    }
}

// ❌ wrong — frozen at construction, will never see a reload
class Council {
    private final ChatModel model;

    Council(LlmRegistry<Void> registry) {
        this.model = registry.get("SL").chatModel();   // captured once, forever
    }
}
```

This is the one mistake that silently disables hot reload. Nothing throws, nothing logs, the
reload genuinely happens — the caller is simply holding a bundle from a previous snapshot.
`registry.get(name)` is a read of a volatile field, one small wrapper object, and a map
lookup; it is cheap enough to call per request, and it is the API's primary path. Listeners
are secondary.

If you use a DI container, inject the **registry**, not a `ChatModel`.

**The same mistake with your own data:** if you keep state of your own indexed by configuration name —
a chat history, a cache, a session — remember that a `store()` fires no listener. The caller
made the change and is handed the result, so clean-up written only inside `onReload` runs for a
file edit and not for your own editor: the name disappears, its state does not, and reusing the
name later picks the old state back up. Call the same clean-up from both, driven by
`ReloadChange.removed()`. The reference has the shape, under
[The state you keep beside the registry](docs/manual/part-2-reference.md#the-state-you-keep-beside-the-registry).

---

## Configuration reference

Every named block lives under the `llm` root. Names are yours: `SL`, `CR`,
`summariser-eu`, anything.

| Key | Type | Default | Notes |
|---|---|---|---|
| `description` | string | *none* | a short human-readable note; see below |
| `provider` | string | *required* | must match a `ProviderFactory` on the classpath |
| `api-key` | string | *depends on the provider* | use `${VAR}`; see [Providers](#providers) |
| `base-url` | string | *the provider's own address* | the server to call; see [Providers](#providers) |
| `model-name` | string | *required* | the provider's own model identifier |
| `temperature` | number | *provider's own* | 0.0–2.0; omitted means "don't set it" |
| `timeout` | duration | `60s` | HOCON durations: `30s`, `2m` |
| `streaming` | boolean | `false` | builds a `StreamingChatModel` alongside |
| `log-requests` | boolean | `false` | **prompts, and therefore user data, into your logs** |
| `log-responses` | boolean | `false` | same caveat |
| `memory.type` | string | *no memory* | `message-window` or `token-window` |
| `memory.max-messages` | int | — | required by `message-window` |
| `memory.max-tokens` | int | — | required by `token-window` |
| `memory.allow-remote-token-counting` | boolean | `false` | see [Memory](#memory) |
| `moderation.enabled` | boolean | `false` | builds a `ModerationModel` |
| `custom-properties` | block | *empty* | values of your own, carried and never read; see below |

**`description` is for whoever did not write the file.** Names like `SL` and `CR` are
convenient to type and say nothing on their own, so a block can carry one line explaining
what it is for. Nothing in the library reads it — it is there for your own operators, your
own admin screens, and the console example's menu. Two rules worth knowing: a present but
**blank** description is rejected as a mistake, and a higher layer can clear a description
set in a lower layer with `description = null`, which removes the key outright.

Because it is part of `LlmConfig`, editing a description alone counts as a change and
rebuilds that one bundle on reload. That is deliberate — see
[ADR-0032](docs/adr/0032-description-is-part-of-the-config-record.md).

**Model names are strings, and nothing here validates them.** `model-name` is passed
straight to the provider's builder. LangChain4j ships model-name *enums*, but they are a
convenience rather than a whitelist, and being compiled at release time they lag the
providers — a model released after LangChain4j 1.25.0 works perfectly well through this
library. The examples above use `claude-sonnet-5`, which no enum in the pinned jar lists,
alongside `gpt-5.1`, which one does. The trade is that a typo surfaces as the provider's own
error on the first request rather than at load time.

Omitting a key is meaningful: no `temperature` means the provider's default, no `memory`
block means no `ChatMemoryProvider` is built at all, no `moderation` block means no
moderation model. The defaults above are the ones in
[`modelrack4j-reference.conf`](modelrack4j-core/src/main/resources/modelrack4j-reference.conf).

### Values of your own

A block may carry a few values that belong to that connection but that this library has no
business understanding — which prompt template, how many retries, when to escalate:

```hocon
llm.SUPPORT {
  provider = openai
  api-key = ${OPENAI_API_KEY}
  model-name = "gpt-6.1-terra"

  custom-properties { prompt-id = "support-v3", max-retries = 3 }
}
```

The library renders that block as JSON and hands you the text; it never reads inside it.

```java
String json = registry.get("SUPPORT").customPropertiesText();   // "{}" when there is none
```

Register a handler and it becomes an object of yours, checked *inside* the reload:

```java
LlmRegistry<SupportProps> registry = LlmRegistry.builder()
        .configFiles(List.of(base, local))
        .customPropertiesHandler(config -> mapper.readValue(
                config.customPropertiesText(), SupportProps.class))
        .build();

SupportProps props = registry.get("SUPPORT").customProperties();
```

`SupportProps` is the record from [step 3](#3-use-it), where the `@JsonProperty` names that
map `prompt-id` onto `promptId` are also explained.

**The handler runs for every configuration, not only the ones carrying the section.** A block
without `custom-properties` reaches it as `"{}"`, so the registry above gives a name like `SL`
a `SupportProps[promptId=null, maxRetries=0]` instead of skipping it. That is deliberate: a
rule such as *"an openai block must name a prompt id"* is broken by exactly the block that
leaves the section out, so skipping those would skip the rule. The handler is given the whole
`LlmConfig`, so one that should apply to some names only branches on `config.name()` or
`config.provider()`.

That is the reason to put them here rather than in a file of your own: **parsing is
validation**. A reload carrying a property your application cannot use is rejected whole, so it
can never leave a new prompt template beside an old model.

**A key the table above does not list is an error**, naming the layer and the line it came
from, so a misspelled `temperatur` is caught rather than silently ignored. Anything inside
`custom-properties` is yours, and is never checked.

### Key rules

Moving model settings into a file makes them easy to change, but some settings still belong to
the application because the wrong value breaks it or violates a rule it cannot relax: a model
that rejects a non-default `temperature` at the first request, a production requirement that
request logging stays off because prompts carry user data, or a block whose prompt design fixes
its sampling settings.

Declare those constraints in Java with a `KeyPolicy` and pass it to the builder:

```java
KeyPolicy policy = KeyPolicy.builder()
        .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
        .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
        .forBlock("SUPPORT", ConfigKey.TEMPERATURE, KeyRule.ignore())
        .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30)))
        .build();

var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .keyPolicy(policy)
        .build();
```

Each rule picks a scope (`forAll`, `forProvider`, `forBlock` or `forModel` with `*`), a key from
`ConfigKey`, and one of four actions:

- **`reject()`** — a block that sets the key fails to load, naming the key, the file and line,
  and the rule. On a reload or a `store()`, the bad text is refused and the previous
  configuration stays live.
- **`ignore()`** — the key is removed from the block, so the library's default or the provider's
  own value applies, and a `WARN` is logged.
- **`force(value)`** — the key always has that value, whatever the file writes. If the file
  wrote a different value, a `WARN` is logged — including on a reload where nothing live changed.
- **`defaultTo(value)`** — the application's value applies when the file does not set the key,
  ahead of the library's own defaults (such as `timeout = 60s`).

Rules live only in code — a configuration file cannot declare, change or remove them, which is
what protects the application from its file. They run on each block as the layers wrote it,
before the library's defaults are added, and forced and default values go through the same
validation as written ones.

**The order matters: for each key, the first rule that covers the block decides.** Put the
narrower rule before the wider one. A rule that can never apply, because an earlier rule on the
same key covers every block or has the same scope, is refused with an
`IllegalArgumentException` when you add it.

What the rules changed on each block is visible on the bundle through `bundle.policyEffects()`
(`IGNORED`, `FORCED` or `DEFAULTED`, without the value). Run `./run-rules.sh` to see all
four actions offline with no API key, and see
[Key rules](docs/manual/part-2-reference.md#key-rules) in the reference for every key, scope and
redaction rule.

### Layering

Files are listed **lowest precedence first**; the last one wins on conflict.

```java
LlmRegistry.builder()
        .configFiles(List.of(
                Path.of("/etc/myapp/defaults.conf"),   // baseline, in the image
                Path.of("/etc/myapp/prod.conf"),       // environment
                Path.of("./local.conf")))              // developer override
        .build();
```

```hocon
# defaults.conf — the key exists, but nothing can supply it here
llm {
  SL { provider = anthropic, model-name = "claude-sonnet-5", api-key = ${ANTHROPIC_API_KEY} }
}

# local.conf — a developer with no key, using a model on their own machine
llm {
  SL {
    provider   = ollama
    api-key    = null                       # Ollama takes no key; null removes it
    base-url   = "http://localhost:11434"
    model-name = "llama3.2"
  }
}
```

That works because all layers are **merged first and resolved exactly once**.
`${ANTHROPIC_API_KEY}` in the lower layer is never resolved, because the higher layer cleared
that key with `null` before resolution ran.

Substitutions also see the merged result, so a lower layer may refer to a key only a higher
layer defines.

### Layers that are not files

A layer can also be a row in a database or a value from a configuration service. Give the
registry `sources(...)` instead of `configFiles(...)`, and tell it when to re-read:

```java
ConfigSource row = new ConfigSource() {
    public String id()   { return "llm_config#42"; }   // a label for error messages
    public String text() { return jdbc.readConfigText(42); }
};

var registry = LlmRegistry.builder()
        .sources(List.of(ConfigSource.ofFile(basePath), row))
        .build();

jdbc.updateConfigText(42, newText);
registry.reload();   // nothing watches a database row, so you say when
```

Files and other sources mix in one list, in the same order. `reload()` returns what changed,
or nothing when the configuration turns out to be the same. `watch(true)` still works here:
it watches the layers that are files — `basePath` above — and leaves the row to you. See the
[reference](docs/manual/part-2-reference.md#configuration-that-is-not-a-file).

### Writing a layer back

The two lines above save first and validate second, so an invalid text is already in the row
when the reload rejects it, and the next start fails. `store` does it the other way round:

```java
registry.store(row, newText);   // validated, applied, and only then saved
```

Nothing is written and nothing changes if the text would not load; if saving itself fails,
the previous configuration comes back and the call throws. A store raises no reload event —
the caller already knows what changed, and is given it as the return value. The target has to
be a `WritableConfigSource`, which is the interface above plus a `write(String)` method;
`ConfigSource.ofWritableFile(path)` gives you one for a file, and `registry.writableSources()`
hands back the layers you may write, so code that receives only the registry can find the
target by itself. Where more than one writer is
possible, `storeIfUnchanged(layer, base, newText)`
refuses instead of erasing somebody else's change. See
[Storing a layer back](docs/manual/part-2-reference.md#storing-a-layer-back).

---

## Hot reload

```java
var registry = LlmRegistry.builder()
        .configFiles(files)
        .watch(true)                        // off by default
        .debounce(Duration.ofMillis(300))   // the default
        .build();

registry.onReload(change ->
        log.info("reloaded: updated={} added={} removed={}",
                change.updated(), change.added(), change.removed()));

registry.onReloadFailure(failure ->
        log.error("config rejected, previous snapshot still live", failure.cause()));
```

**What a reload guarantees:**

- **Ask for consistency when you need it.** `registry.get(name)` reads the live
  configuration on every call — that is what makes reload work, and it means **a reload can
  land between two consecutive calls**, so they return models built from two different
  generations of the configuration. Rare (measured at roughly two per million read pairs
  under a reload every few milliseconds, on an AMD Ryzen 7 7840HS running Temurin 25) but
  reproducible, and a correctness hazard wherever several models must agree. Where they must, take a snapshot:

  ```java
  var models = registry.snapshot();           // one read of the current generation
  var fast = models.get("SL");
  var deep = models.get("SH");                // guaranteed same generation as fast
  ```

  A snapshot never updates — take one per unit of work, not one at startup, or you have
  re-created the caching trap above. See
  [ADR-0038](docs/adr/0038-snapshot-gives-callers-the-atomicity-the-swap-already-has.md).

- **All or nothing, across the whole snapshot.** Every layer is re-parsed, re-validated and
  every changed bundle rebuilt in a staging area. If anything fails anywhere — a parse
  error, a validation failure, a provider builder throwing — *nothing* swaps, the previous
  snapshot stays live, and `onReloadFailure` fires once. A half-applied config never exists.
- **One callback per reload, never one per name.** Two callbacks would let an application
  observe a new `SL` beside an old `SH`, which is a correctness hazard for multi-model flows.
- **Unchanged blocks keep the same object.** The diff is record equality on the parsed
  config and on any key-rule effects, so editing `SL` rebuilds `SL` and hands back the identical
  `SH` instance.
- **A callback means something changed.** A save that resolves to an identical snapshot
  swaps nothing and notifies nobody. It is not a heartbeat.
- **A listener that throws cannot break reloading.** Exceptions are caught and logged; the
  next reload still runs.

**Names come and go.** A name removed from the configuration is removed from the registry,
and `get()` on it then throws `UnknownConfigurationException`. Superseded bundles are **not**
closed — in-flight requests may still be holding them.

`LlmRegistry` is `AutoCloseable`; closing it stops the (daemon) watcher thread. With
`watch(false)` — the default — no thread is started at all.

### Logging

Core logs through **`slf4j-api`** and ships no binding — add your own (Logback, `slf4j-simple`,
whatever you already use), or SLF4J prints its no-provider notice and everything below is
discarded.

These are logged on the thread that caused them — the watcher's, or the one that called
`reload()`:

- **A rejected reload**, at `WARN` from `io.github.maxtrezzi.modelrack4j.LlmRegistry`, with
  the cause. Your `onReloadFailure` listeners are told as well, and a rejection that came
  from your own `reload()` reaches you as an exception too — but it is logged whether or not
  either of those applies, which matters more than it sounds: a typo in a config file does
  not delay one reload, it makes *every* later edit to that file fail the same way, and when
  the watcher thread is the one that found it, the log is the only place it appears.
- **An `onReload` or `onReloadFailure` listener that threw**, at `ERROR`. The reload itself is
  unaffected. Nothing else reports this: the exception is caught so that one bad listener
  cannot stop the others.

A `store()` that is refused does neither: it logs no rejection and calls no listener. It throws,
and its caller has the exception.

The reference has [the full table](docs/manual/part-2-reference.md#logging), including what
[key rules](#key-rules) and writing a layer back log.

Successful reloads are not logged. If you want that, register `onReload` and log what it
gives you.

### What the watcher handles

| Case | Handled |
|---|---|
| In-place rewrite | ✅ |
| Editor writing temp-file-then-rename | ✅ arrives as `ENTRY_CREATE`; the `.tmp` events are discarded |
| A burst of events from one save | ✅ collapsed by the debounce |
| Kubernetes ConfigMap symlink swap | ✅ the symlink's own directory is watched, and no event in that swap is named after your config file |
| A watched directory deleted and recreated | ✅ re-registered, retried once a second |
| A watched directory renamed away and replaced, or a symbolic link on the way to it that is switched to another directory | ✅ noticed by a check that runs once a second |
| Your configured file is a symbolic link into **another** directory, and you edit the file it points at | ❌ no event reaches the watched directory: replace the link, or configure the real path |
| On Windows, a watched directory renamed away and replaced | ❌ Java gets no identifier for a directory there, so the replacement is not noticed |

### Latency

Measured on **one Linux machine** — AMD Ryzen 7 7840HS, ext4 on NVMe, Pop!_OS 24.04
(kernel 7.0.11), Temurin 25 — over inotify, write → event observed, 20 samples:

| min | median | max |
|---|---|---|
| 0.37 ms | **0.50 ms** | 0.63 ms |

One machine is not a benchmark. Read it as *the notification is push-based and costs well
under a millisecond here*, not as a number your hardware will repeat — a slower disk or a
loaded machine moves it, and nothing in the design depends on where it lands.

What you actually wait for is the debounce, so a save is live roughly 300 ms later by
default. Events for one logical write arrived within ~2.5 ms on the same machine, which is
the burst the 300 ms default is chosen to cover; lowering it below the time your writer takes
to finish produces reloads of half-written files, which are rejected as failures rather than
applied.

> **macOS is not measured.** The JDK's `WatchService` there is polling-based internally, so
> latency is expected to be substantially higher — on the order of seconds, not
> sub-millisecond. This project has no macOS machine, and rather than quote an unverified
> figure it says so openly: **if you run on macOS, measure it yourself.** Nothing about the
> design depends on the answer; only this paragraph does.

---

## Providers

Each provider is its own module. Core takes **no** provider artifact, ever, so an
application configuring only Anthropic never has OpenAI's dependencies on its classpath.

**Another service** — Kimi, DeepSeek, Groq, OpenRouter, Together, xAI — is often reached
through `openai` or `anthropic` with a `base-url`. The
[catalogue of providers and compatible services](docs/manual/providers.md) gives the address
and an example for each, and says whether a row was tested or only declared by the vendor.

| Module | `provider =` | Chat | Streaming | Moderation | Token estimation | `api-key` | `base-url` |
|---|---|---|---|---|---|---|---|
| `modelrack4j-provider-openai` | `openai` | ✅ | ✅ | ✅ | **local** | optional | optional |
| `modelrack4j-provider-anthropic` | `anthropic` | ✅ | ✅ | ❌ | remote | required | optional |
| `modelrack4j-provider-gemini` | `gemini` | ✅ | ✅ | ❌ | remote | required | optional |
| `modelrack4j-provider-glm` | `glm` | ✅ | ✅ | ❌ | none | required | optional |
| `modelrack4j-provider-ollama` | `ollama` | ✅ | ✅ | ❌ | none | **not allowed** | required |
| `modelrack4j-provider-mistral` | `mistral` | ✅ | ✅ | ✅ | none | required | optional |

Read out of the LangChain4j 1.25.0 artifacts, not from documentation. Gemini is the stable
`langchain4j-google-ai-gemini` module; GLM comes from `langchain4j-community-zhipu-ai`,
which is released on the community cycle, separately from the stable modules. Ollama and
Mistral are the stable `langchain4j-ollama` and `langchain4j-mistral-ai` modules.

Capabilities are enforced at load time. `moderation { enabled = true }` on Anthropic,
Gemini, GLM or Ollama is a configuration error naming the block, not an empty `Optional` you
discover at runtime. The same is true of the last two columns: a block that leaves out a
required `api-key` is refused when it loads.

**`base-url` changes which server a block calls.** Without it, each provider calls the
vendor's own address. With it, every model the block builds calls that address instead —
the chat model, the streaming model, and also the moderation model and a remote token
counter, so a block behind a proxy sends nothing to the vendor directly.

### Local models and OpenAI-compatible servers

There are two ways to reach a model on your own machine or network, and neither needs a key:

| Your server | `provider` | `base-url` | `api-key` |
|---|---|---|---|
| Ollama | `ollama` | `http://localhost:11434` | not allowed |
| Anything that speaks the OpenAI protocol — LocalAI, llama.cpp's server, vLLM, LM Studio, and Ollama too | `openai` | its OpenAI-compatible address, for Ollama `http://localhost:11434/v1` | leave it out, unless the server checks one |

```hocon
llm {
  LOCAL      { provider = ollama, base-url = "http://localhost:11434",    model-name = "llama3.2" }
  OPENAI-API { provider = openai, base-url = "http://localhost:11434/v1", model-name = "llama3.2" }
}
```

**For Ollama, prefer `provider = ollama`.** Both work, but the Ollama provider knows what Ollama
cannot do: moderation and `token-window` memory are refused when the file loads, and the
message says why. Through `provider = openai` the block keeps OpenAI's options. Moderation is
then built, and fails on the first request if the server has no moderation endpoint;
`token-window` is refused too, but by a message about OpenAI's tokenizers, which do not know a
model called `llama3.2`. For every other server, `provider = openai` is the way, because the
OpenAI client sends a key only when it has one.

An `openai` block with neither `api-key` nor `base-url` is refused, because without an address
it calls `api.openai.com`, which needs a key. The shipped
[`local-models.conf`](modelrack4j-examples/src/main/resources/local-models.conf) has both
blocks above, ready for `./run-chat.sh`.

### Notes

Three provider notes worth knowing before you hit them:

- **Moderation blocks nothing on the `AiServices` streaming path.** With `streaming = true`,
  `moderation.enabled = true` and an AiService method marked `@Moderate`, LangChain4j 1.25.0
  sends the user's text to the moderation model and then ignores the answer, so a flagged
  message is still answered. This library only builds the objects, so it cannot change that, and
  LangChain4j closed the report as *not planned*
  ([#2779](https://github.com/langchain4j/langchain4j/issues/2779)). To moderate a streamed
  chat, call `bundle.moderationModel()` yourself before you send the message, as `ConsoleChat`
  does.
- **GLM has no whole-call timeout.** Its client's `callTimeout` and `writeTimeout` are
  deprecated and marked for removal upstream, so the schema's single `timeout` is applied to
  connect and read only.
- **Swapping a provider in config does not swap your error handling.** What a *failing* call
  throws is the provider's, not this library's, and the types differ: an out-of-credit account
  is `RateLimitException` on OpenAI and `ZhipuAiException` on GLM — the same condition, two
  types. Catch `dev.langchain4j.exception.LangChain4jException` for an error the server
  answers with, which survives a swap; anything finer is provider-specific. A server that
  cannot be reached is different: OpenAI and Ollama then throw a plain `RuntimeException`
  caused by `java.net.ConnectException`, so catch that too — with a local server that is not
  running, it is the first error you meet. The guarantee covers construction, not invocation
  ([ADR-0033](docs/adr/0033-provider-exceptions-pass-through-untranslated.md)).

### Adding a provider

Implement `io.github.maxtrezzi.modelrack4j.spi.ProviderFactory` and register it in
`META-INF/services/io.github.maxtrezzi.modelrack4j.spi.ProviderFactory`. The one method that
is not obvious is `tokenEstimation()`: it reports `ABSENT`, `LOCAL` or `REMOTE`, not a
boolean, because availability is not what varies — cost is. `apiKeyRequirement()` and
`baseUrlRequirement()` say whether a block may set each key and whether it must:
`FORBIDDEN`, `OPTIONAL` or `MANDATORY`. Neither has a default, so you decide both. Each model
has two `create` methods, and the registry calls the one that also takes a `ModelContext`:
build the model there, and pass the listeners it carries to the model's builder. The
reference shows [the whole interface](docs/manual/part-2-reference.md#adding-a-provider).

---

## Memory

`message-window` counts messages and works everywhere.

`token-window` calls the provider's `TokenCountEstimator` on eviction, and what that costs
depends entirely on the provider:

| The provider counts | Behaviour |
|---|---|
| **locally** (OpenAI) | built, with no extra configuration |
| **remotely** (Anthropic, Gemini) | **rejected unless you opt in** with `allow-remote-token-counting = true` |
| **not at all** (GLM, Ollama, Mistral) | rejected outright; the opt-in flag does not apply |

The middle row is the point. On a remote counter, ordinary conversation turns make a billed,
rate-limited, network-dependent HTTP call inside what the application reasonably assumes is
in-memory bookkeeping. That is a decision, so it is opted into explicitly, and the rejection
message names the flag that permits it. On a local counter the flag has no effect rather
than being an error — one config layer commonly spans several providers.

---

## Listeners on the models

The registry builds every model, and builds it again on a reload, so a LangChain4j
`ChatModelListener` — for logging, for metrics, or one of LangChain4j's observability
modules — is registered on the builder rather than on a model:

```java
var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .chatModelListeners(config -> List.of(new RequestLogger(config.name())))  // your class
        .build();
```

The function is called for each bundle the registry builds, and gets that configuration. A
listener is not told which configuration it observes, so pass it the name if it needs one;
otherwise return the same listener for every configuration. The chat listeners go to the
chat model and to the streaming chat model. `moderationModelListeners(...)` does the same for
the moderation model.

Listeners are not part of the configuration, so they never make a block look changed. A
listener that throws does not fail the call, because LangChain4j catches what it throws, and
no listener is called while the registry builds or reloads. See
[Listeners on the models](docs/manual/part-2-reference.md#listeners-on-the-models) in the
reference for the details.

---

## What you still write yourself

The library builds models from a file. It does not build the code that uses them, and it does
not sit between the two. `@Tool` methods, RAG retrievers and guardrails are all registered on
an `AiServices`, and an `AiServices` is built from a `ChatModel`. That is what a bundle holds,
together with the `StreamingChatModel`, the `ModerationModel` and the `ChatMemoryProvider` an
AiService can also take:

```java
interface Assistant {                 // your interface, and ClockTool is your class
    String ask(String question);      // with a @Tool method on it
}

Assistant assistant = AiServices.builder(Assistant.class)
        .chatModel(registry.get("SL").chatModel())      // the model the file configured
        .tools(new ClockTool())
        .build();

String answer = assistant.ask(question);
```

Build the AiService where you use it, for the same reason you ask for the bundle there: one
built at start-up holds the model from that moment and never sees a reload. Building one is
cheap — it is a proxy over the objects you pass in.

`ConsoleChat` runs this. Type `/tools` during a chat, ask it for the time, and the answer
arrives through an AiService whose `@Tool` method was called on the way.

Two things to know about this path. RAG needs one object the library does not configure — an
`EmbeddingModel`, which is not in v1: build it yourself and pass it to your retriever, while
the chat model still comes from the bundle. And on the `AiServices` streaming path LangChain4j
ignores what the moderation model answers — see [Notes](#notes).

---

## Out of scope

Deliberately, permanently:

- **Configuring `AiServices`, `@Tool` methods, RAG retrievers or guardrails from a file.**
  Code-shaped, not config-shaped, so no file describes them. Using them is a different
  question and the answer is yes — see
  [What you still write yourself](#what-you-still-write-yourself).
- **Provider pools, fallback, retry, circuit breaking.** Resilience4j owns that.
- **Generic reloadable configuration.** Apache Commons Configuration owns that; the scope
  here is LangChain4j objects specifically.
- **`EmbeddingModel`** — not in v1.
- **A `ReloadableChatModel` hot-swap wrapper** — designed for, deferred to v2. Hot *reload*
  is here today; only the convenience wrapper that hides `registry.get()` is deferred.

---

## Building from source

```bash
mvn clean install                        # full build, installs the current version to ~/.m2
mvn -pl modelrack4j-core -am test        # core and its dependencies
mvn -Pintegration verify                 # provider tests against real APIs, keys from env
```

The default build is **offline and needs no API keys** — that is enforced by a CI job that
runs with the credential environment scrubbed. Integration tests are doubly guarded: they
only run under `-Pintegration`, and each one skips itself when its own key is absent, so
running the profile with one provider configured skips the rest instead of failing. They
cost real money. The keys they look for are `OPENAI_API_KEY`, `ANTHROPIC_API_KEY`,
`GEMINI_API_KEY`, `ZHIPU_API_KEY` and `MISTRAL_API_KEY`.

CI runs JDK 17 (the floor), 21 and 25.

---

## Documentation

- **[`docs/manual/`](docs/manual/README.md)** — the manual: a tutorial built on the runnable
  examples, then a reference for the schema, the API, reload semantics and troubleshooting.
- **[Javadoc](https://javadoc.io/doc/io.github.maxtrezzi/modelrack4j-core)** — of the published
  releases, on javadoc.io.
- **[`docs/adr/`](docs/adr/README.md)** — why the library is shaped this way. Every design
  constraint above has an ADR behind it with the alternatives that were rejected.
- **[`docs/tasks/`](docs/tasks/README.md)** — what is done and what is next.
- **[CHANGELOG.md](CHANGELOG.md)** — Keep a Changelog, SemVer, 0.x until the API settles.
- **[SECURITY.md](SECURITY.md)** — how to report a vulnerability.

## License

[Apache License 2.0](LICENSE), with a [`NOTICE`](NOTICE) file. Both are copied into
`META-INF/` of every published jar, so they reach you whether you clone the repository or
just take the artifact.

If you redistribute this library or a derivative of it, §4(d) of the License asks you to
carry the `NOTICE`'s attribution along. It is four lines, and that is deliberate — see
[ADR-0035](docs/adr/0035-ship-a-notice-file-for-attribution.md).

LangChain4j is a separate project under its own license; this library depends on it and is
not part of it.
