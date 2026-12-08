package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.ZoneFillFeature;
import io.github.pkeppeler.deepcharter.ore.ZoneFillHosts;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * The zone fill in a gradient's dither (#1551). Its memory of the rocks it read keeps each of a gradient's two rocks
 * and the ore states worked out in it, so reading the other rock does not forget the first (a memory of one rock did,
 * every other block of a dither). And through the memory every ore and Company rock the fill places in a dithered
 * section has the rock it replaced as its host, block by block.
 */
public class ZoneFillHostsTest {
    private static final String FULL = "deepcharter:campaign_full";
    private static final CampaignBands.Band LAYER = CampaignBands.LAYER_1;
    /** A chunk no other test of the campaign world writes in. */
    private static final int CHUNK = 1740;
    /** Turns of the two rocks a dither reads in a row of blocks. */
    private static final int TURNS = 64;
    /** The fewest ores the fill must place in the dithered section, or the check proves nothing. */
    private static final int AT_LEAST = 40;

    private static BlockState ore(OreBlock.Host host) {
        return BuiltInRegistries.BLOCK
                .getValue(OreType.IRONIUM.blockId())
                .defaultBlockState()
                .setValue(OreBlock.HOST, host);
    }

    @GameTest
    public void aGradientsTwoRocksEachKeepTheirOreStates(GameTestHelper helper) {
        BlockState hardpan = LayerBlocks.HARDPAN.defaultBlockState();
        BlockState packed = LayerBlocks.PACKED_SHALE.defaultBlockState();
        ZoneFillHosts hosts = new ZoneFillHosts(1, 1);
        expect(helper, hosts.select(hardpan), "hardpan is not ground");
        hosts.oreStates()[0] = ore(OreBlock.Host.HARDPAN);
        expect(helper, hosts.select(packed), "packed shale is not ground");
        expect(helper, hosts.oreStates()[0] == null, "packed shale starts with the hardpan's ore state");
        hosts.oreStates()[0] = ore(OreBlock.Host.PACKED_SHALE);
        for (int turn = 0; turn < TURNS; turn++) {
            BlockState rock = turn % 2 == 0 ? hardpan : packed;
            OreBlock.Host host = turn % 2 == 0 ? OreBlock.Host.HARDPAN : OreBlock.Host.PACKED_SHALE;
            hosts.select(rock);
            expect(
                    helper,
                    hosts.oreStates()[0] == ore(host),
                    "turn %s: %s's ore state was forgotten when the other rock was read",
                    turn,
                    rock);
        }
        expect(helper, !hosts.select(Blocks.AIR.defaultBlockState()), "air is ground");
        hosts.select(hardpan);
        expect(helper, hosts.oreStates()[0] == ore(OreBlock.Host.HARDPAN), "air pushed the hardpan out of memory");
        helper.succeed();
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = FULL, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void everyOreTheFillPlacesInADitherSitsInTheRockItReplaced(GameTestHelper helper) {
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.rect(helper.getLevel(), CHUNK, CHUNK, CHUNK, CHUNK),
                () -> everyOreSitsInTheRockItReplaced(helper));
    }

    private static void everyOreSitsInTheRockItReplaced(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // sync-load: whenBlocksLoaded loaded the chunk
        ChunkAccess chunk = level.getChunk(CHUNK, CHUNK);
        Zones.Span zone = TestLayers.zoneSpan(LAYER, 0);
        int low = SectionPos.sectionToBlockCoord(SectionPos.blockToSectionCoord(zone.low() + 15));
        expect(helper, low + 15 <= zone.high(), "no whole section in the top zone's rows %s", zone);
        BlockPos corner = chunk.getPos().getWorldPosition().atY(low);
        // A whole section of the two rocks, dithered by a hash of the position, and one air block, so the fill reads
        // every block of the section as a gradient makes it.
        BlockState[] rocks = {LayerBlocks.HARDPAN.defaultBlockState(), LayerBlocks.PACKED_SHALE.defaultBlockState()};
        BlockState[] laid = new BlockState[16 * 16 * 16];
        for (int i = 0; i < laid.length; i++) {
            BlockPos pos = corner.offset(i & 15, i >> 8, (i >> 4) & 15);
            laid[i] = i == 0 ? Blocks.AIR.defaultBlockState() : rocks[Math.floorMod(pos.hashCode() * 31 + i, 2)];
            level.setBlock(pos, laid[i], Block.UPDATE_CLIENTS);
        }
        ZoneFillFeature fill = (ZoneFillFeature) level.registryAccess()
                .lookupOrThrow(Registries.PLACED_FEATURE)
                .getValueOrThrow(ResourceKey.create(
                        Registries.PLACED_FEATURE,
                        Identifier.fromNamespaceAndPath("deepcharter", "fill_topsoil_claims")))
                .feature()
                .value();
        fill.place(level, level.getChunkSource().getGenerator(), RandomSource.create(1551), corner);
        int hosted = 0;
        List<String> wrong = new ArrayList<>();
        for (int i = 0; i < laid.length; i++) {
            BlockState now = level.getBlockState(corner.offset(i & 15, i >> 8, (i >> 4) & 15));
            if (!now.hasProperty(OreBlock.HOST)) {
                continue;
            }
            hosted++;
            if (now.getValue(OreBlock.HOST).rock() != laid[i].getBlock() && wrong.size() < 8) {
                wrong.add(now + " where " + laid[i] + " was");
            }
        }
        expect(helper, hosted >= AT_LEAST, "the fill placed %s ores and Company rock in the section", hosted);
        expect(helper, wrong.isEmpty(), "ores in the wrong host: %s", wrong);
        helper.succeed();
    }
}
