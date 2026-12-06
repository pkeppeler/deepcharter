package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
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
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the salvage lots of #1945 (ADR 0158, mechanics.md "Salvage lots"): what one player, a charter
 * and a group of six need from the crates, measured from the shipped recipes and the real loot table ({@link
 * BootstrapCost}); that a lot covers a player's Mole and scanner; that founding, joining, reviving and a login each
 * grant one lot through their real events, and a second event none; that the real tick sets a queued patch down on yard
 * ground, moves one off the yard, and gives up one with no ground, telling its owner; and that unreadable lots never
 * throw. The worldgen count is {@link SalvageBootstrapTest}'s survey, which also checks the lots and the yard hold the
 * group's need.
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
    /**
     * Two pads in the sample world's ring for the real tick: south-east and south-west of the square, away from the
     * west road and from {@link #IN_THE_RING}. Each is levelled and cleared, so it removes what stood there.
     */
    private static final BlockPos PAD_SET_DOWN = new BlockPos(92, 0, 92);

    private static final BlockPos PAD_NO_GROUND = new BlockPos(-92, 0, 92);
    private static final Identifier SAMPLE_ID = Identifier.parse(SAMPLE);
    /**
     * A test that waits on far chunks: FarChunks' wall-clock budget, plus the real tick's checks once a second, a patch
     * moved and set down again included.
     */
    private static final int FAR_WAIT_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 200;
    // Copies of SurfaceTuning's lot values, not reads: theTestsCopiesOfTheLotTuningMatchIt fails on a change to them.
    private static final int LOT_CRATES = 24;
    private static final int PATCH_CRATES = 8;
    private static final int PATCHES_PER_LOT = LOT_CRATES / PATCH_CRATES;
    private static final int SPREAD = 4;
    private static final int LAST_REROLL = 16;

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

    /** Six players' own Moles and scanners. */
    private static Needs players() {
        Needs total = Needs.NONE;
        for (int member = 0; member < GROUP; member++) {
            total = total.plus(player());
        }
        return total;
    }

    /** The group's need: the colony's terminals once and a {@link #player} for each of six. */
    static Needs group() {
        return terminals().plus(players());
    }

    /** The crates six players need for their own Moles and scanners alone, for 9 starts in 10. */
    static int playersCrates(ServerLevel level) {
        return BootstrapCost.crates(level, players()).ninetieth();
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
            List<Patch> lot = SalvageLots.lot(UUID.randomUUID(), SAMPLE_ID, random);
            int crates = lot.stream().mapToInt(Patch::crates).sum();
            if (crates != LOT_CRATES) {
                throw failure(helper, "a lot holds %s crates, not %s: %s", crates, LOT_CRATES, lot);
            }
            for (Patch patch : lot) {
                // The patch's square of crates (its centre's block and its spread each way): nearest and farthest.
                double nearest = Math.hypot(
                        Math.max(0, Math.abs(patch.x()) - SPREAD), Math.max(0, Math.abs(patch.z()) - SPREAD));
                double farthest = Math.hypot(Math.abs(patch.x()) + SPREAD + 1, Math.abs(patch.z()) + SPREAD + 1);
                if (patch.crates() > PATCH_CRATES
                        || nearest < SalvageBootstrapTest.yardInnerRadius()
                        || farthest >= SalvageBootstrapTest.yardRadius()) {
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
    public void theTestsCopiesOfTheLotTuningMatchIt(GameTestHelper helper) {
        SurfaceTuning tuning = SurfaceTuning.DEFAULT;
        List<Integer> shipped =
                List.of(tuning.lotCrates(), tuning.lotPatchCrates(), tuning.lotSpread(), tuning.lotRerolls());
        List<Integer> copies = List.of(LOT_CRATES, PATCH_CRATES, SPREAD, LAST_REROLL);
        if (!shipped.equals(copies)) {
            throw failure(
                    helper,
                    "SurfaceTuning's lot crates, patch crates, spread and rerolls are %s, the test's copies %s: update the"
                            + " copies on purpose, after checking the measures they stand for",
                    shipped,
                    copies);
        }
        helper.succeed();
    }

    @GameTest
    public void aPlayerHasOneLotEverAndItLoadsBack(GameTestHelper helper) {
        SalvageLotsData data = new SalvageLotsData();
        UUID player = UUID.randomUUID();
        List<Patch> first = List.of(new Patch(player, SAMPLE_ID, 120, 0, 8, 0));
        if (!data.grant(player, first)) {
            throw failure(helper, "a first lot was not granted");
        }
        if (data.grant(player, List.of(new Patch(player, SAMPLE_ID, 0, 140, 8, 0)))) {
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

    /** The patches of {@code lots} that {@code owner}'s lot still owes. */
    private static List<Patch> owed(SalvageLotsData lots, UUID owner) {
        return lots.pending().stream()
                .filter(patch -> patch.owner().equals(owner))
                .toList();
    }

    private static void expectPatches(
            GameTestHelper helper, SalvageLotsData lots, UUID owner, int patches, String when) {
        int owed = owed(lots, owner).size();
        if (owed != patches) {
            throw failure(helper, "%s: %s patches queued, expected %s", when, owed, patches);
        }
    }

    private static void refused(GameTestHelper helper, Optional<CharterRefusal> refusal, String what) {
        refusal.ifPresent(reason -> {
            throw failure(helper, "%s was refused: %s", what, reason);
        });
    }

    /** Founding, joining and reviving, each through Charters and its real event, grant one lot; a second event none. */
    @GameTest
    public void foundingJoiningAndRevivingEachGrantOneLot(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SalvageLotsData lots = new SalvageLotsData();
        int lot = PATCHES_PER_LOT;
        WorldData.swap(server)
                .with(CharterData.TYPE, new CharterData())
                .with(SalvageLotsData.TYPE, lots)
                .run(() -> {
                    UUID founder = UUID.randomUUID();
                    UUID crew = UUID.randomUUID();
                    UUID loner = UUID.randomUUID();
                    UUID reviver = UUID.randomUUID();
                    CharterId first = CharterId.random();
                    refused(helper, Charters.found(server, founder, "Lot Founders", first), "founding");
                    expectPatches(helper, lots, founder, lot, "after founding");
                    refused(helper, Charters.apply(server, crew, first), "applying");
                    expectPatches(helper, lots, crew, 0, "after applying, before approval");
                    refused(helper, Charters.approve(server, founder, crew), "approving");
                    expectPatches(helper, lots, crew, lot, "after joining");
                    CharterId dormant = CharterId.random();
                    refused(helper, Charters.found(server, loner, "Lot Loners", dormant), "founding the second");
                    refused(helper, Charters.leave(server, loner), "the loner leaving");
                    refused(helper, Charters.reviveAsOperator(server, reviver, dormant), "reviving");
                    expectPatches(helper, lots, reviver, lot, "after reviving");
                    // A second event for the same player: the crew leaves and founds a charter of their own.
                    refused(helper, Charters.leave(server, crew), "the crew leaving");
                    refused(helper, Charters.found(server, crew, "Lot Again", CharterId.random()), "founding again");
                    expectPatches(helper, lots, crew, lot, "after the crew founded a second charter");
                    expectPatches(helper, lots, loner, lot, "the loner, after leaving");
                });
        helper.succeed();
    }

    /** A charter member who has had no lot (a world from an older build) gets one at the real login, and only once. */
    @GameTest(maxTicks = 100)
    public void aMemberWithNoLotGetsOneAtLoginOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID member = UUID.randomUUID();
        SalvageLotsData before = new SalvageLotsData();
        SalvageLotsData older = new SalvageLotsData();
        int lot = PATCHES_PER_LOT;
        WorldData.swap(server)
                .with(CharterData.TYPE, new CharterData())
                .with(SalvageLotsData.TYPE, before)
                .run(() -> {
                    refused(helper, Charters.found(server, member, "Lot Elders", CharterId.random()), "founding");
                    // The world as an older build saved it: the charter, and no lots.
                    WorldData.with(server, SalvageLotsData.TYPE, older, () -> {
                        MockPlayer mock = MockPlayers.join(helper, "Elder", member);
                        try {
                            expectPatches(helper, older, member, lot, "after the login");
                            ServerPlayerEvents.JOIN.invoker().onJoin(mock.player());
                            expectPatches(helper, older, member, lot, "after a second login");
                        } finally {
                            mock.leave();
                        }
                    });
                });
        helper.succeed();
    }

    /** In a world with no yard a lot is recorded but its owner is told nothing, so no line promises crates. */
    @GameTest(maxTicks = 100)
    public void aWorldWithNoYardTellsNobody(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        if (SalvageLots.hasYard(level.getServer().overworld())) {
            throw failure(helper, "the flat test overworld has a yard");
        }
        MinecraftServer server = level.getServer();
        UUID founder = UUID.randomUUID();
        WorldData.swap(server)
                .with(CharterData.TYPE, new CharterData())
                .with(SalvageLotsData.TYPE, new SalvageLotsData())
                .run(() -> {
                    MockPlayer mock = MockPlayers.join(helper, "Flatlander", founder);
                    try {
                        refused(helper, Charters.found(server, founder, "Lot Flats", CharterId.random()), "founding");
                        boolean told = mock.chatMessages().stream()
                                .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                        && contents.getKey().startsWith("message.deepcharter.surface.salvage_lot"));
                        if (told) {
                            throw failure(helper, "a world with no yard told its founder of a lot");
                        }
                    } finally {
                        mock.leave();
                    }
                });
        helper.succeed();
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FAR_WAIT_TICKS)
    public void theYardHoldsTheRingAndNotThePad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        if (!SalvageLots.hasYard(level)) {
            throw failure(helper, "the campaign world has no yard");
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

    /** The four corners of a patch's spread round {@code centre}, a block past it, for the chunk waits. */
    private static List<BlockPos> corners(BlockPos centre) {
        int edge = SPREAD + 1;
        return List.of(
                centre.offset(-edge, 0, -edge),
                centre.offset(edge, 0, -edge),
                centre.offset(-edge, 0, edge),
                centre.offset(edge, 0, edge));
    }

    /**
     * Levels a pad over the spread round {@code centre} at the ground's height there: {@code ground} on top, rock under
     * it, open sky over it. Returns the height a crate on it stands at. Every block it changes, and any crate set down
     * on it, goes back to what the world had when the test ends, however it ends: the sample world is shared, and the
     * surface survey fails on a block the terrain never makes.
     */
    private static int pad(GameTestHelper helper, ServerLevel level, BlockPos centre, BlockState ground) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, centre.getX(), centre.getZ());
        int edge = SPREAD + 1;
        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        TestCleanups.onFinish(
                helper, () -> before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_ALL)));
        for (int dx = -edge; dx <= edge; dx++) {
            for (int dz = -edge; dz <= edge; dz++) {
                for (int y = top - 4; y < top + 6; y++) {
                    BlockPos pos = new BlockPos(centre.getX() + dx, y, centre.getZ() + dz);
                    before.put(pos, level.getBlockState(pos));
                    BlockState state = y < top - 1
                            ? SurfaceBlocks.REGOLITH_ROCK.defaultBlockState()
                            : y == top - 1 ? ground : Blocks.AIR.defaultBlockState();
                    level.setBlock(pos, state, Block.UPDATE_ALL);
                }
            }
        }
        return top;
    }

    private static List<BlockPos> cratesOn(ServerLevel level, BlockPos centre, int top) {
        int edge = SPREAD + 1;
        List<BlockPos> crates = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                new BlockPos(centre.getX() - edge, top - 3, centre.getZ() - edge),
                new BlockPos(centre.getX() + edge, top + 3, centre.getZ() + edge))) {
            if (level.getBlockState(pos).is(SurfaceBlocks.SALVAGE_CRATE)) {
                crates.add(pos.immutable());
            }
        }
        return crates;
    }

    /**
     * The real server tick sets down a queued patch on a pad of yard ground once its chunks tick, round its centre, on
     * the surface's own ground and never on a placed block, and the queue empties. The crates are cleared after.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FAR_WAIT_TICKS)
    public void theRealTickSetsDownAQueuedPatchOnYardGround(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID owner = UUID.randomUUID();
        int[] top = {0};
        BlockPos[] planks = {BlockPos.ZERO};
        boolean[] queued = {false};
        helper.succeedWhen(() -> {
            if (!queued[0]) {
                throw helper.assertionException("waiting for the pad's chunks");
            }
            SalvageLotsData lots = SalvageLotsData.readable(level.getServer()).orElseThrow();
            if (!owed(lots, owner).isEmpty()) {
                throw helper.assertionException("waiting for the real tick to set the patch down");
            }
            List<BlockPos> placed = cratesOn(level, PAD_SET_DOWN, top[0]);
            placed.forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
            if (placed.size() != PATCH_CRATES) {
                throw failure(
                        helper,
                        "the tick set down %s crates on the pad, not %s: %s",
                        placed.size(),
                        PATCH_CRATES,
                        placed);
            }
            for (BlockPos crate : placed) {
                if (crate.getY() != top[0]
                        || Math.abs(crate.getX() - PAD_SET_DOWN.getX()) > SPREAD
                        || Math.abs(crate.getZ() - PAD_SET_DOWN.getZ()) > SPREAD
                        || crate.below().equals(planks[0])) {
                    throw failure(
                            helper,
                            "a crate stands at %s, off the ground round %s or on a placed block",
                            crate,
                            PAD_SET_DOWN);
                }
            }
        });
        FarChunks.awaitAllEntityTicking(helper, level, corners(PAD_SET_DOWN), () -> {
            top[0] = pad(helper, level, PAD_SET_DOWN, SurfaceBlocks.REGOLITH.defaultBlockState());
            planks[0] = new BlockPos(PAD_SET_DOWN.getX() + 1, top[0] - 1, PAD_SET_DOWN.getZ());
            level.setBlock(planks[0], Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_ALL);
            SalvageLotsData.readable(level.getServer())
                    .orElseThrow()
                    .grant(
                            owner,
                            List.of(new Patch(
                                    owner, SAMPLE_ID, PAD_SET_DOWN.getX(), PAD_SET_DOWN.getZ(), PATCH_CRATES, 0)));
            queued[0] = true;
        });
    }

    /** A centre that ticks but is not yard ground (the colony's pad) moves the patch to a new centre, one reroll on. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FAR_WAIT_TICKS)
    public void aCentreOffTheYardMovesThePatchOneRerollOn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID owner = UUID.randomUUID();
        boolean[] queued = {false};
        helper.succeedWhen(() -> {
            if (!queued[0]) {
                throw helper.assertionException("waiting for the pad's chunks");
            }
            List<Patch> owed = owed(SalvageLotsData.readable(level.getServer()).orElseThrow(), owner);
            if (owed.size() != 1 || owed.getFirst().rerolls() == 0) {
                throw helper.assertionException("waiting for the real tick to move the patch: " + owed);
            }
            Patch moved = owed.getFirst();
            if (moved.rerolls() != 1
                    || moved.crates() != 1
                    || (moved.x() == ON_THE_PAD.getX() && moved.z() == ON_THE_PAD.getZ())) {
                throw failure(
                        helper, "the patch moved to %s, expected one crate at a new centre with one reroll", moved);
            }
        });
        FarChunks.awaitAllEntityTicking(helper, level, corners(ON_THE_PAD), () -> {
            // One crate, so the moved patch adds at most one crate to the sample world's ring.
            SalvageLotsData.readable(level.getServer())
                    .orElseThrow()
                    .grant(owner, List.of(new Patch(owner, SAMPLE_ID, ON_THE_PAD.getX(), ON_THE_PAD.getZ(), 1, 0)));
            queued[0] = true;
        });
    }

    /**
     * A patch on its last reroll whose ground takes no crate (a pad of planks in the yard) is given up: the queue drops
     * it, the log names its owner as an error, and the owner, online, is told how many crates were lost.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FAR_WAIT_TICKS)
    public void aPatchOnItsLastRerollWithNoGroundIsGivenUpAndTold(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID ownerId = UUID.randomUUID();
        MockPlayer owner = MockPlayers.join(helper, "Unlucky", ownerId);
        LogCapture log = LogCapture.start(ownerId.toString());
        boolean[] queued = {false};
        helper.succeedWhen(() -> {
            if (!queued[0]) {
                throw helper.assertionException("waiting for the pad's chunks");
            }
            if (!owed(SalvageLotsData.readable(level.getServer()).orElseThrow(), ownerId)
                    .isEmpty()) {
                throw helper.assertionException("waiting for the real tick to give the patch up");
            }
            boolean told = owner.chatMessages().stream()
                    .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                            && contents.getKey().equals("message.deepcharter.surface.salvage_lot_short"));
            owner.leave();
            if (log.errors().isEmpty() || !told) {
                throw failure(helper, "a given-up patch logged %s and told its owner: %s", log.errors(), told);
            }
        });
        FarChunks.awaitAllEntityTicking(helper, level, corners(PAD_NO_GROUND), () -> {
            pad(helper, level, PAD_NO_GROUND, Blocks.OAK_PLANKS.defaultBlockState());
            SalvageLotsData.readable(level.getServer())
                    .orElseThrow()
                    .grant(
                            ownerId,
                            List.of(new Patch(
                                    ownerId,
                                    SAMPLE_ID,
                                    PAD_NO_GROUND.getX(),
                                    PAD_NO_GROUND.getZ(),
                                    PATCH_CRATES,
                                    LAST_REROLL)));
            queued[0] = true;
        });
    }

    @GameTest
    public void unreadableLotsNeverThrow(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put(
                "founding",
                () -> WorldData.with(
                        server,
                        CharterData.TYPE,
                        new CharterData(),
                        () -> Charters.found(server, UUID.randomUUID(), "Lot Check", CharterId.random())));
        paths.put("tick", () -> SalvageLots.tick(server));
        UnreadableChecks.assertSavedDataNoThrow(helper, "salvage lots", server, SalvageLotsData.TYPE, paths);
        helper.succeed();
    }
}
