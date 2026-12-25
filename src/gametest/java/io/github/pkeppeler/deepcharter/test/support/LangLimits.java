package io.github.pkeppeler.deepcharter.test.support;

import com.google.common.base.Splitter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** The character limits of {@code lang-limits.txt}, which the pre-push tool test holds the lang file to as well. */
public final class LangLimits {
    private static final String LIST = "/lang-limits.txt";
    private static final Splitter FIELDS = Splitter.onPattern("\\s+").omitEmptyStrings();

    private LangLimits() {}

    /** The most characters a line of the rule {@code name} may have. */
    public static int most(String name) {
        try (InputStream in = Objects.requireNonNull(
                LangLimits.class.getResourceAsStream(LIST), LIST + " on the gametest classpath")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(FIELDS::splitToList)
                    .filter(fields -> fields.size() > 2 && fields.getFirst().equals(name))
                    .mapToInt(fields -> Integer.parseInt(fields.get(1)))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(LIST + " has no rule " + name));
        } catch (IOException e) {
            throw new AssertionError("cannot read " + LIST, e);
        }
    }
}
