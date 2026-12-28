# Changelog

All notable changes to this project are documented here.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this
project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

**Pre-1.0 versioning.** While the version is `0.x`, the public API may change in a minor
release. Breaking changes will be called out under **Changed** with the migration, but they
will not be held back for a major bump until the API settles at `1.0.0`.

## [Unreleased]

Nothing yet.

## [0.7.0] — 2026-12-28

### Changed

- **Typesafe Config moves from `1.4.9` to `1.4.10`, which refuses some files that load today.** Text
  beside a `{ }` block or a `[ ]` list used to be dropped in silence. Now it is an error, so an
  application whose file contains it does not start, and a reload or a `store()` is refused:

  | In the file | Up to `0.6.0` | Now |
  |---|---|---|
  | `SL = { ... };` | the `;` was dropped | refused |
  | `stop = [a, b] c`, inside `custom-properties` | the `c` was dropped | refused |
  | `SL = { ... } ${x}`, where `x` is a word | the word was dropped | refused |

  **Migration:** remove the text after the bracket, or put it on a line of its own if it is another
  key. A comment or a comma after the bracket is still fine. `SL { ... };`, without the `=`, was
  already refused.
- **A file that cannot be parsed is reported in this library's own words, without the text**
  ([ADR-0074](docs/adr/0074-report-a-refused-join-without-its-values.md),
  [ADR-0075](docs/adr/0075-say-what-the-parser-refused-in-our-own-words.md)). The message names the
  file, the line and the kind of mistake, for example "a key has no '=' or ':' after it". Typesafe
  Config's own messages repeat the text they could not read, which can be an API key: see *Security*
  below.

  **Migration:** the type is still `ConfigValidationException`, but the message is different, and
  `getCause()` is now `null` where it was Typesafe Config's exception. A `${VAR}` that is not set is
  reported as before, with its name and its cause.
- **Two smaller changes that come with `1.4.10`:**
  - a number written `-.33`, without the zero, is now text. In `custom-properties` it reaches your
    code as `"-.33"` and no longer as `-0.33`, as `.33` already did. Write `-0.33`;
  - a block copied with `${other}` no longer carries a `null` that `other` had before its value. The
    copy now gets the library's defaults, and merges with what the key already had. Up to `0.6.0`,
    `llm { SL = ${base} }` failed for a missing `timeout` when `base = null` came before
    `base { ... }`.

### Fixed

- **A whole block after `llm.SL = null` is accepted**
  ([ADR-0076](docs/adr/0076-a-block-after-a-null-starts-from-nothing.md)). It starts the configuration
  again, with no key from the lower layers and with the library's defaults. It was refused for a missing
  `timeout`, which is not a required key. `llm.SL = null` with nothing after it is still refused.

### Security

