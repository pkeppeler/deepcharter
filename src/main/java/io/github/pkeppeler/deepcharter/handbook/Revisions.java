package io.github.pkeppeler.deepcharter.handbook;

import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/**
 * The handbook's revisions (#2753, docs/lore/handbook.md). Which one a charter is at is worked out from the
 * transmissions its record has fired, never saved. A later revision is a row of {@link #ROWS} and text: a revised text
 * is the lang key {@code <key>.rev<N>} beside the key it replaces, and the book shows the newest at or below the
 * charter's revision ({@link #key}). A revision changes no rule.
 */
public final class Revisions {
    /** The book as it is issued, and what a player on no charter reads. */
    public static final int FIRST = 1;

    /** Revision {@code number} comes to a charter with {@code transmission}. */
    private record Row(int number, Identifier transmission) {}

    private static final List<Row> ROWS =
            List.of(new Row(2, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t18")));

    private static final String PASSAGE = "passage/";
    private static final Pattern REVISED = Pattern.compile("deepcharter\\.handbook\\..+\\.rev(\\d+)");

    private Revisions() {}

    /**
     * The revision the handbook of {@code player} is at: {@link #FIRST} on no charter, and while the saved charters or
     * transmissions cannot be read.
     */
    public static int of(MinecraftServer server, UUID player) {
        TransmissionData data = TransmissionData.get(server);
        if (!data.isReadable()) {
            return FIRST;
        }
        return Charters.readableCharterOf(server, player)
                .map(charter -> of(data.progress(charter.id()).fired()))
                .orElse(FIRST);
    }

    private static int of(List<Identifier> fired) {
        return ROWS.stream()
                .filter(row -> fired.contains(row.transmission()))
                .mapToInt(Row::number)
                .max()
                .orElse(FIRST);
    }

    /** The key of the text that {@code base} has at {@code revision}, among the keys {@code has} knows. */
    public static String key(String base, int revision, Predicate<String> has) {
        for (int number = revision; number > FIRST; number--) {
            String revised = base + ".rev" + number;
            if (has.test(revised)) {
                return revised;
            }
        }
        return base;
    }

    /** The read mark of the passage whose text is at {@code key}: a changed one, or a part of the book as issued. */
    public static Identifier passage(String key) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, PASSAGE + key);
    }

    /** Whether {@code entry} is the mark of a passage that a book at {@code revision} prints. */
    static boolean isPassage(Identifier entry, int revision) {
        if (!entry.getNamespace().equals(DeepCharter.MOD_ID) || !entry.getPath().startsWith(PASSAGE)) {
            return false;
        }
        String key = entry.getPath().substring(PASSAGE.length());
        Matcher revised = REVISED.matcher(key);
        return isPrinted(key) && revised.matches() && Integer.parseInt(revised.group(1)) <= revision;
    }

    /** Whether the mod's own language file has the handbook text {@code key}. */
    static boolean isPrinted(String key) {
        return Printed.KEYS.contains(key);
    }

    /**
     * The handbook's keys in the mod's own language file, read once from the jar: a dedicated server has no language of
     * ours to ask.
     */
    private static final class Printed {
        private static final Set<String> KEYS = read();

        private static Set<String> read() {
            try (InputStream stream = Objects.requireNonNull(
                    Revisions.class.getResourceAsStream("/assets/deepcharter/lang/en_us.json"),
                    "the jar has no language file")) {
                return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                        .getAsJsonObject()
                        .keySet()
                        .stream()
                        .filter(key -> key.startsWith("deepcharter.handbook."))
                        .collect(Collectors.toUnmodifiableSet());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
