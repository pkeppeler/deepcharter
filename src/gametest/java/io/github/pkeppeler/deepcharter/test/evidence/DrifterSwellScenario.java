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
import java.util.function.Predicate;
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
 * the log says which frames each part takes. In order: it hangs in the air; it comes at a person on foot, swells and
 * bursts on them; seen from the side by a person on foot, it comes at a parked pod, swells and bursts; it does the same
 * to a pod that drills, seen from the seat; and the sac and the chain swell and burst with their stand-ins.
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
    private static final int GAS_TICKS = 40;
    /** The most ticks a drifter gets to come and burst. */
    private static final int LIFE_TICKS = 400;
    /** How far through its burst the still of it is taken: the petals are open and still lit. */
    private static final float BURST_STILL_TICKS = 4f;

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
                fromTheSeat(context, server, floor);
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
        record(context, IDLE_TICKS / 2);
        screenshot(context, "drifter-swell-idle");
        record(context, IDLE_TICKS / 2);
        server.runOnServer(s -> drifter.discard());
        part("idle");
    }

    /** It comes at a person from the dark, who does not go quiet. */
    private void onFoot(ClientGameTestContext context, TestServerContext server, int floor) {
        Vec3 eye = new Vec3(X - 13, floor + EYE_BLOCKS, Z + 0.5);
        Drifter drifter = place(server, DrifterVariant.JELLYFISH, new Vec3(X + 1, floor + 2.5, Z + 0.5), false);
        stand(context, server, eye, eye.add(10, 0.2, 0));
        noise(server, eye.subtract(0, EYE_BLOCKS, 0));
        until(context, server, drifter, it -> it.distanceToSqr(eye.x, it.getY(), eye.z) < 7 * 7);
        screenshot(context, "drifter-swell-approach");
        burst(context, server, drifter, "foot");
    }

    /** It comes at a pod someone has parked, with a noise beside it, and a person 7 blocks to the side watches. */
    private void fromTheSide(
            ClientGameTestContext context, TestServerContext server, int floor, DrifterVariant variant) {
        Vec3 pod = new Vec3(X - 3, floor, Z - 5);
        PodEntity parked = server.computeOnServer(s -> addPod(TestLayers.level(s, LAYER), pod));
        Drifter drifter = place(server, variant, pod.add(8.5, 1.5, 0), false);
        Vec3 eye = pod.add(2.6, EYE_BLOCKS, 7.6);
        stand(context, server, eye, pod.add(2.4, 1.3, 0));
        noise(server, pod);
        burst(context, server, drifter, "side-" + variant.id());
        server.runOnServer(s -> parked.discard());
    }

    /** It comes at a pod that drills, seen by its pilot. */
    private void fromTheSeat(ClientGameTestContext context, TestServerContext server, int floor) {
        Vec3 at = new Vec3(X - 12, floor, Z + 0.5);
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
        Drifter drifter = place(server, DrifterVariant.JELLYFISH, at.add(11, 1.2, 0), false);
        server.runOnServer(s -> LoudPods.make(pod));
        burst(context, server, drifter, "seat");
        server.runOnServer(s -> LoudPods.quiet(pod));
    }

    /** Records the rest of a drifter's life: a still as it is fullest and one of its burst, then the gas. */
    private void burst(ClientGameTestContext context, TestServerContext server, Drifter drifter, String what) {
        int full = DrifterTuning.DEFAULT.armTicks() - 6;
        until(context, server, drifter, it -> it.swellTicks() >= full);
        screenshot(context, "drifter-swell-" + what + "-swollen");
        until(context, server, drifter, Drifter::hasBurst);
        record(context, (int) BURST_STILL_TICKS);
        screenshot(context, "drifter-swell-" + what + "-burst");
        DrifterNoise.stop();
        record(context, GAS_TICKS);
        // The gas hangs on: the next part starts in clean air.
        context.waitTicks(DrifterTuning.DEFAULT.cloud().ticks() + 40); // tick-wait: the gas thins out
        part(what);
    }

    private void until(
            ClientGameTestContext context, TestServerContext server, Drifter drifter, Predicate<Drifter> done) {
        for (int ticks = 0; !server.computeOnServer(s -> done.test(drifter)); ticks++) {
            if (ticks > LIFE_TICKS) {
                throw new AssertionError("the drifter at " + drifter.position() + " did not get there");
            }
            record(context, 1);
        }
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
