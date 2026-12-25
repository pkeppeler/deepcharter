package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrifterNoise;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.LoudPods;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "drifter-swell" (#1212): the life of a jellyfish in a cavern cut in the Spore Fields of layer 3, in
 * the zone's own haze and dark, with a few glowcaps on the floor. One frame a tick, so 20 frames a second is real time;
 * the log says at which frame each part ends. In order: it hangs in the air; it comes at a person on foot, swells and
 * bursts on them; seen from the side by a person on foot, it comes at a parked pod, swells and bursts; it does the same
 * to a pod that drills, seen from the seat; near and far from the seat a swell is held as the noise stops; and the sac
 * and the chain swell and burst with their stand-ins.
 */
public class DrifterSwellScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(DrifterSwellScenario.class);
    private static final int LAYER = 3;
    /** The Spore Fields, the middle of the layer's three zones. */
    private static final int ZONE = 1;

    private static final int X = 6400;
    private static final int Z = 6400;
    private static final int HALF_LENGTH = 18;
    private static final int HALF_WIDTH = 9;
    private static final int HEIGHT = 11;
    private static final double EYE_BLOCKS = 1.62;
    private static final int IDLE_TICKS = 96;
    /** Ticks in which a drifter comes 11 blocks, bursts, and fills the air with its gas; and 7 blocks. */
    private static final int FAR_TICKS = 220;

    private static final int NEAR_TICKS = 150;
    /** How far before the seat a drifter hangs whose swell is held; the haze ends at 20. */
    private static final List<Double> HELD_BLOCKS = List.of(6.0, 12.0, 20.0);
    /** Ticks it swells before the noise stops, and ticks shown after: the 40 it is held for, and it sinking back. */
    private static final int SWELL_TICKS = 55;

    private static final int HELD_TICKS = 90;

    private int recorded;

    @Override
    protected String name() {
        return "drifter-swell";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            int floor = server.computeOnServer(s -> {
                s.getGameRules().set(GameRules.SPAWN_MONSTERS, false, s);
                ServerLevel level = TestLayers.level(s, LAYER);
                int minY = TestLayers.band(level, LAYER).minY();
                int height = TestLayers.band(level, LAYER).height();
                int y = minY + height * (2 * ZONE + 1) / 6;
                build(level, y);
                ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
                // The suit's clock and the gas's blindness would end the view; a drifter comes at a creative player
                // as at any other, and bursts on them.
                player.setGameMode(GameType.CREATIVE);
                player.teleportTo(level, X + 0.5, y, Z + 0.5, Set.of(), 0f, 0f, true);
                return y;
            });
            ClientWait.chunksAround(context, X, Z, HALF_LENGTH + 2);
            ClientWait.arrived(context, server);
            ClientWait.lightSettled(context, server, LAYER, X, Z, HALF_LENGTH);
            ClientWait.worldDrawn(context);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            EvidencePins.handsHidden = true;
            try {
                ClientChecks.withHudHidden(context, () -> {
                    idle(context, server, floor);
                    onFoot(context, server, floor);
                    for (DrifterVariant variant : DrifterVariant.values()) {
                        fromTheSide(context, server, floor, variant);
                    }
                });
                PodEntity pod = seat(context, server, floor);
                for (double away : HELD_BLOCKS) {
                    held(context, server, pod, away);
                }
                fromTheSeat(context, server, pod);
            } finally {
                EvidencePins.reset();
                DrifterNoise.stop();
            }
        }
    }

    /** It hangs 5 blocks in front of a person, at rest. */
    private void idle(ClientGameTestContext context, TestServerContext server, int floor) {
        Vec3 eye = new Vec3(X - 6, floor + EYE_BLOCKS, Z + 0.5);
        Vec3 feet = new Vec3(X - 0.5, floor + 2.2, Z + 0.5);
        Drifter drifter = place(server, DrifterVariant.JELLYFISH, feet, true);
        stand(context, server, eye, feet.add(0, 0.3, 0));
        record(context, IDLE_TICKS);
        server.runOnServer(s -> drifter.discard());
        part("idle");
    }

    /** It comes at a person from the dark, who does not go quiet. */
    private void onFoot(ClientGameTestContext context, TestServerContext server, int floor) {
        Vec3 eye = new Vec3(X - 13, floor + EYE_BLOCKS, Z + 0.5);
        Drifter drifter = place(server, DrifterVariant.JELLYFISH, eye.add(11, 0.5, 0), false);
        stand(context, server, eye, eye.add(10, 0.2, 0));
        noise(server, eye.subtract(0, EYE_BLOCKS, 0));
        life(context, server, drifter, FAR_TICKS, "foot");
    }

    /** It comes at a pod someone has parked, with a noise beside it, and a person 5 blocks to the side watches. */
    private void fromTheSide(
            ClientGameTestContext context, TestServerContext server, int floor, DrifterVariant variant) {
        Vec3 pod = new Vec3(X - 3, floor, Z - 5);
        PodEntity parked = server.computeOnServer(s -> addPod(TestLayers.level(s, LAYER), pod));
        Drifter drifter = place(server, variant, pod.add(7.5, 1.5, 0), false);
        // The chain is the tallest: it needs more room above and below.
        double off = variant == DrifterVariant.CHAIN ? 7.5 : 5;
        stand(context, server, pod.add(2.4, EYE_BLOCKS + 0.3, off), pod.add(2.4, 1.7, 0));
        noise(server, pod);
        life(context, server, drifter, NEAR_TICKS, "side-" + variant.id());
        server.runOnServer(s -> parked.discard());
    }

    /** It comes at a pod that drills, seen by its pilot. */
    private void fromTheSeat(ClientGameTestContext context, TestServerContext server, PodEntity pod) {
        Drifter drifter = place(server, DrifterVariant.JELLYFISH, pod.position().add(11, 1.2, 0), false);
        server.runOnServer(s -> LoudPods.make(pod));
        life(context, server, drifter, FAR_TICKS, "seat");
        server.runOnServer(s -> LoudPods.quiet(pod));
    }

    /**
     * It swells {@code away} blocks before the seat, at a pod parked beside it, and then the noise stops: its light
     * goes steady and soft at once, and two seconds later it sinks back.
     */
    private void held(ClientGameTestContext context, TestServerContext server, PodEntity pod, double away) {
        Vec3 at = pod.position().add(away, 1.2, 0);
        PodEntity parked = server.computeOnServer(
                s -> addPod(TestLayers.level(s, LAYER), pod.position().add(away, 0, 5)));
        Drifter drifter = place(server, DrifterVariant.JELLYFISH, at, false);
        // Beyond the drifter, so that it swells without coming nearer to the seat.
        noise(server, at.add(4, 0, 0));
        record(context, SWELL_TICKS);
        DrifterNoise.stop();
        record(context, HELD_TICKS);
        if (server.computeOnServer(s -> drifter.hasBurst() || drifter.swellTicks() > 0)) {
            throw new AssertionError("the swell did not go back: " + drifter.swellTicks());
        }
        server.runOnServer(s -> {
            drifter.discard();
            parked.discard();
        });
        part("held-" + Math.round(away));
    }

    /** Seats the player in a pod at the cavern's west end, looking down its length. */
    private static PodEntity seat(ClientGameTestContext context, TestServerContext server, int floor) {
        Vec3 at = new Vec3(X - 14, floor, Z + 0.5);
        stand(context, server, at.add(0, EYE_BLOCKS, 0), at.add(10, EYE_BLOCKS, 0));
        PodEntity pod = server.computeOnServer(s -> {
            PodEntity made = addPod(TestLayers.level(s, LAYER), at);
            if (!s.getPlayerList().getPlayers().getFirst().startRiding(made)) {
                throw new AssertionError("the player could not mount the pod");
            }
            return made;
        });
        ClientWait.until(
                context,
                "the pilot seated",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        context.runOnClient(client -> {
            if (client.player != null) {
                client.player.setYRot(-90f);
                client.player.setXRot(0f);
            }
        });
        context.waitTicks(40); // tick-wait: the camera eases into the seat
        return pod;
    }

    /**
     * Records a drifter from here to the gas it leaves, in one run with a frame for every tick: a wait between two
     * frames would lose ticks.
     */
    private void life(
            ClientGameTestContext context, TestServerContext server, Drifter drifter, int ticks, String what) {
        record(context, ticks);
        if (!server.computeOnServer(s -> drifter.hasBurst())) {
            throw new AssertionError(
                    what + ": the drifter did not burst in " + ticks + " ticks; it is at " + drifter.position());
        }
        part(what);
        DrifterNoise.stop();
        context.waitTicks(DrifterTuning.DEFAULT.cloud().ticks()); // tick-wait: the gas thins out
    }

    private static void noise(TestServerContext server, Vec3 at) {
        server.runOnServer(s -> DrifterNoise.make(TestLayers.level(s, LAYER), at));
    }

    private void record(ClientGameTestContext context, int ticks) {
        framesWithinTicks(context, ticks, 1);
        recorded += ticks;
    }

    private void part(String what) {
        LOGGER.info("[drifter-swell] {} ends at frame {}", what, recorded);
    }

    /** Puts the player's eye at {@code eye}, turned to {@code target}, and waits for the frame to settle. */
    private static void stand(ClientGameTestContext context, TestServerContext server, Vec3 eye, Vec3 target) {
        Aim aim = Aim.from(eye, target);
        Vec3 feet = eye.subtract(0, EYE_BLOCKS, 0);
        server.runOnServer(s -> {
            ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
            player.teleportTo(
                    TestLayers.level(s, LAYER), feet.x, feet.y, feet.z, Set.of(), aim.yaw(), aim.pitch(), true);
        });
        ClientWait.until(
                context,
                "the camera at " + eye,
                client -> client.player != null
                        && client.player.position().distanceToSqr(feet) < 0.01
                        && ClientWait.isWorldDrawn(client));
        ClientWait.arrived(context, server);
        context.waitTicks(20); // tick-wait: the fog and the motes settle in the frame
    }

    private static Drifter place(TestServerContext server, DrifterVariant variant, Vec3 feet, boolean still) {
        return server.computeOnServer(s -> {
            ServerLevel level = TestLayers.level(s, LAYER);
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, level);
            drifter.setVariant(variant);
            drifter.setNoAi(still);
            drifter.setPos(feet);
            level.addFreshEntity(drifter);
            return drifter;
        });
    }

    private static PodEntity addPod(ServerLevel level, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(at);
        pod.setYRot(-90f);
        level.addFreshEntity(pod);
        return pod;
    }

    /** A cavern cut in the zone's own rock, its biome left as the world made it, with glowcaps here and there. */
    private static void build(ServerLevel level, int floor) {
        BlockPos low = new BlockPos(X - HALF_LENGTH, floor, Z - HALF_WIDTH);
        BlockPos high = new BlockPos(X + HALF_LENGTH, floor + HEIGHT - 1, Z + HALF_WIDTH);
        RoomSeal.seal(level, low, high);
        BlockPos middle = new BlockPos(X, floor + 2, Z);
        Optional<Identifier> biome = level.getBiome(middle).unwrapKey().map(key -> key.identifier());
        if (!biome.map(Identifier::getPath).equals(Optional.of("spore_fields"))) {
            throw new IllegalStateException("the cavern is in " + biome + ", not in the Spore Fields");
        }
        RoomCarver.carve(
                level,
                low.below(),
                high.atY(floor - 1),
                LayerBlocks.groundOf(level, floor).defaultBlockState());
        RoomCarver.carve(level, low, high, Blocks.AIR.defaultBlockState());
        for (BlockPos at : List.of(
                middle.offset(5, -2, 6),
                middle.offset(6, -2, 5),
                middle.offset(-8, -2, -7),
                middle.offset(2, -2, -8),
                middle.offset(12, -2, -5),
                middle.offset(13, -2, 3),
                middle.offset(-15, -2, 5))) {
            level.setBlock(at, LayerBlocks.GLOWCAP.defaultBlockState(), 3);
        }
    }
}
