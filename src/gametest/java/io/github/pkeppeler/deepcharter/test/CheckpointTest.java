package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Server GameTests for where Checkpoint's hall lies (#2717, ADR 0309): one in each world, whole, at the first of the
 * seed's sites with no ground from before layer 6 in it, and at the same place for good.
 */
public class CheckpointTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final FixedPlace PLACE = FixedPlace.CHECKPOINT;

    /**
     * A new world's hall is as far out as the Badger's shrine. {@code DrownedDeepOrderTest} looks at the hall itself.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE)
    public void theHallStandsWhereTheWorldSettledIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LayerChain.Band band = TestLayers.band(level, Checkpoint.LAYER);
        BlockPos middle = FixedSites.middle(level, PLACE)
                .orElseThrow(() -> new IllegalStateException("no site for Checkpoint was settled"));
        List<BlockPos> sites = PLACE.sites(level.getSeed(), band);
        expect(helper, middle.equals(sites.getFirst()), "a new world took %s, not its first site", middle);
        double away = Math.sqrt(middle.distToCenterSqr(0, middle.getY(), 0));
        expect(helper, away > 90 && away < 198, "the hall lies %s blocks out", away);
        double last = 0;
        for (BlockPos site : sites) {
            double far = Math.hypot(site.getX(), site.getZ());
            expect(helper, far > last - 100, "the sites do not go outward: %s after %s", far, last);
            last = Math.max(last, far);
        }
        helper.succeed();
    }

    /** A saved chunk at a site, finished or not, is ground the hall would lie in with a piece missing. */
    @GameTest(maxTicks = 200)
    public void theHallPassesOverGroundThatWasThereBefore(GameTestHelper helper) {
        ServerLevel level = TestLevels.deepcharter(helper.getLevel().getServer(), "campaign_full");
        LayerChain.Band band = TestLayers.band(level, Checkpoint.LAYER);
        List<BlockPos> sites = PLACE.sites(level.getSeed(), band);
        BlockPos before = FixedSites.firstFree(level, PLACE, band).orElseThrow();
        ChunkPos touched = PLACE.chunks(before).getLast();
        makeOld(helper, level, touched);
        BlockPos after = FixedSites.firstFree(level, PLACE, band).orElseThrow();
        expect(helper, sites.contains(after), "%s is no site of the seed", after);
        expect(helper, sites.indexOf(after) > sites.indexOf(before), "took %s again, whose ground is old", after);
        expect(helper, !PLACE.chunks(after).contains(touched), "the hall at %s lies in old ground", after);
        helper.succeed();
    }

    /**
     * Saves a chunk at {@code pos} that is made as far as its biomes, and what was there before once the test ends:
     * other tests make that ground.
     */
    private static void makeOld(GameTestHelper helper, ServerLevel level, ChunkPos pos) {
        ChunkMap chunks = level.getChunkSource().chunkMap;
        Optional<CompoundTag> before = chunks.read(pos).join();
        TestCleanups.onFinish(
                helper, () -> chunks.write(pos, () -> before.orElse(null)).join());
        CompoundTag old = new CompoundTag();
        old.putString("Status", "minecraft:biomes");
        chunks.write(pos, () -> old).join();
    }

    /** Ground at a settled site is the hall's own from then on: the next start settles on the same place. */
    @GameTest(maxTicks = 200)
    public void aSettledSiteStaysOnceItsGroundIsMade(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = TestLevels.deepcharter(server, "campaign_full");
        LayerChain.Band band = TestLayers.band(level, Checkpoint.LAYER);
        WorldData.swap(server)
                .with(FixedSites.type(PLACE), new FixedSites(PLACE))
                .run(() -> {
                    BlockPos first =
                            FixedSites.settled(server, level, PLACE, band).orElseThrow();
                    makeOld(helper, level, PLACE.chunks(first).getFirst());
                    expect(
                            helper,
                            FixedSites.firstFree(level, PLACE, band)
                                    .filter(first::equals)
                                    .isEmpty(),
                            "the ground at %s counts as new",
                            first);
                    Optional<BlockPos> again = FixedSites.settled(server, level, PLACE, band);
                    expect(helper, again.equals(Optional.of(first)), "the hall moved from %s to %s", first, again);
                });
        helper.succeed();
    }

    /** A record of a later build is not guessed past: the level has no hall this run. */
    @GameTest
    public void anUnreadableRecordSettlesNoHall(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = TestLevels.deepcharter(server, "campaign_full");
        FixedSites later = FixedSites.codec(PLACE)
                .parse(NbtOps.INSTANCE, UnreadableChecks.futureData())
                .getOrThrow();
        WorldData.swap(server)
                .with(FixedSites.type(PLACE), later)
                .run(() -> expect(
                        helper,
                        FixedSites.settled(server, level, PLACE, TestLayers.band(level, Checkpoint.LAYER))
                                .isEmpty(),
                        "a hall was settled over a record that cannot be read"));
        helper.succeed();
    }

    /** The settled place is read back as it was, and a record of a later build is kept and not guessed at. */
    @GameTest
    public void theSettledSitesAreSavedAsTheyAre(GameTestHelper helper) {
        var saved = com.google.gson.JsonParser.parseString(
                "{\"version\":1,\"sites\":[{\"level\":\"minecraft:overworld\",\"hall\":{\"x\":-120,\"z\":431}},{\"level\":\"minecraft:the_end\"}]}");
        FixedSites read = FixedSites.codec(PLACE).parse(JsonOps.INSTANCE, saved).getOrThrow();
        var written =
                FixedSites.codec(PLACE).encodeStart(JsonOps.INSTANCE, read).getOrThrow();
        expect(helper, written.equals(saved), "%s came back as %s", saved, written);
        CompoundTag future = UnreadableChecks.futureData();
        FixedSites later =
                FixedSites.codec(PLACE).parse(NbtOps.INSTANCE, future).getOrThrow();
        expect(
                helper,
                FixedSites.codec(PLACE)
                        .encodeStart(NbtOps.INSTANCE, later)
                        .getOrThrow()
                        .equals(future),
                "a later build's record is not written back as it was");
        helper.succeed();
    }
}
