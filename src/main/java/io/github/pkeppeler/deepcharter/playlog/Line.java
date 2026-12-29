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
            Map<String, Integer> beats,
            Map<String, Integer> ores,
            long dollars,
            long carried,
            Map<String, Integer> in,
            Map<String, Integer> out,
            Optional<String> ended,
            String result)
            implements Line {}

    /**
     * Money in or out of a charter's account or debt. {@code way} is {@code in}, {@code out} or {@code refund}, which
     * is money a charter paid coming back and no income. {@code player} and {@code minutes} are who did it and when,
     * and are left out for what nobody did, such as a message's bonus or a refund.
     */
    record Money(
            Optional<Integer> player,
            Optional<Double> minutes,
            String way,
            List<Item> parts,
            long accountChange,
            long debtChange,
            long account,
            long debt)
            implements Line {}

    /**
     * What one entry of the economy has in a payment.
     *
     * @param list what the entry is registered at, which is the figure the progression model reads
     */
    record Item(String entry, double units, long dollars, long list) {}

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

    /**
     * What went into and out of one pod's hold outside any dive's line, such as ore salvaged from a wreck. Keys are
     * {@code <HoldReason>/<ore or finds>}, as on a dive line.
     */
    record Moved(Map<String, Integer> in, Map<String, Integer> out) implements Line {}

    /** A pod made, removed, wrecked, restored or towed home. {@code why} is a {@code PodReason}. */
    record Pod(String why, String chassis) implements Line {}

    /**
     * This world was started late (#2345): at {@code stage}, by {@code crew} players, which the balance model's crew
     * reaches {@code modelMinutes} after its first dive.
     */
    record Start(String stage, int crew, int modelMinutes) implements Line {}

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
                json.add("beats", object(dive.beats()));
                json.add("ores", object(dive.ores()));
                json.addProperty("dollars", dive.dollars());
                json.addProperty("carried", dive.carried());
                json.add("in", object(dive.in()));
                json.add("out", object(dive.out()));
                dive.ended().ifPresent(why -> json.addProperty("ended", why));
                json.addProperty("result", dive.result());
            }
            case Money money -> {
                money.player().ifPresent(player -> json.addProperty("player", player));
                money.minutes().ifPresent(minutes -> json.addProperty("minutes", minutes));
                json.addProperty("way", money.way());
                JsonArray parts = new JsonArray();
                money.parts().forEach(item -> {
                    JsonObject part = new JsonObject();
                    part.addProperty("entry", item.entry());
                    part.addProperty("units", item.units());
                    part.addProperty("dollars", item.dollars());
                    part.addProperty("list", item.list());
                    parts.add(part);
                });
                json.add("parts", parts);
                json.addProperty("account_change", money.accountChange());
                json.addProperty("debt_change", money.debtChange());
                json.addProperty("account", money.account());
                json.addProperty("debt", money.debt());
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
            case Moved moved -> {
                json.add("in", object(moved.in()));
                json.add("out", object(moved.out()));
            }
            case Pod pod -> {
                json.addProperty("why", pod.why());
                json.addProperty("chassis", pod.chassis());
            }
            case Start start -> {
                json.addProperty("stage", start.stage());
                json.addProperty("crew", start.crew());
                json.addProperty("model_minutes", start.modelMinutes());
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
