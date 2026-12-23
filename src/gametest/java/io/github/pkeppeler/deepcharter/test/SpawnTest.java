package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyEvents;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2223: where a player on foot with no place of their own is put. The game test server moves the
 * world spawn before its first test, so each test puts back the spawn the colony set for the tick it reads it in.
 */
public class SpawnTest {
    /**
     * The batch of the tests that stand a player on an office spot and read where: another test's player left there
     * over a tick would take the spot.
     */
    private static final String OFFICE = "deepcharter-test:spawn_office";

    /** The world spawn as the colony's build left it. */
    private static final AtomicReference<LevelData.@Nullable RespawnData> BUILT_SPAWN = new AtomicReference<>();
    /** A vanilla yaw of 90 faces west, where the office's door on the square is. */
    private static final float FACING_THE_DOOR = 90f;

    /** The office's west wall is four columns west of its spot, so five is outside. */
    private static final int OUTSIDE = 5;

    private static final double STEP = 0.25;
    private static final int STEPS = 40;

    static {
        ColonyEvents.BUILT.register((server, colony) -> BUILT_SPAWN.compareAndSet(null, server.getRespawnData()));
    }

    /**
     * Runs {@code check} once the place of every player arriving has loaded, and succeeds. The chunks load in real time
     * on a server that may run its ticks far faster, so the wait is by the clock and not by a tick limit (#2341). Call
     * it from the test method's own tick.
     */
    private static void onceArrived(
            GameTestHelper helper, List<Supplier<Optional<MockPlayer>>> arriving, Consumer<List<ServerPlayer>> check) {
        List<ServerPlayer> joined = new ArrayList<>();
        FarChunks.Deadline deadline = FarChunks.deadline();
        boolean[] checked = {false};
        TestTicks.each(helper, () -> {
            if (checked[0]) {
                return;
            }
            while (joined.size() < arriving.size()) {
                Optional<MockPlayer> next = arriving.get(joined.size()).get();
                if (next.isEmpty()) {
                    break;
                }
                joined.add(next.orElseThrow().player());
            }
            boolean all = joined.size() == arriving.size();
            deadline.await(helper, helper.getLevel(), all, () -> "player " + joined.size() + " is still loading");
            if (all) {
                checked[0] = true;
                check.accept(joined);
                helper.succeed();
            }
        });
    }

    /** Runs {@code body} with the world spawn at {@code spawn}, and puts the old one back on the same tick. */
    private static <T> T withSpawn(MinecraftServer server, LevelData.RespawnData spawn, Supplier<T> body) {
        LevelData.RespawnData before = server.getRespawnData();
        server.setRespawnData(spawn);
        try {
            return body.get();
        } finally {
            server.setRespawnData(before);
        }
    }

    /** Runs {@code body} as in a world built before the Haul Road, whose new players keep the office. */
    private static <T> T withNoRoad(MinecraftServer server, Supplier<T> body) {
        AtomicReference<@Nullable T> result = new AtomicReference<>();
        WorldData.with(
                server, HaulRoadData.TYPE, HaulRoadData.TYPE.constructor().get(), () -> result.set(body.get()));
        return Objects.requireNonNull(result.get(), "the body ran");
    }

    private static LevelData.RespawnData colonySpawn(GameTestHelper helper) {
        LevelData.RespawnData spawn = BUILT_SPAWN.get();
        if (spawn == null) {
            throw failure(helper, "the colony was not built when the server started");
        }
        return spawn;
    }

    private static BlockPos office(GameTestHelper helper) {
        ColonySite.Placed colony = ColonySite.get(helper.getLevel().getServer())
                .placed()
                .orElseThrow(() -> failure(helper, "the colony is not built"));
        return TestColony.anchor(colony, ColonyAnchor.CONTINUITY_OFFICE);
    }

