package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * A pod led along a route on real ground while its pilot's map records it, for the recordings of the explored map
 * (#2264, #2292). It is placed a step at a time and its bore cleared round it, as digging the route would take an hour.
 */
public final class MineTour implements AutoCloseable {
    private static final double BLOCKS_A_TICK = 1.5;
    private static final int MAX_TICKS = 6000;
    /** The stop at each place: the pod moves eight times as fast as a real one, so it stops for the pilot to look. */
    private static final int LOOK_ROUND_TICKS = 15;

    /** The stop in a cave, whose walls lie far off. */
    private static final int CAVE_TICKS = 140;

    /** The rows a shaft passes the two great hollows on, at the top of layers 1 and 2. */
    private static final List<Integer> CAVE_ROWS = List.of(-83, -278);

    /** Moves the pod to a place, by the bore it clears, or with {@code jump} at once and without one. */
    public record Leg(int x, int y, int z, int tier, boolean jump) {
        public Leg(int x, int y, int z, int tier) {
            this(x, y, z, tier, false);
        }

        /** Back at a shaft's head: the way up shows nothing the way down did not. */
        public static Leg head(int x, int y, int z) {
            return new Leg(x, y, z, 2, true);
        }
    }

    /** The pod on its way; the server's tick moves it. */
    private static final class Tour {
        private final List<Leg> legs;
        private final PodEntity pod;
        private final ServerPlayer player;
        private int next;
        private int tier;
        private int waiting;

        Tour(List<Leg> legs, PodEntity pod, ServerPlayer player) {
            this.legs = legs;
            this.pod = pod;
            this.player = player;
        }

        boolean done() {
            return next >= legs.size();
        }

        void tick() {
            if (done()) {
                return;
            }
            if (waiting > 0) {
                waiting--;
                hold();
                return;
            }
            Leg leg = legs.get(next);
            if (tier != leg.tier()) {
                tier = leg.tier();
                ScannerPods.fit(player.level().getServer(), player, pod, tier);
            }
            if (leg.jump()) {
                pod.setPos(leg.x() + 0.5, leg.y(), leg.z() + 0.5);
            }
            Vec3 to = new Vec3(leg.x() + 0.5, leg.y(), leg.z() + 0.5).subtract(pod.position());
            if (to.length() < 0.01) {
                next++;
                waiting = CAVE_ROWS.contains(leg.y()) ? CAVE_TICKS : LOOK_ROUND_TICKS;
                return;
            }
            if (Math.abs(to.x) + Math.abs(to.z) > 0.5) {
                pod.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
            }
            Vec3 at = pod.position()
                    .add(to.length() <= BLOCKS_A_TICK ? to : to.normalize().scale(BLOCKS_A_TICK));
            bore(BlockPos.containing(at));
            pod.setPos(at);
            hold();
        }

        private void hold() {
            pod.setDeltaMovement(Vec3.ZERO);
            pod.setFuel(100f);
            pod.setHull(100f);
        }

        private void bore(BlockPos feet) {
            int side = pod.chassis().boreWidth() / 2;
            for (BlockPos pos : BlockPos.betweenClosed(
                    feet.offset(-side, -1, -side),
                    feet.offset(side, pod.chassis().boreHeight(), side))) {
                player.level()
                        .setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    private final AtomicReference<Optional<Tour>> touring = new AtomicReference<>(Optional.empty());

    public MineTour() {
        ServerTickEvents.END_SERVER_TICK.register(server -> touring.get().ifPresent(Tour::tick));
    }

    /**
     * Puts {@code player} in a Mole with a scanner, lights and {@code parts}, on the ground at ({@code x}, {@code z}),
     * and answers the row it stands on. Server thread.
     */
    // seats-pod: the player boards on natural ground, before any bore is cleared
    public static int board(ServerLevel level, ServerPlayer player, int x, int z, List<ComponentTrack> parts) {
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + 1;
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(x + 0.5, ground, z + 0.5);
        pod.setFuel(100f);
        pod.setNoGravity(true);
        level.addFreshEntity(pod); // arrived-ok: the caller waited for the player to arrive
        ScannerPods.fit(level.getServer(), player, pod, 1);
        ScannerPods.fit(level.getServer(), player, pod, ComponentTrack.LIGHTS, 1);
        for (ComponentTrack track : parts) {
            ScannerPods.fit(level.getServer(), player, pod, track, 1);
        }
        if (!player.startRiding(pod)) {
            throw new AssertionError("the player could not mount the pod");
        }
        return ground;
    }

    /** Leads the pod along {@code legs} and waits until it is there. */
    public void go(ClientGameTestContext context, TestSingleplayerContext singleplayer, List<Leg> legs) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            touring.set(Optional.of(new Tour(legs, TestEntities.vehicle(player, PodEntity.class), player)));
        });
        for (int ticks = 0; ticks < MAX_TICKS; ticks += 10) {
            context.waitTicks(10);
            if (touring.get().filter(Tour::done).isPresent()) {
                return;
            }
        }
        throw new AssertionError("the tour did not end within " + MAX_TICKS + " ticks");
    }

    /** No pod is led any more. */
    @Override
    public void close() {
        touring.set(Optional.empty());
    }
}
