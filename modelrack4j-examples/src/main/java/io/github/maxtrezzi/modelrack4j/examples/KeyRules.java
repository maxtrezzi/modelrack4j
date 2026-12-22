/*
 * Copyright 2026 maxtrezzi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.maxtrezzi.modelrack4j.examples;

import io.github.maxtrezzi.modelrack4j.ConfigKey;
import io.github.maxtrezzi.modelrack4j.ConfigSource;
import io.github.maxtrezzi.modelrack4j.ConfigValidationException;
import io.github.maxtrezzi.modelrack4j.KeyPolicy;
import io.github.maxtrezzi.modelrack4j.KeyRule;
import io.github.maxtrezzi.modelrack4j.LlmBundle;
import io.github.maxtrezzi.modelrack4j.LlmConfig;
import io.github.maxtrezzi.modelrack4j.LlmRegistry;
import io.github.maxtrezzi.modelrack4j.MemoryConfig;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Rules the application declares in code about what its configuration may set: one key
 * refused, one ignored, one forced, two given a default.
 *
 * <p>The configuration belongs to whoever edits the file. Some decisions belong to the
 * application instead, because the application is the one that breaks:
 *
 * <ul>
 *   <li>{@code claude-sonnet-5} rejects a non-default {@code temperature} with a 400, at the
 *       first request. A {@code reject()} rule turns that into a refusal at load time, with the
 *       file and line.
 *   <li>The support model has a fixed temperature in the application's prompt design. A
 *       value in the file is {@code ignore()}d, and the bundle says so.
 *   <li>Request logging writes users' messages to the log. The application forbids it in
 *       production with {@code force(false)}, whatever the file says.
 *   <li>A block that names no timeout, or a local model with no memory, gets the
 *       application's value with {@code defaultTo(...)}, not the library's.
 * </ul>
 *
 * <p>It runs in four steps:
 *
 * <ol>
 *   <li>A rule that can never apply, because an earlier one covers the same blocks, is refused
 *       when it is declared.
 *   <li>The registry is built. For each block it prints what the file wrote, what is live, and
 *       {@code policyEffects()}. The same rules write {@code WARN} lines to the log, but
 *       {@code mvn -q} hides the log of a program {@code exec:java} runs: run without
 *       {@code -q} to see them.
 *   <li>An edit that sets {@code temperature} on the Claude block. The reload is refused, the
 *       message names the line and the rule, and the previous configuration stays live.
 *   <li>An edit that only removes the ignored {@code temperature} from the support block. The
 *       live configuration is the same, but the effects are not, so the reload reports the block
 *       as updated.
 * </ol>
 *
 * <pre>{@code
 * mvn install                                     # exec:java reads ~/.m2, not the reactor
 * mvn -q -pl modelrack4j-examples exec:java \
 *     -Dexec.mainClass=io.github.maxtrezzi.modelrack4j.examples.KeyRules
 * }</pre>
 *
 * @implNote <strong>Free.</strong> It needs no key and sends no request. The Anthropic block
 *     carries a placeholder key, which is enough to build a bundle; nothing calls it.
 */
public final class KeyRules {

    private static final String FILE = """
            llm {
              ASSISTANT {
                provider     = anthropic
                api-key      = "unused-no-request-is-sent"
                model-name   = "claude-sonnet-5"
                log-requests = true    # left on by someone debugging
                timeout      = 90s
              }
              SUPPORT {
                provider    = ollama
                base-url    = "http://localhost:11434"
                model-name  = "llama3.2"
                temperature = 0.9      # the application decides this one
              }
            }
            """;

    private KeyRules() {
    }

    /**
     * Runs the four steps.
     *
     * @param args ignored
     */
    public static void main(String[] args) {
        System.out.println("1. A rule that can never apply is refused when it is declared.");
        try {
            KeyPolicy.builder()
                    .forAll(ConfigKey.TEMPERATURE, KeyRule.ignore())
                    .forBlock("SUPPORT", ConfigKey.TEMPERATURE, KeyRule.force(0.2))
                    .build();
            System.out.println("   !!! it was accepted, which this example exists to deny");
        } catch (IllegalArgumentException refused) {
            System.out.println("   refused: " + refused.getMessage());
        }

        // The order matters: for each key, the first rule that matches the block decides.
        KeyPolicy policy = KeyPolicy.builder()
                .forModel("claude-sonnet-5*", ConfigKey.TEMPERATURE, KeyRule.reject())
                .forBlock("SUPPORT", ConfigKey.TEMPERATURE, KeyRule.ignore())
                .forAll(ConfigKey.LOG_REQUESTS, KeyRule.force(false))
                .forAll(ConfigKey.TIMEOUT, KeyRule.defaultTo(Duration.ofSeconds(30)))
                .forProvider("ollama", ConfigKey.MEMORY,
                        KeyRule.defaultTo(new MemoryConfig.MessageWindow(10)))
                .build();

        AtomicReference<String> file = new AtomicReference<>(FILE);
        ConfigSource layer = new ConfigSource() {
            @Override
            public String id() {
                return "application.conf";
            }

            @Override
            public String text() {
                return file.get();
            }
        };

        try (LlmRegistry<?> registry = LlmRegistry.builder()
                .sources(List.of(layer))
                .keyPolicy(policy)
                .build()) {

            System.out.println();
            System.out.println("2. The registry is built. What is live, and what the rules did:");
            for (String name : registry.names()) {
                describe(registry.get(name));
            }

            System.out.println();
            System.out.println("3. Someone adds temperature = 0.2 to ASSISTANT.");
            var assistant = registry.get("ASSISTANT");
            file.set(FILE.replace("timeout      = 90s",
                    "timeout      = 90s\n    temperature  = 0.2"));
            try {
                registry.reload();
                System.out.println("   !!! it was accepted, which this example exists to deny");
            } catch (ConfigValidationException rejected) {
                System.out.println("   rejected: " + rejected.getMessage().lines().findFirst()
                        .orElse(""));
            }
            System.out.println("   ASSISTANT is still the same bundle: "
                    + (registry.get("ASSISTANT") == assistant));

            System.out.println();
            System.out.println("4. The file is repaired, and SUPPORT's temperature removed.");
            System.out.println("   What is live does not change, because the rule ignored the");
            System.out.println("   value; the effects do, so the reload reports SUPPORT:");
            file.set(FILE.replace("    temperature = 0.9      # the application decides this one\n",
                    ""));
            registry.reload().ifPresentOrElse(
                    change -> System.out.println("   reload() says updated=" + change.updated()
                            + " added=" + change.added() + " removed=" + change.removed()),
                    () -> System.out.println("   !!! reload() saw no change"));
            describe(registry.get("SUPPORT"));

            System.out.println();
            System.out.println("The file still decides everything the application left to it."
                    + " The rest");
            System.out.println("is in code, where a file cannot change it, and on the bundle,"
                    + " where you can see it.");
        }
    }

    private static void describe(LlmBundle<?> bundle) {
        LlmConfig config = bundle.config();
        System.out.println("   " + config.name() + " (" + config.provider() + ", "
                + config.modelName() + ")");
        System.out.println("     temperature  : "
                + config.temperature().map(String::valueOf).orElse("(not set)"));
        System.out.println("     log-requests : " + config.logRequests());
        System.out.println("     timeout      : " + config.timeout().toSeconds() + "s");
        System.out.println("     memory       : "
                + config.memory().map(String::valueOf).orElse("(none)"));
        System.out.println("     effects      : " + bundle.policyEffects().stream()
                .map(effect -> effect.key() + " " + effect.effect())
                .toList());
    }
}
