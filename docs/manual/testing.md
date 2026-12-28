# Testing your application

How to test an application that uses modelrack4j **without calling a paid service**, offline and with
no API key.

The code here is not a sketch. It comes from the tests of the
[examples module](../../modelrack4j-examples/src/test/java/io/github/maxtrezzi/modelrack4j/examples),
which run in every build of this project, and one of them checks that this page still says the same.

## Which one do you need?

| You want to test | Use |
|---|---|
| The configuration file you ship: its keys, its providers, what each provider can do | [The real file, with a false key](#check-the-file-you-ship) |
| Your code together with its configuration: layers, key rules, a reload, a store | [A provider of your own](#a-provider-of-your-own) |
| One class, and what it does with an answer or an error | [A bundle built by hand](#a-bundle-built-by-hand) |
| The HTTP request itself | [A server on your machine](#a-server-on-your-machine) |
| Whether a prompt gets a good answer | [A real model](#a-real-model-at-no-cost), which can be free too |

Start with the first one. It is six lines, and it finds a mistake in your file before your users do.

**Contents:** [the application on this page](#the-application-on-this-page) ·
[check the file you ship](#check-the-file-you-ship) ·
[a provider of your own](#a-provider-of-your-own) ·
[testing a reload](#testing-a-reload) ·
[a bundle built by hand](#a-bundle-built-by-hand) ·
[a server on your machine](#a-server-on-your-machine) ·
[a real model, at no cost](#a-real-model-at-no-cost)

---

## The application on this page

It ships one file, `support.conf`:

```hocon
llm {
  SUPPORT {
    provider   = openai
    api-key    = ${OPENAI_API_KEY}
    model-name = "gpt-6.1-terra"
    memory { type = message-window, max-messages = 20 }
  }
}
```

And it has one class, which answers customers:

```java
final class SupportDesk {

    private final Function<String, LlmBundle<Void>> models;

    SupportDesk(Function<String, LlmBundle<Void>> models) {
        this.models = models;
    }

    String reply(String question) {
        LlmBundle<Void> support = models.apply("SUPPORT");   // asked again for every question
        try {
            return support.chatModel().chat(question);
        } catch (RuntimeException unavailable) {
            return "Sorry, please try again later.";
        }
    }
}
```

In production you build it with `new SupportDesk(registry::get)`.

**The constructor takes a function, and not the registry.** `LlmRegistry` is a final class, so a test
cannot extend it, while a function can be anything. The class still asks for the bundle at every
question, so a reload reaches it. Do not pass it an `LlmBundle` instead: it would keep the first one
for ever, and that is the one mistake the [README](../../README.md) warns about.

---

## Check the file you ship

```java
@Test
void theShippedFileIsValid() {
    var keys = ConfigSource.of("placeholder keys", "OPENAI_API_KEY = not-a-real-key");

    try (var registry = LlmRegistry.builder()
            .sources(ConfigSource.ofFile(SHIPPED), keys)
            .build()) {
        assertThat(registry.names()).containsExactly("SUPPORT");
    }
}
```

`SHIPPED` is the path of your file. Building a registry creates the real OpenAI objects **and sends
nothing**, so this works offline.

The second layer answers for the variable. `${OPENAI_API_KEY}` is looked up in the configuration
first and in the environment afterwards, so the test gives the same result on a machine that has the
real key and on one that has none.

It fails when a key is misspelled, a value is out of range, a provider module is missing from your
POM, or a block asks for something its provider cannot do. It cannot tell you that a model name
exists or that a key is good: only the provider knows.

Your provider modules must be on the test classpath, as they are in production. For `glm` the false
key needs the right shape: `"placeholder.0123456789abcdef"`.

---

## A provider of your own

The registry finds its providers on the classpath. Add one in your **test** sources, and everything
else runs for real: the parsing, the layers, the key rules, the reload.

**1. The provider.** This one answers with the name of its model and the question it received, so a
test sees at once which configuration was used and what your code asked:

```java
public final class FakeProvider implements ProviderFactory {

    private record EchoModel(String modelName, List<ChatModelListener> listeners)
            implements ChatModel {

        @Override
        public ChatResponse doChat(ChatRequest request) {
            var last = (UserMessage) request.messages().get(request.messages().size() - 1);
            return ChatResponse.builder()
                    .aiMessage(AiMessage.from(modelName + " was asked: " + last.singleText()))
                    .build();
        }
    }

    @Override
    public String providerId() {
        return "fake";
    }

    @Override
    public ChatModel createChatModel(LlmConfig config, ModelContext context) {
        return new EchoModel(config.modelName(), context.chatModelListeners());
    }

    @Override
    public ChatModel createChatModel(LlmConfig config) {
        return createChatModel(config, ModelContext.empty());
    }

    @Override
    public KeyRequirement apiKeyRequirement() {
        return KeyRequirement.OPTIONAL;
    }

    @Override
    public KeyRequirement baseUrlRequirement() {
        return KeyRequirement.OPTIONAL;
    }

    @Override
    public void validate(LlmConfig config) {
        // Nothing to check.
    }

    // What this fake does not have. A block that asks for one of them is refused.

    @Override
    public Optional<StreamingChatModel> createStreamingChatModel(LlmConfig config) {
        return Optional.empty();
    }

    @Override
    public boolean supportsModeration() {
        return false;
    }

    @Override
    public Optional<ModerationModel> createModerationModel(LlmConfig config) {
        return Optional.empty();
    }

    @Override
    public TokenEstimation tokenEstimation() {
        return TokenEstimation.ABSENT;
    }

    @Override
    public Optional<TokenCountEstimator> createTokenCountEstimator(LlmConfig config) {
        return Optional.empty();
    }
}
```

The imports are in
[`FakeProvider.java`](../../modelrack4j-examples/src/test/java/io/github/maxtrezzi/modelrack4j/examples/FakeProvider.java).
**Give it what your configuration uses.** If your file sets `streaming = true`, return a
`StreamingChatModel`; the same goes for moderation and for `token-window` memory. Until you do, the
registry refuses the block and says what is missing. [Adding a
provider](part-2-reference.md#adding-a-provider) describes every method.

**2. The entry that makes it visible.** The file
`src/test/resources/META-INF/services/io.github.maxtrezzi.modelrack4j.spi.ProviderFactory` holds one
line, the full name of your class:

```text
io.github.maxtrezzi.modelrack4j.examples.FakeProvider
```

**3. A layer that chooses it.** Put it above the file you ship:

```java
@Test
void theQuestionReachesTheConfiguredModel() {
    var testLayer = ConfigSource.of("test layer", """
            llm.SUPPORT { provider = fake, api-key = null, model-name = model-a }
            """);

    try (var registry = LlmRegistry.builder()
            .sources(ConfigSource.ofFile(SHIPPED), testLayer)   // the last one wins
            .build()) {
        var desk = new SupportDesk(registry::get);

        assertThat(desk.reply("Where is my order?"))
                .isEqualTo("model-a was asked: Where is my order?");
    }
}
```

`api-key = null` clears the key of the lower layer, so `${OPENAI_API_KEY}` is never read. The rest of
the block, here the memory, is still the one you ship.

### Testing a reload

**Call `reload()` in a test, and leave the watcher out.** It does the same work, on your own thread,
and when it returns the reload is finished. There is nothing to wait for:

```java
@Test
void anEditReachesTheApplication(@TempDir Path dir) throws IOException {
    Path layer = dir.resolve("test.conf");
    Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-a }");

    try (var registry = LlmRegistry.builder().configFiles(layer).build()) {
        var desk = new SupportDesk(registry::get);

        Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-b }");
        registry.reload();
        assertThat(desk.reply("Hello")).isEqualTo("model-b was asked: Hello");

        Files.writeString(layer, "llm.SUPPORT { provider = fake, model-nam = model-c }");
        assertThatThrownBy(registry::reload).isInstanceOf(ConfigValidationException.class);
        assertThat(desk.reply("Hello")).isEqualTo("model-b was asked: Hello");
    }
}
```

The second half is the interesting one. The file now has a mistake, `reload()` refuses it, and the
application goes on answering with the configuration it had.

If you want to test the watcher too, **wait for the callback, and not for `get()`**:

```java
@Test
void theWatcherNoticesAnEdit(@TempDir Path dir) throws Exception {
    Path layer = dir.resolve("test.conf");
    Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-a }");

    try (var registry = LlmRegistry.builder().configFiles(layer).watch(true).build()) {
        var desk = new SupportDesk(registry::get);
        var reloaded = new CompletableFuture<ReloadChange>();
        registry.onReload(reloaded::complete);

        Files.writeString(layer, "llm.SUPPORT { provider = fake, model-name = model-b }");

        assertThat(reloaded.get(30, TimeUnit.SECONDS).updated()).containsExactly("SUPPORT");
        assertThat(desk.reply("Hello")).isEqualTo("model-b was asked: Hello");
    }
}
```

A reload puts the new configuration in place first and calls the listeners afterwards. A test that
waits until `get()` returns the new model, and then reads something a listener wrote, sometimes reads
it too early. It passes on your machine and fails one day on another.

---

## A bundle built by hand

When the test is about one class and not about configuration, skip the registry. `LlmBundle` is a
record, so you can build one around any model:

```java
private static LlmBundle<Void> bundleWith(ChatModel model) {
    var config = LlmConfig.builder()
            .name("SUPPORT").provider("none").modelName("none").build();
    return new LlmBundle<>(config, model,
            Optional.empty(), Optional.empty(), Optional.empty(), null);
}
```

The three `Optional.empty()` are the streaming model, the moderation model and the memory. The last
argument is the object your [custom-properties handler](part-2-reference.md#values-of-your-own)
makes, or `null` without a handler.

This is the easy way to see what your code does when a call **fails**:

```java
@Test
void aModelThatFailsGivesAnApology() {
    var failing = new ChatModel() {
        @Override
        public ChatResponse doChat(ChatRequest request) {
            throw new RuntimeException("connection refused");
        }
    };

    var desk = new SupportDesk(name -> bundleWith(failing));

    assertThat(desk.reply("Hello")).isEqualTo("Sorry, please try again later.");
}
```

And when you want to choose the answer:

```java
@Test
void theAnswerIsReturned() {
    var scripted = new ChatModel() {
        @Override
        public ChatResponse doChat(ChatRequest request) {
            return ChatResponse.builder().aiMessage(AiMessage.from("It is on its way.")).build();
        }
    };

    var desk = new SupportDesk(name -> bundleWith(scripted));

    assertThat(desk.reply("Where is my order?")).isEqualTo("It is on its way.");
}
```

Override `doChat`, not `chat`: every `chat(...)` method of LangChain4j ends there.

---

## A server on your machine

You rarely need this one. It is for a test that must see the HTTP request: a header that your gateway
requires, or what a proxy receives.

Start a small HTTP server in the test, for example the JDK's `com.sun.net.httpserver.HttpServer` on
port `0`, which means any free port. Then point the block at it:

```hocon
llm.SUPPORT { base-url = "http://127.0.0.1:43127/v1", api-key = null }
```

With `provider = openai`, a chat call arrives as `POST /v1/chat/completions`, and the smallest useful
answer is:

```json
{"choices":[{"index":0,"message":{"role":"assistant","content":"hello"},"finish_reason":"stop"}]}
```

Every provider accepts a `base-url`, but each one speaks its own protocol, so the path and the answer
are different for each.

---

## A real model, at no cost

The tests above say nothing about the quality of an answer. For that you need a model, and a small one
on your own machine is free: see
[Local models and OpenAI-compatible servers](part-2-reference.md#local-models-and-openai-compatible-servers-base-url).

Two pieces of advice:

- **Keep these tests out of the normal build.** They need a server that is running, and a model does
  not give the same answer twice. In JUnit, `@EnabledIfEnvironmentVariable(named = "OLLAMA_BASE_URL",
  matches = ".+")` skips them where there is no server.
- **Check something that cannot vary**, for example that the answer is not empty or that it is valid
  JSON. Do not compare the text.
