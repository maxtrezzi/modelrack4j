# Part 1 — Tutorial

**What this is for.** Your application's models — which provider, which model, what
temperature, how much memory — are normally decided in Java, which means changing any of them
is a recompile and a redeploy. modelrack4j moves those decisions into configuration files that
can be edited while the application runs, and validates them against what each provider can
actually do. The argument for that — and the cases where you should reach for your framework's
LangChain4j starter instead — is in the README's [Why](../../README.md#why). This page assumes
you are past it and want the thing working.

Forty minutes, start to finish. You will end with a console application talking to a real
model, a configuration file you can edit **while it runs**, and a clear idea of what the
library refuses to do and why.

Every command and every output block on this page was run before it was written down. Where
the output depends on a model's answer, it says so instead of inventing one.

> **Most of it is free, and the free part comes first.** Six of the ten steps — 1, 2, 6, 7, 8
> and 10 — send no request at all: building, writing configuration, watching validation
> refuse a block a provider cannot serve, watching a broken file get rejected, layering, and
> setting the library up in your own project are all offline. Only steps 3, 4, 5 and 9 talk
> to a provider — roughly a dozen short prompts if you follow the page literally, of which
> step 9 sends three, one per model.
>
> **Every step needs one API key to be *set*, because substitution is mandatory** — an unset
> variable fails at load, by design. Only those four steps need it to be valid and funded.
> Steps 1 to 8 take one key from any supported provider; step 9 needs two.
>
> **No key? Use a model on your own machine.** With Ollama, or any server that speaks the
> OpenAI protocol, every step works with no key and no cost — see
> [Before you start](#a-model-on-your-own-machine-instead).

**Contents**

| | | |
|---|---|---|
| [Before you start](#before-you-start) | what you need | |
| [1. Build and install](#1-build-and-install) | why `install` and not `package` | offline |
| [2. Your first configuration](#2-your-first-configuration) | one block, one model | offline |
| [3. Talk to it](#3-talk-to-it) | the menu, `/menu`, `/exit` | **sends requests** |
| [4. Add a model while it is running](#4-add-a-model-while-it-is-running) | the point of the library | **sends requests** |
| [5. Memory and streaming](#5-memory-and-streaming) | two optional parts of a bundle | **sends requests** |
| [6. What it refuses to build](#6-what-it-refuses-to-build) | four deliberate failures | offline |
| [7. Break the file on purpose](#7-break-the-file-on-purpose) | what a rejected reload does | offline |
| [8. Layering](#8-layering) | defaults, environment, local override | offline |
| [9. Three models at once](#9-three-models-at-once) | the council | **sends requests** |
| [10. In your own project](#10-in-your-own-project) | the dependency and ten lines of Java | offline |
| [Values of your own](#values-of-your-own) | a few application values inside the block | offline |
| [Key rules](#key-rules) | constrain what a file may set, in code | offline |
| [If your configuration is not in a file](#if-your-configuration-is-not-in-a-file) | a layer from a database, and `reload()` | offline |

---

## Before you start

| You need | Check with |
|---|---|
| JDK 17 or newer | `java -version` |
| Maven 3.8.7 or newer | `mvn -version` |
| One provider API key | see below |

Export whichever key you have. The tutorial's examples use Anthropic and OpenAI:

```bash
export ANTHROPIC_API_KEY=sk-ant-...
export OPENAI_API_KEY=sk-...
```

Gemini uses `GEMINI_API_KEY`, GLM uses `ZHIPU_API_KEY` and Mistral uses `MISTRAL_API_KEY`.
Any one of these five keys is enough for steps 1 to 8 — swap the `provider` and `model-name` in
the configuration for the ones from [Part 2](part-2-reference.md#providers).

### A model on your own machine instead

You can follow the whole tutorial with no key and no cost, using a model that runs on your
machine. Install [Ollama](https://ollama.com), start it, and pull a model:

```bash
ollama pull llama3.2
```

Then, wherever a block on this page sets `provider`, `api-key` and `model-name`, write one of
these instead:

```hocon
    # Ollama's own provider: no key is allowed, and the address is required
    provider    = ollama
    base-url    = "http://localhost:11434"
    model-name  = "llama3.2"
```

```hocon
    # any server that speaks the OpenAI protocol: Ollama, LocalAI, llama.cpp, vLLM, LM Studio
    provider    = openai
    base-url    = "http://localhost:11434/v1"
    model-name  = "llama3.2"
```

The second form is the one to use for a server that is not Ollama: change `base-url` to its
address. No key is needed for either. Three differences from the page as written: the answers
come from a smaller model and take longer, so add `timeout = 120s`; step 5's `message-window`
memory works, but `token-window` does not, because Ollama has no token counter; and step 6
refuses moderation on Ollama, as it does on Anthropic. The outputs printed on this page came
from Anthropic and OpenAI.

---

## 1. Build and install

```bash
git clone https://github.com/maxtrezzi/modelrack4j.git
cd modelrack4j
mvn install
```

Roughly a minute. It runs the full test suite, which needs no keys and no network access to
any provider.

> **`install`, not `package`.** The examples run through `exec:java`, which resolves
> `modelrack4j-core` from your local repository rather than from the build you just ran. With
> only `package`, you get a stale jar or none at all — and if the version in `~/.m2` is from
> an older checkout, the failure is a `NoSuchMethodError` at startup rather than anything that
> mentions installing. Re-run `mvn install` after pulling changes.

---

## 2. Your first configuration

Make a directory to work in — anywhere, it does not have to be inside the checkout — and
write one file:

```bash
mkdir -p ~/modelrack4j-tutorial
```

```hocon
# ~/modelrack4j-tutorial/llm.conf
llm {
  SL {
    description = "my first model"
    provider    = anthropic
    api-key     = ${ANTHROPIC_API_KEY}
    model-name  = "claude-sonnet-5"
  }
}
```

Four things to notice, because they are the whole schema in four points:

- **`llm` is the root.** Everything the library reads lives under it.
- **`SL` is a name you invented.** It is how your code will ask for this model. Short names
  are normal — they get typed on every lookup.
- **`${ANTHROPIC_API_KEY}` is mandatory substitution.** If the variable is unset, loading
  fails immediately and names the variable. Do not use `${?ANTHROPIC_API_KEY}`: the optional
  form leaves the key out when the variable is unset, and the block is then refused for a
  missing `api-key`, which does not say which variable you forgot.
- **`description` is for humans.** Nothing in the library reads it. It shows up in the menu
  you are about to see.

Everything else has a default. You did not set a timeout, a temperature, streaming, memory or
moderation, and the configuration is complete.

---

## 3. Talk to it

From inside the checkout:

```bash
mvn -q -pl modelrack4j-examples exec:java \
    -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.ConsoleChat \
    -Dexec.args=$HOME/modelrack4j-tutorial/llm.conf
```

```
modelrack4j console
watching [/home/you/modelrack4j-tutorial/llm.conf] — edit and save while this runs.

configured models
  1  SL           anthropic / claude-sonnet-5
         my first model
choose 1-1 by number or name, or /exit:
```

Type `1`, then ask it something:

```
chatting with SL — my first model (no memory configured: each turn is independent)
/menu for the menu, /tools to answer through an AiService with a tool, /exit to quit.

you> what is a HOCON substitution?
SL> <the model's answer>
```

`/menu` goes back to the list. `/exit` leaves.

That parenthesis — *no memory configured: each turn is independent* — is not a limitation of
the example. It is your configuration file being reported back to you: you did not ask for
memory, so no memory was built, so each question stands alone. Step 5 changes that.

**Leave the application running for the next step.**

---

## 4. Add a model while it is running

In another terminal, append a second block to the same file:

```hocon
llm.SH {
  description = "the same model, streamed, for long answers"
  provider    = anthropic
  api-key     = ${ANTHROPIC_API_KEY}
  model-name  = "claude-sonnet-5"
  streaming   = true
}
```

Save it, and watch the terminal you left running:

```
you>
  [config reloaded: updated=[] added=[SH] removed=[]]
```

Type `/menu`:

```
configured models
  1  SH           anthropic / claude-sonnet-5  streaming
         the same model, streamed, for long answers
  2  SL           anthropic / claude-sonnet-5
         my first model
choose 1-2 by number or name, or /exit:
```

**No restart.** The new model is there, and `SL` — which you did not touch — is not merely
still working, it is the *same object it was before the reload*. Only what changed was
rebuilt.

Try the other direction too: delete the `SH` block while you are chatting with it. You get
`removed=[SH]` and the console drops you back to the menu, because the name it was using no
longer exists.

**The same edit changes the provider.** If you have a key for a second provider, change three
lines of `SL` — `provider`, `api-key` and `model-name` — and save:

```hocon
    provider    = openai
    api-key     = ${OPENAI_API_KEY}
    model-name  = "gpt-5.1"
```

Your next question goes to a different company, through the same code, with no restart.
Nothing in `ConsoleChat` names a provider or branches on one. `ProviderSwap` does exactly this
unattended, asking the same question before and after the edit, if you would rather watch it
than type it.

This is the feature the rest of the library exists to make safe. Part 2 explains
[what a reload guarantees](part-2-reference.md#reload-semantics) — the short version is that
either all of it applies or none of it does.

> **Want to see the "all of it" part?** `AtomicSnapshot` changes two models in one save while
> four threads read both as fast as they can, and reports how many times they caught a mixed
> pair. It reads configuration only, so it needs no key and costs nothing:
> `mvn -q -pl modelrack4j-examples exec:java -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.AtomicSnapshot`

---

## 5. Memory and streaming

Three of the four parts of a bundle are optional and driven entirely by configuration:
streaming, memory and moderation. This step adds the first two. Only OpenAI and Mistral can
moderate — step 6 shows what happens if you ask another provider for it. Edit `SL` to give it
memory:

```hocon
  SL {
    description = "short and cheap — the everyday answer"
    provider    = anthropic
    api-key     = ${ANTHROPIC_API_KEY}
    model-name  = "claude-sonnet-5"
    memory { type = message-window, max-messages = 20 }
  }
```

```
configured models
  1  SH           anthropic / claude-sonnet-5  streaming
         the same model, streamed, for long answers
  2  SL           anthropic / claude-sonnet-5  message-window
         short and cheap — the everyday answer
```

Chat with `SL` now and the parenthesis is gone: tell it your name, ask what it is two
questions later, and it knows. Chat with `SH` and the answer arrives a word at a time,
because that block asked for `streaming = true`.

Nothing in the example special-cases either model. It asks the bundle what it has:

```java
if (bundle.streamingChatModel().isPresent()) { ... } else { ... }
```

The configuration decides; the code adapts. That is the shape the library is for.

---

## 6. What it refuses to build

Four configurations that fail, on purpose. Each one fails **when the file loads**, not on
the first request — which is the entire point of validating against what the provider can
actually do.

**Moderation on a provider that has none:**

```hocon
llm.SL { provider = anthropic, api-key = ${ANTHROPIC_API_KEY}
         model-name = "claude-sonnet-5"
         moderation { enabled = true } }
```

```
ConfigValidationException: llm.SL sets moderation.enabled = true, but provider 'anthropic'
ships no moderation model. Remove the moderation block, or route moderation through a
configuration on a provider that has one, such as openai or mistral.
```

Of the six providers, only OpenAI and Mistral ship a `ModerationModel`. That is a fact about
the LangChain4j artifacts, checked by reading them.

**Token-window memory on a provider that counts remotely:**

```hocon
llm.SL { provider = anthropic, api-key = ${ANTHROPIC_API_KEY}
         model-name = "claude-sonnet-5"
         memory { type = token-window, max-tokens = 2000 } }
```

```
ConfigValidationException: llm.SL uses memory.type = token-window, but provider 'anthropic'
counts tokens by calling its API, so every memory eviction makes a billed, rate-limited
network request. Set memory.allow-remote-token-counting = true to accept that cost.
```

This one is not a refusal, it is a question. Anthropic *can* count tokens — by making an HTTP
call, inside what your code assumes is in-memory bookkeeping. Add the flag if that is what
you want. On OpenAI, which counts locally, no flag is needed. On GLM, Ollama or Mistral, which
cannot count at all, the flag makes no difference and the answer stays no.

**A misspelled key** — the one you are most likely to meet first:

```hocon
llm.SL { provider = anthropic, api-key = ${ANTHROPIC_API_KEY}
         model-name = "claude-sonnet-5"
         temperatur = 0.7 }
```

```
ConfigValidationException: llm.SL has a key this library does not know:
  temperatur (/home/you/modelrack4j-tutorial/llm.conf: 3)
Check the spelling. Values your own application reads belong in the block's custom-properties
section, which this library carries without reading.
```

Every key the schema does not list is reported this way, with the layer and the line it came
from, and all of them at once rather than one per run. Without that check a misspelling does
nothing at all — the provider's own default applies and the file looks fine — which is the kind
of thing you find out weeks later. Values your *own* code reads are a different matter: those
go in `custom-properties`, and are never checked.

**A missing environment variable:**

```
ConfigValidationException: A mandatory substitution is unresolved after merging all layers.
Set the environment variable, or override the value in a higher-precedence layer:
/home/you/modelrack4j-tutorial/llm.conf: 4: Could not resolve substitution to a value:
${TUTORIAL_KEY_NEVER_SET}
```

Loud, at startup, naming the file and the line. This is what `${VAR}` buys you over `${?VAR}`.

---

## 7. Break the file on purpose

Start the console again, pick `SL`, and then — while it runs — delete the `model-name` line
and save.

```
you>
  [config rejected, still running the previous one: llm.SL is not a valid configuration
block: ... No configuration setting found for key 'model-name']
```

Now type `/menu`. `SL` is still there, still answers, still has the model name you deleted
from the file.

**Nothing was applied.** A rejected reload changes nothing at all: the previous snapshot stays
live in full, and the application keeps working on the configuration it already had. Fix the
file, save again, and the next reload succeeds.

That line is the example's own `onReloadFailure` listener. The library reports the same
rejection itself, at `WARN` through SLF4J, whether or not your code asked for it — and here
you do not see it. The reason is Maven, not the library. `exec:java` runs the example inside
Maven's own process, and `-q` makes Maven set the system property
`org.slf4j.simpleLogger.defaultLogLevel` to `error`. The example's SLF4J binding reads that
same property, so it goes quiet with Maven. Set the level for this one logger, which Maven
never sets, and the `WARN` comes back while Maven stays quiet:

```bash
mvn -q -pl modelrack4j-examples exec:java \
    -Dorg.slf4j.simpleLogger.log.io.github.maxtrezzi.modelrack4j.LlmRegistry=warn \
    -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.ConsoleChat \
    -Dexec.args=$HOME/modelrack4j-tutorial/llm.conf
```

```
you> [modelrack4j-config-watcher] WARN io.github.maxtrezzi.modelrack4j.LlmRegistry -
modelrack4j reload rejected; the previous configuration stays live: llm.SL is not a valid
configuration block: ... No configuration setting found for key 'model-name'
io.github.maxtrezzi.modelrack4j.ConfigValidationException: llm.SL is not a valid
configuration block: ... No configuration setting found for key 'model-name'
        ... the stack trace, which this binding prints with the message

  [config rejected, still running the previous one: llm.SL is not a valid configuration
block: ... No configuration setting found for key 'model-name']
```

**Your own application does not have this problem**, because it does not run inside Maven.
Add any SLF4J binding and the `WARN` arrives; without one, SLF4J discards it and only your own
listener speaks — see [logging](part-2-reference.md#logging) in Part 2.

---

## 8. Layering

One file is the simple case. Real deployments have a baseline in the image, an environment
file, and something local for development. Split what you have:

```hocon
# defaults.conf — the baseline, checked in
llm {
  SL {
    description = "short and cheap — the everyday answer"
    provider    = anthropic
    api-key     = ${ANTHROPIC_API_KEY}
    model-name  = "claude-sonnet-5"
    timeout     = 60s
  }
}
```

```hocon
# local.conf — yours, not checked in
llm.SL { timeout = 10s }
```

```bash
mvn -q -pl modelrack4j-examples exec:java \
    -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.ConsoleChat \
    -Dexec.args="$HOME/modelrack4j-tutorial/defaults.conf $HOME/modelrack4j-tutorial/local.conf"
```

**Lowest precedence first.** The last file wins on conflict, so `local.conf` overrides
`timeout` — a shorter timeout for an unreliable local connection, instead of the full
minute — and inherits everything else.

The subtle part is worth knowing before it causes a problem. All layers are merged **first** and
resolved **once**, at the end. So a `${VAR}` in a lower layer that a higher layer replaces is
never evaluated — you can ship a `defaults.conf` demanding `${ANTHROPIC_API_KEY}` and override
that whole key locally with a literal, on a machine where the variable does not exist.

To *remove* something a lower layer set rather than replace it, use `null`:

```hocon
llm.SL { description = null }
```

The same two tools move a model to your own machine for development, without touching the
baseline. This `local.conf` switches `SL` to a local Ollama server, and removes the key,
because Ollama takes none:

```hocon
# local.conf — develop against a local model, pay for nothing
llm.SL {
  provider   = ollama
  api-key    = null
  base-url   = "http://localhost:11434"
  model-name = "llama3.2"
  timeout    = 120s
}
```

`${ANTHROPIC_API_KEY}` in `defaults.conf` is never read, for the reason above, so this works on a
machine where the variable is not set. `./run-local.sh` runs the same idea as a complete
program.

---

## 9. Three models at once

The scenario the library was built for: several models cooperating, configured together, all
reloaded together. `examples.conf` in the checkout defines `SL`, `SH` and `CR` — two Anthropic
models that differ in memory and streaming, and an OpenAI model that also moderates.

```bash
mvn -q -pl modelrack4j-examples exec:java \
    -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.ThreeModelCouncil \
    -Dexec.args=modelrack4j-examples/src/main/resources/examples.conf
```

Needs both `ANTHROPIC_API_KEY` and `OPENAI_API_KEY`. It asks you for a question on standard
input, puts that same question to each model, prints what each one has, and then asks for the
next question. Type `/exit` to leave. There is no default question: every one of them costs
three requests.

**With a local model instead**, pass `modelrack4j-examples/src/main/resources/local-models.conf`
in place of `examples.conf`. It has two blocks for the same Ollama server — `OLLAMA`, through
the Ollama provider, and `OPENAI-API`, through the OpenAI protocol — so the council has two
members instead of three, costs nothing, and needs no key. Set `OLLAMA_MODEL` if you pulled a
model other than `llama3.2`.

Look at what the code does *not* do:

```java
var round = registry.snapshot();
for (String name : round.names()) {
    var bundle = round.get(name);
    ...
}
```

There is no `if (provider.equals("openai"))` anywhere. The names come from the file, the
capabilities come from the bundle, and adding a fourth model to the council is an edit to
`examples.conf` — not a recompile.

**The first line is the one to copy.** One reload swaps every bundle at once, but a caller
only gets that if it reads the configuration once. `registry.get(name)` reads the live
configuration on every call, so a council calling it once per member could have a reload land
mid-round and leave one model answering under a configuration its partners never saw.
`snapshot()` takes the current generation and holds it still, so every member of the round
belongs to the same one. Part 2 explains
[what a reload guarantees](part-2-reference.md#reload-semantics).

---

## 10. In your own project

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

**Core knows no providers.** Add a module for each provider you configure; each one registers
itself through `ServiceLoader`. Add an SLF4J binding too, or you will not see the warnings
from step 7.

```java
try (var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("/etc/myapp/llm.conf")))
        .watch(true)
        .build()) {

    String answer = registry.get("SL").chatModel().chat("hello");
}
```

One rule to take with you, and it is the only one that fails silently:

```java
// ✅  ask at the point of use, every time
String ask(String q) { return registry.get("SL").chatModel().chat(q); }

// ❌  captured once at construction — reload will never reach it
Council(LlmRegistry<Void> registry) { this.model = registry.get("SL").chatModel(); }
```

Nothing throws when you get this wrong. The reload happens, the file changes, and your model
quietly stays as it was. Inject the **registry**, not a `ChatModel`.

`AiServices`, `@Tool` methods and RAG are unaffected by all of this. You register them on an
`AiServices`, which is built from the `ChatModel` a bundle holds, so you write them as you
would without this library — and you build them at the point of use, for the reason above. Part 2 has the code in [What you still write
yourself](part-2-reference.md#what-you-still-write-yourself), and `./run-chat.sh` runs it:
type `/tools` during a chat and ask what time it is.

---

## Values of your own

Applications usually have a few values that belong to a connection but that this library has no
business understanding: which prompt template to use, how many times to retry. Put them in the
block, under `custom-properties`. Add one to the `SL` block in `llm.conf`:

```hocon
llm {
  SL {
    description = "my first model"
    provider    = anthropic
    api-key     = ${ANTHROPIC_API_KEY}
    model-name  = "claude-sonnet-5"

    custom-properties {
      prompt-id   = "support-v3"
      max-retries = 3
    }
  }
}
```

The library carries that block and never reads inside it. Ask a bundle for it as text:

```java
System.out.println(registry.get("SL").customPropertiesText());
// {"max-retries":3,"prompt-id":"support-v3"}
```

A block that has no `custom-properties` gives `{}`, so you never have to check first.

### Letting the reload check them for you

Reading text is not the point. The point is that your own rules can run *inside* the reload.
Give the registry a handler that turns the text into an object of yours:

```java
record SupportProps(String promptId, int maxRetries) { }

var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .customPropertiesHandler(config -> parse(config.customPropertiesText()))
        .build();

SupportProps props = registry.get("SL").customProperties();
```

`parse` is yours, and the library has no opinion about it: a JSON library you already depend on,
or a dozen lines of your own for two fields. This tutorial's project has no JSON library, so
nothing here adds one for you.

With Jackson it is `mapper.readValue(json, SupportProps.class)`, after one more step. The key is
`prompt-id` and the record component is `promptId`, so without help Jackson refuses the text with
an `UnrecognizedPropertyException`. Either name each key on the record —
`@JsonProperty("prompt-id") String promptId` — or set the mapper to
`PropertyNamingStrategies.KEBAB_CASE`.

If `parse` throws, the configuration is rejected — on the first build, and on every reload
afterwards. In a program of your own, written like the one above, editing the file to
`max-retries = "three"` gets the same treatment step 7 showed for a broken `model-name`:
nothing swaps, the previous configuration stays live, and the rejection is reported. Your
prompt template can never end up beside a model it was not meant for.

You can watch all of that happen without writing anything: `./run-properties.sh` is the
`CustomProperties` example, which does exactly these steps against a configuration it holds in
memory. It sends no request and needs no key.

The handler receives the whole configuration, not only the block, so a rule may depend on the
provider or the name:

```java
.customPropertiesHandler(config -> {
    SupportProps props = parse(config.customPropertiesText());
    if (config.provider().equals("anthropic") && props.promptId() == null) {
        throw new IllegalArgumentException("prompt-id is required for anthropic");
    }
    return props;
})
```

Two things to keep in mind. The handler runs while the reload holds the registry's lock, so it
must be quick — parse, check, return; no network. And these values are part of the
configuration's identity: editing one rebuilds that bundle, exactly as editing `temperature`
would. That is what makes the check meaningful, and it is why `custom-properties` is for a few
small stable values rather than for data.

---

## Key rules

Everything so far moves choices from Java into a configuration file. Sometimes you want to draw
a line the other way: keep the rest configurable, while stopping a file edit from setting a
value that breaks your application or violates a rule it cannot relax.

> **Key rules are not in `0.5.0`**, the version step 10 puts in your POM. They arrive in
> `0.6.0`, which is not published yet. The checkout you built in step 1 already has them, so
> the example below runs.

Three common cases:

- `claude-sonnet-5` rejects a non-default `temperature` with HTTP 400 on the first request — you
  want the file refused when it loads, not when a user asks a question.
- `log-requests = true` writes users' prompts into the application logs — in production you want
  it off, whatever a file says.
- A block's prompt design depends on the provider's own temperature, or your application wants a
  30-second default timeout instead of the library's 60 seconds.

Declare those rules in Java with a `KeyPolicy` and pass it to the builder:

```java
KeyPolicy policy = KeyPolicy.builder()
        .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
        .forBlock("SUPPORT", ConfigKey.TEMPERATURE, KeyRule.ignore())
        .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
        .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30)))
        .forProvider("ollama", ConfigKey.MEMORY,
                KeyRule.defaultTo(new MemoryConfig.MessageWindow(10)))
        .build();

var registry = LlmRegistry.builder()
        .configFiles(List.of(Path.of("llm.conf")))
        .keyPolicy(policy)
        .build();
```

Rules live only in code — a configuration file cannot declare, change or remove them, which is
what protects your application from its file. Four things decide how they run:

- **They see what the file wrote, before the library's defaults.** That is why `defaultTo` on
  `TIMEOUT` replaces the library's 60-second default when the file is silent, and why `reject()`
  on `STREAMING` or `LOG_REQUESTS` does not fail on a block that never wrote those keys.
- **First matching rule wins, per key.** Rules are checked in declaration order, so put the
  narrower rule first. If an earlier rule on the same key covers every block or has the same
  scope — for example, a `forBlock` rule after a `forAll` rule — the new rule can never apply,
  and the builder refuses it at once with an `IllegalArgumentException`.
- **Rule values are validated like file values.** A `force` or `defaultTo` cannot make an
  invalid value valid: forcing `temperature` to `3.0` fails to load and names the rule that set
  it.
- **What changed is on the bundle.** `bundle.policyEffects()` lists each `IGNORED`, `FORCED` and
  `DEFAULTED` key, without its value. An `ignore` that removes a value and a `force` that
  replaces a different one also write a `WARN` to the log — including when an edit at run time
  adds an overridden value and `reload()` returns empty because nothing live changed.

### Watching it run, offline

`./run-rules.sh` runs the `KeyRules` example using the policy above. It sends no request and
needs no API key:

```bash
./run-rules.sh
```

```
Running KeyRules
1. A rule that can never apply is refused when it is declared.
   refused: Key rule #2 (blockName("SUPPORT") temperature: force) can never apply: rule #1 (allBlocks() temperature: ignore) comes first and covers the same blocks.

2. The registry is built. What is live, and what the rules did:
   ASSISTANT (anthropic, claude-sonnet-5)
     temperature  : (not set)
     log-requests : false
     timeout      : 90s
     memory       : (none)
     effects      : [log-requests FORCED]
   SUPPORT (ollama, llama3.2)
     temperature  : (not set)
     log-requests : false
     timeout      : 30s
     memory       : MessageWindow[maxMessages=10]
     effects      : [temperature IGNORED, log-requests FORCED, timeout DEFAULTED, memory DEFAULTED]

3. Someone adds temperature = 0.2 to ASSISTANT.
   rejected: llm.ASSISTANT.temperature is set (application.conf: 8), but key rule #1 of the registry's KeyPolicy (modelName("claude-sonnet-5*") temperature: reject) forbids it. Remove it from the file.
   ASSISTANT is still the same bundle: true

4. The file is repaired, and SUPPORT's temperature removed.
   What is live does not change, because the rule ignored the
   value; the effects do, so the reload reports SUPPORT:
   reload() says updated=[SUPPORT] added=[] removed=[]
   SUPPORT (ollama, llama3.2)
     temperature  : (not set)
     log-requests : false
     timeout      : 30s
     memory       : MessageWindow[maxMessages=10]
     effects      : [log-requests FORCED, timeout DEFAULTED, memory DEFAULTED]

The file still decides everything the application left to it. The rest
is in code, where a file cannot change it, and on the bundle, where you can see it.
```

As in step 7, `./run-rules.sh` passes `-q` to Maven, which hides the `WARN` lines from the log.
Run `mvn -pl modelrack4j-examples exec:java -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.KeyRules`
without `-q` to see the `WARN` lines for `log-requests`, `temperature` and the rejected reload
as well.

The reference has the full list of keys, scopes, redaction rules and logging behaviour in
[Key rules](part-2-reference.md#key-rules).

---

## If your configuration is not in a file

Everything above keeps configuration in files, which the library can watch on its own. It does
not have to be there. A layer can be a row in a database or a value from a configuration
service — anything that can give the library some text:

```java
ConfigSource row = new ConfigSource() {
    public String id()   { return "llm_config#42"; }   // a label for error messages
    public String text() { return jdbc.readConfigText(42); }
};

var registry = LlmRegistry.builder()
        .sources(List.of(ConfigSource.ofFile(basePath), row))   // a file, then the row
        .build();
```

Nothing watches a database row, so you say when to re-read it. You can still add
`watch(true)`: it watches the layers that are files, `basePath` here, and ignores the row.

```java
jdbc.updateConfigText(42, newText);
registry.reload();   // returns what changed, or nothing if it did not
```

The rest behaves exactly as it does for a file, including step 7: an invalid row is
rejected and the previous configuration stays live.

Those two lines have one weakness. If `newText` is invalid, the reload rejects it — but the
row already holds it, and the next start of your program will fail. So let the registry do
both steps, in the right order:

```java
WritableConfigSource row = new WritableConfigSource() {
    public String id()   { return "llm_config#42"; }
    public String text() { return jdbc.readConfigText(42); }
    public void write(String text) { jdbc.updateConfigText(42, text); }   // the new method
};

registry.store(row, newText);   // validated, applied, and only then saved
```

If the text would not load, nothing is written and nothing changes. A `WritableConfigSource`
is a `ConfigSource` with one more method, `write(String)`, which saves the text it is given.
When the layer is a file your program owns, `ConfigSource.ofWritableFile(path)` gives you one
already written.

`./run-database.sh` runs all of this end to end and costs nothing.

The reference has the details, in
[Configuration that is not a file](part-2-reference.md#configuration-that-is-not-a-file),
[Asking for a reload](part-2-reference.md#asking-for-a-reload) and
[Storing a layer back](part-2-reference.md#storing-a-layer-back).

---

## Where next

- **[Part 2 — Reference](part-2-reference.md)** — the complete schema, the full API, what a
  reload guarantees exactly, the provider matrix, and how to add a provider of your own.
- **[Troubleshooting](part-2-reference.md#troubleshooting)** — symptoms, causes, fixes.
- **[Javadoc](https://javadoc.io/doc/io.github.maxtrezzi/modelrack4j-core)** — of the published
  releases.
