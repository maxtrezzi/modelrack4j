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

import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigIncludeContext;
import com.typesafe.config.ConfigIncluder;
import com.typesafe.config.ConfigIncluderClasspath;
import com.typesafe.config.ConfigIncluderFile;
import com.typesafe.config.ConfigIncluderURL;
import com.typesafe.config.ConfigObject;
import com.typesafe.config.ConfigParseOptions;
import com.typesafe.config.ConfigSyntax;
import java.io.File;
import java.net.URL;

/**
 * Tells whether a configuration text contains an {@code include}, by letting the parser say so.
 *
 * @implNote Typesafe Config calls an includer for every directive it finds, so this one only
 *     remembers that it was called. Looking for the directive in the text instead has to repeat
 *     the parser's rules for spaces, comments and quotes, and a regular expression that did
 *     missed {@code include"a.conf"} while it matched an include inside a comment. All four
 *     interfaces are implemented because the parser reads the file itself for a form its
 *     includer does not handle.
 */
final class IncludeDetector implements ConfigIncluder, ConfigIncluderFile, ConfigIncluderURL,
        ConfigIncluderClasspath {

    private boolean called;

    private IncludeDetector() {
    }

    /**
     * Looks for an {@code include}, in any of the forms the parser accepts.
     *
     * @param text the configuration text, which may be malformed
     * @param syntax the syntax it will be read with
     * @return whether the parser met one. For a malformed text, whether it met one before the
     *     error: the caller parses that text again and reports what is wrong with it
     */
    static boolean containsInclude(String text, ConfigSyntax syntax) {
        IncludeDetector detector = new IncludeDetector();
        try {
            ConfigFactory.parseString(text,
                    ConfigParseOptions.defaults().setSyntax(syntax).setIncluder(detector));
        } catch (ConfigException malformed) {
            // Not this method's to report, and the caller cannot miss it: validating the
            // staged file parses the same text with the same syntax.
        }
        return detector.called;
    }

    @Override
    public ConfigIncluder withFallback(ConfigIncluder fallback) {
        // Never the fallback: it is the parser's default includer, which reads the file.
        return this;
    }

    @Override
    public ConfigObject include(ConfigIncludeContext context, String what) {
        return found();
    }

    @Override
    public ConfigObject includeFile(ConfigIncludeContext context, File what) {
        return found();
    }

    @Override
    public ConfigObject includeURL(ConfigIncludeContext context, URL what) {
        return found();
    }

    @Override
    public ConfigObject includeResources(ConfigIncludeContext context, String what) {
        return found();
    }

    private ConfigObject found() {
        called = true;
        return ConfigFactory.empty().root();
    }
}
