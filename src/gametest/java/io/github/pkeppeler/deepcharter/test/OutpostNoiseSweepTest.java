package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.Drifters;
import io.github.pkeppeler.deepcharter.outpost.OutpostBuilder;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostNoise;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.SettlingTuning;
import io.github.pkeppeler.deepcharter.outpost.ShellTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * #926 slice B (ADR 0179): the real wiring of an outpost's live noise. An outpost the kit built, recorded in the
 * world's data, its zone made Hollows with the test pack's biome, a player standing in its hall: the server's own
 * sweep (no test calls it) gives the level a machine's noise, and {@link Drifters#sources} counts the outpost as a
 * source for the spawner, with no drifter put in by hand. Felt across the hatch silences it at the next sweep.
 */
public class OutpostNoiseSweepTest {
    /** The wait for the chunks, then a few sweeps (one every 100 ticks) each way. */
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 900;

    private static final int X = 13000;
    /** The row of the kit hall's ceiling over its floor, and the hatch's reach from the middle: a 5 by 5 hole. */
    private static final int HATCH_ROW = 6;

    private static final int HATCH = 2;

    @GameTest(environment = CampaignEnvironments.B, maxTicks = MAX_TICKS)
    public void theSweepGivesAHeardOutpostANoiseAndFeltTakesItAway(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel one = TestLayers.level(helper, 1);
        BlockPos floor = SettlingRooms.kitFloor(one, 1, X);
        MockPlayer builder = MockPlayers.join(helper, "noise-sweep-builder");
        builder.player().setGameMode(GameType.SURVIVAL);
        Charters.found(
                        server,
                        builder.player().getUUID(),
                        "Noise " + UUID.randomUUID().toString().substring(0, 8))
                .ifPresent(refusal -> {
                    throw failure(helper, "could not found a charter: %s", refusal);
                });
        CharterId charter = Charters.charterOfOrThrow(server, builder.player().getUUID())
                .orElseThrow()
                .id();
        BoundingBox zone =
                OutpostSettling.zone(new Outpost(charter, 1, one.dimension(), floor), SettlingTuning.DEFAULT);
        List<BlockPos> chunks = new ArrayList<>();
        for (int x = zone.minX(); x <= zone.maxX() + 15; x += 16) {
            for (int z = zone.minZ(); z <= zone.maxZ() + 15; z += 16) {
                chunks.add(new BlockPos(Math.min(x, zone.maxX()), floor.getY(), Math.min(z, zone.maxZ())));
            }
        }
        boolean[] ticking = new boolean[chunks.size()];
        FarChunks.awaitEntityTicking(helper, one, chunks, index -> ticking[index] = true);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (boolean each : ticking) {
                        expect(helper, each, "waiting for the chunks of the zone to tick entities");
                    }
                })
                .thenExecute(() -> {
                    // Into the hall once its chunks tick: a teleport into chunks still loading does not land.
                    builder.teleportTo(one, Vec3.atBottomCenterOf(floor.offset(3, 1, 3)), 0f, 0f);
                    Optional<Component> refused = OutpostBuilder.build(builder.player(), one, floor, Direction.UP);
                    expect(helper, refused.isEmpty(), "the kit should build, it said %s", refused);
                    expect(
                            helper,
                            OutpostData.get(server).of(charter, 1).isPresent(),
                            "the outpost is in the world's own data");
                    hollows(one, zone);
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        machineIn(one, zone),
                        "waiting for a sweep to give the heard hall a machine's noise: sources %s, outposts %s, biome %s,"
                                + " heard %s, players %s, loaded %s",
                        Drifters.sources(one),
                        OutpostData.get(server).all(),
                        one.getBiome(floor).getRegisteredName(),
                        OutpostData.get(server)
                                .of(charter, 1)
                                .map(outpost -> OutpostNoise.heard(
                                        one, outpost, OutpostSettling.shell(one, outpost, zone), ShellTuning.DEFAULT)),
                        one.players().stream()
                                .map(p -> p.getName().getString() + "@" + p.blockPosition())
                                .toList(),
                        OutpostSettling.isLoaded(one, zone)))
                .thenExecute(() -> {
                    BlockPos ceiling = floor.above(HATCH_ROW);
                    for (BlockPos pos : BlockPos.betweenClosed(
                            ceiling.offset(-HATCH, 0, -HATCH), ceiling.offset(HATCH, 0, HATCH))) {
                        one.setBlock(pos, OutpostRegistry.FUNGAL_FELT.defaultBlockState(), 3);
                    }
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        !machineIn(one, zone),
                        "waiting for a sweep to silence the curtained hall: sources %s",
                        Drifters.sources(one)))
                .thenExecute(builder::leave)
                .thenSucceed();
    }

    /** True when the level's spawner counts a machine's noise inside {@code zone}. */
    private static boolean machineIn(ServerLevel level, BoundingBox zone) {
        return Drifters.sources(level).stream()
                .anyMatch(source ->
                        source.kind() == Drifters.Kind.MACHINE && zone.isInside(BlockPos.containing(source.pos())));
    }

    /** Makes {@code zone} the test pack's Hollows biome, as layer 3's zones are. */
    private static void hollows(ServerLevel level, BoundingBox zone) {
        CommandSourceStack source =
                level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
        level.getServer()
                .getCommands()
                .performPrefixedCommand(
                        source,
                        "fillbiome %d %d %d %d %d %d deepcharter-test:hollows"
                                .formatted(
                                        zone.minX(), zone.minY(), zone.minZ(), zone.maxX(), zone.maxY(), zone.maxZ()));
    }
}
