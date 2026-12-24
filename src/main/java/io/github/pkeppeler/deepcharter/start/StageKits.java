package io.github.pkeppeler.deepcharter.start;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.suit.SuitTracks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * What a crew owns at each {@link Stage}: the answer of the balance model, in {@code start_stages.json}. The file is
 * written by {@code tools/balance.sh} and never by hand, and a test holds it to the model. It has a crew of one and a
 * crew of four. A crew of two or three is the crew of four's first pods, with its money and its time (ADR 0232).
 */
public final class StageKits {
    private static final String RESOURCE = "/data/deepcharter/start_stages.json";

    /** The one crew size, besides a player alone, that the model is asked about. */
    public static final int CREW = 4;

    private static final Codec<Chassis> CHASSIS = Codec.STRING.comapFlatMap(
            id -> Chassis.all().stream()
                    .filter(chassis -> chassis.id().equals(id))
                    .findFirst()
                    .map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "no chassis " + id)),
            Chassis::id);

    private static final Codec<Consumable> TOOL = Codec.STRING.comapFlatMap(
            path -> Arrays.stream(Consumable.values())
                    .filter(item -> item.itemId().getPath().equals(path))
                    .findFirst()
                    .map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "no tool " + path)),
            item -> item.itemId().getPath());

    /**
     * A crew at a stage.
     *
     * @param minutes minutes of play from the first pod in layer 1 to here
     * @param dollars what is on the account
     * @param debt    what the charter owes
     * @param pods    each pilot's, the first pilot's first
     */
    public record Kit(int minutes, long dollars, long debt, List<Rig> pods) {
        private static final Codec<Kit> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.INT.fieldOf("minutes").forGetter(Kit::minutes),
                        Codec.LONG.fieldOf("dollars").forGetter(Kit::dollars),
                        Codec.LONG.fieldOf("debt").forGetter(Kit::debt),
                        Rig.CODEC.listOf(1, CREW).fieldOf("pods").forGetter(Kit::pods))
                .apply(instance, Kit::new));

        public Kit {
            pods = List.copyOf(pods);
        }
    }

    /** One pilot's pod, the tiers of the parts on it, their suit, and the tools they carry. */
    public record Rig(Chassis chassis, Map<ComponentTrack, Integer> parts, SuitTracks suit, List<Consumable> tools) {
        private static final Codec<Rig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CHASSIS.fieldOf("chassis").forGetter(Rig::chassis),
                        Codec.unboundedMap(ComponentTrack.CODEC, Codec.INT)
                                .fieldOf("parts")
                                .forGetter(Rig::parts),
                        SuitTracks.BODY.codec().fieldOf("suit").forGetter(Rig::suit),
                        TOOL.listOf().optionalFieldOf("tools", List.of()).forGetter(Rig::tools))
                .apply(instance, Rig::new));

        public Rig {
            parts = Map.copyOf(parts);
            tools = List.copyOf(tools);
        }
    }

    /** Lazy, so that a test of the file's text needs no game data. */
    private static final class Holder {
        private static final Map<String, Kit> ALL = load();
    }

    private StageKits() {}

    /** The name of a line of the file. */
    public static String key(Stage stage, int crew) {
        return stage.getSerializedName() + "/" + (crew == 1 ? 1 : CREW);
    }

    /** What a crew of {@code crew} owns together at {@code stage}. */
    public static Kit of(Stage stage, int crew) {
        String key = key(stage, crew);
        Kit kit = Holder.ALL.get(key);
        if (kit == null) {
            throw new IllegalStateException(RESOURCE + " has no " + key + ": run tools/balance.sh");
        }
        return kit;
    }

    /**
     * What the {@code number}th player of a world has, from 1, when {@code crew} were there at its start. One who
     * joins a player alone is the second of a crew, and past the last pod everybody has what the last has.
     */
    public static Rig rig(Stage stage, int crew, int number) {
        List<Rig> pods = of(stage, Math.max(crew, number)).pods();
        return pods.get(Math.min(number, pods.size()) - 1);
    }

    private static Map<String, Kit> load() {
        try (InputStream stream = StageKits.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Missing resource " + RESOURCE);
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                JsonElement json = JsonParser.parseReader(reader);
                return Codec.unboundedMap(Codec.STRING, Kit.CODEC)
                        .parse(JsonOps.INSTANCE, json)
                        .getOrThrow(message -> new IllegalStateException(RESOURCE + ": " + message));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + RESOURCE, e);
        }
    }
}