    /** The player stands in the office at its floor, clear of every block. */
    private static void expectOnTheOfficeFloor(GameTestHelper helper, ServerPlayer player, BlockPos office) {
        Vec3 at = player.position();
        expect(
                helper,
                player.level().dimension() == Level.OVERWORLD
                        && at.y == office.getY()
                        && Math.abs(at.x - office.getX() - 0.5) <= 2
                        && Math.abs(at.z - office.getZ() - 0.5) <= 2,
                "%s should stand on the office floor by %s, is at %s",
                player.getScoreboardName(),
                office.toShortString(),
                at);
        expect(
                helper,
                player.level().noCollision(player),
                "%s is inside a block at %s",
                player.getScoreboardName(),
                at);
        expect(
                helper,
                player.getYRot() == FACING_THE_DOOR,
                "%s should face the office door (yaw %s), faces %s",
                player.getScoreboardName(),
                FACING_THE_DOOR,
                player.getYRot());
    }

    @GameTest(environment = "deepcharter-test:spawn_walk", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aNewPlayerArrivesOnTheOfficeFloorFacingItsDoorAndWalksOut(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos office = office(helper);
        ColonySpawns.forgetPromises();
        Supplier<Optional<MockPlayer>> arriving = withNoRoad(
                server, () -> withSpawn(server, colonySpawn(helper), () -> MockPlayers.arrive(helper, "arrives")));
        onceArrived(helper, List.of(arriving), players -> {
            ServerPlayer player = players.getFirst();
            expectOnTheOfficeFloor(helper, player, office);
            player.setGameMode(GameType.SURVIVAL);
            float health = player.getHealth();
            // West through the door. A step is pushed down as it goes, so a drop anywhere would show.
            for (int i = 0; i < STEPS && player.getX() > office.getX() - OUTSIDE + 0.5; i++) {
                player.move(MoverType.SELF, new Vec3(-STEP, -STEP, 0));
                expect(helper, player.getY() == office.getY(), "the walk out left the floor at %s", player.position());
            }
            expect(
                    helper,
                    player.getX() <= office.getX() - OUTSIDE + 0.5,
                    "the player could not walk out of the office: stopped at %s",
                    player.position());
            expect(
                    helper,
                    player.getHealth() == health,
                    "walking out cost health: %s of %s",
                    player.getHealth(),
                    health);
        });
    }

    /**
     * Several players who arrive together each get a clear spot on the floor, side by side, also with a block where one
     * player would stand: none is in a wall, on the roof or inside another. The block stays until they are in, because
     * the spot is chosen when its chunk has loaded, so the test is a batch of its own.
     */
    @GameTest(environment = "deepcharter-test:spawn_together", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void playersWhoArriveTogetherAllStandOnTheFloorClearOfBlocks(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel overworld = server.overworld();
        BlockPos office = office(helper);
        BlockState before = overworld.getBlockState(office);
        TestCleanups.onFinish(helper, () -> overworld.setBlockAndUpdate(office, before));
        ColonySpawns.forgetPromises();
        overworld.setBlockAndUpdate(office, Blocks.STONE.defaultBlockState());
        List<Supplier<Optional<MockPlayer>>> arriving = new ArrayList<>();
        withNoRoad(
                server,
                () -> withSpawn(server, colonySpawn(helper), () -> {
                    for (int i = 0; i < 4; i++) {
                        arriving.add(MockPlayers.arrive(helper, "together-" + i));
                    }
                    return arriving;
                }));
        onceArrived(helper, arriving, players -> {
            long apart =
                    players.stream().map(ServerPlayer::blockPosition).distinct().count();
            expect(helper, apart == players.size(), "%s players share %s spots", players.size(), apart);
            for (ServerPlayer player : players) {
                expect(
                        helper,
                        player.getBlockX() == office.getX(),
                        "players who arrive together stand in one row, one is at %s",
                        player.position());
                expectOnTheOfficeFloor(helper, player, office);
                expect(
                        helper,
                        !player.blockPosition().equals(office),
                        "%s was put inside the block on the spot",
                        player.getScoreboardName());
            }
        });
    }

    /** Kills a fresh survival player and presses Respawn, with the world spawn at {@code spawn}. */
    private static ServerPlayer dieAndRespawn(GameTestHelper helper, MockPlayer mock, LevelData.RespawnData spawn) {
        ServerPlayer dead = mock.player();
        dead.setGameMode(GameType.SURVIVAL);
        // The join handed it the starting rations; emptied first, the death drops nothing that would lie in a
        // neighbouring test's area (#1980).
        dead.getInventory().clearContent();
        ColonySpawns.forgetPromises();
        return withSpawn(helper.getLevel().getServer(), spawn, () -> {
            dead.kill(helper.getLevel());
            dead.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            ServerPlayer reborn = dead.connection.getPlayer();
            if (reborn == dead) {
                throw failure(helper, "the respawn should replace the dead ServerPlayer");
            }
            return reborn;
        });
    }

    @GameTest(environment = OFFICE)
    public void aPlayerWhoDiesWithNoBedComesBackOnTheOfficeFloor(GameTestHelper helper) {
        BlockPos office = office(helper);
        MockPlayer mock = MockPlayers.join(helper, "comes-back");
        ServerPlayer reborn = dieAndRespawn(helper, mock, colonySpawn(helper));
        expectOnTheOfficeFloor(helper, reborn, office);
        mock.leave();
        helper.succeed();
    }

    @GameTest(environment = OFFICE)
    public void aPlayerWithARespawnPointOfTheirOwnComesBackThere(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "has-a-bed");
        BlockPos own = helper.absolutePos(new BlockPos(1, 1, 1));
        mock.player()
                .setRespawnPosition(
                        new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(Level.OVERWORLD, own, 0f, 0f), true),
                        false);
        ServerPlayer reborn = dieAndRespawn(helper, mock, colonySpawn(helper));
        mock.leave();
        expect(
                helper,
                reborn.blockPosition().equals(own),
                "a player with a respawn point at %s came back at %s",
                own.toShortString(),
                reborn.position());
        helper.succeed();
    }

