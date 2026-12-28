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

import io.github.maxtrezzi.modelrack4j.LlmBundle;
import java.util.function.Function;

/**
 * The application code that {@code docs/manual/testing.md} tests. It stands for a class of
 * yours, so it is in the test sources only because this module has no application of its own.
 */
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
