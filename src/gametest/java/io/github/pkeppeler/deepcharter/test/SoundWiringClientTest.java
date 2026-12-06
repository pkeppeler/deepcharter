package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.continuity.RecentSoundsProbe;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.SignalDecay;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.BiomeAmbientSoundsHandler;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.Music;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #71: a listener on the sound manager confirms that each wired event plays. The pod loops, the
 * low-fuel buzzer and the critical klaxon, the terminal music, the typewriter, the sale, the purchase, the error and
 * the music of every layer, and (#249) the Lamp Hymn on founding a charter and the drone bed of every layer, which the
 * client starts by itself from the biome's {@code ambient_sounds}. Event ids are literals on purpose: they are what the
 * private audio pack is keyed by.
 */
public class SoundWiringClientTest implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 60;
    /** The layers that have music. A new layer fails the count check until its music is listed here. */
    private static final List<String> LAYER_MUSIC = List.of("music.layer_1", "music.layer_2");

    private static final int X = 500;
    private static final int Z = 500;
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 200);
    private static final int BURSTS = 12;
    private static final int BURST_TICKS = 5;
    private static final double BURST_BLOCKS = 0.5;
    /** Vanilla's attenuation distance: another player's pod engine is silent past it (#1946). */
    private static final float POD_RANGE = 16;

    /** Every sound the client starts, in order. */
    private static final class Heard implements SoundEventListener {
        private final List<Identifier> played = new CopyOnWriteArrayList<>();
        private final Set<SoundInstance> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        /** The range the engine gave each sound when it started it: past it, a mono sound in the world is silent. */
        private final Map<SoundInstance, Float> ranges = Collections.synchronizedMap(new IdentityHashMap<>());

        @Override
        public void onPlaySound(SoundInstance sound, WeighedSoundEvents events, float range) {
            // The engine reports a looping sound again every few ticks, for the subtitles: count each instance once.
            if (seen.add(sound)) {
                played.add(sound.getIdentifier());
                ranges.put(sound, range);
            }
        }

        /** Whether a sound with this path is playing now, as the sound engine sees it. */
        boolean isPlaying(SoundManager sounds, String path) {
            Identifier id = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
            return seen.stream().anyMatch(sound -> id.equals(sound.getIdentifier()) && sounds.isActive(sound));
        }

        long count(String path) {
            Identifier id = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
            return played.stream().filter(id::equals).count();
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        Heard heard = new Heard();
        context.runOnClient(client -> client.getSoundManager().addListener(heard));
        try {
            windOnWeather(context);
            podLoops(context, heard);
            terminalsAndUi(context, heard);
        } finally {
            context.runOnClient(client -> client.getSoundManager().removeListener(heard));
        }
    }

    /**
     * #1942: the surface's wind, a biome loop vanilla files under Ambient/Environment, reports the Weather slider
     * instead, so turning Weather down quiets it; a layer's drone, another biome loop, stays on Ambient/Environment.
     * Off the Ambient slider, the wind is still a bed, not something that happened to the person: the Continuity
     * Event's record (#1337) never skips on it, and still skips on a pod's crash.
     */
    private static void windOnWeather(ClientGameTestContext context) {
        context.runOnClient(client -> {
            SoundInstance windLoop =
                    new BiomeAmbientSoundsHandler.LoopSoundInstance(DeepSound.AMBIENT_SURFACE_LOOP.event());
            SoundSource wind = windLoop.getSource();
            SoundSource drone =
                    new BiomeAmbientSoundsHandler.LoopSoundInstance(DeepSound.AMBIENT_LAYER_1_LOOP.event()).getSource();
            require(wind == SoundSource.WEATHER, "the surface wind should be on the Weather slider, is on " + wind);
            require(drone == SoundSource.AMBIENT, "a layer's drone should stay on Ambient/Environment, is on " + drone);
            windLoop.getOrResolve(client.getSoundManager());
            SoundInstance crash = new SimpleSoundInstance(
                    DeepSound.POD_CRASH.event(), SoundSource.NEUTRAL, 1f, 1f, RandomSource.create(), 0, 0, 0);
            crash.getOrResolve(client.getSoundManager());
            require(!RecentSoundsProbe.isEvent(windLoop), "the record must not count the surface wind as an event");
            require(RecentSoundsProbe.isEvent(crash), "the record should count a pod's crash as an event");
        });
    }

    /** A mock pilot's pod: the real client hears its engine, rotor and drill, once each while the state lasts. */
    private static void podLoops(ClientGameTestContext context, Heard heard) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 at = new Vec3(X, FLOOR_Y, Z - 1);
            two.server().runOnServer(server -> {
                ServerLevel level = server.overworld();
                for (int x = X - 4; x <= X + 5; x++) {
                    for (int z = Z - 4; z <= Z + 4; z++) {
                        for (int y = FLOOR_Y - 8; y <= FLOOR_Y + 10; y++) {
                            // room-carver: a room in the overworld, not layer rock
                            level.setBlock(
                                    new BlockPos(x, y, z),
                                    (y < FLOOR_Y ? Blocks.STONE : Blocks.AIR).defaultBlockState(),
                                    3);
                        }
                    }
                }
                ServerPlayer real = server.getPlayerList().getPlayers().stream()
                        .filter(player -> player != two.mock().player())
                        .findFirst()
                        .orElseThrow();
                real.teleportTo(level, X + 3.5, FLOOR_Y, Z - 3.5, Set.of(), 0, 0, true);
                two.mock().teleportTo(level, at, 0, 0);
            });
            ClientWait.arrived(context, two.server());
            int podId = two.server().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(at);
                level.addFreshEntity(pod);
                require(two.mock().player().startRiding(pod), "the mock pilot could not mount the pod");
                return pod.getId();
            });
            ClientWait.until(
                    context,
                    "the pod in the client's level",
                    client -> ClientLight.clientLevel(client).getEntity(podId) != null);

            // The client loads the pod a few times while the teleported player's chunks settle; count from the
            // settled pod.
            ClientWait.until(
                    context,
                    "the pod idling with its engine sound heard",
                    client -> ClientLight.clientLevel(client).getEntity(podId) instanceof PodEntity idling
                            && idling.tickCount > SETTLE_TICKS
                            && heard.count("pod.engine_idle") > 0,
                    client -> "pod " + ClientLight.clientLevel(client).getEntity(podId) + ", engine_idle heard "
                            + heard.count("pod.engine_idle"));
            long idleLoops = heard.count("pod.engine_idle");
            context.waitTicks(SETTLE_TICKS);
            require(
                    heard.count("pod.engine_idle") == idleLoops,
                    "a steady idle engine keeps one loop, not a new one every tick, heard " + heard.played);
            require(
                    heard.count("pod.rotor") == 0 && heard.count("pod.engine_drive") == 0,
                    "a pod at rest has no rotor or drive sound");
            heardOnlyNear(context, heard);

            two.server().runOnServer(server -> two.mock().setInput(JUMP));
            await(
                    context,
                    heard,
                    "pod.rotor and pod.engine_drive after the pilot jumps",
                    client -> heard.count("pod.rotor") > 0 && heard.count("pod.engine_drive") > 0);
            two.server().runOnServer(server -> two.mock().releaseInput());
            await(
                    context,
                    heard,
                    "a new pod.engine_idle after the pilot lets go",
                    client -> heard.count("pod.engine_idle") > idleLoops);
            movingHold(context, heard, two, podId);
            levelRoundTrip(context, heard, two, podId);

            two.server().runOnServer(server -> two.mock().setInput(SPRINT));
            await(context, heard, "pod.engine_drill_down", client -> heard.count("pod.engine_drill_down") > 0);
            two.server().runOnServer(server -> two.mock().releaseInput());

            // Back on the floor, wall in front: pushing into it drills sideways.
            two.server().runOnServer(server -> {
                ServerLevel level = server.overworld();
                PodEntity pod = TestEntities.require(level, podId, PodEntity.class);
                pod.teleportTo(X, FLOOR_Y, Z - 1);
                for (int x = X - 2; x <= X + 2; x++) {
                    for (int y = FLOOR_Y; y <= FLOOR_Y + 3; y++) {
                        level.setBlock(new BlockPos(x, y, Z + 2), Blocks.STONE.defaultBlockState(), 3);
                    }
                }
                two.mock().setInput(FORWARD);
            });
            await(context, heard, "pod.engine_drill_side", client -> heard.count("pod.engine_drill_side") > 0);
            two.server().runOnServer(server -> two.mock().releaseInput());
        }
    }

    /**
     * #1946: another player's pod engine is a sound in the world, heard only near it. The real client stands on foot
     * beside the mock's pod, so every pod loop it starts is another's: each must be placed at the pod, fade linearly to
     * silence within {@link #POD_RANGE} blocks, and play a mono file, because OpenAL fades mono sources only and a
     * stereo loop plays at full volume at any distance.
     */
    private static void heardOnlyNear(ClientGameTestContext context, Heard heard) {
        context.runOnClient(client -> {
            List<String> problems = new ArrayList<>();
            List<SoundInstance> loops = heard.seen.stream()
                    .filter(sound -> sound.getIdentifier().getNamespace().equals(DeepCharter.MOD_ID)
                            && sound.getIdentifier().getPath().startsWith("pod."))
                    .toList();
            for (SoundInstance loop : loops) {
                String path = loop.getIdentifier().getPath();
                float range = heard.ranges.getOrDefault(loop, Float.MAX_VALUE);
                if (loop.isRelative() || loop.getAttenuation() != SoundInstance.Attenuation.LINEAR) {
                    problems.add(path + " is not placed in the world (relative " + loop.isRelative() + ", attenuation "
                            + loop.getAttenuation() + ")");
                }
                if (range > POD_RANGE) {
                    problems.add(path + " is heard " + range + " blocks away, past " + POD_RANGE);
                }
                Sound resolved = loop.getSound();
                if (resolved == null) {
                    problems.add(path + " was never resolved to a sound file");
                    continue;
                }
                Identifier file = resolved.getPath();
                int channels = client.getResourceManager()
                        .getResource(file)
                        .map(resource -> {
                            try (InputStream stream = resource.open()) {
                                return oggChannels(stream.readNBytes(256));
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        })
                        .orElse(-1);
                if (channels != 1) {
                    problems.add(path + " plays " + file + " with " + channels
                            + " channels, heard at full volume at any distance");
                }
            }
            require(!loops.isEmpty(), "the client started no loop for the mock's pod");
            require(
                    problems.isEmpty(),
                    "another player's pod loops must fade within " + POD_RANGE + " blocks: " + problems);
        });
    }

    /** The channel count in an OGG Vorbis file's identification header, or -1 when it has none. */
    private static int oggChannels(byte[] head) {
        byte[] magic = {1, 'v', 'o', 'r', 'b', 'i', 's'};
        for (int i = 0; i + magic.length + 5 <= head.length; i++) {
            if (Arrays.equals(head, i, i + magic.length, magic, 0, magic.length)) {
                // The packet type and "vorbis" (7 bytes), the version (4), then the channel count (1).
                return head[i + magic.length + 4] & 0xff;
            }
        }
        return -1;
    }

    /** Bursts of movement with rests between them keep one drive loop: every burst is a real move, a rest is a few ticks. */
    private static void movingHold(ClientGameTestContext context, Heard heard, TwoPlayerServer two, int podId) {
        // The loop of the last drive falls to silence before it stops (#961), and a drive that starts while it falls
        // rises again
        // instead of starting a new one: count the bursts' loops from a pod with none.
        await(
                context,
                heard,
                "the loop of the last drive faded out",
                client -> !heard.isPlaying(client.getSoundManager(), "pod.engine_drive"));
        long driveBefore = heard.count("pod.engine_drive");
        long idleBefore = heard.count("pod.engine_idle");
        for (int burst = 0; burst < BURSTS; burst++) {
            double x = X + ((burst + 1) % 2) * BURST_BLOCKS;
            two.server()
                    .runOnServer(server ->
                            TestEntities.require(server.overworld(), podId).teleportTo(x, FLOOR_Y, Z - 1));
            context.waitTicks(BURST_TICKS);
        }
        require(
                heard.count("pod.engine_drive") - driveBefore == 1,
                "a pod moving in bursts keeps one drive loop, heard " + heard.played);
        require(
                heard.count("pod.engine_idle") == idleBefore,
                "a pod moving in bursts does not fall back to idle between them, heard " + heard.played);
    }

    /**
     * The vanilla sound engine drops its loops on a level change without stopping them, so only the pod loops' own
     * reset clears them: a pod that stayed behind must be heard again when the player comes back to its level.
     */
    private static void levelRoundTrip(ClientGameTestContext context, Heard heard, TwoPlayerServer two, int podId) {
        await(
                context,
                heard,
                "pod.engine_idle playing before leaving the overworld",
                client -> heard.isPlaying(client.getSoundManager(), "pod.engine_idle"));
        long idleBefore = heard.count("pod.engine_idle");
        teleportReal(
                two,
                two.server().computeOnServer(s -> TestLayers.dimension(s, 1)),
                0.5,
                TestLayers.worldY(1, 100),
                0.5);
        await(context, heard, "the client in layer 1", client -> TestLayers.clientIsIn(client, 1));
        teleportReal(two, Level.OVERWORLD, X + 3.5, FLOOR_Y, Z - 3.5);
        await(
                context,
                heard,
                "a new pod.engine_idle after returning to the overworld",
                client -> ClientLight.clientLevel(client).dimension().equals(Level.OVERWORLD)
                        && ClientLight.clientLevel(client).getEntity(podId) instanceof PodEntity returned
                        && returned.tickCount > 0
                        && heard.count("pod.engine_idle") > idleBefore);
    }

    private static void teleportReal(TwoPlayerServer two, ResourceKey<Level> dimension, double x, double y, double z) {
        two.server().runOnServer(server -> {
            ServerPlayer real = server.getPlayerList().getPlayers().stream()
                    .filter(player -> player != two.mock().player())
                    .findFirst()
                    .orElseThrow();
            real.teleportTo(ClientLight.serverLevel(server, dimension), x, y, z, Set.of(), 0, 0, true);
        });
    }

    private static void terminalsAndUi(ClientGameTestContext context, Heard heard) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            Scene scene = singleplayer.getServer().computeOnServer(SoundWiringClientTest::setUp);

            // Founding the charter (setUp) is the arrival at the colony: the hymn plays, once, to the founder.
            await(context, heard, "hymn.colony on founding the charter", client -> heard.count("hymn.colony") == 1);

            // Riding a pod below the urgent fuel level sounds the klaxon.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                require(
                        player.startRiding(TestEntities.require(server.overworld(), scene.podId())),
                        "the player could not mount the pod");
            });
            await(context, heard, "alarm.fuel_critical", client -> heard.count("alarm.fuel_critical") > 0);
            // Above the urgent level but still low, the slower buzzer sounds instead.
            singleplayer
                    .getServer()
                    .runOnServer(server -> TestEntities.require(server.overworld(), scene.podId(), PodEntity.class)
                            .setFuel(15f));
            await(context, heard, "fuel.low", client -> heard.count("fuel.low") > 0);
            // Exactly at the urgent level counts as urgent: the klaxon sounds again.
            long klaxons = heard.count("alarm.fuel_critical");
            singleplayer
                    .getServer()
                    .runOnServer(server -> TestEntities.require(server.overworld(), scene.podId(), PodEntity.class)
                            .setFuel(PodTuning.DEFAULT.fuel().urgentFuelPercent()));
            await(
                    context,
                    heard,
                    "alarm.fuel_critical at the urgent level",
                    client -> heard.count("alarm.fuel_critical") > klaxons);

            // #1664: the hull alarm. The pod's hull has been full since the pilot sat down, and the alarm sounds on
            // the first tick of a low hull, so none has sounded yet.
            require(heard.count("alarm.hull_critical") == 0, "a full hull sounded the hull alarm");
            // Under the low fraction, on the surface, far from any layer floor (no signal decay), it sounds.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = TestEntities.require(server.overworld(), scene.podId(), PodEntity.class);
                pod.setHull(pod.maxHull() * 0.2f);
            });
            await(
                    context,
                    heard,
                    "alarm.hull_critical at a fifth of the hull, away from any floor",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity pod
                            && SignalDecay.intensity(pod) == 0
                            && heard.count("alarm.hull_critical") > 0);
            // A lower hull whoops more often: count the whoops over one window nearly empty and one just under the
            // line (HullAlarmTest pins the pace and the edge at the low fraction).
            long nearlyEmpty = whoopsOver(context, singleplayer, scene, heard, 0.01f);
            long justUnder = whoopsOver(context, singleplayer, scene, heard, 0.29f);
            require(
                    nearlyEmpty > justUnder && justUnder > 0,
                    "over " + WHOOP_WINDOW_TICKS + " ticks the hull alarm whooped " + nearlyEmpty
                            + " times nearly empty and " + justUnder + " times just under the line");
            // A restored hull silences it.
            setHull(context, singleplayer, scene, 1f);
            requireSilent(context, heard, "the hull restored");
            // So does leaving the seat with the hull still low.
            setHull(context, singleplayer, scene, 0.1f);
            long beforeLeaving = heard.count("alarm.hull_critical");
            await(
                    context,
                    heard,
                    "alarm.hull_critical at a tenth of the hull",
                    client -> heard.count("alarm.hull_critical") > beforeLeaving);
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            await(
                    context,
                    heard,
                    "the pilot out of the seat",
                    client -> client.player != null && client.player.getVehicle() == null);
            requireSilent(context, heard, "the pilot out of the seat at a tenth of the hull");
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = TestEntities.require(server.overworld(), scene.podId(), PodEntity.class);
                pod.setHull(pod.maxHull());
            });

            // A terminal: music while it is open, letters while it types, and a sound for a sale, an error and
            // a purchase.
            open(context, scene.processor());
            await(
                    context,
                    heard,
                    "music.terminal and ui.typewriter on opening the terminal",
                    client -> heard.count("music.terminal") == 1 && heard.count("ui.typewriter") > 0);
            context.clickScreenButton("SELL ALL CARRIED CARGO");
            await(context, heard, "ui.sale", client -> heard.count("ui.sale") > 0);
            require(heard.count("ui.error") == 0, "a sale that works is not an error");
            context.runOnClient(client -> ClientPlayNetworking.send(
                    new TerminalActionPayload(scene.processor(), OreProcessor.SELL_INVENTORY, new CompoundTag())));
            await(context, heard, "ui.error", client -> heard.count("ui.error") > 0);
            require(heard.count("ui.sale") == 1, "a refused sale makes no sale sound");

            // Closing the terminal ends its music: opening another starts it again.
            context.setScreen(() -> null);
            context.waitTicks(SETTLE_TICKS);
            open(context, scene.pump());
            await(
                    context,
                    heard,
                    "music.terminal again on a second terminal",
                    client -> heard.count("music.terminal") == 2);
            ClientWait.until(context, "the buy button live", client -> buy(client));
            context.clickScreenButton("BUY 1 L");
            await(context, heard, "ui.purchase", client -> heard.count("ui.purchase") > 0);
            context.setScreen(() -> null);

            // A pod loop ends with the level: its pilot rides on a level change in no case, but the old level's pod
            // stays in the world.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                require(
                        player.startRiding(TestEntities.require(server.overworld(), scene.podId())),
                        "the player could not mount the pod");
            });
            await(
                    context,
                    heard,
                    "pod.engine_idle playing before the level change",
                    client -> heard.isPlaying(client.getSoundManager(), "pod.engine_idle"));
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .teleportTo(
                                    TestLayers.level(server, 1),
                                    0.5,
                                    TestLayers.worldY(1, 100),
                                    0.5,
                                    Set.of(),
                                    0,
                                    0,
                                    true));
            await(
                    context,
                    heard,
                    "pod.engine_idle stopped in layer 1",
                    client -> TestLayers.clientIsIn(client, 1)
                            && !heard.isPlaying(client.getSoundManager(), "pod.engine_idle"));

            // Each layer's zone biomes carry its music, and the client plays what the biome at the player says.
            int layers = singleplayer.getServer().computeOnServer(server -> LayerChain.count(server.registryAccess()));
            require(
                    layers == LAYER_MUSIC.size(),
                    "LAYER_MUSIC lists " + LAYER_MUSIC.size() + " layers, the world has " + layers);
            for (int layer = 1; layer <= layers; layer++) {
                int target = layer;
                singleplayer
                        .getServer()
                        .runOnServer(server -> server.getPlayerList()
                                .getPlayers()
                                .getFirst()
                                .teleportTo(
                                        TestLayers.level(server, target),
                                        0.5,
                                        TestLayers.worldY(target, 100),
                                        0.5,
                                        Set.of(),
                                        0,
                                        0,
                                        true));
                ClientWait.until(
                        context,
                        "the client in the target layer",
                        client -> client.level != null && TestLayers.clientIsIn(client, target));
                // The music is the biome's, so read it only once the client has the chunk and its biome.
                ClientWait.until(context, "the client's biome at the player in layer " + target, client -> {
                    Vec3 at = ClientSession.player(client).position();
                    return ClientLight.clientLevel(client)
                            .getBiome(BlockPos.containing(at))
                            .unwrapKey()
                            .filter(key -> key.identifier().getNamespace().equals(DeepCharter.MOD_ID))
                            .isPresent();
                });
                String expected = LAYER_MUSIC.get(layer - 1);
                Identifier music = context.computeOnClient(client -> {
                    Music playing = ClientLight.clientLevel(client)
                            .environmentAttributes()
                            .getValue(
                                    EnvironmentAttributes.BACKGROUND_MUSIC,
                                    ClientSession.player(client).position())
                            .defaultMusic()
                            .orElseThrow(() -> new AssertionError("layer " + target + " has no background music"));
                    client.getMusicManager().startPlaying(playing);
                    return playing.sound().value().location();
                });
                require(
                        music.equals(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, expected)),
                        "layer " + layer + " plays " + expected + ", got " + music);
                await(context, heard, "the music of layer " + layer, client -> heard.count(expected) > 0);
                String drone = "ambient.layer_" + layer + "_loop";
                await(
                        context,
                        heard,
                        "the drone bed of layer " + layer + " from the biome's ambient_sounds",
                        client -> heard.isPlaying(client.getSoundManager(), drone));
                context.runOnClient(client -> client.getMusicManager().stopPlaying());
            }
        }
    }

    /** Long enough for a few whoops at the slowest pace and more at the fastest. */
    private static final int WHOOP_WINDOW_TICKS = 120;
    /** Longer than the slowest pace, so a whoop that should not play would. */
    private static final int SILENT_TICKS = HullAlarm.SLOW_TICKS + 8;

    /** Sets the pod's hull to {@code share} of its most and waits until the client reads it. */
    private static void setHull(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Scene scene, float share) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = TestEntities.require(server.overworld(), scene.podId(), PodEntity.class);
            pod.setHull(pod.maxHull() * share);
        });
        ClientWait.until(
                context,
                "the client reads the hull at " + share,
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && Math.abs(pod.hull() - pod.maxHull() * share) < 0.01f);
    }

    /** The hull alarm's whoops over {@link #WHOOP_WINDOW_TICKS}, once the client reads the hull at {@code share}. */
    private static long whoopsOver(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            Scene scene,
            Heard heard,
            float share) {
        setHull(context, singleplayer, scene, share);
        long before = heard.count("alarm.hull_critical");
        context.waitTicks(WHOOP_WINDOW_TICKS); // tick-wait: a pace is whoops per fixed span, so the span is waited out
        return heard.count("alarm.hull_critical") - before;
    }

    private static void requireSilent(ClientGameTestContext context, Heard heard, String when) {
        long before = heard.count("alarm.hull_critical");
        context.waitTicks(SILENT_TICKS); // tick-wait: an absence has nothing to await, so it is given time to fail
        long after = heard.count("alarm.hull_critical");
        require(after == before, "the hull alarm whooped " + (after - before) + " times with " + when);
    }

    private record Scene(BlockPos processor, BlockPos pump, int podId) {}

    /** The player founds a charter with $20, carries ore, and has a repaired processor and pump and a nearly empty pod. */
    private static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), "Sound Test Charter").isEmpty(), "founding should succeed");
        var charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        require(Charters.deposit(server, charter, 20).isEmpty(), "the deposit should succeed");
        RepairState repairs = RepairState.get(server);
        for (TerminalType type : List.of(TerminalTypes.FUEL_PUMP, TerminalTypes.ORE_PROCESSOR)) {
            type.parts().forEach(part -> repairs.insert(type, part));
        }
        BlockPos pump = player.blockPosition().relative(Direction.EAST, 2);
        BlockPos processor = player.blockPosition().relative(Direction.SOUTH, 2);
        TerminalBlock.place(
                server.overworld(), pump, TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        TerminalBlock.place(
                server.overworld(),
                processor,
                TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                3);
        player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        pod.setPos(player.position().relative(Direction.WEST, 3));
        player.level().addFreshEntity(pod);
        PodComponents.register(pod, charter);
        pod.setFuel(5f);
        return new Scene(processor, pump, pod.getId());
    }

    private static void open(ClientGameTestContext context, BlockPos terminal) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.until(context, "a screen open", client -> client.gui.screen() != null);
    }

    /** The pump's buy button is live: the screen has seen the pod and the account. */
    private static boolean buy(Minecraft client) {
        return client.gui.screen() != null
                && client.gui.screen().children().stream()
                        .anyMatch(child -> child instanceof CrtButton button
                                && button.getMessage().getString().equals("BUY 1 L")
                                && button.active);
    }

    /** Waits on the wall clock, with what was awaited and what was heard in the failure. */
    private static void await(ClientGameTestContext context, Heard heard, String what, Predicate<Minecraft> condition) {
        ClientWait.until(context, what, condition, client -> "the client heard " + heard.played);
    }
}
