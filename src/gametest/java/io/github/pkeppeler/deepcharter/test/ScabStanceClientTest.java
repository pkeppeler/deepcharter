package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.creature.ScabRenderState;
import io.github.pkeppeler.deepcharter.client.creature.ScabRenderer;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The body of a Scab (#931) turns to the rock it holds on to: its feet, -y in its model, point at the floor, at a wall
 * it goes along or climbs, whichever way it was headed, and at the roof.
 */
public class ScabStanceClientTest implements FabricClientGameTest {
    /** Blocks over the ground, clear of all but the rock that each is given. */
    private static final int UP = 40;
    /** Blocks between two of them. */
    private static final int APART = 8;

    private static final int LONG = 5;
    /** Blocks a tick, as they walk. */
    private static final double STEP = 0.1;
    /** Ticks after which it has turned to what it holds on to and still has rock ahead. */
    private static final int WALKED = 25;

    /**
     * One Scab and its strip of rock.
     *
     * @param name  what it does
     * @param rock  where the rock is, from the cells it goes through
     * @param way   which way it goes
     * @param faces which way it was headed when it came
     */
    private record Case(String name, Direction rock, Direction way, Direction faces) {}

    private static final List<Case> CASES = List.of(
            new Case("on a floor", Direction.DOWN, Direction.EAST, Direction.EAST),
            new Case("along a wall", Direction.NORTH, Direction.EAST, Direction.EAST),
            new Case("under a roof", Direction.UP, Direction.EAST, Direction.EAST),
            new Case("up a wall ahead", Direction.EAST, Direction.UP, Direction.EAST),
            new Case("up a wall beside it", Direction.NORTH, Direction.UP, Direction.EAST),
            new Case("up a wall behind it", Direction.WEST, Direction.UP, Direction.EAST),
            new Case("down a wall ahead", Direction.EAST, Direction.DOWN, Direction.EAST));

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            BlockPos origin = singleplayer
                    .getServer()
                    .computeOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .blockPosition()
                            .above(UP));
            List<Integer> ids = singleplayer.getServer().computeOnServer(server -> set(server, origin));
            ClientWait.until(
                    context,
                    "every Scab and its rock on the client",
                    client -> ids.stream().allMatch(id -> level(client).getEntity(id) instanceof Scab)
                            && IntStream.range(0, CASES.size())
                                    .allMatch(n -> level(client)
                                            .getBlockState(start(origin, n)
                                                    .relative(CASES.get(n).rock()))
                                            .is(Blocks.STONE)));
            for (int tick = 1; tick <= WALKED; tick++) {
                int ticks = tick;
                singleplayer.getServer().runOnServer(server -> walk(server, origin, ids, ticks));
                context.waitTick(); // tick-wait: it is drawn anew each tick, as it walks
                context.runOnClient(client -> ids.forEach(id -> drawn(client, id)));
            }
            context.runOnClient(client -> {
                for (int n = 0; n < CASES.size(); n++) {
                    Case one = CASES.get(n);
                    ScabRenderState state = drawn(client, ids.get(n));
                    expectAlong(state, new Vector3f(0, -1, 0), one.rock(), one.name() + ", its feet");
                    expectAlong(state, new Vector3f(0, 0, -1), one.way(), one.name() + ", its front");
                }
            });
        }
    }

    private static Level level(Minecraft client) {
        return ClientSession.player(client).level();
    }

    /** What its renderer draws it from in this tick. */
    private static ScabRenderState drawn(Minecraft client, int id) {
        if (level(client).getEntity(id) instanceof Scab scab
                && client.getEntityRenderDispatcher().getRenderer(scab) instanceof ScabRenderer renderer) {
            return renderer.createRenderState(scab, 1f);
        }
        throw new AssertionError("no Scab " + id + " with a renderer of its own");
    }

    private static void expectAlong(ScabRenderState state, Vector3f part, Direction way, String what) {
        Vector3f points = state.turn.transform(new Vector3f(part));
        require(
                points.dot(way.getUnitVec3().toVector3f()) > 0.99f,
                what + " should point " + way + " and not along " + points);
    }

    /** The cell that the {@code n}th starts in. */
    private static BlockPos start(BlockPos origin, int n) {
        return origin.offset(APART * n, 0, 0);
    }

    private static Vec3 place(BlockPos origin, int n, int ticks) {
        return Vec3.atBottomCenterOf(start(origin, n))
                .add(CASES.get(n).way().getUnitVec3().scale(ticks * STEP));
    }

    /** Lays each its rock and sets it down there. It has no will of its own: {@link #walk} moves it. */
    private static List<Integer> set(MinecraftServer server, BlockPos origin) {
        // A test's world has no difficulty, and a Scab is gone at once from a peaceful one.
        server.setDifficulty(Difficulty.NORMAL, true);
        ServerLevel level = server.overworld();
        List<Integer> ids = new ArrayList<>();
        for (int n = 0; n < CASES.size(); n++) {
            Case one = CASES.get(n);
            for (int cell = -1; cell <= LONG; cell++) {
                level.setBlockAndUpdate(
                        start(origin, n).relative(one.way(), cell).relative(one.rock()),
                        Blocks.STONE.defaultBlockState());
            }
            Scab scab = TestEntities.create(Scab.TYPE, level);
            scab.setNoAi(true);
            scab.setPos(place(origin, n, 0));
            scab.setYRot(one.faces().toYRot());
            level.addFreshEntity(scab);
            ids.add(scab.getId());
        }
        return ids;
    }

    private static void walk(MinecraftServer server, BlockPos origin, List<Integer> ids, int ticks) {
        for (int n = 0; n < ids.size(); n++) {
            Objects.requireNonNull(server.overworld().getEntity(ids.get(n)), "a Scab is gone")
                    .setPos(place(origin, n, ticks));
        }
    }
}
