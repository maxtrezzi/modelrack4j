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
other server that speaks the **OpenAI protocol** — llama.cpp's server, LocalAI, Xinference, vLLM,
LM Studio — is reached through `provider = openai` and a `base-url`, with no key unless the server
asks for one. See [Providers](#providers).

That is the whole idea. A block can also carry [values of your own](#values-of-your-own), and
**your code can put [rules on what the files may set](#key-rules) whenever there is a
configuration value you do not want changed from a file**. [Quick start](#quick-start) has the
dependencies and a first file, and [Configuration](#configuration) has every key.

> **Unofficial and independent.** modelrack4j is not affiliated with, endorsed by, or part
> of the LangChain4j project. It depends on LangChain4j; it does not speak for it. That is
> also why no artifact here uses the `langchain4j-` prefix.

📖 **[The manual](docs/manual/README.md)** — a [tutorial](docs/manual/part-1-tutorial.md) that
starts from nothing, and a [reference](docs/manual/part-2-reference.md) for everything else.

**Status: `0.6.0`, on Maven Central.** The API is 0.x and may still
change in a minor release; see [CHANGELOG.md](CHANGELOG.md).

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
  <version>0.6.0</version>
</dependency>
<dependency>
  <groupId>io.github.maxtrezzi</groupId>
  <artifactId>modelrack4j-provider-anthropic</artifactId>
  <version>0.6.0</version>
</dependency>
<dependency>
  <groupId>io.github.maxtrezzi</groupId>
  <artifactId>modelrack4j-provider-openai</artifactId>
  <version>0.6.0</version>
</dependency>
```

Or import the BOM once and drop the versions:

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

`T` is the type of [your own values](#values-of-your-own). Without them it is `Void`, so the
`var` above is an `LlmRegistry<Void>`.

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

## Configuration

Every block lives under the `llm` root, and its name is yours: `SL`, `CR`, `summariser-eu`,
anything. This one has every key a block can have, except the two for
[`token-window` memory](#memory):

```hocon
# llm.conf
llm.SL {
  description   = "the everyday answer"            # for people: the library never reads it
  provider      = anthropic                        # required
  model-name    = "claude-sonnet-4-6"              # required, and sent to the provider as it is
  api-key       = ${ANTHROPIC_API_KEY}             # required by most providers
  base-url      = "https://gateway.example.com/v1" # call this server, not the vendor's own
  temperature   = 0.2                              # without it, the provider's own default
  timeout       = 60s                              # the default
  streaming     = true                             # adds a StreamingChatModel
  memory        { type = message-window, max-messages = 20 }  # adds a ChatMemoryProvider
  moderation    { enabled = false }                # true adds a ModerationModel, if there is one
  log-requests  = false                            # true writes your users' text in the logs
  log-responses = false                            # the same
  custom-properties { prompt-id = "support-v3" }   # values of your own
}
```

**A misspelled key is an error, and the message says where it is:**

```
llm.SL has a key this library does not know:
  temperatur (/etc/myapp/llm.conf: 6)
Check the spelling. Values your own application reads belong in the block's custom-properties
section, which this library carries without reading.
```

The reference has the type, the default and the limits of [every key](docs/manual/part-2-reference.md#every-key).

### Layers

Give the registry several files, and the last one wins. So one file goes to production, and a
developer keeps a small one that changes only what is different on their machine:

```java
var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf"), Path.of("local.conf")))
        .build();
```

```hocon
# local.conf — the same SL, on a model of your own machine. null removes the key.
llm.SL { provider = ollama, base-url = "http://localhost:11434", api-key = null, model-name = "llama3.2" }
```

All the files are merged before any `${VAR}` is read, so the `${ANTHROPIC_API_KEY}` that `SL` has in
production is never asked for here. See [Layering](docs/manual/part-2-reference.md#layering).

**A layer does not have to be a file.** It can be [a database row or a value from a configuration
service](docs/manual/part-2-reference.md#configuration-that-is-not-a-file), and your application can
write one back:

```java
registry.store(row, newText);   // checked first, then applied, and only then saved
```

If the new text would not load, nothing is saved and nothing changes. See
[Storing a layer back](docs/manual/part-2-reference.md#storing-a-layer-back).

### Values of your own

Some values belong to a model but mean nothing to this library: which prompt to use, how many times
to retry. Keep them in the same block, and get them back as an object of yours:

```hocon
llm.SUPPORT {
  provider   = openai
  api-key    = ${OPENAI_API_KEY}
  model-name = "gpt-6.1-terra"
  custom-properties { prompt-id = "support-v3", max-retries = 3 }
}
```

```java
record SupportProps(@JsonProperty("prompt-id") String promptId,
                    @JsonProperty("max-retries") int maxRetries) { }

LlmRegistry<SupportProps> registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .customPropertiesHandler(config -> mapper.readValue(      // your Jackson mapper, or any parser
                config.customPropertiesText(), SupportProps.class))
        .build();

int retries = registry.get("SUPPORT").customProperties().maxRetries();
```

**Your code runs inside the reload.** If it refuses a value, the whole reload is refused, so a new
prompt never runs beside an old model. See
[Values of your own](docs/manual/part-2-reference.md#values-of-your-own).

### Key rules

A file is easy to change, and some values must not change: a model may refuse any `temperature`, and
request logging may be forbidden in production because prompts carry user data. Say so in Java:

```java
KeyPolicy policy = KeyPolicy.builder()
        .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
        .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
        .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30)))
        .build();

var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .keyPolicy(policy)
        .build();
```

A rule can `reject`, `ignore`, `force` or give a default to a key, for one block, some models, one
provider or everything. No file can change a rule. `./run-rules.sh` shows all four with no API key,
and the reference has [the details](docs/manual/part-2-reference.md#key-rules).

### Memory

`message-window` keeps the last messages and works with every provider. `token-window` keeps the last
tokens, so the provider has to count them. OpenAI counts on your machine. Anthropic and Gemini count
with a **billed call over the network**, so the block is refused until you write
`allow-remote-token-counting = true`. The others cannot count, and the block is refused. See
[Memory](docs/manual/part-2-reference.md#memory).

---

## Hot reload

```java
var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .watch(true)                        // off by default
        .build();

registry.onReload(change ->                 // optional: get() already returns the new models
        log.info("updated={} added={} removed={}",
                change.updated(), change.added(), change.removed()));
```

Save the file, and after a short wait `get()` returns the new models. The wait is 300 ms unless you
change it, so that a file is not read half-written. What you can rely on:

- **All or nothing.** The new configuration is read, checked and built before anything changes. If
  one block is wrong, every block stays as it was, and the reason is in your log and in
  `onReloadFailure`.
- **Only what changed is rebuilt.** Edit `SL`, and `SH` is still the same object.
- **It works with the ways files really change**: an editor that writes a copy and renames it, a
  Kubernetes ConfigMap, a directory that is replaced. The reference lists
  [what is noticed, and the two cases that are not](docs/manual/part-2-reference.md#the-watcher).
- **Several models can agree.** A reload can happen between two calls to `get()`. When two models
  must come from the same version of the file, take a snapshot, one for each piece of work:

  ```java
  var models = registry.snapshot();
  var fast = models.get("SL");
  var deep = models.get("SH");                // the same version as fast, always
  ```

A name that you remove from the file is removed from the registry, and `get()` on it then throws
`UnknownConfigurationException`. The messages go to SLF4J, so add a binding such as Logback to see them.
The reference has [every guarantee](docs/manual/part-2-reference.md#reload-semantics),
[the latency](docs/manual/part-2-reference.md#latency) and
[the log messages](docs/manual/part-2-reference.md#logging).

---

## Providers

One module each, so an application that uses only Anthropic never has OpenAI's dependencies. All six
have chat and streaming:

| `provider =` | Moderation | Token counting | `api-key` | `base-url` |
|---|---|---|---|---|
| `openai` | ✅ | on your machine | required without `base-url` | optional |
| `anthropic` | ❌ | a billed call | required | optional |
| `gemini` | ❌ | a billed call | required | optional |
| `glm` | ❌ | ❌ | required | optional |
| `mistral` | ✅ | ❌ | required | optional |
| `ollama` | ❌ | ❌ | **not allowed** | required |

A block that asks for something its provider does not have is refused when the file loads, and the
message says why.

**Kimi, DeepSeek, Groq, OpenRouter, Together, xAI and others** work through `openai` or `anthropic`
with a `base-url`. The [catalogue](docs/manual/providers.md) has the address and an example for each,
and says whether we tested it or the vendor declares it.

### Local models and OpenAI-compatible servers

No key, no cost:

```hocon
llm {
  LOCAL  { provider = ollama, base-url = "http://localhost:11434",   model-name = "llama3.2" }
  SERVER { provider = openai, base-url = "http://localhost:8080/v1", model-name = "my-model" }
}
```

Use `ollama` for Ollama, and `openai` for any other server that speaks the OpenAI protocol:
llama.cpp's server, LocalAI, Xinference, vLLM, LM Studio. See
[Local models](docs/manual/part-2-reference.md#local-models-and-openai-compatible-servers-base-url).

### Two things to know

- **A failed call throws the provider's own exception**, not ours. `LangChain4jException` covers the
  errors a server answers with, whichever provider you choose. A server that cannot be reached is
  different: see [Exceptions](docs/manual/part-2-reference.md#exceptions).
- **LangChain4j does not stop a flagged message on the `AiServices` streaming path.** If you stream
  and moderate, [ask the moderation model yourself](docs/manual/part-2-reference.md#providers) first.

You can also [add a provider of your own](docs/manual/part-2-reference.md#adding-a-provider): one
class, and one line that registers it.

### Listeners on the models

The registry builds the models, so it also attaches your LangChain4j listeners, for logging or
metrics, and attaches them again after a reload:

```java
.chatModelListeners(config -> List.of(new RequestLogger(config.name())))   // your class
```

See [Listeners on the models](docs/manual/part-2-reference.md#listeners-on-the-models).

---

## Testing your application

Your tests do not need a key or a network. Check the file you ship, replace the provider with a fake
one, or test a reload: [Testing your application](docs/manual/testing.md) has the code to copy.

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
ignores what the moderation model answers — see [Two things to know](#two-things-to-know).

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

- **[`docs/manual/`](docs/manual/README.md)** — the manual:
  - a [tutorial](docs/manual/part-1-tutorial.md) built on the runnable examples;
  - a [reference](docs/manual/part-2-reference.md) for the schema, the API, reload semantics and
    troubleshooting;
  - the [catalogue of providers](docs/manual/providers.md) and compatible services;
  - a page on [testing your application](docs/manual/testing.md).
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
