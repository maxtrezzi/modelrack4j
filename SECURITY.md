# Security

## Reporting a vulnerability

**Please do not describe a vulnerability in a public issue, pull request or discussion.**

1. If the [Security tab](https://github.com/maxtrezzi/modelrack4j/security) of this repository
   shows a **Report a vulnerability** button, use it. The report is private.
2. If it does not, [open an issue](https://github.com/maxtrezzi/modelrack4j/issues) that says only
   that you want to report a vulnerability, with no detail. The maintainer then opens a private
   advisory on GitHub and invites you to it.

In the private report, these help most: the version of modelrack4j, the provider modules you use, a
configuration or a few lines of code that show the problem, and what an attacker gains. **Replace
every API key with a false one.**

This is a small project with one maintainer, so there is no guaranteed response time.

## What to report here

A flaw in this repository's own code. Some examples:

- a credential, or a value from `custom-properties`, that the library prints or logs;
- a configuration that the library accepts or writes although it says that it refuses it;
- a request sent to a server other than the one the block names.

**A flaw in a dependency**, such as LangChain4j or Jackson, belongs to that project. If a release of
modelrack4j brings an affected version, an ordinary public issue here is welcome when the flaw is
already public: the [CHANGELOG](CHANGELOG.md) then says who is exposed and how to reach a fixed
version ([ADR-0068](docs/adr/0068-publish-no-advisory-of-our-own-for-a-vulnerability-in-a-dependency.md)).

## Which versions get a fix

A fix is published in a new release. A release that is already on Maven Central never changes. The
CHANGELOG lists the affected versions under *Security*, so read that section when you upgrade.
