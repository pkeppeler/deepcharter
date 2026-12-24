package io.github.pkeppeler.deepcharter.test.support;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.server.MinecraftServer;

/**
 * The lines the play log gains while a test acts. Every test in the run writes to one file, so read it only across code
 * that runs on one tick, or filter by what only the test has.
 */
public final class PlayLogLines {
    private PlayLogLines() {}

    /** Where the log ends now. */
    public static long end(MinecraftServer server) {
        Path path = PlayLog.path(server);
        try {
            return Files.exists(path) ? Files.size(path) : 0;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static List<JsonObject> after(MinecraftServer server, long from) {
        if (end(server) == from) {
            return List.of();
        }
        try {
            byte[] all = Files.readAllBytes(PlayLog.path(server));
            String added = new String(all, (int) from, (int) (all.length - from), StandardCharsets.UTF_8);
            return added.lines()
                    .map(text -> JsonParser.parseString(text).getAsJsonObject())
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The lines of {@code type} added since {@code from}. */
    public static List<JsonObject> after(MinecraftServer server, long from, String type) {
        return after(server, from).stream()
                .filter(line -> line.get("type").getAsString().equals(type))
                .toList();
    }

    /** Whether one {@code income} line since {@code from} says {@code what} paid {@code dollars} and left {@code account}. */
    public static boolean income(MinecraftServer server, long from, String what, long dollars, long account) {
        return after(server, from, "income").stream()
                .anyMatch(line -> line.get("what").getAsString().equals(what)
                        && line.get("dollars").getAsLong() == dollars
                        && line.get("account").getAsLong() == account);
    }
}
