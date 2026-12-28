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
package io.github.maxtrezzi.modelrack4j;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigParseOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Turns a list of configuration sources into one merged, resolved {@link Config}.
 *
 * <p>The ordering contract and the single resolve are the whole point of this class, and both
 * are easy to get wrong in ways that only fail in layered setups.
 */
final class ConfigLoader {

    /** Path holding the documented defaults inside {@code modelrack4j-reference.conf}. */
    private static final String DEFAULTS_PATH = "modelrack4j.defaults";

    private ConfigLoader() {
    }

    /**
     * The merged layers, before and after substitutions are resolved.
     *
     * @param written the layers merged but not resolved, where a value written as
     *     {@code ${VAR}} still has the file and line it was written at. Used only for that:
     *     every value is read from {@code resolved}
     * @param resolved the same configuration, resolved
     */
    record Merged(Config written, Config resolved) {
    }

    /**
     * Parses every layer, merges them, and resolves the result exactly once.
     *
     * @param layers the layers, lowest precedence first
     * @return the merged configuration, as written and resolved
     * @throws ConfigValidationException if a source cannot be parsed, or a mandatory
     *     substitution is unresolved after merging
     * @throws ConfigAccessException if a source cannot be reached at all — a file that is
     *     missing or unreadable, a source whose {@code text()} threw
     */
    static Merged load(List<Layer> layers) {
        Objects.requireNonNull(layers, "layers");
        if (layers.isEmpty()) {
            throw new ConfigValidationException("At least one configuration source is required");
        }

        List<Config> parsed = new ArrayList<>(layers.size());
        for (Layer layer : layers) {
            Objects.requireNonNull(layer, "configuration layer");
            // Parse ONLY. Resolving here would break mandatory substitution: a ${VAR} in a
            // lower layer would fail even when a higher layer replaces that whole key, and
            // cross-layer references would not see the merged values.
            //
            // The origin description is what puts the source's id into a parse error, so a
            // malformed database row reports "llm_config#42: 7: ..." rather than losing the
            // provenance a file used to get for free.
            try {
                parsed.add(parse(layer));
            } catch (ConfigException.IO e) {
                // The medium, not the text: parseFile reports a missing or unreadable file
                // this way, and both are ConfigException.IO while a syntax error is
                // ConfigException.Parse. Kept apart because the caller's answer differs —
                // invalid text has to be changed, an unreachable layer retried.
                throw new ConfigAccessException(
                        "Configuration source " + layer.source().id() + " cannot be read: "
                                + e.getMessage(), e);
            } catch (ConfigException e) {
                // This library's own failure, which is what LlmRegistry.build() and reload()
                // document, and without the parser's exception as the cause: its message can
                // repeat the text of the layer, and a logger prints it (ADR-0075).
                throw new ConfigValidationException(
                        "Configuration source " + layer.source().id() + " could not be"
                                + " parsed: " + ParserRefusal.describe(e));
            }
        }

        // Highest precedence first, each falling back to the one below it.
        Config merged = parsed.get(parsed.size() - 1);
        for (int i = parsed.size() - 2; i >= 0; i--) {
            merged = merged.withFallback(parsed.get(i));
        }

        try {
            // Exactly once, on the merged result. Default resolve options fall back to
            // environment variables, so ${API_KEY} reads the environment and fails loudly
            // when unset, which is what mandatory substitution is for.
            return new Merged(merged, merged.resolve());
        } catch (ConfigException.UnresolvedSubstitution e) {
            // The one message of the parser that is passed on. What it holds is the name
            // inside ${ }, and without that name nobody could correct the file (ADR-0075).
            throw new ConfigValidationException(
                    "A mandatory substitution is unresolved after merging all layers."
                            + " Set the environment variable, or override the value in a"
                            + " higher-precedence layer: " + e.getMessage(), e);
        } catch (ConfigException e) {
            throw new ConfigValidationException(
                    "Configuration could not be resolved: " + ParserRefusal.describe(e));
        }
    }

    /**
     * Turns one source into an unresolved {@link Config}.
     *
     * @implNote How a layer is parsed is the layer's own answer, not a question asked here:
     *     a file must be parsed through the file so that {@code include "sibling.conf"}
     *     resolves beside it (ADR-0042, ADR-0051). All this method contributes is the origin
     *     description, which is what puts the source's id into a parse error.
     */
    private static Config parse(Layer layer) {
        return layer.parse(
                ConfigParseOptions.defaults().setOriginDescription(layer.source().id()));
    }

    /**
     * Returns the library's own defaults, which sit below every user layer.
     *
     * @return the defaults block from {@code reference.conf}
     */
    static Config defaults() {
        return referenceConfig().getConfig(DEFAULTS_PATH);
    }

    private static Config referenceConfig() {
        return ConfigFactory.parseResources(
                ConfigLoader.class.getClassLoader(), "modelrack4j-reference.conf");
    }
}