- **A mistake in a configuration file could put an API key in your logs.** Versions `0.1.0` to `0.6.0`
  are affected. The message about a file that cannot be parsed repeated the text beside the mistake, and
  that text can be the key: a missing `=`, as in `api-key "sk-..."`, was enough. The message is in the
  exception that `build()`, `reload()` and `store()` throw, and in the `cause()` of a `ReloadFailure`.
  **With `watch(true)`, the library also wrote it in the log itself, at `WARN`**, when it refused the
  file.

  A key that comes from an environment variable could be printed too, by a less common mistake: a `{ }`
  block or a `[ ]` list beside the key, as in `api-key = ${OPENAI_API_KEY} []`, or another `${VAR}` beside
  the block that holds the key.

  These messages no longer repeat the text: see *Changed* above. **After the upgrade, look in your
  existing logs.** If a key is there, replace it with a new one. The `0.6.0` notes say that the library
  never logs the text of a layer, and for these messages that was wrong. The security advisory is
  [GHSA-v6vj-g8w4-vm2p](https://github.com/maxtrezzi/modelrack4j/security/advisories/GHSA-v6vj-g8w4-vm2p).

  **Keep writing `${OPENAI_API_KEY}` in the file, and not the key.** A text that can be parsed is still
  shown when something in it is refused. For example, `api-key "sk-..." model-name = m` has two mistakes
  on one line. It is read as one long key name, and the message about an unknown key prints that name.

  **Do not put a password or a token in the address of an `include url(...)`**, as in
  `include url("https://config.example.com/llm.conf?token=...")`. The address is still printed when
  something in the included file is refused, because it says which file to correct.
- **JJWT advisory GHSA-j78m-9g88-c867: there is still no fixed version.** `modelrack4j-provider-glm`
  `0.7.0` brings `jjwt-impl` `0.13.0`, as every release before it. Using the GLM provider does not expose
  your application. The [`0.6.0` notes](#060--2026-12-23) say who is exposed, and what to do.

### Documentation and examples

- **[Testing your application](docs/manual/testing.md)**, a new page of the manual: how to test your
  code without calling a paid service. It has a fake provider to copy, a check for the configuration
  file you ship, a reload in a test, and a model that fails. The code comes from tests that run in
  this project's build.
- **The [catalogue](docs/manual/providers.md) says how to reach llama.cpp's server, LocalAI and
  Xinference**, each tested with a chat call and a streaming call. Xinference is new there, and it asks
  for a key by default.
- **The README is shorter.** The sections that repeated the reference now have an example and a link to
  it.

## [0.6.0] — 2026-12-23

### Added

- **Key rules: an application can say, in code, what its configuration files may set.**
  `LlmRegistry.Builder.keyPolicy(KeyPolicy)` takes an ordered list of rules. Each rule has a
  scope (every block, a provider, a block name, or a glob on `model-name`), a key, and one of
  four actions: `reject()`, `ignore()`, `force(value)` or `defaultTo(value)`
  ([ADR-0069](docs/adr/0069-key-rules-are-declared-in-code-and-run-on-the-raw-block.md)):

  ```java
  var registry = LlmRegistry.builder()
          .configFiles(List.of(path))
          .keyPolicy(KeyPolicy.builder()
                  .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
                  .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
                  .build())
          .build();
  ```

  The rules run on the block as the files wrote it, before the library's defaults, so
  `reject` and `defaultTo` can tell a key the file set from one it did not. A file cannot
  declare or remove a rule. A `reject` that a file violates fails `build()`, a reload or a
  `store()` with a `ConfigValidationException` that names the key, the file and line, and the
  rule; on a reload or a store the previous configuration stays live. A forced or default value
  goes through the same validation as a written one. What the rules changed is on the bundle,
  in `policyEffects()`, as `IGNORED`, `FORCED` or `DEFAULTED`, without the value. An edit that a
  rule overrides is logged at `WARN`, also when a reload changes nothing because of it
  ([ADR-0070](docs/adr/0070-warn-when-an-edit-is-overridden-even-if-nothing-is-rebuilt.md)). The
  values of `api-key` and `memory` are never printed, and user-info in `base-url` is hidden.
  Without a policy, the rules change nothing.

- **An eighth example, `KeyRules`** (`./run-rules.sh`), free: all four actions on two blocks,
  the effects on each bundle, and an edit that breaks a rule refused by the reload while the
  previous configuration stays live.

- **Non-throwing lookup and registry/snapshot symmetry.** `LlmRegistry` and `LlmSnapshot` now
  both provide `find(String)` returning `Optional<LlmBundle<T>>` (empty when absent instead of
  throwing `UnknownConfigurationException`), and `LlmRegistry` adds `contains(String)` to match
  `LlmSnapshot.contains(String)`. On `LlmRegistry`, `find(String)` reads the live snapshot once,
  avoiding the race between `contains(name)` and `get(name)`.
- **Varargs overloads on `LlmRegistry.Builder`.** Added `configFiles(Path...)` and
  `sources(ConfigSource...)` alongside the existing `List` overloads. Both reject a `null` array
  or any `null` element with `NullPointerException`.
- **`LlmRegistry.Builder.withoutCustomPropertiesHandler()`.** Clears any registered
  `CustomPropertiesHandler` and returns a new `Builder<Void>` copying all other builder settings,
  leaving the previous builder unchanged.
- **`LlmConfig.builder()` and `LlmConfig.toBuilder()`.** Ergonomic builder for `LlmConfig` whose
  defaults match `modelrack4j-reference.conf` (`timeout = 60s`, boolean flags `false`, optional
  fields empty, `customPropertiesText = "{}"`), delegating to the record constructor for
  validation. Optional setters accept `null` to clear a field back to empty.
- **Sealed common base exception `ModelrackException`**
  ([ADR-0071](docs/adr/0071-a-sealed-common-base-for-library-exceptions.md), amending
  [ADR-0053](docs/adr/0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md)). Permits
  exactly `ConfigValidationException`, `ConfigAccessException`, `StaleLayerException` and
  `UnknownConfigurationException`, letting callers catch every library-defined exception together
  or pattern-match exhaustively. `ConfigAccessException` and `ConfigValidationException` remain
  unrelated siblings beneath it: catching one still never catches the other.

### Changed

- **Breaking for record patterns (source): `LlmBundle` has a seventh component,
  `policyEffects`**, a `List<PolicyEffect>`, empty when no key rule changed anything. The
  six-argument constructor is kept, so code that builds a bundle by hand still compiles.
  `LlmBundle.equals` now also compares the effects. **Migration:** on Java 21 or later, a record
  pattern that takes an `LlmBundle` apart needs a seventh part, for example `var effects`.
- **A reload reports a name as updated when only the effects of its key rules changed**, for
  example when a file stops setting a key that a rule ignores. The parsed configuration is the
  same, but the bundle's report is not, so the bundle is rebuilt. Without a policy this cannot
  happen.
- **Breaking (source and binary): `LlmRegistry.Builder.customPropertiesHandler(...)` now rejects
  `null` and returns a new `Builder<U>` instead of mutating and casting `this`.** Passing `null`
  previously compiled with an unchecked cast and opened a type hole; it now throws
  `NullPointerException`. The original `Builder<T>` is left unchanged and all other settings are
  copied to the returned `Builder<U>`. **Migration:** replace `.customPropertiesHandler(null)`
  with `.withoutCustomPropertiesHandler()`, and chain further builder calls on the returned
  `Builder<U>` rather than on the previous builder variable.
- **Breaking (binary only): `LlmRegistry.onReload(...)` and `LlmRegistry.onReloadFailure(...)`
  now return `ListenerRegistration` instead of `void`**
  ([ADR-0072](docs/adr/0072-reload-listeners-unsubscribe-through-a-registration-handle.md)).
  `ListenerRegistration` extends `AutoCloseable` with a non-throwing `close()` that unregisters
  only that specific registration (idempotent, thread-safe, and safe to call from inside a
  listener). **Migration:** source code that ignores the return value compiles without changes;
  bytecode compiled against `0.5.0` or earlier must be recompiled against `0.6.0`.
- **A block with several mistakes reports the unknown keys first.** A value of the wrong type,
  such as `timeout = soon`, or a missing `memory.type` used to stop the check, so a misspelled key
  in the same block was reported only after the first mistake was corrected.
  `memory { tpye = message-window }` now names `memory.tpye`. Messages about a value inside
  `memory` or `moderation` now give its full path, for example `memory.max-messages`.
- **The watcher thread now wakes up once a second**, to check the directories it watches. Before,
  it slept until a file changed.

### Fixed

- **Hot reload no longer stops when a watched directory is renamed away and replaced**, as in
  `mv conf conf.old && mv conf.new conf`. The watcher stayed on the renamed directory, so no later
  edit was seen, and nothing was logged. The same check notices when a symbolic link on the way to
  the directory leads somewhere else, for example `current` in `/srv/app/current/llm.conf`
  ([ADR-0073](docs/adr/0073-check-that-a-watched-path-still-leads-to-the-registered-directory.md)).
- **A listener or a handler that sets the interrupt flag of the watcher's thread no longer ends
  hot reload in silence.** The watcher logs a `WARN` and keeps watching. Only `close()` stops it.
- **Closing a registry while a directory is being registered again no longer logs an `ERROR`**
  saying that the config watcher stopped.
- **`store()` refuses every form of `include` through a symbolic link into another directory.**
  `include"a.conf"`, without a space, and an include with a comment before the file name were not
  recognised, so the text was accepted and the next reload read a different file. An `include`
  inside a comment is no longer taken for a real one.
- **`store()` checks the text with the syntax of the file it goes into.** HOCON text was accepted
  for an `app.json` or an `app.properties`, and the next reload or start could not read the file.
- **A `build()` that fails always closes the notifier given to `notifier(...)`.** It stayed open
  when the failure was an `Error`, such as an `assert` in a custom-properties handler, and when
  the builder was refused before any layer was read.
- **A provider factory that wraps another one is no longer refused** with *"each method calls the
  other"* when both implement only the one-argument `create` methods.
- **`temperature = NaN` is refused**, with the same message as any value outside 0.0–2.0. HOCON
  reads that text as a number, and up to `0.5.0` it passed the check and reached the provider.
  This applies with or without a policy.
- **`moderation` set to a non-block value (such as `moderation = true`) now fails with
  `llm.<name>.moderation must be a block`** instead of reporting `moderation` as an unknown key
  when no `KeyPolicy` rule targets `moderation.enabled`. An empty `moderation = {}` disables
  moderation without error.
- **Invalid `memory.max-messages` and `memory.max-tokens` bounds parsed from configuration now
  name `llm.<name>` and the value's origin**, and run after unknown-key and missing-key checks
  so a misspelling inside `memory` is reported first rather than masked by a range error.
- **An overflowing watcher `debounce` duration is rejected eagerly** with
  `IllegalArgumentException` in both `LlmRegistry.Builder.debounce(Duration)` and
  `FileChangeNotifier.of(List, Duration)` instead of escaping later as an undocumented
  `ArithmeticException` when the watcher starts.
- **`LlmRegistry.storeIfUnchanged` refuses a `WritableConfigSource` whose `text()` returns
  `null` with `ConfigValidationException`** naming the source, instead of throwing a bare
  `NullPointerException`.
- **Fixed `ConfigWatcher` wait-time calculation across `System.nanoTime()` wraparound and for
  very large `debounce` durations.** Comparing raw timestamps directly could pick the wrong
  wait time when `System.nanoTime()` wrapped from positive to negative, or treat a valid
  deadline equal to `Long.MAX_VALUE` as having no deadline. Rounding a remaining duration near
  `Long.MAX_VALUE` nanoseconds up to whole milliseconds also overflowed `long` arithmetic. The
  watcher now compares signed remaining durations against the current time and rounds up
  without overflow.

### Security

- **A layer made with `ConfigSource.of(id, text)` no longer prints its text.** Its `toString()`
  contained the whole text, including an `api-key` written in clear, and printing
  `registry.sources()` or a `ReloadFailure` prints the layers. It now prints the id and
  `text=***`. Versions `0.1.0` to `0.5.0` are affected. The library itself never logs this text;
  if your application prints one of these objects, check its logs. The security advisory is
  [GHSA-5ch6-985w-ccvr](https://github.com/maxtrezzi/modelrack4j/security/advisories/GHSA-5ch6-985w-ccvr).
- **JJWT advisory GHSA-j78m-9g88-c867 (CVE-2026-142242), and what it means for an application that
  uses the GLM provider.** A small compressed token can expand to hundreds of megabytes when it is
  read, and exhaust the memory. The advisory is rated High and covers every version of
  `io.jsonwebtoken:jjwt-impl` up to `0.13.0`, the latest.
  `modelrack4j-provider-glm` brings `0.13.0`, through LangChain4j's Zhipu client, in every release
  from `0.1.0` to `0.6.0`, this one. The other providers do not bring it.

  **modelrack4j is not exposed, and using the GLM provider does not expose your application**: the
  client only signs its own tokens, and never reads one. **You are exposed only if your own code uses
  JJWT to read encrypted tokens that come from others.**

  There is no fixed version yet. Until there is one, make your parser refuse compressed tokens:

  ```java
  Jwts.parser()
          .zip().clear().and()     // no compression algorithm is accepted
          .decryptWith(key)
          .build();
  ```

  Checked with `0.13.0`: with that line a compressed token is refused with an
  `UnsupportedJwtException`, and a token without compression is still read. When a fixed version is
  published, set it for `io.jsonwebtoken:jjwt-impl` in your own `dependencyManagement`.

### Documentation and examples

- **Moderation with a streaming AiService: the pages were wrong.** They said that moderation does
  not run on the `AiServices` streaming path. With LangChain4j `1.25.0`, a method marked `@Moderate`
  does send the user's text to the moderation model, and LangChain4j then ignores the answer, so a
  flagged message is still answered. If you rely on moderation there, ask
  `bundle.moderationModel()` yourself before you send the message; the reference has the code, under
  [Providers](docs/manual/part-2-reference.md#providers).
- **A rejected `store()` was described as a rejected reload.** It calls no `onReloadFailure` listener
  and logs no `WARN`: it throws. The code has not changed.
- **`SECURITY.md`** says how to report a vulnerability.

## [0.5.0] — 2026-12-20

### Changed

- **The modelrack4j artifacts now bring LangChain4j 1.25.0** (community modules at
  `1.25.0-beta35`), up from `1.22.0`. This version carries the fix for LangChain4j's advisory
  GHSA-3465-jj5v-v897: see *Security* below. The upgrade changes nothing in this library's API,
  and no new jar reaches your classpath: the LangChain4j artifacts move to the new version, and
  Jackson and SLF4J move to the versions LangChain4j declares, `2.23.0` and `2.0.20`.
- **`modelrack4j-bom` no longer manages Jackson.** `0.4.0` set `jackson-core` and
  `jackson-databind` to `2.22.4`, because LangChain4j `1.22.0` brought `2.22.1`, which has known
  advisories. LangChain4j `1.25.0` brings `2.23.0` itself, and the OSV database lists no
  advisory against it, so after this upgrade you do not need the Jackson block from the `0.4.0`
  notes. An application that stays on `0.3.0` or `0.4.0` without the BOM still needs it.
- **What changes in the models a bundle holds**, from LangChain4j's release notes for `1.23.0`
  to `1.25.0`. These are the changes that reach the six providers here; read those notes for the
  rest.
  - **A streaming call reports an invalid request through `onError` (1.25.0, #7106).**
    `StreamingChatModel.chat(request, handler)` no longer throws for an invalid request, such as
    an unsupported parameter. The error goes to the handler's `onError`, which can run on the
    calling thread before `chat(...)` returns, so a `try`/`catch` around the call no longer sees
    it. Every provider here builds a streaming model when a block sets `streaming = true`. With
    `AiServices`, `TokenStream.start()` changes the same way.
  - **Media given by URL is no longer downloaded (1.24.1, #7267).** An Ollama model refuses an
    image or a PDF given by URL with `UnsupportedFeatureException`: create the content from a
    file or from bytes. A Gemini model passes an `http` or `https` URL to Gemini, which must be
    able to reach it. This is the fix for the advisory below.
  - **The OpenAI streaming model fails on an error sent inside the stream (1.23.0, #6722)**, and
    the error reaches `onError`.
  - **The JDK HTTP client uses HTTP/1.1 by default for an `http://` address (1.23.0, #6660)**,
    such as the usual `base-url` of an Ollama server on your own machine.
  - **Constants for retired models are removed from, or deprecated in, `OpenAiChatModelName`,
    `AnthropicChatModelName` and `MistralAiChatModelName`** (1.24.0, #6942; 1.25.0, #7353 and
    #7461). This library passes `model-name` to the provider as a string, so this matters only if
    your own code uses those enums. A retired model fails with any version of this library,
    though: LangChain4j's Javadoc says that OpenAI shut down `gpt-5-mini` on 2026-12-11, and
    names `gpt-6.1-terra` in its place, so the OpenAI example in the
    [provider catalogue](docs/manual/providers.md) now uses `gpt-6.1-terra`. If your
    configuration names `gpt-5-mini`, check it against OpenAI's list of models.

### Security

- **LangChain4j advisory GHSA-3465-jj5v-v897, and what it means for an application that uses
  modelrack4j.** LangChain4j published it on 2026-12-11: server-side request forgery and local
  file read through media URLs, rated High. Among the affected modules are
  `langchain4j-ollama` and `langchain4j-google-ai-gemini`, which `modelrack4j-provider-ollama`
  and `modelrack4j-provider-gemini` depend on. They are fixed in `1.24.1`, and this release
  brings `1.25.0`.

  **An application is exposed only if it sends a media URL that comes from its users to an
  Ollama or Gemini model**, for example an `ImageContent` or a `PdfFileContent` built from a URL
  that a user typed. modelrack4j itself builds no messages, so an application that sends only
  text, or only media it creates from files or bytes, is not exposed.

  These releases bring an affected module by default:

  | Release | LangChain4j | Brings an affected module through |
  |---|---|---|
  | `0.1.0` | `1.19.0` | `modelrack4j-provider-gemini` |
  | `0.2.0` | `1.20.0` | `modelrack4j-provider-gemini` |
  | `0.3.0` | `1.20.0` | `modelrack4j-provider-gemini` and `modelrack4j-provider-ollama` |
  | `0.4.0` | `1.22.0` | `modelrack4j-provider-gemini` and `modelrack4j-provider-ollama` |

  **To stay on one of these releases, import the two LangChain4j BOMs before
  `modelrack4j-bom`:**

  ```xml
  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>dev.langchain4j</groupId>
        <artifactId>langchain4j-bom</artifactId>
        <version>1.25.0</version>
        <type>pom</type>
        <scope>import</scope>
      </dependency>
      <dependency>
        <groupId>dev.langchain4j</groupId>
        <artifactId>langchain4j-community-bom</artifactId>
        <version>1.25.0-beta35</version>
        <type>pom</type>
        <scope>import</scope>
      </dependency>
      <dependency>
        <groupId>io.github.maxtrezzi</groupId>
        <artifactId>modelrack4j-bom</artifactId>
        <version>0.4.0</version> <!-- the release you use -->
        <type>pom</type>
        <scope>import</scope>
      </dependency>
    </dependencies>
  </dependencyManagement>
  ```

  **The order matters.** `modelrack4j-bom` imports the LangChain4j BOMs of its own release, and
  when two imported BOMs set the version of the same artifact, Maven takes the first. Written
  after `modelrack4j-bom`, the two new BOMs change nothing, and Maven does not warn:
  `langchain4j-ollama` stays at `1.22.0` with `0.4.0`. If you do not import `modelrack4j-bom`,
  import the two LangChain4j BOMs alone.

  With `0.4.0`, `modelrack4j-bom` also sets Jackson to `2.22.4`, below the `2.23.0` that
  LangChain4j `1.25.0` declares. To get `2.23.0`, import `com.fasterxml.jackson:jackson-bom`
  `2.23.0` before `modelrack4j-bom` too.

  **Do not set only `langchain4j-ollama` and `langchain4j-google-ai-gemini` to `1.25.0`.** It
  looks like the smaller change, but it leaves the rest of LangChain4j, `langchain4j-core`
  included, at the older version, and the modules do not work on it: with `0.4.0`, a Gemini model
  given an image by URL then fails with a `NoSuchMethodError`. Import the BOMs, which move every
  LangChain4j module together.

  Checked with every release from `0.1.0` to `0.4.0`: with the BOMs first, every provider builds
  its models on LangChain4j `1.25.0`. With `0.4.0`, requests also went to a test server on the
  same machine: without the BOMs, an Ollama model downloaded an image given by URL; with them, it
  refused the image with `UnsupportedFeatureException`.

  **Your own scanner may not report this advisory yet.** The check this project runs on every
  pull request reads the OSV database, and on 2026-12-20 that database did not list it, nine days
  after LangChain4j published it. Dependabot reads the GitHub Advisory Database, which did not
  list it either.

## [0.4.0] — 2026-10-28

### Added

- **`modelrack4j-provider-mistral`, a sixth provider**, on the stable `langchain4j-mistral-ai`
  module. It builds a chat model, a streaming chat model and a moderation model, so it is the
  second provider that can moderate. It has no token counter, so `token-window` memory is
  refused and `message-window` is the way to bound a conversation. `api-key` is required, and
  `base-url` is optional:

  ```hocon
  llm.MI {
    provider   = mistral
    api-key    = ${MISTRAL_API_KEY}
    model-name = "mistral-small-latest"
    moderation { enabled = true }
  }
  ```

  The moderation model is `mistral-moderation-latest`, not the block's `model-name`, which
  names a chat model. It adds three jars to core's: `langchain4j-mistral-ai` and the two HTTP
  client jars the OpenAI and Ollama providers already bring.

- **Listeners on the models the registry builds.** `LlmRegistry.Builder` has
  `chatModelListeners(...)` and `moderationModelListeners(...)`, each a function from a
  configuration to its LangChain4j listeners. The registry calls it for each bundle it builds,
  at `build()` and at every reload that changes that configuration, so the listeners survive
  reloads. The chat listeners go to the chat model and to the streaming chat model:

  ```java
  var registry = LlmRegistry.builder()
          .configFiles(List.of(path))
          .chatModelListeners(config -> List.of(new RequestLogger(config.name())))
          .build();
  ```

  A listener is not told which configuration it observes, which is why the function receives
  the configuration. Listeners are not part of `LlmConfig`, so they never make a block look
  changed. A function that throws or returns `null` is reported as a
  `ConfigValidationException` naming the configuration.

- **`ModelContext` and three methods on `ProviderFactory`** for a provider of your own:
  `createChatModel`, `createStreamingChatModel` and `createModerationModel` each have a second
  form that also takes a `ModelContext`, which carries the listeners. The registry calls that
  form. **This does not break an existing factory:** the new methods have defaults that call
  the old ones. Such a factory builds its models without the listeners, so when an application
  registers listeners, the registry sees that a model does not report them and refuses the
  configuration with a message that names the provider. To support listeners, override the
  new methods and pass the listeners to each model's builder. A factory that writes the old
  method as a call to the new one and forgets to override the new one is refused with an
  `IllegalStateException` naming the method, rather than recursing. Checked with the released
  `modelrack4j-provider-openai` `0.3.0`: on this version's core it builds every model as
  before, and is refused, with that message, only when listeners are registered.

### Changed

- **Built against LangChain4j 1.22.0** (community modules at `1.22.0-beta32`), up from
  `1.20.0`. The upgrade itself changes nothing in this library's API, and no new jar reaches
  your classpath: the
  LangChain4j artifacts move to the new version, and the GLM provider brings Guava
  `33.7.2-jre` instead of `33.6.0-jre`. Guava now brings the same `org.jspecify:jspecify`
  as `langchain4j-core`, `1.0.1`, so this project no longer pins it.
- **`modelrack4j-bom` no longer manages JUnit, AssertJ or Awaitility.** The BOM inherited them
  from this project's build, so an application that imported it had its test libraries'
  versions chosen for it — JUnit `6.1.3` and AssertJ `3.27.7` with `0.3.0`. It still manages the
  modelrack4j artifacts, Jackson, LangChain4j, Typesafe Config and SLF4J. If your build declares
  JUnit or AssertJ without a version and relied on the BOM for it, Maven now reports the version
  as missing: give the version yourself, or import `org.junit:junit-bom`.
- **The message that refuses `moderation.enabled = true`** on a provider without a moderation
  model now names both providers that have one, `openai` and `mistral`, instead of "an
  OpenAI-family configuration". Code that matches on the old wording needs updating.

### Fixed

- **A custom-properties handler now runs before any model of its configuration is built.** It
  ran after them, so a configuration the handler rejected first built models that were then
  thrown away. No model from a rejected configuration was ever used; the change only stops
  building them.
- **A reload listener that throws an `Error` no longer stops hot reload.** A listener that
  failed an `assert`, or reached a class missing from the classpath, threw an `AssertionError`
  or a `LinkageError`, and on the watcher thread that ended the thread: every later change to
  the files was ignored, and only `System.err` said so. Such an error is now logged like any
  other exception from a listener, and the other listeners still run. The same holds for an
  error of that kind from your own code while a reload is built — a custom-properties handler,
  a listener function, a `ConfigSource`. If the watcher thread stops anyway, it now says so in
  your logs.
- **A `store()` whose `write()` throws an `Error` now puts the previous configuration back.**
  The new configuration is applied before the layer is written, and only an exception undid
  that. An `AssertionError` or a `LinkageError` from your own `WritableConfigSource.write()`
  left the new configuration live although nothing was stored, so what the application ran
  and what the layer held disagreed until the next reload.
- **`store()` now recognises an `include` that does not start a line**, such as
  `llm { include "a.conf" }`. For a layer reached through a symbolic link, a text using that
  form was validated against the file next to the link's target, while it is read with the
  one next to the link; such a store is now refused, like the one with the include on a line
  of its own.
- **An unknown `memory.type` now names its block and where it was set**, as every other
  validation message does: `llm.SL.memory.type is 'sliding-window'`, followed by the file and
  the line.

### Security

- **Jackson 2.22.1 has seven known advisories, and LangChain4j 1.22.0 brings it.**
  `langchain4j-core` declares `jackson-core` and `jackson-databind` `2.22.1`, which the OSV
  database lists under GHSA-7hhh-6rmp-j9qf, GHSA-p6pp-m3f8-5c89, GHSA-cxp5-3px4-pw24,
  GHSA-gx83-3vf8-gh7j, GHSA-q4xh-88c3-wmh7, GHSA-wjgm-6hv5-3cvf and GHSA-wv8q-qhhj-9h54. Five
  are rated high, and most are a denial of service while parsing JSON. All are fixed in
  `2.22.3`. **`0.3.0` brings the same version.**

  `modelrack4j-bom` now manages both at `2.22.4`, so an application that imports the BOM gets
  the fixed version with nothing else to do. An application that adds the modelrack4j
  artifacts without the BOM still gets `2.22.1` from LangChain4j, because Maven applies only the
  application's own `dependencyManagement`. Import the BOM, or manage Jackson yourself:

  ```xml
  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>com.fasterxml.jackson</groupId>
        <artifactId>jackson-bom</artifactId>
        <version>2.22.4</version>
        <type>pom</type>
        <scope>import</scope>
      </dependency>
    </dependencies>
  </dependencyManagement>
  ```

  On `0.3.0`, the same block fixes it. Every pull request is now checked for dependencies with a
  known vulnerability, and `dev` and `main` are checked every week.

### Documentation and examples

- **A catalogue of providers and compatible services**, `docs/manual/providers.md`. It answers
  "does it work with Kimi, DeepSeek, Groq…?": one row per service, with `provider =`, the
  `base-url`, an example, and how sure the row is — a module of its own, tested by hand on a
  date, or only declared compatible by the vendor. It also says what a service reached through
  `openai` cannot do, and which services have no row. Every block on the page is also in
  `modelrack4j-examples/src/main/resources/catalog.conf`, and a test loads both, with
  placeholder keys, and checks that they agree.

## [0.3.0] — 2026-10-04

### Added

- **`modelrack4j-provider-ollama`, a fifth provider**, for a model on an Ollama server you run
  yourself, on the stable `langchain4j-ollama` module. It builds a chat model and a streaming
  chat model; like GLM, it has no moderation model and no token counter, so `token-window`
  memory is refused and `message-window` is the way to bound a conversation. It takes no key,
  so a block that sets `api-key` is refused, and it has no default address, so `base-url` is
  required:

  ```hocon
  llm.LOCAL {
    provider   = ollama
    base-url   = "http://localhost:11434"
    model-name = "llama3.2"
  }
  ```

  It adds three jars to core's: `langchain4j-ollama` and the two HTTP client jars the OpenAI
  provider already brings.

- **A seventh example, `LocalDevelopment`** (`./run-local.sh`), free: one production file on
  OpenAI, unchanged, and a development file above it that moves the same block to Ollama and
  clears the key with `api-key = null`.

- **`local-models.conf`, for trying the library with no key.** Given to `./run-chat.sh` or
  `./run-council.sh`, it reaches a local Ollama server twice — through `provider = ollama`, and
  through `provider = openai` with a `base-url`, which is how any OpenAI-compatible server is
  reached. The two scripts no longer ask for the Anthropic and OpenAI keys when they are given
  a configuration file of your own.

- **`base-url`: the server a block calls.** A new optional key. Without it, each provider calls
  the vendor's own address, as before. With it, every model the block builds calls that
  address instead — the chat model, the streaming model, the moderation model and a remote
  token counter — so a block behind a proxy sends nothing to the vendor directly. A change to
  `base-url` is a configuration change, and a reload rebuilds that bundle. `toString()` prints
  it with any user-info (`user:secret@`) replaced by `***`.

  With `provider = openai`, this reaches a server of your own that speaks the OpenAI protocol —
  LocalAI, llama.cpp, vLLM, LM Studio, Ollama — and such a block needs no `api-key` unless the
  server checks one:

  ```hocon
  llm.LOCAL {
    provider   = openai
    base-url   = "http://localhost:11434/v1"
    model-name = "llama3.2"
  }
  ```

  ([ADR-0062](docs/adr/0062-a-provider-declares-its-key-requirements.md))

- **`KeyRequirement`, and `ProviderFactory.apiKeyRequirement()` and `baseUrlRequirement()`.**
  A provider declares whether a block may set each key and whether it must: `FORBIDDEN`,
  `OPTIONAL` or `MANDATORY`. Core checks both when the configuration loads and refuses a block
  that breaks them, in the same words for every provider:

  ```
  llm.SL has no api-key, but provider 'anthropic' requires one. Set api-key in this block.
  ```

### Changed

- **`api-key` is no longer required by every block.** `anthropic`, `gemini` and `glm` still
  require it. `openai` does not, because a server of your own may not need one; an `openai`
  block with neither `api-key` nor `base-url` is refused, since it would call `api.openai.com`
  without a key. **Every configuration that loads under `0.2.0` still loads.**

- **`LlmConfig.apiKey()` returns `Optional<String>`, and `LlmConfig` has a new component,
  `Optional<String> baseUrl()`, after it.** This breaks code that reads the key as a `String`,
  and code that calls the record's constructor. To migrate:

  ```java
  String key = config.apiKey().orElseThrow();   // where your provider requires one
  config.apiKey().ifPresent(builder::apiKey);   // where the key is optional
  ```

  A constructor call takes the two values as `Optional`s, in this order:
  `…, provider, Optional.of(key), Optional.empty(), modelName, …`.

- **A `ProviderFactory` of your own must implement `apiKeyRequirement()` and
  `baseUrlRequirement()`.** Neither has a default, on purpose: any default would be wrong for
  some provider, and `MANDATORY` would refuse every block of a provider that takes no key.
  Return `MANDATORY` and `OPTIONAL` to keep what `0.2.0` did.

  **A factory compiled against `0.2.0` also fails at run time**, not only when you recompile
  it. As soon as a block names its provider, `build()` or `reload()` refuses the configuration
  with a `ConfigValidationException`:

  ```
  llm.SL: provider 'openai' does not implement the api-key requirement, so it was built for
  an older modelrack4j. Rebuild it against this version.
  ```

  A reload that fails this way is reported like any other rejected reload, and the previous
  configuration stays live. Its calls to `config.apiKey()` are broken too, because the return
  type changed. A provider jar built for `0.2.0` cannot be used with this version: rebuild it.

### Fixed

- **A provider jar that does not match the classes on the classpath no longer stops hot
  reload.** A jar built against another version of modelrack4j or LangChain4j can throw a
  `NoSuchMethodError` or a `NoClassDefFoundError` while its models are built. That is an
  `Error`, not an exception, so it used to escape `reload()`, and on the watcher thread it
  ended the watching: later edits to the files were no longer applied. It is now a `ConfigValidationException` that names the
  provider and the error, the reload is rejected like any other, and the previous
  configuration stays live.

## [0.2.0] — 2026-09-07

### Security

- **`LlmConfig.toString()` no longer prints the API key.** It renders `apiKey=***` and keeps
  every other component. The value in that field is the credential after substitution — the
  real key, not the `${VAR}` your file was written with — so the `toString()` a record
  generates would put it in any log line that printed a config or a bundle. `equals` and
  `hashCode` are unchanged and still compare the key, so rotating a credential is still a
  configuration change that triggers a reload. If you need the value in your own logs, print
  the fields you want rather than the record
  ([ADR-0047](docs/adr/0047-redact-the-credential-from-llmconfig-tostring.md)). The security
  advisory, which covers this and a similar flaw fixed in `0.6.0`, is
  [GHSA-5ch6-985w-ccvr](https://github.com/maxtrezzi/modelrack4j/security/advisories/GHSA-5ch6-985w-ccvr).

### Added

- **`custom-properties`: values of your own, carried inside the block they belong to.** A named
  configuration may now hold a `custom-properties` section — a prompt id, a retry count, an
  escalation delay. The library renders it as JSON and never reads inside it;
  `LlmBundle.customPropertiesText()` hands you the text, and gives `{}` when the file has no
  such block, so it is always something a parser will accept.

  Register a `CustomPropertiesHandler` and it becomes an object of yours:

  ```java
  LlmRegistry<SupportProps> registry = LlmRegistry.builder()
          .configFiles(List.of(base, local))
          .customPropertiesHandler(config -> mapper.readValue(
                  config.customPropertiesText(), SupportProps.class))
          .build();

  SupportProps props = registry.get("SUPPORT").customProperties();
  ```

  The handler is the reason to keep these values here rather than in a file of your own:
  **parsing is validation**. It runs inside the reload, so a property your application cannot
  use is rejected in the same swap as the model it belongs to — the reload changes nothing, the
  previous configuration stays live, and `onReloadFailure` reports it. A `store()` carrying one
  writes nothing. The handler receives the whole `LlmConfig`, so a rule can depend on the
  block's name or its provider, and it is called for every configuration, including one with no
  such block. Keep it quick: it runs while the reload holds the registry's lock
  ([ADR-0055](docs/adr/0055-custom-properties-are-carried-as-text.md)).

- **`LlmRegistry.writableSources()`**, the layers this registry may write, in `sources()`
  order. An application that lets a user edit configuration has to name the layer it may
  write, and until now it either kept that reference beside the registry or filtered
  `sources()` with an `instanceof` of its own:

  ```java
  WritableConfigSource userLayer = registry.writableSources().get(0);
  registry.store(userLayer, editedText);
  ```

  A list rather than one value, because a registry may be built with any number of writable
  layers and the library will not guess which of two you meant; empty when none is writable,
  which is an ordinary registry rather than a mistake
  ([ADR-0060](docs/adr/0060-the-registry-hands-over-its-writable-layers.md)).

- **`ProviderFactory.supportsModeration()`**, a `default` method returning `true`. A provider
  reports whether it can build a `ModerationModel`, and core turns that into the rejection
  and its message. Your own factory keeps working unchanged: it does not override the method,
  core lets the configuration through, and a missing model is still caught when
  `createModerationModel` returns empty. Override it to `false` and your users get a clearer
  message, sooner
  ([ADR-0048](docs/adr/0048-providers-report-capabilities-core-enforces-them.md)).

- **`LlmRegistry.sources()`**, the layers the registry was built from, lowest precedence first
  and unmodifiable. It gives an application its writable layer back instead of making it carry
  that reference beside the registry. The same list was already on `ReloadFailure.sources()`,
  which is the one path an application is least likely to have written. Write a layer found
  this way through `store(...)`, never through its own `write(String)`: writing it directly
  stores text that nothing validated, and leaves the registry serving the previous
  configuration until something reloads it.

### Changed

- **A key this library's schema does not know is now an error.** Before, a misspelling such as
  `temperatur` or `timeuot` was ignored in silence: the value you wrote did nothing and the
  default applied instead. The configuration is now rejected, with every offending key named
  together with the layer and line it came from:

  ```
  llm.SL has 2 keys this library does not know:
    temperatur (base.conf: 5)
    timeuot (overrides.conf: 2)
  ```

  **This can stop a configuration that loads under `0.1.0` from loading.** If a block of yours
  carries values your own application reads, move them into that block's `custom-properties`
  section, which is never checked. A key a higher layer clears with `= null` is not reported,
  and the rule applies at every depth, so a misspelling inside `memory` is named as
  `memory.max-mesages`. A key belonging to the other memory type — `max-messages` beside
  `type = token-window` — is refused in its own words instead, because the library knows that
  key and only the block's type makes it wrong
  ([ADR-0056](docs/adr/0056-an-unknown-key-is-an-error.md)).

- **`LlmRegistry`, `LlmBundle` and `LlmSnapshot` take a type parameter**, which is what a
  registered `CustomPropertiesHandler` fills in. `LlmRegistry.builder()` returns a
  `Builder<Void>`, and `customPropertiesHandler(...)` changes the builder's type, so nothing
  has to be declared in advance:

  ```java
  var registry = LlmRegistry.builder().configFiles(files).build();   // LlmRegistry<Void>
  ```

  **Existing code may need a change.** Writing the type without an argument still compiles, but
  a raw type erases every generic member of the class, including the `Optional<ReloadChange>`
  that `reload()` and `store()` return — so `registry.reload().orElseThrow().updated()` stops
  compiling against a raw `LlmRegistry`. Write `LlmRegistry<Void>`, or `var` for a local. An
  incremental build hides it: Maven does not recompile a source it thinks is unchanged, so
  `mvn compile` after the upgrade can pass while `clean compile` fails. `LlmConfig` is
  unchanged, so a `ProviderFactory` of your own needs nothing
  ([ADR-0059](docs/adr/0059-the-generic-registry-is-a-source-break.md)).

- **A configuration that defines no names is now valid.** An empty file, a file holding only
  comments, and an `llm {}` block all build a registry with nothing in it: `names()` is empty
  and `get(...)` throws `UnknownConfigurationException`. Before, each was refused at startup.
  Whether an empty configuration is a problem depends on what your application needs, which the
  library cannot know, so check for what you require:

  ```java
  if (!registry.names().contains("SL")) { throw new IllegalStateException("no SL"); }
  ```

  This is also what lets a reload remove the *last* configuration — which was refused before,
  leaving the registry serving a name no layer defined any more
  ([ADR-0057](docs/adr/0057-an-empty-configuration-is-valid.md)).

- **`= null` on a whole configuration now says why it is refused.** `llm.SL = null` in a higher
  layer answered with a message about an internal value type; it now says that a configuration
  cannot be removed from a higher layer, that `null` clears a value inside a block rather than
  the block itself, and where to remove it instead. `llm = null` is refused in the same terms.
  Clearing a *value* with `= null` is unchanged and works at every depth, inside
  `custom-properties` too ([ADR-0058](docs/adr/0058-null-does-not-remove-a-configuration.md)).

- **Breaking: a layer that cannot be read or written now throws `ConfigAccessException`, not
  `ConfigValidationException`.** The new type is public, unchecked, and deliberately **not** a
  subclass of the old one, so catching one never catches the other. It comes from a file that
  is missing or unreadable — at `build()`, at `reload()`, and from `ConfigSource.text()` — and
  from a store that cannot write: no parent directory, an unwritable directory, a full disk, a
  move that fails. Everything about the *text* stays `ConfigValidationException`: a malformed
  block, a value out of range, an unresolved substitution, a provider that rejects its
  configuration, and the refusal of a symbolic link whose `include` cannot be validated
  honestly.

  **Migration:** if you catch `ConfigValidationException` around `build()`, `reload()`,
  `store()` or `storeIfUnchanged()` and want the old behaviour, catch both types. If you turn
  these into HTTP responses, this is the change that lets you answer `400` for one and `503`
  or `500` for the other — which is why it was made. A `ConfigSource` of your own should throw
  the new type from `text()` and `write(String)` when the medium fails; one that still throws
  `ConfigValidationException` compiles and behaves as before
  ([ADR-0053](docs/adr/0053-a-separate-exception-for-a-layer-that-cannot-be-reached.md)).
- Enabling `moderation.enabled = true` on Anthropic, Gemini or GLM is now refused by core
  rather than by each provider. The failure and the type are the same
  (`ConfigValidationException`, before any model is built); the wording changed from
  *"has no moderation model"* to *"ships no moderation model"*. Only code asserting on that
  exact string is affected.
- A provider that reports token counting and then supplies no estimator is now refused with
  the same wording as the other two capabilities: *"produced no token count estimator"*
  instead of *"supplied no token count estimator"*. The failure and the type are unchanged.
  Only code asserting on that exact string is affected.

- **A GLM `api-key` must have the form `id.secret`, and its secret half must be at least 16
  bytes.** The check runs when the configuration loads and throws `ConfigValidationException`
  naming the block. The reason it is worth a rule: GLM does not send your key, it splits the
  key on `.` and signs a token with the two halves, so a key of another shape failed while the
  first request was assembled — as an `ArrayIndexOutOfBoundsException` or a JWT signing error,
  neither of them a `LangChain4jException`, and neither mentioning a key. Both limits are read
  off the provider's own code, so a key this check refuses could never have completed a call
  ([ADR-0049](docs/adr/0049-validate-a-credentials-shape-when-the-provider-requires-it.md)).

- **A store that cannot write a file layer now says that the *directory* is what it could not
  write.** The message was `Cannot write the configuration beside <file>: <cause>`, and the
  cause named the temporary file the write goes through — a path the caller never saw, and
  one that was never even created when the directory is what refused. It now names the
  directory, says that storing needs *that* to be writable rather than the file, and says what
  the path in the cause is. Making the file itself read-only has always left a store working,
  because the new text is written beside the target and moved onto it; the reference now says
  so.
  Only code asserting on the exact string is affected.
- **A commit that fails on a path reached through a symbolic link now names the file the
  write replaces.** `Cannot replace the configuration file <link>` sent the reader to look at
  the permissions of the link while the failure was on the file it resolves to — which is the
  read-only mounted target this library follows links for in the first place. The message now
  adds `(resolved to <path>, which is the file a write replaces)` when the two differ.
- **`StaleLayerException` says what its comparison includes.** The message adds that the
  comparison is character for character and includes the final newline. A refusal nobody
  caused — an `expected` that came back from a shell `$(cat layer.conf)`, or from an HTTP
  client that trimmed the body — then explains itself instead of looking like a fault in the
  check. `layerId()` and `current()` are unchanged.

- **Built against LangChain4j 1.20.0** (community modules at `1.20.0-beta30`), up from
  `1.19.0`. Nothing in this library's API changes. One thing reaches your classpath: the
  `langchain4j` aggregate, which core needs for `ChatMemoryProvider`, now also brings
  `io.smallrye.reactive:mutiny-zero` (58 KB). That jar backs the non-blocking AI Service
  methods added upstream in `1.20.0`. It is deliberately not excluded, so you can use them.
  If you manage `org.jspecify:jspecify` yourself, note that `langchain4j-core` moved to
  `1.0.1` while Guava — which the GLM module pulls in — still brings `1.0.0`; this project
  pins `1.0.1`.

### Fixed

- **A configuration path with no parent directory no longer loses the files it includes.**
  `configFiles(List.of(Path.of("app.conf")))` — a bare file name, with no directory in front of
  it — left the parser without a directory to resolve `include "sibling.conf"` against, so the
  included file was skipped. An include is optional by default, so nothing was reported: a
  required key from the included file failed later with a confusing message, and an optional one
  simply took its default. Paths with a directory in them, such as `conf/app.conf`, were never
  affected, and neither were the file watcher or `store()`. A path is now made absolute where it
  is stored, which also means two spellings of the same file — `a.conf` and `./a.conf` — are one
  layer rather than two: before, they reported the same name and still counted as different
  sources, so `store()` through the second spelling was refused.
- **`watch(true)` now works with layers given to `sources(...)`.** It watches the layers that
  are files — `ConfigSource.ofFile(...)` and `ConfigSource.ofWritableFile(...)` — and ignores
  the others; it still refuses to start when no layer is a file at all, and the message now
  names the layers instead of the builder method. Before, `sources(...)` made `watch(true)`
  throw even when every layer was a file, so an application could not both `store` a layer and
  watch for hand edits without building a `FileChangeNotifier` itself, repeating each path in
  a second list. That workaround still works and is no longer needed
  ([ADR-0050](docs/adr/0050-watch-the-file-layers-whichever-method-supplied-them.md)).
- A `ProviderFactory` returning `null` where the SPI declares `Optional` failed with a bare
  `NullPointerException` instead of a configuration error, for
  `createTokenCountEstimator` only — `createStreamingChatModel` and `createModerationModel`
  were already checked. All three now report the block and the provider. This affects
  factories outside this repository; the four shipped here all return an `Optional`.
- A store that failed while writing its temporary file left that file behind, beside the
  configuration, with nothing able to remove it. It is now deleted on every failure path.
- `WritableFileConfigSource` tested for the layer's presence in a way that followed symbolic
  links, so a link pointing at itself or around a cycle was treated as a file that is not
  there instead of one that cannot be resolved. The check no longer follows the final link.
- In the `ThreeModelCouncil` example, one model failing to answer ended the whole session and
  discarded the answers already printed — so an expired key on one provider cost every answer
  in the round, including the ones already paid for. The failure is now reported against the
  model that produced it, the remaining models still answer, and a round that lost a member
  says so.

## [0.1.0] — 2026-09-02

The first release. Everything below is new, so it is grouped by what it gives you rather
than listed as one long **Added** block.

### The registry

- `LlmRegistry`, built from a list of HOCON layers given **lowest precedence first**, merged
  into one snapshot and resolved exactly once after merging — so a `${VAR}` in a lower layer
  that a higher layer overrides never has to resolve.
- A layer does not have to be a file. `Builder.configFiles(List<Path>)` is the shorthand for
  the common case; `Builder.sources(List<ConfigSource>)` takes layers from anywhere, so a
  configuration can live in a database row or come from a configuration service, and files
  and other sources mix in one list. A `ConfigSource` is an id and its text, and the id is a
  label for error messages rather than an address the library resolves.
- `registry.get(name)` returns the current `LlmBundle`; `names()` lists what is configured.
- `registry.snapshot()` returns an `LlmSnapshot`: one generation held still, so several
  lookups are guaranteed to agree with each other. `get()` reads the live configuration on
  every call, so a reload can land between two consecutive calls — rare, reproducible, and a
  correctness hazard where several models must be consistent. A snapshot never updates:
  take one per unit of work.
  Bundles are keyed by **configuration name**, never provider name, so two names may share
  one provider and differ only in parameters.
- `LlmBundle` carries a `ChatModel` plus an `Optional` `StreamingChatModel`,
  `ModerationModel` and `ChatMemoryProvider`, each present only when configured and
  supported.
- `LlmConfig` and the sealed `MemoryConfig` are validating records: an instance that exists
  is valid.
- An optional `description` key on each named block: one short line saying what the
  configuration is for, surfaced through `LlmConfig.description()`. Nothing in the library
  reads it. A present-but-blank description is rejected; `description = null` in a higher
  layer clears a description set in a lower layer.
- Configuration errors are `ConfigValidationException` and name the offending block; an
  unknown name is `UnknownConfigurationException`.

### Hot reload

- `Builder.watch(boolean)` (off by default) and `Builder.debounce(Duration)` (300 ms), for
  layers given as files.
- `registry.reload()` re-reads every layer on demand and returns what changed, or an empty
  `Optional` when nothing did. It is what a layer nothing can watch — a database row — uses
  instead of the watcher, and it throws when the new configuration is rejected, leaving the
  previous one live. Reloads run one at a time, no matter who asks for one; readers never wait.
- `registry.store(layer, text)` writes a layer back: it validates the whole configuration
  against the new text, applies it, and only then stores it, so a text that would not load is
  refused with nothing written and nothing changed. If storing fails, the previous
  configuration comes back and the call throws. A store fires no reload listener — the caller
  made the change and is given it back as the return value — and a file watcher waking up
  afterwards finds the configuration already live and publishes nothing. The target must be a
  `WritableConfigSource`, which `ConfigSource.ofWritableFile(Path)` provides for a file;
  reading a layer says nothing about whether it may be written.
- `registry.storeIfUnchanged(layer, expected, text)` is the same, but only while the layer
  still holds `expected`, compared character for character. Otherwise it throws
  `StaleLayerException`, which carries the text the layer holds now, to apply the change to
  and try again. Use it wherever more than one writer is possible: a plain `store` is atomic
  against reloads and other stores, but it cannot hold your read and your store together.
- `ChangeNotifier` is the extension point for telling the registry that configuration
  changed by a mechanism the library does not provide, such as a database `LISTEN`/`NOTIFY`.
  `Builder.watch(true)` builds the file one for you. That one is `FileChangeNotifier`, and it
  is public: build it yourself with `FileChangeNotifier.of(files, debounce)` and pass it to
  `Builder.notifier(...)` when only some of your layers are files, so the file half is still
  watched. A `close()` must not wait forever — it can be called while a reload is running.
- Reload is **atomic across the whole snapshot**: parse, validate and build every changed
  bundle in a staging area, then swap one reference. Any failure anywhere swaps nothing and
  fires `onReloadFailure` once, leaving the previous snapshot live.
- Every rejected reload is logged at `WARN` with its cause, whether or not an
  `onReloadFailure` listener is registered.
- Exactly one `onReload(ReloadChange)` per successful reload, carrying `updated`, `added`
  and `removed` name sets — never one callback per name.
- Unchanged blocks keep the same bundle instance; the diff is record equality on the parsed
  config.
- The watcher handles temp-file-then-rename saves, Kubernetes ConfigMap symlink swaps, and a
  watched directory being deleted and recreated.
- A name removed from configuration is removed from the registry. Superseded bundles are not
  closed — in-flight requests may still hold them.
- `LlmRegistry` is `AutoCloseable`; closing stops the notifier, and with it the daemon
  watcher thread when watching was enabled.

### Providers

- `modelrack4j-provider-openai`, `-anthropic`, `-gemini` and `-glm`, each discovered through
  `ServiceLoader`. Core depends on no provider artifact.
- Capability validation at load time: moderation is rejected on the three providers whose
  LangChain4j module ships no `ModerationModel`.
- Token-window memory follows the provider's counting cost — built freely where counting is
  local (OpenAI), opt-in via `allow-remote-token-counting` where it is a billed HTTP call
  (Anthropic, Gemini), and rejected outright where no estimator exists (GLM).
- `ProviderFactory` is the SPI for adding your own.

### Documentation and examples

- A manual in `docs/manual/`: a tutorial built on the runnable examples, and a reference for
  the schema, the API, reload semantics, the provider matrix and troubleshooting.
- `AtomicSnapshot`, an example that demonstrates snapshot-wide reload atomicity: four threads
  sample two models while one save changes both, once through two `get()` calls and once
  through a shared `snapshot()`. The `snapshot()` column never shows a mixed pair; the
  `get()` column occasionally does, and `registry.snapshot()` is how a caller avoids that.
  Needs no API key and sends no request, so it costs nothing to run.
- `ProviderSwap`, an example that changes a running application's provider by editing a file
  and asks the same question again through the same call site.
- `ConsoleChat`, an interactive example: a menu of every configured model, chat with the one
  you pick, `/menu` to switch, `/exit` to leave. Watches its configuration files, so editing
  one while it runs changes the menu underneath you. `/tools` answers through an `AiServices`
  proxy with a `@Tool` method instead of calling the model directly — built on the bundle
  that turn fetched, which is how a reload reaches code that uses `AiServices`.
- `ThreeModelCouncil`, an example that asks one question of three models configured together
  and prints the three answers, with no provider branch anywhere in the code. The questions
  are read from standard input, one after another, until you type `/exit`. There is no
  default question, because each one costs a request per model.
- `DatabaseSource`, an example whose configuration is held in memory rather than in a file,
  standing in for a database row, driven by the application itself. It shows every answer
  `reload()` gives — a name added, a name updated, nothing changed, and a rejected reload
  after which the previous configuration is still live — and then the same rejected change
  through `store()`, which refuses it before the row is written rather than after. It needs
  no key.
- One script per example at the repository root — `run-atomic.sh`, `run-database.sh`,
  `run-swap.sh`, `run-chat.sh`, `run-council.sh`. Each installs the project first if it has
  to, because `exec:java` resolves `modelrack4j-core` from `~/.m2` rather than from the
  reactor, and each
  `--help` says what that example shows, what it costs, which keys it needs and the plain
  `mvn` command for Windows, where there are no `.bat` counterparts. They also keep the JDK
  warning about `sun.misc.Unsafe` out of the example's output: `exec:java` runs inside the
  Maven process, and it is Maven's own bundled Guava that triggers it, not this project.
- The configuration the file-driven examples read is `examples.conf`. It was called
  `council.conf`, which named only one of the two examples that use it.
- The bundled examples set no `temperature` on their Anthropic blocks. Anthropic has
  deprecated a non-default `temperature` on `claude-sonnet-5`, where the model's adaptive
  thinking controls its own sampling and the API answers a non-default value with a 400. If
  you copied `examples.conf` from an earlier draft, remove that line. `gpt-5.1` still accepts
  one.

### Build and artifacts

- Java 17 baseline, built and tested on JDK 17, 21 and 25.
- Built against LangChain4j 1.19.0, with both the stable and community BOMs imported.
- `modelrack4j-bom` versions every artifact from one coordinate.
- Sources and javadoc jars attach to each of the five modules that produce a jar — core and
  the four providers. The parent and `modelrack4j-bom` publish as POMs.
- `LICENSE` and a `NOTICE` file ship inside `META-INF/` of every jar. The `NOTICE` is four
  lines and stays that way on purpose: Apache 2.0 §4(d) requires anyone redistributing this
  library, or a derivative of it, to carry its attribution along.
- Integration tests are off unless `-Pintegration` is passed, and each skips itself when its
  own API key is absent.

### Known limitations

- **macOS reload latency is unmeasured.** The JDK's `WatchService` is polling-based there;
  the figures in the README come from one Linux machine, which is named beside them.
- Moderation is silently ignored by LangChain4j on the `AiServices` streaming path
  ([langchain4j#2779](https://github.com/langchain4j/langchain4j/issues/2779)).
- GLM has no whole-call timeout: its client's `callTimeout` and `writeTimeout` are
  deprecated upstream, so `timeout` maps to connect and read only.
- No `EmbeddingModel`, and no `ReloadableChatModel` hot-swap wrapper — both deliberate, see
  the README's scope section.

<!--
  The tag is created after the release is published, never before: Maven Central accepts a
  version once and forever, so a tag written first would be a promise the publish might not
  keep (ADR-0045).
-->
[0.7.0]: https://github.com/maxtrezzi/modelrack4j/releases/tag/v0.7.0
[0.6.0]: https://github.com/maxtrezzi/modelrack4j/releases/tag/v0.6.0
[0.5.0]: https://github.com/maxtrezzi/modelrack4j/releases/tag/v0.5.0
[0.4.0]: https://github.com/maxtrezzi/modelrack4j/releases/tag/v0.4.0
[0.3.0]: https://github.com/maxtrezzi/modelrack4j/releases/tag/v0.3.0
[0.2.0]: https://github.com/maxtrezzi/modelrack4j/releases/tag/v0.2.0
[0.1.0]: https://github.com/maxtrezzi/modelrack4j/releases/tag/v0.1.0
