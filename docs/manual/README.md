# The modelrack4j manual

Two parts, with different jobs. Read the first one at a keyboard; come back to the second
when you need an answer. Two more pages list the services the library can reach, and show how to
test your application without calling one.

| | For | Read it |
|---|---|---|
| **[Part 1 — Tutorial](part-1-tutorial.md)** | Someone who has not used the library | Start to finish, running the commands. About forty minutes. Six of its ten steps run offline; four send real requests — a dozen short prompts in total, or none at all with a model on your own machine. |
| **[Part 2 — Reference](part-2-reference.md)** | Someone using it | By section. Every configuration key, every method, exactly what a reload guarantees, and a troubleshooting table. |
| **[Providers and compatible services](providers.md)** | Someone choosing a service | When you ask "does it work with Kimi, DeepSeek, Groq…?". One row per service, with its address, an example, and whether it was tested or only declared by the vendor. |
| **[Testing your application](testing.md)** | Someone who writes tests | When your tests should run offline and cost nothing. Code to copy, for a configuration file, a reload, and a model that fails. |

The tutorial builds on the runnable examples in
[`modelrack4j-examples`](../../modelrack4j-examples). Nothing in it is pseudo-code — every
command was run and every output block is a real capture.

Two tables cover them, with different jobs, and this page keeps neither. The root README's
[Runnable examples](../../README.md#runnable-examples) says what each one shows and what it
costs to run, and links to each source file. [Part 2's
Examples](part-2-reference.md#examples) says what claim each one pins down and which
credentials it needs.

The one worth knowing here: **five of the eight are free.** `AtomicSnapshot`, `DatabaseSource`,
`CustomProperties` and `KeyRules` send no request at all, and `LocalDevelopment` sends one only
to an Ollama server of your own, so none of them needs a credential or costs anything — start with
any of them if you only want to see something work. `ConsoleChat` and `ThreeModelCouncil` are
free too when you give them `local-models.conf`, which reaches a local Ollama server both
through its own provider and through the OpenAI protocol.

## What lives where

This manual is for **users** of the library. Two other sets of documents exist and are not
duplicates of it:

| | Answers |
|---|---|
| [`docs/adr/`](../adr/README.md) | *Why* is it built this way? What was rejected? |
| [`docs/tasks/`](../tasks/README.md) | What is done, what is next, what is waiting on a decision? |
| [`README.md`](../../README.md) | What is this, do I need it, and how do I start? |

Where the manual and an ADR disagree about a *decision*, the ADR is authoritative and the
manual has drifted — please report it.