    /** With no colony, the same spawn takes vanilla's path, to the top of the column: the roof. */
    @GameTest(environment = OFFICE)
    public void aWorldWithNoColonyKeepsVanillasSpawn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos office = office(helper);
        LevelData.RespawnData spawn = colonySpawn(helper);
        MockPlayer mock = MockPlayers.join(helper, "no-colony");
        WorldData.with(server, ColonySite.TYPE, new ColonySite(), () -> {
            ServerPlayer reborn = dieAndRespawn(helper, mock, spawn);
            expect(
                    helper,
                    reborn.getY() > office.getY() + 1,
                    "with no colony the player should be where vanilla puts them, on the roof, is at %s",
                    reborn.position());
        });
        mock.leave();
        helper.succeed();
    }

    /** A respawn with {@code blocks} set round the office for that tick. */
    private static ServerPlayer respawnAmong(GameTestHelper helper, String name, Map<BlockPos, BlockState> blocks) {
        ServerLevel overworld = helper.getLevel().getServer().overworld();
        MockPlayer mock = MockPlayers.join(helper, name);
        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        blocks.forEach((pos, state) -> before.put(pos, overworld.getBlockState(pos)));
        try {
            blocks.forEach(overworld::setBlockAndUpdate);
            return dieAndRespawn(helper, mock, colonySpawn(helper));
        } finally {
            // Out of the office before the next test of this tick looks for room in it.
            mock.leave();
            before.forEach(overworld::setBlockAndUpdate);
        }
    }

    @GameTest(environment = OFFICE)
    public void aCarpetOnTheSpotIsStoodOn(GameTestHelper helper) {
        BlockPos office = office(helper);
        ServerPlayer reborn = respawnAmong(
                helper, "on-carpet", Map.of(office, Blocks.CARPET.red().defaultBlockState()));
        Vec3 wanted = Vec3.atBottomCenterOf(office).add(0, 0.0625, 0);
        expect(
                helper,
                reborn.position().equals(wanted),
                "a player should stand on the carpet at %s, is at %s",
                wanted,
                reborn.position());
        helper.succeed();
    }

    @GameTest(environment = OFFICE)
    public void fireCampfireCobwebAndPowderSnowAreNoSpot(GameTestHelper helper) {
        BlockPos office = office(helper);
        for (Block hazard : List.of(Blocks.FIRE, Blocks.CAMPFIRE, Blocks.COBWEB, Blocks.POWDER_SNOW)) {
            ServerPlayer reborn = respawnAmong(helper, "by-a-hazard", Map.of(office, hazard.defaultBlockState()));
            expect(
                    helper,
                    reborn.getY() == office.getY() && !reborn.blockPosition().equals(office),
                    "%s on the spot should move a player along the floor, is at %s",
                    hazard,
                    reborn.position());
        }
        helper.succeed();
    }

    /** With every spot taken the office has no answer, and vanilla's stands. */
    @GameTest(environment = OFFICE)
    public void anOfficeWithNoRoomLeavesVanillasSpawn(GameTestHelper helper) {
        ServerLevel overworld = helper.getLevel().getServer().overworld();
        BlockPos office = office(helper);
        Map<BlockPos, BlockState> full = new LinkedHashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(office.offset(-2, 0, -2), office.offset(2, 0, 2))) {
            // Only air is filled: a block with something in it has no room as it is, and would not come back whole.
            if (overworld.getBlockState(pos).isAir()) {
                full.put(pos.immutable(), Blocks.STONE.defaultBlockState());
            }
        }
        ServerPlayer reborn = respawnAmong(helper, "no-room", full);
        expect(
                helper,
                reborn.getY() > office.getY() + 1,
                "with no room in the office a player should be where vanilla puts them, is at %s",
                reborn.position());
        helper.succeed();
    }

    /** A spot well clear of the office, for a world spawn somebody has moved. */
    private static LevelData.RespawnData movedSpawn(GameTestHelper helper) {
        return LevelData.RespawnData.of(Level.OVERWORLD, helper.absolutePos(new BlockPos(1, 1, 1)), 0f, 0f);
    }

    private static void expectInTheColumn(GameTestHelper helper, ServerPlayer player, BlockPos spawn) {
        expect(
                helper,
                player.getBlockX() == spawn.getX() && player.getBlockZ() == spawn.getZ(),
                "%s should be at the moved world spawn %s, is at %s",
                player.getScoreboardName(),
                spawn.toShortString(),
                player.position());
    }

    @GameTest(environment = OFFICE)
    public void aDeathAfterTheWorldSpawnMovedComesBackThere(GameTestHelper helper) {
        LevelData.RespawnData moved = movedSpawn(helper);
        ServerPlayer reborn = dieAndRespawn(helper, MockPlayers.join(helper, "moved-back"), moved);
        expectInTheColumn(helper, reborn, moved.pos());
        helper.succeed();
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aNewPlayerAfterTheWorldSpawnMovedArrivesThere(GameTestHelper helper) {
        LevelData.RespawnData moved = movedSpawn(helper);
        Supplier<Optional<MockPlayer>> arriving =
                withSpawn(helper.getLevel().getServer(), moved, () -> MockPlayers.arrive(helper, "moved-new"));
        onceArrived(helper, List.of(arriving), players -> expectInTheColumn(helper, players.getFirst(), moved.pos()));
    }

    @GameTest(environment = OFFICE)
    public void aPlayerStandingOnTheSpotIsNotJoinedInIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos office = office(helper);
        MockPlayer there = MockPlayers.join(server, "standing", server.overworld(), Vec3.atBottomCenterOf(office));
        TestCleanups.onFinish(helper, there::leave);
        MockPlayer mock = MockPlayers.join(helper, "beside");
        ServerPlayer reborn = dieAndRespawn(helper, mock, colonySpawn(helper));
        Vec3 at = reborn.position();
        mock.leave();
        expect(
                helper,
                !BlockPos.containing(at).equals(office) && at.y == office.getY(),
                "a player should not come back inside the one at %s, came back at %s",
                office.toShortString(),
                at);
        helper.succeed();
    }
}
