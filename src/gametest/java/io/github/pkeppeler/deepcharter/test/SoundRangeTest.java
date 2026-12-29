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
import io.github.pkeppeler.deepcharter.test.support.OggHeader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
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
 * shipped stereo and every client in tracking range heard them as if seated (#1946).
 *
 * <p>So every sound counts as heard at a place, and every file of ours it plays must be mono, unless {@link #AT_EARS}
 * lists it with the code or data that plays it at the listener's own ears. A wrong guess has to be written down there.
 */
public class SoundRangeTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(SoundRangeTest.class);

    /** The second player's distance in the issue's acceptance test. */
    private static final double FAR = 100;
    /** Vanilla's attenuation distance, and the server's send range at volume 1. */
    private static final int DEFAULT_RANGE = 16;
    /** Ticks for the mocks to read the packets sent (they read on their own tick, a tick behind). */
    private static final int READ_TICKS = 5;

    /**
     * The sounds heard at the listener's own ears, never at a place, each with what plays it: only these may ship a
     * stereo file. A sound nothing plays is here too, named as such, when its file is stereo.
     */
    private static final Map<DeepSound, String> AT_EARS = new EnumMap<>(DeepSound.class);
    /**
     * The sounds some call plays louder than volume 1, at the loudest such volume. The play sites' constants are
     * private: {@code LoudCallsTest} in tools/tests/test_soundgen.py reads them, and fails when a line here is not what
     * they say.
     */
    private static final Map<DeepSound, Float> LOUDER = new EnumMap<>(DeepSound.class);
    /**
     * The place sounds the server does not send through vanilla's broadcast: a client starts them at the place itself,
     * or a phonograph sends them to its own audience. No send range bounds them, only their attenuation.
     */
    private static final Set<DeepSound> NOT_BROADCAST = EnumSet.noneOf(DeepSound.class);

    static {
        for (DeepSound sound :
                List.of(DeepSound.UI_TYPEWRITER, DeepSound.TRANSMISSION_INCOMING, DeepSound.TRANSMISSION_MENACE)) {
            AT_EARS.put(sound, "TypewriterSound and TransmissionOverlay, SimpleSoundInstance.forUI");
        }
        for (DeepSound sound : List.of(DeepSound.POD_CAB_LEAK, DeepSound.POD_AIR_LOW)) {
            AT_EARS.put(sound, "PodSeals, SoundPackets.playTo each rider of the pod, bound to them");
        }
        AT_EARS.put(DeepSound.RADIO_HAL, "TransmissionOverlay, forUI: the pod's own radio");
        for (DeepSound sound : List.of(DeepSound.UI_PURCHASE, DeepSound.UI_SALE, DeepSound.UI_ERROR)) {
            AT_EARS.put(sound, "TerminalSounds, SoundPackets.playTo the player at the terminal, bound to them");
        }
        for (DeepSound sound : List.of(DeepSound.POD_SIGNAL_CRACKLE, DeepSound.POD_SIGNAL_LOST)) {
            AT_EARS.put(sound, "SignalDecayCue, forUI in the cab");
        }
        for (DeepSound sound : List.of(DeepSound.FUEL_LOW, DeepSound.ALARM_FUEL_CRITICAL)) {
            AT_EARS.put(sound, "LowFuelBeep, forUI in the cab");
        }
        AT_EARS.put(DeepSound.ALARM_HULL_CRITICAL, "HullAlarmCue, forUI in the cab");
        AT_EARS.put(DeepSound.FUEL_RETURN_CHIME, "ReturnChime, forUI in the cab");
        AT_EARS.put(DeepSound.BREACH_RUMBLE, "BreachEffects, forUI to the crossing player");
        AT_EARS.put(
                DeepSound.CREATURE_ALARM_DRONE,
                "DrifterAlarm, SoundPackets.playTo every player in a ringing band: a warning, meant to carry");
        AT_EARS.put(DeepSound.CREATURE_RECOVERY_CHIME, "RecoveryUnits, SoundPackets.playTo each of whom one comes for");
        AT_EARS.put(DeepSound.CREATURE_RETAINED_DREAD, "DreadBed, Attenuation.NONE for the player a Retained holds");
        AT_EARS.put(DeepSound.MUSIC_TERMINAL, "TerminalMusic, Attenuation.NONE while a terminal screen is open");
        for (DeepSound sound : List.of(DeepSound.HYMN_COLONY, DeepSound.HYMN_LAYER_1, DeepSound.HYMN_LAYER_2)) {
            AT_EARS.put(sound, "HymnMoments, SoundPackets.playTo the player who arrives, crosses or climbs out");
        }
        AT_EARS.put(
                DeepSound.HYMN_CHAPTER,
                "HymnMoments, SoundPackets.playTo every online member of the charter: meant to carry");
        for (DeepSound sound : List.of(DeepSound.CONTINUITY_LAUGH, DeepSound.CONTINUITY_NEEDLE)) {
            AT_EARS.put(sound, "ContinuityScreen, SequenceSound.atListener");
        }
        for (DeepSound sound : DeepSound.values()) {
            if (sound.event().location().getPath().startsWith("ambient.")) {
                AT_EARS.put(sound, "the biomes' ambient_sounds: vanilla's relative loop and additions");
            }
        }
        for (DeepSound sound : List.of(DeepSound.MUSIC_LAYER_1, DeepSound.MUSIC_LAYER_2)) {
            AT_EARS.put(sound, "the biomes' background_music: vanilla's music manager");
        }
        for (DeepSound sound :
                List.of(DeepSound.DRILL_DIG, DeepSound.UI_HOVER, DeepSound.UI_SELECT, DeepSound.UI_REFUSED)) {
            AT_EARS.put(sound, "played nowhere: the slot is kept for the private audio pack's map");
        }

        LOUDER.put(DeepSound.CREATURE_DRIFTER_HISS, 1.6f); // Drifter.HISS_VOLUME_DRAWN
        LOUDER.put(DeepSound.CREATURE_DRIFTER_BURST, 1.5f); // Drifter's burst
        LOUDER.put(DeepSound.CREATURE_HUSH_RIPPLE, 3f); // HushSync.OVERHEAD: the skin hangs 30 blocks up
        LOUDER.put(DeepSound.CREATURE_HUSH_LOWER, 3f); // HushSync.OVERHEAD
        LOUDER.put(DeepSound.CREATURE_HUSH_RECOIL, 3f); // HushSync.OVERHEAD
        LOUDER.put(DeepSound.CREATURE_UNDERTOW_STIR, 5f); // UndertowSound.LAIR
        LOUDER.put(DeepSound.CREATURE_UNDERTOW_SINK, 5f); // UndertowSound.LAIR
        LOUDER.put(DeepSound.CREATURE_UNDERTOW_DRAW, 3f); // UndertowSound.SHAPE
        LOUDER.put(DeepSound.CREATURE_UNDERTOW_HURT, 3f); // UndertowSound.SHAPE
        LOUDER.put(DeepSound.CREATURE_UNDERTOW_THROW, 3f); // UndertowSound.SHAPE
        LOUDER.put(DeepSound.CREATURE_LIMPET_STIR, 1.5f); // Limpets.place: the first warning of one
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_WAKE, 4f); // GreatListenerSound.LAIR
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_STAND, 3f); // GreatListenerSound.LEG
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_LIFT, 3f); // GreatListenerSound.LEG
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_STRIKE, 3f); // GreatListenerSound.LEG
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_FOLD, 3f); // GreatListenerSound.LEG
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_RISE, 3f); // GreatListenerSound.LEG
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_DRAW, 3f); // GreatListenerSound.LEG
        LOUDER.put(DeepSound.CREATURE_GREAT_LISTENER_LEAVE, 4f); // GreatListenerSound.LAIR
        LOUDER.put(DeepSound.CREATURE_LISTENER_WAKE, 4f); // Listener.WAKE_VOLUME: it wakes to a ring 60 blocks off
        LOUDER.put(DeepSound.CREATURE_LISTENER_WALK, 3.5f); // Listener.WALK_VOLUME: heard the whole way
        LOUDER.put(DeepSound.CREATURE_LISTENER_LEAVE, 3.5f); // as far as its steps
        LOUDER.put(DeepSound.CREATURE_LISTENER_CUT, 2f); // Listener.CUT_VOLUME
        LOUDER.put(DeepSound.CREATURE_LISTENER_BREAK, 2f); // Listener.BREAK_VOLUME: a charge is thrown from afar
        LOUDER.put(DeepSound.CREATURE_WARDEN_REFUSE, 1.5f); // Warden.VOLUME
        LOUDER.put(DeepSound.CREATURE_WARDEN_WAVE, 1.5f); // Warden.VOLUME
        LOUDER.put(DeepSound.POD_SONAR_BURST, 3f); // PodSonarBurst.VOLUME: a very loud ping
        LOUDER.put(DeepSound.DRILL_PLASTIC, 4f); // PodCharge.BLAST_VOLUME: heard as far as a launcher fires
        LOUDER.put(DeepSound.TOOL_WINCH, 1.2f); // PodTether: a winch that hauls is loud
        LOUDER.put(DeepSound.TOOL_DECOY, 3f); // ThrownKitEntity.DECOY_VOLUME: a decoy draws from far off
        LOUDER.put(DeepSound.STALK_COLLAPSE, 1.2f); // StalkCollapse: a great stalk
        LOUDER.put(DeepSound.SCANNER_PING, 2f); // PodSonar.PING_VOLUME: a sonar carries
        LOUDER.put(DeepSound.LIGHT_LOW, 3f); // LightTowerNotices.LOW_VOLUME: heard past the light's edge
        LOUDER.put(DeepSound.LANDER_FALL, 4f); // LanderFall.CRASH_VOLUME: hundreds of plates land, heard over the yard
        LOUDER.put(DeepSound.FIND_SET_COMPLETE, 2f); // FindSets: the pit bell of a whole set rings across the colony
        LOUDER.put(DeepSound.TOWN_BREAKER, 5f); // TownPowerTuning.breakerVolume: the breaker's slam carries the town
        LOUDER.put(DeepSound.TOWN_LAMPS, 2.5f); // HaulRoadEvents.LAMP_VOLUME: the road's lamps coming on, ahead

        // PodLoops: placed at every other client's pod; the pilot hears it in the cab, with no position.
        NOT_BROADCAST.addAll(List.of(
                DeepSound.POD_ENGINE_IDLE,
                DeepSound.POD_ENGINE_DRIVE,
                DeepSound.POD_ENGINE_DRILL_SIDE,
                DeepSound.POD_ENGINE_DRILL_DOWN,
                DeepSound.POD_ROTOR));
        // AmbienceTicker and the phonographs.
        for (DeepSound sound : DeepSound.values()) {
            String path = sound.event().location().getPath();
            if (path.startsWith("ambience.") || path.startsWith("phonograph.") || path.startsWith("song.")) {
                NOT_BROADCAST.add(sound);
            }
        }
    }

    /**
     * The blocks over which the client fades each sound that took a vanilla one's place at a spot in the world (#1700,
     * #2448), as wide as the vanilla sound's or wider, and each that is made far from who is to hear it:
     * max(call volume x entry volume, 1) x attenuation distance.
     */
    private static final Map<DeepSound, Float> FADES = new EnumMap<>(DeepSound.class);

    static {
        for (DeepSound sound : List.of(
                DeepSound.CARGO_JETTISON,
                DeepSound.CAVE_IN_CREAK,
                DeepSound.CAVE_IN_SHATTER,
                DeepSound.GRAIN_TIGHTEN,
                DeepSound.GRAIN_SQUEEZE,
                DeepSound.GRAIN_CRUMBLE,
                DeepSound.GRAIN_SOAK,
                DeepSound.DRILL_SKATE,
                DeepSound.TOOL_BOLT_SHOT,
                DeepSound.TOOL_THROW,
                DeepSound.LIGHT_FLARE,
                DeepSound.POD_HULL_BURNING,
                DeepSound.POD_HOT_ROCK,
                DeepSound.POD_LINING_PLACE,
                DeepSound.POD_BRICK_PRESS,
                DeepSound.POD_LINING_TICK,
                DeepSound.POD_LINING_CREAK,
                DeepSound.POD_LINING_SPIT,
                DeepSound.POD_GLAZE_BURN,
                DeepSound.POD_SEEP_HISS,
                DeepSound.CREATURE_HURT,
                DeepSound.CREATURE_DEATH,
                DeepSound.CREATURE_DRIFTER_HISS)) {
            FADES.put(sound, 16f);
        }
        FADES.put(DeepSound.CREATURE_DRIFTER_BURST, 16.8f);
        FADES.put(DeepSound.TOOL_WINCH, 19.2f);
        FADES.put(DeepSound.STALK_COLLAPSE, 19.2f);
        // The Hush's skin (#920) hangs some 29 blocks over the shrine's floor, and up to 13 more at a tendon.
        FADES.put(DeepSound.CREATURE_HUSH_RIPPLE, 48f);
        FADES.put(DeepSound.CREATURE_HUSH_LOWER, 43.2f);
        FADES.put(DeepSound.CREATURE_HUSH_RECOIL, 48f);
        // A Listener (#928) hears a drill in crystal from 40 blocks, and 60 under the alarm.
        FADES.put(DeepSound.CREATURE_LISTENER_WAKE, 64f);
        FADES.put(DeepSound.CREATURE_LISTENER_WALK, 56f);
        FADES.put(DeepSound.CREATURE_LISTENER_LEAVE, 56f);
        // A warden (#930) refuses whoever is 16 blocks off.
        FADES.put(DeepSound.CREATURE_WARDEN_REFUSE, 24f);
        FADES.put(DeepSound.CREATURE_WARDEN_WAVE, 24f);
        // The Great Listener's (#929): its waking and its end past its lair, 24 blocks from its middle; its legs from
        // one side of the lair to the other.
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_WAKE, 64f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_STAND, 48f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_LIFT, 48f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_STRIKE, 48f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_FOLD, 48f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_RISE, 48f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_DRAW, 48f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_LEAVE, 64f);
        FADES.put(DeepSound.CREATURE_GREAT_LISTENER_CALL, 64f); // GreatListenerTuning.Call.near
        // The Undertow's (#922): its waking and its end over all of its lair, 72 blocks; the rest from where it
        // lies, some 20 blocks from the pod it draws, to the crewmate's pod beyond.
        FADES.put(DeepSound.CREATURE_UNDERTOW_STIR, 80f);
        FADES.put(DeepSound.CREATURE_UNDERTOW_SINK, 80f);
        FADES.put(DeepSound.CREATURE_UNDERTOW_DRAW, 48f);
        FADES.put(DeepSound.CREATURE_UNDERTOW_HURT, 48f);
        FADES.put(DeepSound.CREATURE_UNDERTOW_THROW, 48f);
        // As the bell it was: a thrower 40 blocks off, as far as it draws a creature, hears it plainly.
        FADES.put(DeepSound.TOOL_DECOY, 576f);
    }

    /** The pod and colony sounds: each the server sends is played at a pod in the far-player test. */
    private static final Set<String> POD_AND_COLONY =
            Set.of("pod.", "drill.", "cargo.", "fuel.", "repair.", "scanner.", "terminal.", "find_set.", "fuse.");

    private static Identifier id(DeepSound sound) {
        return sound.event().location();
    }

    @GameTest
    public void aSoundIsMonoAndFallsSilentWithinAHundredBlocksUnlessListedAsHeardAtTheEars(GameTestHelper helper)
            throws IOException {
        JsonObject slots = soundsJson(helper);
        List<String> table = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (DeepSound sound : DeepSound.values()) {
            String path = id(sound).getPath();
            String ears = AT_EARS.get(sound);
            if (ears != null) {
                table.add(path + ": at the listener's own ears: " + ears);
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
                    problems.add(path + " plays " + file + " with " + channels + " channels: OpenAL fades mono sources"
                            + " only, so it plays at full volume at any distance; make it mono, or list it in AT_EARS"
                            + " with what plays it at the listener's ears");
                }
            }
            float loudness = Math.max(LOUDER.getOrDefault(sound, 1f), 1f);
            float range = worst * loudness;
            if (!NOT_BROADCAST.contains(sound)) {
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

    @GameTest
    public void aSoundThatTookAVanillaOnesPlaceFadesOverItsListedBlocks(GameTestHelper helper) throws IOException {
        JsonObject slots = soundsJson(helper);
        List<String> problems = new ArrayList<>();
        FADES.forEach((sound, blocks) -> {
            String path = id(sound).getPath();
            for (JsonElement entry : slots.getAsJsonObject(path).getAsJsonArray("sounds")) {
                JsonObject object = entry.getAsJsonObject();
                float volume = object.has("volume") ? object.get("volume").getAsFloat() : 1;
                float attenuation = object.has("attenuation_distance")
                        ? object.get("attenuation_distance").getAsFloat()
                        : DEFAULT_RANGE;
                float fade = Math.max(LOUDER.getOrDefault(sound, 1f) * volume, 1) * attenuation;
                if (Math.abs(fade - blocks) > 0.01f) {
                    problems.add(path + " fades over " + fade + " blocks, not " + blocks);
                }
            }
        });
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
                    shown -> Component.literal("landed " + shown),
                    PodCues.HitSound.CRASH,
                    ParticleTypes.POOF,
                    1);
            played.add(id(DeepSound.POD_CRASH));
            for (DeepSound sound : DeepSound.values()) {
                String path = id(sound).getPath();
                if (!AT_EARS.containsKey(sound)
                        && !NOT_BROADCAST.contains(sound)
                        && sound != DeepSound.POD_CRASH
                        && POD_AND_COLONY.stream().anyMatch(path::startsWith)) {
                    helper.getLevel()
                            .playSound(
                                    null, pod, sound.event(), SoundSource.NEUTRAL, LOUDER.getOrDefault(sound, 1f), 1f);
                    played.add(id(sound));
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

    private static int oggChannels(GameTestHelper helper, String resource) throws IOException {
        try (InputStream stream = SoundRangeTest.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw failure(helper, "%s is not on the classpath", resource);
            }
            int channels = OggHeader.channels(stream.readNBytes(256));
            if (channels < 0) {
                throw failure(helper, "%s has no Vorbis identification header", resource);
            }
            return channels;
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
