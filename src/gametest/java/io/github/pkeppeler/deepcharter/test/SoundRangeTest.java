package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.PodCues;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for #1946: every Deep Charter sound is listed with how far it is heard, and a pod or colony sound
 * reaches no one 100 blocks away.
 *
 * <p>A sound heard at a place carries {@code attenuation_distance} (16 by default) times its volume when over 1, and
 * the server sends it to the players within 16 times its volume. Neither holds for a stereo file: OpenAL pans and fades
 * mono sources only, so a stereo sound plays at full volume wherever its client starts it. The pods' engine loops
 * shipped stereo and every client in tracking range heard them as if seated (#1946); so every file of ours that a sound
 * heard at a place plays must be mono.
 */
public class SoundRangeTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(SoundRangeTest.class);

    /** The second player's distance in the issue's acceptance test. */
    private static final double FAR = 100;
    /** Vanilla's attenuation distance, and the server's send range at volume 1. */
    private static final int DEFAULT_RANGE = 16;
    /** Ticks for the mocks to read the packets sent (they read on their own tick, a tick behind). */
    private static final int READ_TICKS = 5;

    /** How a sound reaches a player. */
    private enum Heard {
        /** At a place in the world: it falls silent with distance. */
        AT_PLACE,
        /** By one player only, at their own ears (a screen, an alarm, a drone bed); no one else is sent it. */
        TO_ONE,
        /** Nothing plays it, neither the mod's code nor its data; the slot is kept for the private audio pack's map. */
        NOT_PLAYED
    }

    /**
     * One sound's entry: how it is heard, the greatest volume any call plays it at, whether the server sends it (so its
     * send range also bounds it) and, for a sound heard by one player, who and when.
     */
    private record How(Heard heard, float volume, boolean sent, String who) {
        static How sent(float volume) {
            return new How(Heard.AT_PLACE, volume, true, "");
        }

        /** Started at the place by the client itself (a loop, the ambience), or sent to a server-picked audience. */
        static How placed(float volume) {
            return new How(Heard.AT_PLACE, volume, false, "");
        }

        static How toOne(String who) {
            return new How(Heard.TO_ONE, 1f, false, who);
        }

        static How notPlayed() {
            return new How(Heard.NOT_PLAYED, 1f, false, "");
        }
    }

    /** Every sound, by how it is heard: read from the code that plays it. A new sound fails until it has a line. */
    private static final Map<DeepSound, How> HOW = new EnumMap<>(DeepSound.class);

    static {
        for (DeepSound loop : List.of(
                DeepSound.POD_ENGINE_IDLE,
                DeepSound.POD_ENGINE_DRIVE,
                DeepSound.POD_ENGINE_DRILL_SIDE,
                DeepSound.POD_ENGINE_DRILL_DOWN,
                DeepSound.POD_ROTOR)) {
            // PodLoops: placed at every other client's pod; the pilot hears it in the cab, with no position.
            HOW.put(loop, How.placed(1f));
        }
        for (DeepSound sound : List.of(
                DeepSound.POD_CRASH,
                DeepSound.POD_EXPLOSION,
                DeepSound.POD_HULL_BURNING,
                DeepSound.POD_LINING_PLACE,
                DeepSound.POD_GLAZE_BURN,
                DeepSound.POD_COOLANT_QUENCH,
                DeepSound.POD_SEEP_HISS,
                DeepSound.CREATURE_APPROACH,
                DeepSound.CREATURE_HURT,
                DeepSound.CREATURE_DEATH,
                DeepSound.CREATURE_TALLY_CLICK,
                DeepSound.CREATURE_TALLY_CLAMP,
                DeepSound.CREATURE_TALLY_BREAK,
                DeepSound.CREATURE_TALLY_TAKE,
                DeepSound.DRILL_BLOCKED,
                DeepSound.DRILL_DYNAMITE,
                DeepSound.DRILL_PLASTIC,
                DeepSound.CARGO_JETTISON,
                DeepSound.CARGO_FULL,
                DeepSound.FUEL_REFUEL,
                DeepSound.REPAIR_NANOBOTS,
                DeepSound.CAVE_IN_COLLAPSE,
                DeepSound.TERMINAL_POWER_ON,
                DeepSound.TERMINAL_ONLINE,
                DeepSound.TERMINAL_TELEPORT,
                DeepSound.CONTINUITY_LAMP_OUT,
                DeepSound.FIND_SET_PLACE)) {
            HOW.put(sound, How.sent(1f));
        }
        HOW.put(DeepSound.CREATURE_DRIFTER_HISS, How.sent(1.6f));
        HOW.put(DeepSound.CREATURE_DRIFTER_BURST, How.sent(1.5f));
        // PodSonar's ping: a sonar carries, to 32 blocks.
        HOW.put(DeepSound.SCANNER_PING, How.sent(2f));
        // FindSets: the pit bell of a whole set rings across the colony, to 32 blocks.
        HOW.put(DeepSound.FIND_SET_COMPLETE, How.sent(2f));
        // AmbienceTicker and the phonographs: placed by the client, or sent to the players in the phonograph's range.
        for (DeepSound sound : DeepSound.values()) {
            String path = sound.event().location().getPath();
            if (path.startsWith("ambience.") || path.startsWith("phonograph.") || path.startsWith("song.")) {
                HOW.put(sound, How.placed(1f));
            }
        }
        for (DeepSound sound :
                List.of(DeepSound.UI_TYPEWRITER, DeepSound.TRANSMISSION_INCOMING, DeepSound.TRANSMISSION_MENACE)) {
            HOW.put(sound, How.toOne("the reader of a terminal or transmission, on their screen"));
        }
        for (DeepSound sound : List.of(DeepSound.UI_PURCHASE, DeepSound.UI_SALE, DeepSound.UI_ERROR)) {
            HOW.put(sound, How.toOne("the player at the terminal, sent to them alone"));
        }
        for (DeepSound sound : List.of(
                DeepSound.POD_SIGNAL_CRACKLE,
                DeepSound.POD_SIGNAL_LOST,
                DeepSound.FUEL_LOW,
                DeepSound.ALARM_FUEL_CRITICAL,
                DeepSound.ALARM_HULL_CRITICAL,
                DeepSound.BREACH_RUMBLE)) {
            HOW.put(sound, How.toOne("the pod's own crew, in the cab"));
        }
        HOW.put(
                DeepSound.CREATURE_ALARM_DRONE,
                How.toOne("every player inside a ringing Drifter alarm's band: a warning, meant to carry"));
        HOW.put(DeepSound.CREATURE_RETAINED_DREAD, How.toOne("a player near a Retained, as a bed under everything"));
        HOW.put(DeepSound.MUSIC_TERMINAL, How.toOne("the player with a terminal screen open"));
        for (DeepSound sound : List.of(DeepSound.HYMN_COLONY, DeepSound.HYMN_LAYER_1, DeepSound.HYMN_LAYER_2)) {
            HOW.put(sound, How.toOne("the player who arrives, crosses or climbs out"));
        }
        HOW.put(
                DeepSound.HYMN_CHAPTER,
                How.toOne("every online member of the charter that finished a chapter: meant to carry"));
        for (DeepSound sound : List.of(DeepSound.CONTINUITY_LAUGH, DeepSound.CONTINUITY_NEEDLE)) {
            HOW.put(sound, How.toOne("the player watching the Continuity Event's screen"));
        }
        for (DeepSound sound : DeepSound.values()) {
            if (sound.event().location().getPath().startsWith("ambient.")) {
                HOW.put(sound, How.toOne("the player standing in the biome (its ambient loop and additions)"));
            }
        }
        for (DeepSound sound : List.of(
                DeepSound.POD_TRANSFORM_LAND,
                DeepSound.POD_TRANSFORM_LAUNCH,
                DeepSound.DRILL_DIG,
                DeepSound.DRILL_LAVA,
                DeepSound.CARGO_COLLECT,
                DeepSound.BREACH_CROSS,
                DeepSound.SCANNER_SWEEP,
                DeepSound.UI_HOVER,
                DeepSound.UI_SELECT,
                DeepSound.UI_CONFIRM,
                DeepSound.UI_REFUSED,
                DeepSound.MOTHERSHIP_ARRIVE,
                DeepSound.MOTHERSHIP_IDLE,
                DeepSound.MOTHERSHIP_LEAVE)) {
            HOW.put(sound, How.notPlayed());
        }
        for (DeepSound sound : List.of(DeepSound.MUSIC_LAYER_1, DeepSound.MUSIC_LAYER_2)) {
            HOW.put(sound, How.toOne("the player in the layer, as its biomes' background music"));
        }
    }

    /** The pod and colony sounds the server sends from a place: each is played at a pod in the far-player test. */
    private static final Set<String> POD_AND_COLONY =
            Set.of("pod.", "drill.", "cargo.", "fuel.", "repair.", "scanner.", "terminal.", "find_set.");

    private static Identifier id(DeepSound sound) {
        return sound.event().location();
    }

    @GameTest
    public void everySoundIsListedAndOneHeardAtAPlaceIsMonoAndFallsSilentWithinAHundredBlocks(GameTestHelper helper)
            throws IOException {
        JsonObject slots = soundsJson(helper);
        List<String> table = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (DeepSound sound : DeepSound.values()) {
            How how = HOW.get(sound);
            String path = id(sound).getPath();
            if (how == null) {
                problems.add(path + " has no line in SoundRangeTest.HOW: say how it is heard");
                continue;
            }
            if (how.heard() != Heard.AT_PLACE) {
                table.add(path + ": "
                        + (how.heard() == Heard.TO_ONE
                                ? "at the listener's own ears, sent to: " + how.who()
                                : "not played"));
                continue;
            }
            float worst = 0;
            for (JsonElement entry : slots.getAsJsonObject(path).getAsJsonArray("sounds")) {
                JsonObject object = entry.isJsonObject() ? entry.getAsJsonObject() : null;
                String name = object != null ? object.get("name").getAsString() : entry.getAsString();
                float attenuation = object != null && object.has("attenuation_distance")
                        ? object.get("attenuation_distance").getAsFloat()
                        : DEFAULT_RANGE;
                worst = Math.max(worst, attenuation);
                boolean event = object != null
                        && object.has("type")
                        && "event".equals(object.get("type").getAsString());
                // A vanilla event or file is vanilla's: its world sounds are mono.
                if (event || !name.startsWith(DeepCharter.MOD_ID + ":")) {
                    continue;
                }
                String file = "/assets/deepcharter/sounds/" + name.substring(DeepCharter.MOD_ID.length() + 1) + ".ogg";
                int channels = oggChannels(helper, file);
                if (channels != 1) {
                    problems.add(path + " is heard at a place but " + file + " has " + channels
                            + " channels: OpenAL fades mono sources only, so it plays at full volume at any distance");
                }
            }
            float loudness = Math.max(how.volume(), 1f);
            float range = worst * loudness;
            if (how.sent()) {
                range = Math.min(range, DEFAULT_RANGE * loudness);
            }
            if (range >= FAR) {
                problems.add(path + " is heard " + range + " blocks away, not within " + FAR);
            }
            table.add(path + ": at a place, silent past " + Math.round(range) + " blocks");
        }
        LOGGER.info("SoundRangeTest: every sound and how far it is heard:\n  {}", String.join("\n  ", table));
        if (!problems.isEmpty()) {
            throw failure(helper, "%s", String.join("; ", problems));
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aPodOrColonySoundReachesAPlayerBesideItAndNotOneAHundredBlocksAway(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 1.5));
        MockPlayer near = MockPlayers.join(helper, "Range near");
        MockPlayer far = MockPlayers.join(helper, "Range far");
        near.teleportTo(helper.getLevel(), pod.position().add(4, 0, 0), 0f, 0f);
        far.setViewDistance(2);
        far.teleportTo(helper.getLevel(), pod.position().add(FAR, 0, 0), 0f, 0f);
        List<Identifier> played = new ArrayList<>();
        helper.runAfterDelay(READ_TICKS, () -> {
            // The hull's real cue path, then every other pod and colony sound the server sends, at the loudest any call
            // plays it.
            PodCues.hurtHull(
                    pod,
                    HullCause.HARD_LANDING,
                    2f,
                    "deepcharter.pod.hard_landing",
                    DeepSound.POD_CRASH,
                    ParticleTypes.POOF,
                    1);
            played.add(id(DeepSound.POD_CRASH));
            for (Map.Entry<DeepSound, How> entry : HOW.entrySet()) {
                String path = id(entry.getKey()).getPath();
                if (entry.getValue().sent()
                        && entry.getKey() != DeepSound.POD_CRASH
                        && POD_AND_COLONY.stream().anyMatch(path::startsWith)) {
                    helper.getLevel()
                            .playSound(
                                    null,
                                    pod,
                                    entry.getKey().event(),
                                    SoundSource.NEUTRAL,
                                    entry.getValue().volume(),
                                    1f);
                    played.add(id(entry.getKey()));
                }
            }
        });
        helper.runAfterDelay(2 * READ_TICKS, () -> {
            expect(
                    helper,
                    near.soundsHeardFrom(pod).containsAll(played),
                    "the player 4 blocks away should hear every pod and colony sound, missed some of %s, heard %s",
                    played,
                    near.soundsHeardFrom(pod));
            expect(
                    helper,
                    far.soundsHeardFrom(pod).isEmpty(),
                    "the player %s blocks away should hear none of the pod's sounds, heard %s",
                    FAR,
                    far.soundsHeardFrom(pod));
            near.leave();
            far.leave();
            pod.discard();
            helper.succeed();
        });
    }

    /** The channel count in an OGG Vorbis file's identification header. */
    private static int oggChannels(GameTestHelper helper, String resource) throws IOException {
        try (InputStream stream = SoundRangeTest.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw failure(helper, "%s is not on the classpath", resource);
            }
            byte[] head = stream.readNBytes(256);
            byte[] magic = {1, 'v', 'o', 'r', 'b', 'i', 's'};
            for (int i = 0; i + magic.length + 5 <= head.length; i++) {
                if (Arrays.equals(head, i, i + magic.length, magic, 0, magic.length)) {
                    // The packet type and "vorbis" (7 bytes), the version (4), then the channel count (1).
                    return head[i + magic.length + 4] & 0xff;
                }
            }
            throw failure(helper, "%s has no Vorbis identification header", resource);
        }
    }

    private static JsonObject soundsJson(GameTestHelper helper) throws IOException {
        InputStream stream = SoundRangeTest.class.getResourceAsStream("/assets/deepcharter/sounds.json");
        if (stream == null) {
            throw failure(helper, "assets/deepcharter/sounds.json is not on the classpath");
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
