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
import java.util.List;

/**
 * Says why Typesafe Config refused a text, without repeating any of it.
 *
 * @implNote ADR-0075, which widens ADR-0074. The parser's messages quote what they could not
 *     read: a key whose {@code =} is missing is quoted together with its value, and two values
 *     that cannot be joined are both written out. That text can be a credential, and this
 *     class cannot know which part is one, because nothing was parsed. So a message is never
 *     passed on, not even in part: it only selects one of the sentences below. When upstream
 *     rewords a message, the reader gets the general sentence and no text.
 *     <p>For the same reason the callers do not keep the parser's exception as the cause: a
 *     logger prints the message of every cause.
 */
final class ParserRefusal {

    private static final String NOT_SHOWN =
            " The text is not shown, because it can contain an API key.";

    /** How the parser ends its message for a layer whose root is a list or a value. */
    private static final String NOT_AN_OBJECT_AT_ROOT = "rather than object at file root";

    /** What the reader is told when no entry of {@link #REASONS} matches. */
    private static final String CANNOT_BE_READ =
            "the text on this line, or just above it, cannot be read.";

    /**
     * What the parser's messages mean. The first entry with a matching marker is used, so the
     * specific ones come first: most messages say what was expected, and some of those also
     * say why.
     */
    private static final List<Reason> REASONS = List.of(
            new Reason("an include url(...) names an address that cannot be loaded: the server"
                    + " did not answer, or it refused the request.",
                    "Cannot load config from URL"),
            new Reason("a key has no '=' or ':' after it, on this line or just above it. A"
                    + " value that continues on a second line gives the same error.",
                    "may not be followed by token"),
            new Reason("a text in double quotes has a line break or a tab in it. Close the"
                    + " quote on the same line, and write \\n or \\t for those characters.",
                    " unescaped "),
            new Reason("there is a character here that is allowed only inside double quotes,"
                    + " such as @, + or $. Put the whole value in double quotes.",
                    "not allowed outside quotes", "not allowed after '"),
            new Reason("inside double quotes, a backslash must be written twice (\\\\).",
                    "valid escape sequence", "escape in string"),
            new Reason("the text ends too early. A value is missing, or a quote, a {, a [ or a"
                    + " ${ is not closed.",
                    "end of file", "End of input", "was not closed", "Empty document"),
            new Reason("there is a } that closes nothing.",
                    "unbalanced close brace"),
            new Reason("a [ ] list is not closed, or has two commas together.",
                    "List should have"),
            new Reason("there is an '=' or a ':' after a value. Either a key just above has no"
                    + " value, or two keys are on one line with no comma between them, or the"
                    + " value contains that character and needs double quotes.",
                    "got '='", "got ':'"),
            new Reason("a value is missing.",
                    "Expecting a value"),
            new Reason("this file is read as JSON, because of its name. In JSON every key and"
                    + " every text needs double quotes, a key can be there only once, no comma"
                    + " follows the last one, and ${ } is not allowed.",
                    "valid JSON", "not allowed in JSON", "JSON does not allow duplicate",
                    "expecting a field name after a comma"),
            new Reason("an include must name a file in double quotes, as in include"
                    + " \"models.conf\", or a valid address, as in include url(\"...\").",
                    "include parameter", "include keyword", "include url()"),
            new Reason("inside a [ ] list, '+=' cannot be used, and an included file cannot"
                    + " contain ${ }.",
                    "current limitations of the config parser"),
            new Reason("the included files include each other, so reading them never ends.",
                    "cycle in your includes"),
            new Reason("a key, or a name inside ${ }, has a '.' at its start or its end, two"
                    + " of them together, or a character that needs double quotes.",
                    "adjacent period", "in path expression"),
            new Reason("there is more text after a value or a block. Remove it, or put a comma"
                    + " before it if it is another key.",
                    "Expecting close brace", "Expecting end of input", "trailing tokens"));

    private ParserRefusal() {
    }

    /**
     * One kind of mistake.
     *
     * @param meaning what the reader is told
     * @param markers fixed words of the parser's messages about it
     */
    private record Reason(String meaning, String... markers) {

        boolean explains(String message) {
            for (String marker : markers) {
                if (message.contains(marker)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Describes a refusal.
     *
     * @param refused what the parser threw while parsing or resolving
     * @return the place and the kind of mistake, with nothing from the configuration's text
     */
    static String describe(ConfigException refused) {
        String place = refused.origin() == null ? "" : refused.origin().description() + ": ";
        String reason = refused instanceof ConfigException.WrongType
                ? wrongType(refused.getMessage())
                : reason(refused.getMessage().substring(place.length()));
        return place + reason + NOT_SHOWN;
    }

    /**
     * Describes the two mistakes that the parser reports as a wrong type.
     *
     * @implNote Apart from the others, because the message about a refused join holds two whole
     *     values, and a word inside them could match a marker. Which of the two mistakes it is
     *     can be read safely at the end of the message.
     */
    private static String wrongType(String message) {
        if (message.endsWith(NOT_AN_OBJECT_AT_ROOT)) {
            return "the whole text is a [ ] list or a single value. It must be a { } block, or"
                    + " a list of keys and their values.";
        }
        return "a { } block or [ ] list that starts here cannot be joined to the value"
                + " next to it. Look for extra text beside its brackets, such as a ';' or a"
                + " word, and remove it, or put it on a line of its own if it is another key.";
    }

    private static String reason(String message) {
        return REASONS.stream()
                .filter(reason -> reason.explains(message))
                .map(Reason::meaning)
                .findFirst()
                .orElse(CANNOT_BE_READ);
    }
}
