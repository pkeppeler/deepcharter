package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.TowChainRenderer;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest: a remote client sees a tow. The mock pilot drives a tower, and the real client, which rides nothing, sees the
 * synced cable on the pod behind it, sees that pod follow, and sees the cable come off.
 */
public class TowingClientTest implements FabricClientGameTest {
    private static final int X = 700;
    private static final int Z = 700;
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 200);
    private static final Vec3 TOWER_AT = new Vec3(X + 0.5, FLOOR_Y, Z + 0.5);
    private static final Vec3 TOWED_AT = TOWER_AT.add(0, 0, -2);
    private static final double MIN_FOLLOWED_BLOCKS = 5;
    /** What the client's pods may disagree by: each one is interpolated from what the server last sent. */
    private static final double CLIENT_LAG_BLOCKS = 1.5;

    private static final int BORE_Z = Z + 24;
    private static final int BORE_LENGTH = 22;
    private static final int BORE_HEIGHT = 14;
    /** Blocks a tick: as fast as a rotor climbs, and as fast as a tow behind such a tower catches up. */
    private static final double[] PACES = {0.35, 0.85};
    /** The client's slide over two ticks and the tick that a move is on its way, which is 3, and one late move. */
    private static final double MOST_TICKS_BEHIND = 4;

    /** The two pods by UUID: a pod whose chunk is unloaded and loaded again comes back as a new entity with a new id. */
    private record Rig(UUID tower, UUID towed) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            two.server().runOnServer(server -> build(server.overworld(), two));
            ClientWait.arrived(context, two.server());
            ClientWait.overworldEntityTicking(context, two.server(), TOWER_AT, TOWED_AT);
            Rig rig = two.server().computeOnServer(server -> setUp(server.overworld(), two));
            ClientWait.until(
                    context,
                    "the client sees both pods with the cable between them",
                    client -> podIfPresent(client, rig.tower()) != null
                            && podIfPresent(client, rig.towed()) != null
                            && Optional.of(rig.tower()).equals(PodTowing.towerId(pod(client, rig.towed()))));
            Vec3 towedStart =
                    context.computeOnClient(client -> pod(client, rig.towed()).position());

            two.server().runOnServer(server -> two.mock().setInput(FORWARD));
            // Until the client sees the follow, not for a count of client ticks: the client ticks unthrottled, and a
            // server still generating the tall world's chunks has run few of them (CI: 90 ticks behind, the pod 3.7
            // blocks along).
            ClientWait.until(
                    context,
                    "the client sees the towed pod follow its tower " + MIN_FOLLOWED_BLOCKS + " blocks",
                    client -> {
                        PodEntity towed = podIfPresent(client, rig.towed());
                        return towed != null
                                && towed.position().subtract(towedStart).horizontalDistance() >= MIN_FOLLOWED_BLOCKS;
                    });
            two.server().runOnServer(server -> two.mock().releaseInput());
            context.waitTicks(10);

            Vec3 towedEnd =
                    context.computeOnClient(client -> pod(client, rig.towed()).position());
            Vec3 towerEnd =
                    context.computeOnClient(client -> pod(client, rig.tower()).position());
            double followed = towedEnd.subtract(towedStart).horizontalDistance();
            require(
                    !(followed < MIN_FOLLOWED_BLOCKS),
                    "The client should see the towed pod follow its tower, it moved " + followed + " blocks");
            double gap = towedEnd.distanceTo(towerEnd);
            double trail = context.computeOnClient(
                    client -> TowTuning.DEFAULT.trailDistance(pod(client, rig.tower()), pod(client, rig.towed())));
            require(
                    !(gap > trail + CLIENT_LAG_BLOCKS),
                    "The client should see the towed pod within the cable's trail of its tower, it is " + gap
                            + " blocks away");

            context.runOnClient(client -> {
                PodEntity tower = pod(client, rig.tower());
                PodEntity towed = pod(client, rig.towed());
                List<PodEntity> pods = List.of(tower, towed);
                Vec3 camera = ClientSession.player(client).position();
                TowChainRenderer.Chain chain = Objects.requireNonNull(
                        TowChainRenderer.chainFor(
                                ClientLight.clientLevel(client), towed, pods, 1f, camera.x, camera.y, camera.z),
                        "The renderer should draw a line for the towed pod");
                require(chain.curve.links > 0, "The renderer should draw a line for the towed pod");
                double hitchGap = Math.sqrt(Math.pow(chain.curve.x[0] - chain.curve.x[chain.curve.links], 2)
                        + Math.pow(chain.curve.y[0] - chain.curve.y[chain.curve.links], 2)
                        + Math.pow(chain.curve.z[0] - chain.curve.z[chain.curve.links], 2));
                double trailLine = TowTuning.DEFAULT.lineLength();
                require(
                        hitchGap < trailLine + CLIENT_LAG_BLOCKS,
                        "The line between the hitches is at most the rope and a little lag, it is " + hitchGap);
                require(
                        TowChainRenderer.chainFor(
                                        ClientLight.clientLevel(client), tower, pods, 1f, camera.x, camera.y, camera.z)
                                == null,
                        "The renderer should draw no line for the tower");
                require(
                        TowChainRenderer.chainFor(
                                        ClientLight.clientLevel(client),
                                        towed,
                                        List.of(towed),
                                        1f,
                                        camera.x,
                                        camera.y,
                                        camera.z)
                                == null,
                        "The renderer should draw no line while the tower is not loaded on the client");
            });

            two.server().runOnServer(server -> {
                PodEntity towed = TestEntities.require(server.overworld(), rig.towed(), PodEntity.class);
                require(PodTowing.isTowed(towed), "the towed pod should have a cable to take off");
                PodTowing.detach(towed);
            });
            ClientWait.until(
                    context,
                    "the client sees the cable come off the towed pod",
                    client ->
                            podIfPresent(client, rig.towed()) != null && !PodTowing.isTowed(pod(client, rig.towed())));
            context.runOnClient(client -> {
                PodEntity towed = pod(client, rig.towed());
                Vec3 camera = ClientSession.player(client).position();
                require(
                        TowChainRenderer.chainFor(
                                        ClientLight.clientLevel(client),
                                        towed,
                                        List.of(pod(client, rig.tower()), towed),
                                        1f,
                                        camera.x,
                                        camera.y,
                                        camera.z)
                                == null,
                        "The renderer should draw no line once the cable is off");
            });
            for (double pace : PACES) {
                seesNoTowInTheRock(context, two, pace);
            }
        }
    }

    /**
     * A tower flies through a bore as wide as the pods, round a bend and up a shaft, {@code pace} blocks a tick. The
     * client draws its tow round the bend after it, never deeper in the rock than one tick of the tow's own way, with
     * the cable's end on its hull (#2781).
     */
    private static void seesNoTowInTheRock(ClientGameTestContext context, TwoPlayerServer two, double pace) {
        Vec3 start = new Vec3(X + 1, FLOOR_Y, BORE_Z + 9);
        Vec3 bend = new Vec3(X + 1, FLOOR_Y, BORE_Z + BORE_LENGTH - 1);
        double level = bend.z - start.z;
        two.server().runOnServer(server -> bore(server.overworld()));
        ClientWait.overworldEntityTicking(context, two.server(), start, bend);
        double trail = TowTuning.DEFAULT.trailDistance(Chassis.MOLE, Chassis.MOLE);
        Rig rig = two.server().computeOnServer(server -> {
            PodEntity tower = spawn(server.overworld(), start);
            PodEntity towed = spawn(server.overworld(), start.add(0, 0, -trail));
            PodTowing.attach(tower, towed);
            return new Rig(tower.getUUID(), towed.getUUID());
        });
        ClientWait.until(
                context,
                "the client sees both pods in the bore",
                client -> podIfPresent(client, rig.tower()) != null
                        && podIfPresent(client, rig.towed()) != null
                        && PodTowing.isTowed(pod(client, rig.towed())));
        Vec3[] was = {start.add(0, 0, -trail)};
        double longest = 0;
        double deepest = 0;
        double furthest = 0;
        double cableOff = 0;
        int ticks = (int) Math.ceil((level + BORE_HEIGHT + 6) / pace);
        for (int tick = 1; tick <= ticks; tick++) {
            double way = tick * pace;
            Vec3 at = way <= level ? start.add(0, 0, way) : bend.add(0, way - level, 0);
            two.server().runOnServer(server -> {
                PodEntity tower = TestEntities.require(server.overworld(), rig.tower(), PodEntity.class);
                tower.setPos(at);
                tower.setDeltaMovement(Vec3.ZERO);
            });
            context.waitTick();
            Vec3 now = two.server()
                    .computeOnServer(server -> TestEntities.require(server.overworld(), rig.towed())
                            .position());
            longest = Math.max(longest, now.distanceTo(was[0]));
            was[0] = now;
            double[] seen = context.computeOnClient(client -> {
                PodEntity towed = pod(client, rig.towed());
                Vec3 camera = ClientSession.player(client).position();
                TowChainRenderer.Chain chain = Objects.requireNonNull(TowChainRenderer.chainFor(
                        ClientLight.clientLevel(client),
                        towed,
                        List.of(pod(client, rig.tower()), towed),
                        1f,
                        camera.x,
                        camera.y,
                        camera.z));
                int end = chain.curve.links;
                Vec3 hitch = new Vec3(chain.curve.x[end], chain.curve.y[end], chain.curve.z[end]);
                return new double[] {
                    depth(towed),
                    towed.position().distanceTo(now),
                    Math.sqrt(towed.getBoundingBox().distanceToSqr(hitch))
                };
            });
            deepest = Math.max(deepest, seen[0]);
            furthest = Math.max(furthest, seen[1]);
            cableOff = Math.max(cableOff, seen[2]);
        }
        DeepCharter.LOGGER.info(
                "[tow-drawn] pace {}: longest step {}, drawn {} deep in the rock, {} behind the server, cable {} off",
                pace,
                longest,
                deepest,
                furthest,
                cableOff);
        double end = was[0].y;
        require(end > FLOOR_Y + BORE_HEIGHT - 4, "the tow should have come up the shaft, it is at " + was[0]);
        two.server().runOnServer(server -> {
            TestEntities.require(server.overworld(), rig.tower()).discard();
            TestEntities.require(server.overworld(), rig.towed()).discard();
        });
        String at = " at " + pace + " blocks a tick, its longest step " + longest;
        require(deepest <= longest, "the client drew the tow " + deepest + " blocks deep in the rock" + at);
        require(furthest <= MOST_TICKS_BEHIND * longest, "the client drew the tow " + furthest + " blocks behind" + at);
        require(cableOff < 0.1, "the cable ends " + cableOff + " blocks off the drawn hull" + at);
    }

    /** How deep the drawn hull of {@code pod} is in the rock: what has to come off its every side to free it. */
    private static double depth(PodEntity pod) {
        double off = 0;
        while (off < pod.getBbWidth() / 2
                && !pod.level().noBlockCollision(pod, pod.getBoundingBox().deflate(off))) {
            off += 0.01;
        }
        return off;
    }

    /**
     * A tunnel along z and a shaft up from its end, just wide and high enough for a Mole, in rock that is open above
     * the shaft.
     */
    private static void bore(ServerLevel level) {
        int end = BORE_Z + BORE_LENGTH;
        fill(level, X - 2, X + 3, FLOOR_Y - 2, FLOOR_Y + BORE_HEIGHT, BORE_Z - 2, end + 2, Blocks.STONE);
        fill(level, X - 2, X + 3, FLOOR_Y + BORE_HEIGHT + 1, FLOOR_Y + BORE_HEIGHT + 12, BORE_Z, end + 2, Blocks.AIR);
        fill(level, X, X + 1, FLOOR_Y, FLOOR_Y + 2, BORE_Z, end - 1, Blocks.AIR);
        fill(level, X, X + 1, FLOOR_Y, FLOOR_Y + BORE_HEIGHT, end - 2, end - 1, Blocks.AIR);
    }

    /** The client's copy of the pod, or null while it does not see it. */
    private static PodEntity pod(Minecraft client, UUID id) {
        return Objects.requireNonNull(podIfPresent(client, id), () -> "the client sees no pod " + id);
    }

    private static @Nullable PodEntity podIfPresent(Minecraft client, UUID id) {
        return ClientLight.clientLevel(client).getEntity(id) instanceof PodEntity pod ? pod : null;
    }

    /** A stone slab high above the terrain, the real player on it and the mock where the tower will stand. */
    private static void build(ServerLevel level, TwoPlayerServer two) {
        fill(level, FLOOR_Y - 8, FLOOR_Y - 1, Blocks.STONE);
        fill(level, FLOOR_Y, FLOOR_Y + 10, Blocks.AIR);
        ServerPlayer real = level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
        real.teleportTo(level, X + 4.5, FLOOR_Y, Z + 8.5, Set.of(), 0, 0, true);
        two.mock().teleportTo(level, TOWER_AT, 0, 0);
    }

    /** The mock in a tower with a pod on a cable behind it, on the slab {@link #build} made. */
    private static Rig setUp(ServerLevel level, TwoPlayerServer two) {
        Vec3 at = TOWER_AT;
        PodEntity tower = spawn(level, at);
        PodEntity towed = spawn(level, TOWED_AT);
        require(two.mock().player().startRiding(tower), "the mock pilot could not mount the tower");
        PodTowing.attach(tower, towed);
        return new Rig(tower.getUUID(), towed.getUUID());
    }

    private static PodEntity spawn(ServerLevel level, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static void fill(ServerLevel level, int yFrom, int yTo, Block block) {
        fill(level, X - 4, X + 5, yFrom, yTo, Z - 6, Z + 16, block);
    }

    private static void fill(
            ServerLevel level, int xFrom, int xTo, int yFrom, int yTo, int zFrom, int zTo, Block block) {
        for (int x = xFrom; x <= xTo; x++) {
            for (int y = yFrom; y <= yTo; y++) {
                for (int z = zFrom; z <= zTo; z++) {
                    level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 3);
                }
            }
        }
    }
}
