package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.CrashSiteData;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData.Patch;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.surface.SurfaceTuning;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * A salvage lot sets no crate on the Haul Road (#2200), where one would stop a pod, nor in the crashed lander
 * (#471).
 */
public class HaulRoadSalvageTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    /** A pad's centre in the sample world's yard. The road this test saves runs through its middle, east to west. */
    private static final BlockPos PAD = new BlockPos(92, 0, -92);
    /** Enough that some would fall on the road's five rows: a crate lands there about three times in four. */
    private static final int CRATES = 24;

    private static final int SPREAD = SurfaceTuning.DEFAULT.lotSpread();

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aLotPassesOverTheRoad(GameTestHelper helper) {
        aLotPassesOver(
                helper,
                (server, swap, top) -> swap.with(HaulRoadData.TYPE, roadThroughThePad(server, top)),
                server -> HaulRoad.of(server).orElseThrow()::onRoad);
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aLotPassesOverTheCrashedLander(GameTestHelper helper) {
        aLotPassesOver(
                helper,
                (server, swap, top) -> swap.with(CrashSiteData.TYPE, landerThroughThePad(top)),
                server -> CrashSite.of(server).orElseThrow()::covers);
    }

    /** The lander's ground over the same five rows of the pad as the road's. */
    private static CrashSiteData landerThroughThePad(int y) {
        CrashSiteData data = CrashSiteData.TYPE.constructor().get();
        BlockPos middle = PAD.atY(y);
        data.choose(new CrashSite(
                Level.OVERWORLD,
                middle,
                false,
                List.of(BoundingBox.fromCorners(middle.offset(-SPREAD, 0, -2), middle.offset(SPREAD, 0, 2)))));
        return data;
    }

    /** Puts what a lot must pass over in the world's saved data, for a ground at {@code top}. */
    private interface Obstacle {
        WorldData.Swap put(MinecraftServer server, WorldData.Swap swap, int top);
    }

    private static void aLotPassesOver(
            GameTestHelper helper, Obstacle obstacle, Function<MinecraftServer, Predicate<BlockPos>> covered) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        AbsoluteWrites.restoreOnFinish(helper);
        List<BlockPos> corners = List.of(
                PAD.offset(-SPREAD - 1, 0, -SPREAD - 1),
                PAD.offset(SPREAD + 1, 0, -SPREAD - 1),
                PAD.offset(-SPREAD - 1, 0, SPREAD + 1),
                PAD.offset(SPREAD + 1, 0, SPREAD + 1));
        FarChunks.awaitAllEntityTicking(helper, level, corners, () -> {
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, PAD.getX(), PAD.getZ());
            for (int x = -SPREAD; x <= SPREAD; x++) {
                for (int z = -SPREAD; z <= SPREAD; z++) {
                    BlockPos column = new BlockPos(PAD.getX() + x, top, PAD.getZ() + z);
                    level.setBlockAndUpdate(column.below(), SurfaceBlocks.REGOLITH.defaultBlockState());
                    for (int up = 0; up < 4; up++) {
                        level.setBlockAndUpdate(column.above(up), Blocks.AIR.defaultBlockState());
                    }
                }
            }
            obstacle.put(server, WorldData.swap(server), top)
                    .with(
                            SalvageLotsData.TYPE,
                            SalvageLotsData.TYPE.constructor().get())
                    .run(() -> {
                        Predicate<BlockPos> on = covered.apply(server);
                        SalvageLotsData.readable(server)
                                .orElseThrow()
                                .grant(
                                        UUID.randomUUID(),
                                        List.of(new Patch(
                                                UUID.randomUUID(),
                                                Identifier.parse(SAMPLE),
                                                PAD.getX(),
                                                PAD.getZ(),
                                                CRATES,
                                                SurfaceTuning.DEFAULT.lotRerolls())));
                        SalvageLots.tick(server);
                        List<BlockPos> crates = new ArrayList<>();
                        BlockPos.betweenClosed(
                                        PAD.getX() - SPREAD,
                                        top,
                                        PAD.getZ() - SPREAD,
                                        PAD.getX() + SPREAD,
                                        top,
                                        PAD.getZ() + SPREAD)
                                .forEach(pos -> {
                                    if (level.getBlockState(pos).is(SurfaceBlocks.SALVAGE_CRATE)) {
                                        crates.add(pos.immutable());
                                    }
                                });
                        // A crate lands only off the road, in 36 of the pad's 81 columns: about 1 run in 850 sets down
                        // half or fewer (a million simulated, lowest 9).
                        expect(helper, crates.size() >= CRATES / 4, "the lot set down only %s crates", crates.size());
                        List<BlockPos> blocking = crates.stream().filter(on).toList();
                        expect(helper, blocking.isEmpty(), "crates in the way at %s", blocking);
                        helper.succeed();
                    });
        });
    }

    /** The world's saved road data, with the road moved to run through the pad. */
    private static HaulRoadData roadThroughThePad(MinecraftServer server, int y) {
        Tag saved = HaulRoadData.TYPE
                .codec()
                .encodeStart(NbtOps.INSTANCE, server.getDataStorage().computeIfAbsent(HaulRoadData.TYPE))
                .getOrThrow();
        CompoundTag copy = saved.copy().asCompound().orElseThrow();
        CompoundTag road = copy.getCompound("road").orElseThrow();
        road.getCompound("road_head").orElseThrow().put("at", at(new BlockPos(PAD.getX() - SPREAD, y, PAD.getZ())));
        road.put("end", at(new BlockPos(PAD.getX() + SPREAD, y, PAD.getZ())));
        return HaulRoadData.TYPE.codec().parse(NbtOps.INSTANCE, copy).getOrThrow();
    }

    private static Tag at(BlockPos pos) {
        return BlockPos.CODEC.encodeStart(NbtOps.INSTANCE, pos).getOrThrow();
    }
}
