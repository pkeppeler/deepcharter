package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.hangar.HangarParts;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData.Patch;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.surface.SurfaceTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.BootstrapCost.Needs;
import io.github.pkeppeler.deepcharter.test.BootstrapCost.Spread;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the salvage lots of #1945 (ADR 0158, mechanics.md "Salvage lots"): what one player, a charter
 * and a group of six need from the crates, measured from the shipped recipes and the real loot table ({@link
 * BootstrapCost}); that a lot covers a player's Mole and scanner; that a player has one lot, ever; that a lot's crates
 * stand on the surface's ground in the yard; and that unreadable lots never throw. The worldgen count is {@link
 * SalvageBootstrapTest}'s survey, which also checks the yard and six lots hold the group's need.
 */
public class SalvageLotsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(SalvageLotsTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    /**
     * The group the host sized the crates for (#1945, user comment): six players, in as many charters as they found.
     */
    static final int GROUP = 6;
    /** A point of the sample world's yard ring and one inside its pad, east of the colony's centre at the origin. */
    private static final BlockPos IN_THE_RING = new BlockPos(130, 0, 0);

    private static final BlockPos ON_THE_PAD = new BlockPos(20, 0, 0);

    /** The colony's four terminals: their parts are crafted once per world, by whichever charter gets there first. */
    static Needs terminals() {
        Needs total = Needs.NONE;
        for (TerminalType type : List.of(
                TerminalTypes.FUEL_PUMP,
                TerminalTypes.ORE_PROCESSOR,
                TerminalTypes.UPGRADE_TERMINAL,
                TerminalTypes.REPAIR_STATION)) {
            for (Item part : type.parts()) {
                total = total.plus(BootstrapCost.needs(BootstrapCost.path(part)));
            }
        }
        return total;
    }

    /**
     * A Mole: its four hangar parts, which repair the founding Mole or craft each other member's own (SPEC section 7).
     */
    static Needs mole() {
        Needs total = Needs.NONE;
        for (Item part : HangarParts.ALL) {
            total = total.plus(BootstrapCost.needs(BootstrapCost.path(part)));
        }
        return total;
    }

    /** A player's first working pod and its eyes: a Mole and the scanner unit the handbook asks for beside it. */
    static Needs player() {
        return mole().plus(BootstrapCost.needs("scanner_unit"));
    }

    /** The group's need: the colony's terminals once and a {@link #player} for each of six. */
    static Needs group() {
        Needs total = terminals();
        for (int member = 0; member < GROUP; member++) {
            total = total.plus(player());
        }
        return total;
    }

    /** The crates the group needs, for 9 starts in 10, from the real loot table. */
    static int groupCrates(ServerLevel level) {
        return BootstrapCost.crates(level, group()).ninetieth();
    }

    @GameTest(maxTicks = 400)
    public void aLotHoldsAPlayersMoleAndScannerAndTheMeasureIsLogged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Spread terminals = BootstrapCost.crates(level, terminals());
        Spread mole = BootstrapCost.crates(level, mole());
        Spread player = BootstrapCost.crates(level, player());
        Spread charter = BootstrapCost.crates(level, terminals().plus(player()));
        Spread group = BootstrapCost.crates(level, group());
        LOGGER.info(
                "[salvage-lots] needs: terminals {}, a Mole {}, a Mole and scanner {}", terminals(), mole(), player());
        LOGGER.info(
                "[salvage-lots] crates: the terminals {}; a Mole {}; a Mole and scanner {}; one charter's terminals, Mole and scanner {}; {} players {}",
                terminals,
                mole,
                player,
                charter,
                GROUP,
                group);
        int lot = SurfaceTuning.DEFAULT.lotCrates();
        if (lot < player.ninetieth()) {
            throw failure(
                    helper,
                    "a lot of %s crates holds a Mole and scanner for fewer than 9 players in 10: it takes %s",
                    lot,
                    player.ninetieth());
        }
        helper.succeed();
    }

    @GameTest
    public void theLotsRingIsTheYards(GameTestHelper helper) {
        SurfaceTuning tuning = SurfaceTuning.DEFAULT;
        if (tuning.yardInner() != SalvageBootstrapTest.yardInnerRadius()
                || tuning.yardOuter() != SalvageBootstrapTest.yardRadius()) {
            throw failure(
                    helper,
                    "SurfaceTuning's yard %s to %s is not yard.json's %s to %s",
                    tuning.yardInner(),
                    tuning.yardOuter(),
                    SalvageBootstrapTest.yardInnerRadius(),
                    SalvageBootstrapTest.yardRadius());
        }
        RandomSource random = RandomSource.create(1945);
        for (int round = 0; round < 200; round++) {
            List<Patch> lot = SalvageLots.lot(random);
            int crates = lot.stream().mapToInt(Patch::crates).sum();
            if (crates != tuning.lotCrates()) {
                throw failure(helper, "a lot holds %s crates, not %s: %s", crates, tuning.lotCrates(), lot);
            }
            for (Patch patch : lot) {
                // The patch's square of crates (its centre's block and its spread each way): nearest and farthest.
                int spread = tuning.lotSpread();
                double nearest = Math.hypot(
                        Math.max(0, Math.abs(patch.x()) - spread), Math.max(0, Math.abs(patch.z()) - spread));
                double farthest = Math.hypot(Math.abs(patch.x()) + spread + 1, Math.abs(patch.z()) + spread + 1);
                if (patch.crates() > tuning.lotPatchCrates()
                        || nearest < tuning.yardInner()
                        || farthest >= tuning.yardOuter()) {
                    throw failure(
                            helper,
                            "the patch %s, %.1f to %.1f blocks out, does not keep its spread in the ring",
                            patch,
                            nearest,
                            farthest);
                }
            }
        }
        helper.succeed();
    }

    @GameTest
    public void aPlayerHasOneLotEver(GameTestHelper helper) {
        SalvageLotsData data = new SalvageLotsData();
        UUID player = UUID.randomUUID();
        List<Patch> first = List.of(new Patch(120, 0, 8, 0));
        if (!data.grant(player, first)) {
            throw failure(helper, "a first lot was not granted");
        }
        if (data.grant(player, List.of(new Patch(0, 140, 8, 0)))) {
            throw failure(helper, "a second lot was granted to the same player");
        }
        if (!data.pending().equals(first)) {
            throw failure(helper, "a refused second lot queued patches: %s", data.pending());
        }
        Tag saved = SalvageLotsData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        SalvageLotsData loaded =
                SalvageLotsData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        if (loaded.grant(player, List.of()) || !loaded.pending().equals(first)) {
            throw failure(helper, "a saved lot did not load back: %s", saved);
        }
        helper.succeed();
    }

    @GameTest
    public void aWorldWithNoYardGrantsNoLot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        if (SalvageLots.hasYard(level)) {
            throw failure(helper, "the flat test world has a yard");
        }
        UUID player = UUID.randomUUID();
        SalvageLots.grant(level.getServer(), level, player);
        boolean granted =
                !SalvageLotsData.readable(level.getServer()).orElseThrow().grant(player, List.of());
        if (granted) {
            throw failure(helper, "a world with no yard granted a lot");
        }
        helper.succeed();
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = 2_400)
    public void theCampaignGrantsALotAndItsYardIsTheRing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        if (!SalvageLots.hasYard(level)) {
            throw failure(helper, "the campaign world has no yard");
        }
        UUID player = UUID.randomUUID();
        SalvageLots.grant(level.getServer(), level, player);
        SalvageLotsData data = SalvageLotsData.readable(level.getServer()).orElseThrow();
        if (data.grant(player, List.of())) {
            throw failure(helper, "the campaign world granted no lot");
        }
        FarChunks.awaitAllEntityTicking(helper, level, List.of(IN_THE_RING, ON_THE_PAD), () -> {
            BlockPos ring = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, IN_THE_RING);
            BlockPos pad = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, ON_THE_PAD);
            if (!SalvageLots.inYard(level, ring) || SalvageLots.inYard(level, pad)) {
                throw failure(helper, "the yard should hold %s and not %s", ring, pad);
            }
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 100)
    public void aPatchStandsItsCratesOnTheGroundRoundItsCentre(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // A pad of regolith over the test's floor, with one block of the flat world's own ground and one placed block
        // in it.
        BlockPos centre = helper.absolutePos(new BlockPos(4, 2, 4));
        int spread = SurfaceTuning.DEFAULT.lotSpread();
        for (int dx = -spread - 1; dx <= spread + 1; dx++) {
            for (int dz = -spread - 1; dz <= spread + 1; dz++) {
                level.setBlock(centre.offset(dx, -1, dz), SurfaceBlocks.REGOLITH.defaultBlockState(), 3);
            }
        }
        BlockPos planks = centre.offset(1, -1, 0);
        level.setBlock(planks, Blocks.OAK_PLANKS.defaultBlockState(), 3);
        // The test's barrier roof would be the surface: open the sky over the pad while the patch is set down.
        Map<BlockPos, BlockState> roof = new LinkedHashMap<>();
        for (int dx = -spread - 1; dx <= spread + 1; dx++) {
            for (int dz = -spread - 1; dz <= spread + 1; dz++) {
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, centre.getX() + dx, centre.getZ() + dz);
                for (int y = centre.getY(); y < top; y++) {
                    BlockPos pos = new BlockPos(centre.getX() + dx, y, centre.getZ() + dz);
                    roof.put(pos, level.getBlockState(pos));
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        Patch patch = new Patch(centre.getX(), centre.getZ(), SurfaceTuning.DEFAULT.lotPatchCrates(), 0);
        int placed = SalvageLots.setDown(level, patch, RandomSource.create(1945), pos -> true);
        roof.forEach((pos, state) -> {
            if (state.is(Blocks.BARRIER) && level.getBlockState(pos).isAir()) {
                level.setBlock(pos, state, 3);
            }
        });
        List<BlockPos> crates = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                centre.offset(-spread - 1, -1, -spread - 1), centre.offset(spread + 1, 1, spread + 1))) {
            if (level.getBlockState(pos).is(SurfaceBlocks.SALVAGE_CRATE)) {
                crates.add(pos.immutable());
            }
        }
        if (placed != patch.crates() || crates.size() != placed) {
            throw failure(
                    helper,
                    "the patch set down %s crates and %s stand, not %s (surface %s, centre %s, ticking %s, below %s)",
                    placed,
                    crates.size(),
                    patch.crates(),
                    level.getHeight(Heightmap.Types.WORLD_SURFACE, centre.getX(), centre.getZ()),
                    centre,
                    level.isPositionEntityTicking(centre),
                    level.getBlockState(centre.below()));
        }
        for (BlockPos crate : crates) {
            if (crate.getY() != centre.getY()
                    || Math.abs(crate.getX() - centre.getX()) > spread
                    || Math.abs(crate.getZ() - centre.getZ()) > spread
                    || crate.below().equals(planks)) {
                throw failure(
                        helper, "a crate stands at %s, off the ground round %s or on a placed block", crate, centre);
            }
        }
        if (SalvageLots.setDown(level, patch, RandomSource.create(1945), pos -> false) != 0) {
            throw failure(helper, "a patch outside the yard set down crates");
        }
        helper.succeed();
    }

    @GameTest
    public void unreadableLotsNeverThrow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel sample =
                level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(SAMPLE)));
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put(
                "grant",
                () -> SalvageLots.grant(level.getServer(), sample == null ? level : sample, UUID.randomUUID()));
        paths.put("tick", () -> SalvageLots.tick(level.getServer()));
        UnreadableChecks.assertSavedDataNoThrow(helper, "salvage lots", level.getServer(), SalvageLotsData.TYPE, paths);
        helper.succeed();
    }
}
