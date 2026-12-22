package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyEvents;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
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

    @GameTest(maxTicks = 600)
    public void aNewPlayerArrivesOnTheOfficeFloorFacingItsDoorAndWalksOut(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos office = office(helper);
        Supplier<Optional<MockPlayer>> arriving =
                withSpawn(server, colonySpawn(helper), () -> MockPlayers.arrive(helper, "arrives"));
        AtomicReference<@Nullable MockPlayer> joined = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    if (joined.get() == null) {
                        arriving.get().ifPresent(joined::set);
                    }
                    expect(helper, joined.get() != null, "the new player's place is still loading");
                })
                .thenExecute(() -> {
                    ServerPlayer player = Objects.requireNonNull(joined.get()).player();
                    expectOnTheOfficeFloor(helper, player, office);
                    player.setGameMode(GameType.SURVIVAL);
                    float health = player.getHealth();
                    // West through the door. A step is pushed down as it goes, so a drop anywhere would show.
                    for (int i = 0; i < STEPS && player.getX() > office.getX() - OUTSIDE + 0.5; i++) {
                        player.move(MoverType.SELF, new Vec3(-STEP, -STEP, 0));
                        expect(
                                helper,
                                player.getY() == office.getY(),
                                "the walk out left the floor at %s",
                                player.position());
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
                })
                .thenSucceed();
    }

    /**
     * Several players who arrive together all get a clear spot on the floor, also with a block where one player would
     * stand: none is in a wall or on the roof.
     */
    @GameTest(maxTicks = 600)
    public void playersWhoArriveTogetherAllStandOnTheFloorClearOfBlocks(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel overworld = server.overworld();
        BlockPos office = office(helper);
        List<Supplier<Optional<MockPlayer>>> arriving = new ArrayList<>();
        BlockState before = overworld.getBlockState(office);
        overworld.setBlockAndUpdate(office, Blocks.STONE.defaultBlockState());
        try {
            withSpawn(server, colonySpawn(helper), () -> {
                for (int i = 0; i < 4; i++) {
                    arriving.add(MockPlayers.arrive(helper, "together-" + i));
                }
                return arriving;
            });
        } finally {
            overworld.setBlockAndUpdate(office, before);
        }
        List<MockPlayer> joined = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    while (joined.size() < arriving.size()) {
                        Optional<MockPlayer> next = arriving.get(joined.size()).get();
                        expect(helper, next.isPresent(), "player %s is still loading", joined.size());
                        joined.add(next.orElseThrow());
                    }
                })
                .thenExecute(() -> {
                    for (MockPlayer mock : joined) {
                        ServerPlayer player = mock.player();
                        expectOnTheOfficeFloor(helper, player, office);
                        expect(
                                helper,
                                !player.blockPosition().equals(office),
                                "%s was put inside the block on the spot",
                                player.getScoreboardName());
                    }
                })
                .thenSucceed();
    }

    /** Kills a fresh survival player and presses Respawn, with the world spawn at {@code spawn}. */
    private static ServerPlayer dieAndRespawn(GameTestHelper helper, MockPlayer mock, LevelData.RespawnData spawn) {
        ServerPlayer dead = mock.player();
        dead.setGameMode(GameType.SURVIVAL);
        // The join handed it the starting rations; emptied first, the death drops nothing that would lie in a
        // neighbouring test's area (#1980).
        dead.getInventory().clearContent();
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

    @GameTest
    public void aPlayerWhoDiesWithNoBedComesBackOnTheOfficeFloor(GameTestHelper helper) {
        BlockPos office = office(helper);
        MockPlayer mock = MockPlayers.join(helper, "comes-back");
        ServerPlayer reborn = dieAndRespawn(helper, mock, colonySpawn(helper));
        expectOnTheOfficeFloor(helper, reborn, office);
        helper.succeed();
    }

    @GameTest
    public void aPlayerWithARespawnPointOfTheirOwnComesBackThere(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "has-a-bed");
        BlockPos own = helper.absolutePos(new BlockPos(1, 1, 1));
        mock.player()
                .setRespawnPosition(
                        new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(Level.OVERWORLD, own, 0f, 0f), true),
                        false);
        ServerPlayer reborn = dieAndRespawn(helper, mock, colonySpawn(helper));
        expect(
                helper,
                reborn.blockPosition().equals(own),
                "a player with a respawn point at %s came back at %s",
                own.toShortString(),
                reborn.position());
        helper.succeed();
    }

    /** With no colony, the same spawn takes vanilla's path, which puts the player on the top of the column: the roof. */
    @GameTest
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
        helper.succeed();
    }
}
