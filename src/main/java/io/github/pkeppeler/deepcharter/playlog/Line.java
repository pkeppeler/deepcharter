package io.github.pkeppeler.deepcharter.playlog;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A line of the play log: one record for each kind (ADR 0231). A record's components are the line's keys, in snake
 * case, and {@code tools/tests/test_playlog_lines.py} holds {@code tools/playlog.py} to the same kinds and keys. A new
 * kind does not compile until {@link #write} has its case.
 */
public sealed interface Line {
    /** The version each line carries. */
    int VERSION = 1;

    record Dive(
            int player,
            List<Integer> crew,
            double minutes,
            double startMinutes,
            long seconds,
            String chassis,
            Map<String, Integer> parts,
            int layer,
            String zone,
            int depth,
            double litres,
            Map<String, Double> hull,
            Map<String, Integer> ores,
            long dollars,
            long carried,
            Optional<String> ended,
            String result)
            implements Line {}

    /** A charge that no action claimed names no player and no time. */
    record Purchase(
            Optional<Integer> player, Optional<Double> minutes, String kind, String what, long price, long account)
            implements Line {}

    record Loss(
            int player,
            double minutes,
            String chassis,
            Map<String, Integer> parts,
            int layer,
            String zone,
            int depth,
            boolean atHome,
            long dollarsLost)
            implements Line {}

    record Back(
            int player,
            double minutes,
            String chassis,
            int layer,
            String zone,
            boolean atHome,
            String outcome,
            long dollars,
            double afterMinutes)
            implements Line {}

    record Session(
            int player,
            double startMinutes,
            double minutes,
            int layer,
            String zone,
            long account,
            long debt,
            String chassis,
            Map<String, Integer> parts,
            String last,
            Optional<Double> afterMinutes)
            implements Line {}

    /** A pod made, removed, wrecked, restored or towed home. {@code why} is a {@code PodReason}. */
    record Pod(String why, String chassis) implements Line {}

    /** The line as one line of JSON. */
    static String write(Line line) {
        JsonObject json = new JsonObject();
        json.addProperty("v", VERSION);
        json.addProperty("type", line.getClass().getSimpleName().toLowerCase(Locale.ROOT));
        switch (line) {
            case Dive dive -> {
                json.addProperty("player", dive.player());
                JsonArray crew = new JsonArray();
                dive.crew().forEach(crew::add);
                json.add("crew", crew);
                json.addProperty("minutes", dive.minutes());
                json.addProperty("start_minutes", dive.startMinutes());
                json.addProperty("seconds", dive.seconds());
                json.addProperty("chassis", dive.chassis());
                json.add("parts", object(dive.parts()));
                json.addProperty("layer", dive.layer());
                json.addProperty("zone", dive.zone());
                json.addProperty("depth", dive.depth());
                json.addProperty("litres", dive.litres());
                json.add("hull", object(dive.hull()));
                json.add("ores", object(dive.ores()));
                json.addProperty("dollars", dive.dollars());
                json.addProperty("carried", dive.carried());
                dive.ended().ifPresent(why -> json.addProperty("ended", why));
                json.addProperty("result", dive.result());
            }
            case Purchase purchase -> {
                purchase.player().ifPresent(player -> json.addProperty("player", player));
                purchase.minutes().ifPresent(minutes -> json.addProperty("minutes", minutes));
                json.addProperty("kind", purchase.kind());
                json.addProperty("what", purchase.what());
                json.addProperty("price", purchase.price());
                json.addProperty("account", purchase.account());
            }
            case Loss loss -> {
                json.addProperty("player", loss.player());
                json.addProperty("minutes", loss.minutes());
                json.addProperty("chassis", loss.chassis());
                json.add("parts", object(loss.parts()));
                json.addProperty("layer", loss.layer());
                json.addProperty("zone", loss.zone());
                json.addProperty("depth", loss.depth());
                json.addProperty("at_home", loss.atHome());
                json.addProperty("dollars_lost", loss.dollarsLost());
            }
            case Back back -> {
                json.addProperty("player", back.player());
                json.addProperty("minutes", back.minutes());
                json.addProperty("chassis", back.chassis());
                json.addProperty("layer", back.layer());
                json.addProperty("zone", back.zone());
                json.addProperty("at_home", back.atHome());
                json.addProperty("outcome", back.outcome());
                json.addProperty("dollars", back.dollars());
                json.addProperty("after_minutes", back.afterMinutes());
            }
            case Session session -> {
                json.addProperty("player", session.player());
                json.addProperty("start_minutes", session.startMinutes());
                json.addProperty("minutes", session.minutes());
                json.addProperty("layer", session.layer());
                json.addProperty("zone", session.zone());
                json.addProperty("account", session.account());
                json.addProperty("debt", session.debt());
                json.addProperty("chassis", session.chassis());
                json.add("parts", object(session.parts()));
                json.addProperty("last", session.last());
                session.afterMinutes().ifPresent(minutes -> json.addProperty("after_minutes", minutes));
            }
            case Pod pod -> {
                json.addProperty("why", pod.why());
                json.addProperty("chassis", pod.chassis());
            }
        }
        return json.toString();
    }

    private static JsonObject object(Map<String, ? extends Number> map) {
        JsonObject object = new JsonObject();
        new TreeMap<>(map).forEach((key, value) -> object.addProperty(key, value));
        return object;
    }
}
