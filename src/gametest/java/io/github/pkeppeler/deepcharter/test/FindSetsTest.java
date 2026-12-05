package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.mojang.serialization.DynamicOps;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetData;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetTuning;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSets;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetsSyncPayload;
import io.github.pkeppeler.deepcharter.colony.plinth.FirstColonyVault;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthBlockEntity;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthRegistry;
import io.github.pkeppeler.deepcharter.colony.plinth.VaultBlock;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.ListeningTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for the find sets (#1878, ADR 0144): a plinth takes its set's finds for good, for the whole charter;
 * a whole set files its Note and switches its reward on for every member; and each reward works: the layer 1 scanner
 * perk, the layer 2 vault (its place, its payroll and its strongbox), the strongbox's Tally and wreck rules, and the
 * layer 3 fossil sensor with the passive listener. The record survives a save and a load, and unreadable data never
 * throws.
 */
public class FindSetsTest {
    private static final BlockPos PLINTH = new BlockPos(1, 1, 1);
    private static final BlockPos OTHER_PLINTH = new BlockPos(5, 1, 5);
    private static final AtomicInteger CHARTERS = new AtomicInteger();
    /** The vault tests' sites, in layer 2 of the campaign sample (claimed in TestSiteTable). */
    private static final int VAULT_X = 61_448;

    private static final int VAULT_Z = 61_448;
    private static final int LOADING_VAULT_Z = 61_512;
    /** A run's net income shares a payroll of "about five runs" may fall between, as FindsTest holds a find to one. */
    private static final double FIVE_RUNS_MIN = 5 * 0.8;

    private static final double FIVE_RUNS_MAX = 5 * 1.25;

    private static void expectDone(GameTestHelper helper, Optional<CharterRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    /** A charter with {@code director} as Director and {@code crew} on it. */
    private static CharterId found(GameTestHelper helper, ServerPlayer director, ServerPlayer... crew) {
        MinecraftServer server = helper.getLevel().getServer();
        expectDone(
                helper,
                Charters.found(
                        server,
                        director.getUUID(),
                        "Sets " + CHARTERS.incrementAndGet() + " "
                                + UUID.randomUUID().toString().substring(0, 6)),
                "founding");
        Charter charter = Charters.charterOfOrThrow(server, director.getUUID()).orElseThrow();
        for (ServerPlayer member : crew) {
            expectDone(helper, Charters.apply(server, member.getUUID(), charter.id()), "applying");
            expectDone(helper, Charters.approve(server, director.getUUID(), member.getUUID()), "approving");
        }
        return charter.id();
    }

    /** Stands a plinth at {@code at} in the test's structure, placed by {@code player}, as the game places one. */
    private static PlinthBlockEntity stand(GameTestHelper helper, ServerPlayer player, BlockPos at) {
        BlockPos pos = helper.absolutePos(at);
        ServerLevel level = helper.getLevel();
        helper.setBlock(at, PlinthRegistry.PLINTH);
        BlockState state = level.getBlockState(pos);
        state.getBlock().setPlacedBy(level, pos, state, player, new ItemStack(PlinthRegistry.PLINTH_ITEM));
        if (!(level.getBlockEntity(pos) instanceof PlinthBlockEntity plinth)) {
            throw failure(helper, "the plinth at %s has no block entity", pos);
        }
        return plinth;
    }

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
    }

    /**
     * {@code player} uses {@code find} on {@code plinth}, as a click does: through the block, with the find in the main
     * hand. Returns the stack they held, after.
     */
    private static ItemStack offer(GameTestHelper helper, ServerPlayer player, PlinthBlockEntity plinth, Find find) {
        // A GameTest player is creative, whose use spends nothing; a survival player's placed find leaves the hand.
        player.setGameMode(GameType.SURVIVAL);
        ItemStack stack = FindRegistry.stack(find);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        BlockPos pos = plinth.getBlockPos();
        helper.getLevel()
                .getBlockState(pos)
                .useItemOn(stack, helper.getLevel(), player, InteractionHand.MAIN_HAND, hit(pos));
        return player.getItemInHand(InteractionHand.MAIN_HAND);
    }

    /**
     * {@code player} uses {@code plinth} with an empty hand: the block's use without an item, as the game calls it once
     * the hand holds nothing it uses on the block. What the hand holds is left alone: a take puts its stacks there.
     */
    private static void useEmpty(GameTestHelper helper, ServerPlayer player, PlinthBlockEntity plinth) {
        BlockPos pos = plinth.getBlockPos();
        helper.getLevel().getBlockState(pos).useWithoutItem(helper.getLevel(), player, hit(pos));
    }

    /** Places every find of {@code kind} on {@code plinth}, by {@code player}. */
    private static void completeSet(
            GameTestHelper helper, ServerPlayer player, PlinthBlockEntity plinth, FindKind kind) {
        for (Find find : Find.of(kind)) {
            offer(helper, player, plinth, find);
        }
        expect(
                helper,
                plinth.complete(),
                "every find of %s placed, yet the plinth is not whole: %s",
                kind,
                plinth.placed());
    }

    private static int count(ServerPlayer player, ItemStack wanted) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (ItemStack.isSameItemSameComponents(stack, wanted)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /**
     * A find placed on a plinth stays there for good and counts for the whole charter: another member's find adds to
     * the same set, the plinth shows both, and a hand cannot break it while it holds them.
     */
    @GameTest
    public void aPlacedFindStaysForGoodAndCountsForTheWholeCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "sets-director").player();
        ServerPlayer crew = MockPlayers.join(helper, "sets-crew").player();
        CharterId charter = found(helper, director, crew);
        PlinthBlockEntity plinth = stand(helper, director, PLINTH);
        expect(helper, plinth.charter().equals(Optional.of(charter)), "the plinth stands for %s", plinth.charter());
        expect(helper, FindSets.mayBreak(plinth), "an empty plinth comes away");
        ItemStack left = offer(helper, director, plinth, Find.TRIPOD_LEGS);
        expect(helper, left.isEmpty(), "the placed find left the hand, it holds %s", left);
        offer(helper, crew, plinth, Find.CRANK_WHEEL);
        Set<Find> placed = FindSetData.get(server).placed(charter, FindKind.CLAIM_TOOLS);
        expect(
                helper,
                placed.equals(EnumSet.of(Find.TRIPOD_LEGS, Find.CRANK_WHEEL)),
                "both members' finds count for the charter, it has %s",
                placed);
        expect(helper, plinth.placed().equals(placed), "the plinth shows %s, the record %s", plinth.placed(), placed);
        expect(helper, plinth.kind().equals(Optional.of(FindKind.CLAIM_TOOLS)), "its first find chose its set");
        boolean breaks = PlayerBlockBreakEvents.BEFORE
                .invoker()
                .beforeBlockBreak(helper.getLevel(), director, plinth.getBlockPos(), plinth.getBlockState(), plinth);
        expect(helper, !breaks, "a plinth with finds on it was let break");
        expect(
                helper,
                !plinth.complete() && plinth.completedAt() == PlinthBlockEntity.NEVER,
                "two of six is not whole");
        helper.succeed();
    }

    /**
     * A plinth refuses, and keeps the find in the hand: a duplicate (sell it), a find of another set, another charter's
     * member, and a second plinth of a set the charter stands elsewhere.
     */
    @GameTest
    public void aDuplicateAnotherSetAnotherCharterAndASecondPlinthAreRefused(GameTestHelper helper) {
        ServerPlayer director = MockPlayers.join(helper, "sets-refuse").player();
        MockPlayer outsiderMock = MockPlayers.join(helper, "sets-outsider");
        ServerPlayer outsider = outsiderMock.player();
        found(helper, director);
        found(helper, outsider);
        PlinthBlockEntity plinth = stand(helper, director, PLINTH);
        offer(helper, director, plinth, Find.PIT_BELL);
        expect(helper, !offer(helper, director, plinth, Find.PIT_BELL).isEmpty(), "a duplicate was taken");
        expect(helper, !offer(helper, director, plinth, Find.FOSSIL_SKULL).isEmpty(), "another set's find was taken");
        expect(helper, !offer(helper, outsider, plinth, Find.CABLE_DRUM).isEmpty(), "another charter's find was taken");
        PlinthBlockEntity second = stand(helper, director, OTHER_PLINTH);
        expect(helper, !offer(helper, director, second, Find.CABLE_DRUM).isEmpty(), "a second relic plinth was taken");
        expect(helper, second.kind().isEmpty(), "the refused plinth chose a set: %s", second.kind());
        expect(helper, plinth.placed().equals(EnumSet.of(Find.PIT_BELL)), "the plinth holds %s", plinth.placed());
        helper.succeed();
    }

    /**
     * A plinth stands only on the colony's pad, and only for a player on a charter (#1878).
     */
    @GameTest
    public void aPlinthStandsOnlyOnTheColonysPadForAPlayerOnACharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer loner = MockPlayers.join(helper, "sets-loner").player();
        expect(
                helper,
                FindSets.placeRefusal(loner, BlockPos.ZERO).isPresent(),
                "a player on no charter stood a plinth");
        found(helper, loner);
        BlockPos centre = Colony.placed(server).orElseThrow().center();
        expect(
                helper,
                FindSets.placeRefusal(loner, centre.above()).isEmpty(),
                "a plinth was refused on the pad: %s",
                FindSets.placeRefusal(loner, centre.above()));
        expect(
                helper,
                FindSets.placeRefusal(loner, centre.offset(500, 1, 500)).isPresent(),
                "a plinth stood far from the colony");
        helper.succeed();
    }

    /**
     * The last find of a set completes it, whoever places it: the set's Note files in every member's handbook, its
     * reward switches on for every member (the claim tools' scanner perk, in the sync each is sent), and the plinth
     * starts its moment.
     */
    @GameTest
    public void aWholeSetFilesItsNoteAndSwitchesItsRewardOnForEveryMember(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "sets-whole").player();
        ServerPlayer crew = MockPlayers.join(helper, "sets-whole-crew").player();
        CharterId charter = found(helper, director, crew);
        PlinthBlockEntity plinth = stand(helper, director, PLINTH);
        List<Find> finds = Find.of(FindKind.CLAIM_TOOLS);
        for (int i = 0; i < finds.size(); i++) {
            offer(helper, i % 2 == 0 ? director : crew, plinth, finds.get(i));
        }
        expect(helper, FindSetData.get(server).complete(charter, FindKind.CLAIM_TOOLS), "the record is not whole");
        expect(helper, plinth.completedAt() != PlinthBlockEntity.NEVER, "the plinth did not start its moment");
        for (ServerPlayer member : List.of(director, crew)) {
            expect(
                    helper,
                    Notes.foundFor(server, member.getUUID()).contains(Notes.setNote(FindKind.CLAIM_TOOLS)),
                    "%s has no set Note",
                    member.getGameProfile().name());
            expect(
                    helper,
                    FindSetsSyncPayload.of(server, member.getUUID()).complete().contains(FindKind.CLAIM_TOOLS),
                    "%s is not sent the perk",
                    member.getGameProfile().name());
        }
        expect(
                helper,
                !FindSetsSyncPayload.of(server, UUID.randomUUID()).complete().contains(FindKind.CLAIM_TOOLS),
                "a player on no charter is sent the perk");
        helper.succeed();
    }

    /**
     * The record survives a save and a load (its codec, through the registries a world saves with), and a plinth whose
     * copy differs from it is put back from it by its own tick.
     */
    @GameTest(maxTicks = 120)
    public void theSetsSurviveASaveAndALoadAndAPlinthIsPutBackFromThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "sets-save").player();
        CharterId charter = found(helper, director);
        PlinthBlockEntity plinth = stand(helper, director, PLINTH);
        offer(helper, director, plinth, Find.FOSSIL_SKULL);
        offer(helper, director, plinth, Find.FOSSIL_TAIL);
        DynamicOps<Tag> ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Tag saved = FindSetData.CODEC.encodeStart(ops, FindSetData.get(server)).getOrThrow();
        FindSetData loaded = FindSetData.CODEC.parse(ops, saved).getOrThrow();
        expect(helper, loaded.isReadable(), "the saved sets load unreadable");
        expect(
                helper,
                loaded.placed(charter, FindKind.FOSSILS).equals(EnumSet.of(Find.FOSSIL_SKULL, Find.FOSSIL_TAIL)),
                "the loaded record holds %s",
                loaded.placed(charter, FindKind.FOSSILS));
        expect(
                helper,
                loaded.plinth(charter, FindKind.FOSSILS)
                        .equals(Optional.of(GlobalPos.of(helper.getLevel().dimension(), plinth.getBlockPos()))),
                "the loaded record puts the plinth at %s",
                loaded.plinth(charter, FindKind.FOSSILS));
        // The block entity's own save and load, as a chunk does.
        CompoundTag entity = plinth.saveWithFullMetadata(helper.getLevel().registryAccess());
        BlockEntity again = BlockEntity.loadStatic(
                plinth.getBlockPos(),
                plinth.getBlockState(),
                entity,
                helper.getLevel().registryAccess());
        expect(
                helper,
                again instanceof PlinthBlockEntity copy
                        && copy.placed().equals(plinth.placed())
                        && copy.charter().equals(plinth.charter()),
                "the plinth's own save did not load back");
        // A copy that lost its last find, as a save cut short leaves one; the record still holds both.
        CompoundTag shorter = plinth.saveWithFullMetadata(helper.getLevel().registryAccess());
        ListTag one = new ListTag();
        one.add(StringTag.valueOf(Find.FOSSIL_SKULL.id()));
        shorter.put("placed", one);
        helper.startSequence()
                .thenExecute(() -> plinth.loadWithComponents(TagValueInput.create(
                        ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), shorter)))
                .thenExecute(() -> expect(helper, plinth.placed().size() == 1, "the shortened copy did not load"))
                .thenWaitUntil(() -> {
                    if (!plinth.placed().equals(EnumSet.of(Find.FOSSIL_SKULL, Find.FOSSIL_TAIL))) {
                        throw helper.assertionException("the plinth shows %s, not yet the record's", plinth.placed());
                    }
                })
                .thenSucceed();
    }

    /**
     * The saved form is pinned: a version 1 record written out by hand loads (the ids of the finds and the kinds are
     * permanent), and one naming a find this build does not know reads as unreadable rather than dropping it.
     */
    @GameTest
    public void aVersionOneRecordLoadsAndAnUnknownFindIsUnreadable(GameTestHelper helper) {
        DynamicOps<Tag> ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        CharterId charter = new CharterId(UUID.fromString("00000000-0000-0000-0000-000000001878"));
        CompoundTag tag = record(ops, charter, "claim_stake");
        FindSetData loaded = FindSetData.CODEC.parse(ops, tag).getOrThrow();
        expect(helper, loaded.isReadable(), "the version 1 record is unreadable");
        expect(
                helper,
                loaded.placed(charter, FindKind.CLAIM_TOOLS).equals(EnumSet.of(Find.TRIPOD_LEGS, Find.CLAIM_STAKE)),
                "the version 1 record holds %s",
                loaded.placed(charter, FindKind.CLAIM_TOOLS));
        FindSetData unknown = FindSetData.CODEC
                .parse(ops, record(ops, charter, "a_find_from_the_future"))
                .getOrThrow();
        expect(helper, !unknown.isReadable(), "a record naming an unknown find read as readable");
        Tag written = FindSetData.CODEC.encodeStart(ops, unknown).getOrThrow();
        expect(
                helper,
                written.toString().contains("a_find_from_the_future"),
                "the unreadable record was not kept: %s",
                written);
        expect(helper, Find.byId("pit_bell").equals(Optional.of(Find.PIT_BELL)), "the pit bell's id moved");
        expect(helper, FindKind.byId("fossils").equals(Optional.of(FindKind.FOSSILS)), "the fossils' id moved");
        helper.succeed();
    }

    /** A version 1 record of one charter with the tripod legs and {@code second} placed on its claim tools plinth. */
    private static CompoundTag record(DynamicOps<Tag> ops, CharterId charter, String second) {
        ListTag placed = new ListTag();
        placed.add(StringTag.valueOf("tripod_legs"));
        placed.add(StringTag.valueOf(second));
        CompoundTag set = new CompoundTag();
        set.putString("kind", "claim_tools");
        set.put("placed", placed);
        ListTag sets = new ListTag();
        sets.add(set);
        CompoundTag entry = new CompoundTag();
        entry.put("charter", CharterId.CODEC.encodeStart(ops, charter).getOrThrow());
        entry.put("sets", sets);
        entry.put("returns", new ListTag());
        ListTag charters = new ListTag();
        charters.add(entry);
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", FindSetData.VERSION);
        tag.put("charters", charters);
        return tag;
    }

    /** A few blocks, all else stone, for a scanner to read: no world, so a slice twice a tier's reach needs no site. */
    private record FakeBlocks(Map<BlockPos, BlockState> placed) implements BlockGetter {
        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return placed.getOrDefault(pos, Blocks.STONE.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 512;
        }

        @Override
        public int getMinY() {
            return -256;
        }
    }

    /**
     * The claim tools' perk (#1878): a tier 1 scanner, which shows a find as rock without it, glints at one with it,
     * and marks a find twice the tier's reach ahead (and one a block beside the plane, which the plane misses); one
     * block past that reach is not marked. The vault is a mark wherever it is.
     */
    @GameTest
    public void theClaimToolsPerkGlintsFromTierOneAndMarksFindsTwiceAsFar(GameTestHelper helper) {
        BlockState find =
                BuiltInRegistries.BLOCK.getValue(FindKind.CLAIM_TOOLS.blockId()).defaultBlockState();
        BlockPos origin = BlockPos.ZERO;
        int reach = 2
                * ScanSlice.scan(
                                new FakeBlocks(Map.of()),
                                origin,
                                Direction.EAST,
                                1,
                                Chassis.MOLE,
                                Set.of(),
                                ScanSlice.FindReach.NONE)
                        .area()
                        .halfWidth();
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        blocks.put(origin.east(2), find);
        blocks.put(origin.east(reach).south(1), find);
        blocks.put(origin.west(reach + 1), find);
        ScanSlice plain = ScanSlice.scan(
                new FakeBlocks(blocks), origin, Direction.EAST, 1, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
        expect(helper, plain.cell(2, 0) instanceof Cell.Rock, "tier 1 without the perk shows %s", plain.cell(2, 0));
        expect(helper, plain.marks().isEmpty(), "tier 1 without the perk marks %s", plain.marks());
        BlockPos vault = origin.west(300).below(40);
        ScanSlice perk = ScanSlice.scan(
                new FakeBlocks(blocks),
                origin,
                Direction.EAST,
                1,
                Chassis.MOLE,
                Set.of(),
                new ScanSlice.FindReach(FindSetTuning.DEFAULT.perkRangeFactor(), Optional.of(vault)));
        expect(helper, perk.cell(2, 0) instanceof Cell.FindGlint, "tier 1 with the perk shows %s", perk.cell(2, 0));
        List<ScanSlice.Mark> marks = perk.marks();
        expect(
                helper,
                marks.contains(new ScanSlice.Mark(reach, 0, ScanSlice.MarkKind.FIND)),
                "a find at twice the reach, beside the plane, is not marked: %s",
                marks);
        expect(
                helper,
                marks.stream().noneMatch(mark -> mark.ahead() == -(reach + 1)),
                "a find past twice the reach is marked: %s",
                marks);
        expect(
                helper,
                marks.contains(new ScanSlice.Mark(-300, -40, ScanSlice.MarkKind.VAULT)),
                "the vault is not marked where it is: %s",
                marks);
        helper.succeed();
    }

    /**
     * Where a vault goes: its door lies 96 to 192 blocks across from the colony, halfway up layer 2, and never in a
     * chunk another charter's vault holds (the same roll that lands in a taken chunk rolls again).
     */
    @GameTest
    public void aVaultDoorLiesInLayerTwoAndNeverInAnotherChartersChunk(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 2);
        LayerChain.Band band = TestLayers.band(level, 2);
        RandomSource random = RandomSource.create(1878);
        BlockPos near = new BlockPos(0, 0, 0);
        for (int i = 0; i < 64; i++) {
            BlockPos door =
                    FirstColonyVault.doorFor(level, near, random, Set.of()).orElseThrow();
            expectInLayerTwo(helper, band, near, door);
        }
        BlockPos first = FirstColonyVault.doorFor(level, near, RandomSource.create(7), Set.of())
                .orElseThrow();
        BlockPos again = FirstColonyVault.doorFor(
                        level, near, RandomSource.create(7), Set.of(ChunkPos.containing(first)))
                .orElseThrow();
        expect(
                helper,
                !ChunkPos.containing(again).equals(ChunkPos.containing(first)),
                "the same roll with its chunk taken gave the same chunk %s",
                ChunkPos.containing(first));
        double run = EarlyRunModel.layerTwoRun(Zone.load("upper_levels"), EarlyRunModel.mole(2, 2, 2))
                .net();
        double runs = FindSetTuning.DEFAULT.vaultPayroll() / run;
        expect(
                helper,
                runs >= FIVE_RUNS_MIN && runs <= FIVE_RUNS_MAX,
                "the payroll is %s layer 2 runs of $%s, not about five",
                runs,
                run);
        helper.succeed();
    }

    /** {@code door}'s chunk middle lies 96 to 192 blocks across from {@code near} (a chunk's half, 12, of slack). */
    private static void expectInLayerTwo(GameTestHelper helper, LayerChain.Band band, BlockPos near, BlockPos door) {
        double across = Math.hypot(door.getX() - near.getX(), door.getZ() - near.getZ());
        expect(
                helper,
                across >= FindSetTuning.DEFAULT.vaultMinDistance() - 12
                        && across <= FindSetTuning.DEFAULT.vaultMaxDistance() + 12
                        && door.getY() > band.minY()
                        && door.getY() < band.maxY(),
                "a vault door at %s, %s across, outside its band of layer 2 (%s to %s)",
                door,
                across,
                band.minY(),
                band.maxY());
    }

    /**
     * Completing the layer 2 set makes the vault: a whole relics set placed through the plinth
     * records a vault for the charter, in layer 2, 96 to 192 blocks across from the colony, and sends its mark to the
     * members. A second charter's vault takes another chunk. The data is swapped, so nothing is built in the shared
     * world (the build waits for a tick, and the swap ends on this one).
     */
    @GameTest
    public void completingTheRelicsSetMakesTheVaultAndSendsItsMark(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerPlayer first = MockPlayers.join(helper, "sets-relics").player();
        ServerPlayer second = MockPlayers.join(helper, "sets-relics-other").player();
        CharterId firstCharter = found(helper, first);
        CharterId secondCharter = found(helper, second);
        BlockPos near = Colony.placed(server)
                .map(placed -> placed.center())
                .orElseGet(() -> server.overworld().getRespawnData().pos());
        WorldData.with(server, FindSetData.TYPE, new FindSetData(), () -> {
            FindSetData data = FindSetData.get(server);
            completeSet(helper, first, stand(helper, first, PLINTH), FindKind.COLONY_RELICS);
            FindSetData.Vault vault =
                    data.vault(firstCharter).orElseThrow(() -> failure(helper, "a whole relics set made no vault"));
            expect(helper, !vault.built() && !vault.opened(), "a new vault is %s", vault);
            ServerLevel layers = server.getLevel(vault.pos().dimension());
            if (layers == null || !LayerChain.isCampaign(layers)) {
                throw failure(helper, "the vault is in %s, no campaign level", vault.pos());
            }
            expectInLayerTwo(
                    helper, TestLayers.band(layers, 2), near, vault.pos().pos());
            expect(
                    helper,
                    FindSetsSyncPayload.of(server, first.getUUID()).vault().equals(Optional.of(vault.pos())),
                    "the member is not sent the vault's mark");
            completeSet(helper, second, stand(helper, second, OTHER_PLINTH), FindKind.COLONY_RELICS);
            FindSetData.Vault other = data.vault(secondCharter).orElseThrow();
            expect(
                    helper,
                    !ChunkPos.containing(other.pos().pos())
                            .equals(ChunkPos.containing(vault.pos().pos())),
                    "two charters' vaults share the chunk %s",
                    ChunkPos.containing(vault.pos().pos()));
        });
        helper.succeed();
    }

    /**
     * Making a vault passes the chunks other charters' vaults hold: two charters' vaults rolled with the same seed
     * (so the same first place) land in different chunks, the second rolling again.
     */
    @GameTest
    public void aSecondVaultRolledLikeTheFirstTakesAnotherChunk(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        CharterId first = found(helper, MockPlayers.join(helper, "sets-roll").player());
        CharterId second =
                found(helper, MockPlayers.join(helper, "sets-roll-other").player());
        WorldData.with(server, FindSetData.TYPE, new FindSetData(), () -> {
            FirstColonyVault.make(server, first, RandomSource.create(1878));
            FirstColonyVault.make(server, second, RandomSource.create(1878));
            FindSetData data = FindSetData.get(server);
            ChunkPos one =
                    ChunkPos.containing(data.vault(first).orElseThrow().pos().pos());
            ChunkPos two =
                    ChunkPos.containing(data.vault(second).orElseThrow().pos().pos());
            expect(helper, !one.equals(two), "two vaults rolled alike share the chunk %s", one);
        });
        helper.succeed();
    }

    /**
     * A whole relics set with no vault heals: a record whose vault was lost (its completion could
     * not make one) gets one on the next use of the pit bell; and the record's vault and returns survive a save and a
     * load, built or not.
     */
    @GameTest
    public void aWholeRelicsSetWithNoVaultMakesOneWhenUsedAndTheVaultSurvivesASave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerPlayer director = MockPlayers.join(helper, "sets-heal").player();
        CharterId charter = found(helper, director);
        DynamicOps<Tag> ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        FindSetData whole = new FindSetData();
        PlinthBlockEntity[] bell = {null};
        WorldData.with(server, FindSetData.TYPE, whole, () -> {
            bell[0] = stand(helper, director, PLINTH);
            completeSet(helper, director, bell[0], FindKind.COLONY_RELICS);
        });
        FindSetData.Vault made = whole.vault(charter).orElseThrow();
        ItemStack ore = OreRegistry.stack(OreType.IRONIUM).copyWithCount(2);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        PodComponents.register(pod, charter);
        pod.setAttached(PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(1, ore)));
        WorldData.with(server, FindSetData.TYPE, whole, () -> PodStrongbox.sendHome(pod));
        pod.discard();
        // A save and a load, the vault unbuilt (a restart before its chunk loads): every field comes back.
        FindSetData loaded = FindSetData.CODEC
                .parse(ops, FindSetData.CODEC.encodeStart(ops, whole).getOrThrow())
                .getOrThrow();
        expect(
                helper,
                loaded.vault(charter).equals(Optional.of(made)),
                "the loaded vault is %s, not %s",
                loaded.vault(charter),
                made);
        // The same record with its vault cut out, as a completion that could not make one leaves it.
        CompoundTag cut =
                (CompoundTag) FindSetData.CODEC.encodeStart(ops, whole).getOrThrow();
        cut.getListOrEmpty("charters").forEach(entry -> ((CompoundTag) entry).remove("vault"));
        FindSetData lost = FindSetData.CODEC.parse(ops, cut).getOrThrow();
        expect(helper, lost.vault(charter).isEmpty(), "the cut record still holds a vault");
        WorldData.with(server, FindSetData.TYPE, lost, () -> {
            director.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            int before = count(director, ore);
            useEmpty(helper, director, bell[0]);
            expect(helper, lost.vault(charter).isPresent(), "using the whole pit bell made no vault");
            expect(
                    helper,
                    count(director, ore) - before == 2,
                    "the returns that survived the save handed over %s ore",
                    count(director, ore) - before);
        });
        helper.succeed();
    }

    /**
     * The first colony's vault (#1878), built: a vault recorded beside a loaded chunk is built by the next build tick,
     * its shell sealed first (a water block in it becomes the layer's ground); it opens once, for its own charter,
     * paying the payroll into the account and handing over the strongbox, and another charter's member finds it
     * sealed. A second load of its chunk carves nothing again: what was put in the room stays and the door stays open.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 80)
    public void theVaultIsBuiltSealedAndOpensOnceForItsCharter(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 2);
        LayerChain.Band band = TestLayers.band(level, 2);
        MinecraftServer server = level.getServer();
        ServerPlayer owner = MockPlayers.join(helper, "sets-vault").player();
        ServerPlayer outsider = MockPlayers.join(helper, "sets-vault-outsider").player();
        CharterId charter = found(helper, owner);
        found(helper, outsider);
        BlockPos door = new BlockPos(VAULT_X, band.minY() + band.height() / 2, VAULT_Z);
        BlockPos shell = door.west(3).above();
        boolean[] placed = {false};
        FarChunks.whenBlocksLoaded(
                helper, FarChunks.overBlocks(level, VAULT_X - 4, VAULT_Z - 4, VAULT_X + 4, VAULT_Z + 4), () -> {
                    level.setBlock(shell, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                    FirstColonyVault.place(level, charter, door);
                    expect(
                            helper,
                            !level.getBlockState(door).is(PlinthRegistry.VAULT),
                            "the vault was built before a build tick");
                    placed[0] = true;
                });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    if (!placed[0]
                            || !FindSetData.get(server)
                                    .vault(charter)
                                    .orElseThrow()
                                    .built()) {
                        throw helper.assertionException("the vault is not built yet");
                    }
                })
                .thenExecute(() -> {
                    expect(helper, level.getBlockState(door).is(PlinthRegistry.VAULT), "no vault door at %s", door);
                    expect(
                            helper,
                            level.getBlockState(door.above()).isAir()
                                    && level.getBlockState(door.east(2).above(3))
                                            .isAir(),
                            "the vault's room is not carved");
                    expect(
                            helper,
                            level.getBlockState(shell).getFluidState().isEmpty(),
                            "the shell's water at %s was not sealed: %s",
                            shell,
                            level.getBlockState(shell));
                    long before =
                            Charters.readableFind(server, charter).orElseThrow().account();
                    BlockHitResult click = hit(door);
                    level.getBlockState(door).useWithoutItem(level, outsider, click);
                    expect(
                            helper,
                            !FindSetData.get(server)
                                    .vault(charter)
                                    .orElseThrow()
                                    .opened(),
                            "another charter opened it");
                    level.getBlockState(door).useWithoutItem(level, owner, click);
                    long after =
                            Charters.readableFind(server, charter).orElseThrow().account();
                    expect(helper, after - before == 2250, "the vault paid $%s, not the payroll", after - before);
                    ItemStack strongbox = new ItemStack(PartUnits.unit(ComponentTrack.STRONGBOX));
                    expect(
                            helper,
                            count(owner, strongbox) == 1,
                            "the opener holds %s strongboxes",
                            count(owner, strongbox));
                    expect(helper, level.getBlockState(door).getValue(VaultBlock.OPEN), "the door does not show open");
                    level.getBlockState(door).useWithoutItem(level, owner, click);
                    expect(
                            helper,
                            Charters.readableFind(server, charter).orElseThrow().account() == after
                                    && count(owner, strongbox) == 1,
                            "the vault paid twice");
                    expect(
                            helper,
                            FindSetsSyncPayload.of(server, owner.getUUID())
                                    .vault()
                                    .isEmpty(),
                            "an opened vault stays on the scanner");
                    BlockPos kept = door.east().above();
                    level.setBlock(kept, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    LevelChunk chunk = level.getChunkAt(door); // sync-load: loaded already, the vault was built in it
                    ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(level, chunk, false);
                    expect(
                            helper,
                            level.getBlockState(kept).is(Blocks.COBBLESTONE)
                                    && level.getBlockState(door).getValue(VaultBlock.OPEN),
                            "a second load of the chunk carved the room again");
                })
                .thenSucceed();
    }

    /**
     * A vault in a chunk not loaded is built when the chunk loads: the real chunk-load event (the chunk is not loaded
     * when the vault is placed, so no build tick can find it).
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aVaultInAChunkNotLoadedIsBuiltWhenItLoads(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 2);
        LayerChain.Band band = TestLayers.band(level, 2);
        ServerPlayer owner = MockPlayers.join(helper, "sets-vault-load").player();
        CharterId charter = found(helper, owner);
        BlockPos door = new BlockPos(VAULT_X, band.minY() + band.height() / 2, LOADING_VAULT_Z);
        expect(
                helper,
                level.getChunkSource().getChunkNow(door.getX() >> 4, door.getZ() >> 4) == null,
                "the vault's chunk is loaded before the test loads it");
        FirstColonyVault.place(level, charter, door);
        FarChunks.whenBlocksLoaded(
                helper, FarChunks.overBlocks(level, VAULT_X, LOADING_VAULT_Z, VAULT_X, LOADING_VAULT_Z), () -> {
                    expect(
                            helper,
                            level.getBlockState(door).is(PlinthRegistry.VAULT),
                            "the loaded chunk has no vault door");
                    expect(
                            helper,
                            FindSetData.get(level.getServer())
                                    .vault(charter)
                                    .orElseThrow()
                                    .built(),
                            "not marked built");
                    helper.succeed();
                });
    }

    /**
     * The colony strongbox (#1878): what is in its four slots is not in the hold, so a Tally is not drawn by it (while
     * the same ore in the hold draws one); it weighs as cargo; and when the pod wrecks it goes home to the owner
     * charter, to be taken at the pit bell, not left in the wreck.
     */
    @GameTest
    public void theStrongboxKeepsItsStacksFromATallyWeighsThemAndSendsThemHomeFromAWreck(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerPlayer pilot = MockPlayers.join(helper, "sets-strongbox").player();
        pilot.setGameMode(GameType.SURVIVAL);
        CharterId charter = found(helper, pilot);
        WorldData.with(server, FindSetData.TYPE, new FindSetData(), () -> {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 1, 4))));
            level.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.STRONGBOX, 1, charter));
            expect(helper, PodStrongbox.fitted(pod), "the strongbox is not fitted");
            ItemStack ore = OreRegistry.stack(OreType.IRONIUM).copyWithCount(3);
            pod.setAttached(PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(0, ore)));
            pilot.startRiding(pod);
            expect(helper, !Tally.draws(pod), "a pod whose only ore is in its strongbox draws a Tally");
            pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.IRONIUM));
            expect(helper, Tally.draws(pod), "the control: ore in the hold draws a Tally");
            pod.cargo().takeAll(pod);
            float mass = PodEvents.extraMass(pod);
            expect(
                    helper,
                    Math.abs(mass - OreEncumbrance.massOf(ore)) < 1e-4f,
                    "the strongbox adds %s mass, not its stack's %s",
                    mass,
                    OreEncumbrance.massOf(ore));
            pilot.stopRiding();
            PlinthBlockEntity bell = stand(helper, pilot, PLINTH);
            completeSet(helper, pilot, bell, FindKind.COLONY_RELICS);
            pod.damageHull(pod.maxHull());
            expect(
                    helper,
                    PodStrongbox.readable(pod).orElseThrow().held().isEmpty(),
                    "the wreck's strongbox kept %s",
                    PodStrongbox.readable(pod).orElseThrow().held());
            int before = count(pilot, ore);
            useEmpty(helper, pilot, bell);
            expect(
                    helper,
                    count(pilot, ore) - before == 3,
                    "the pit bell handed over %s ore",
                    count(pilot, ore) - before);
            useEmpty(helper, pilot, bell);
            expect(helper, count(pilot, ore) - before == 3, "the pit bell handed the ore over twice");
            pod.discard();
        });
        helper.succeed();
    }

    /**
     * The fossil sensor (#1878): beside the passive listener it hears {@code sensorRangeBlocks}, not the listener's own
     * range, and the scanner shows what it hears; alone it does nothing. The whole fossil set's plinth hands each
     * member one sensor, and not a second while they carry one.
     */
    @GameTest
    public void theFossilSensorHearsFartherBesideTheListenerAndThePlinthHandsOneToEachMember(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerPlayer director = MockPlayers.join(helper, "sets-sensor").player();
        ServerPlayer crew = MockPlayers.join(helper, "sets-sensor-crew").player();
        CharterId charter = found(helper, director, crew);
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
        PodComponents.register(pod, charter);
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.LISTENER, 1, charter));
        expect(
                helper,
                PodListening.range(pod) == ListeningTuning.DEFAULT.rangeBlocks(),
                "the listener alone hears %s",
                PodListening.range(pod));
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.FOSSIL_SENSOR, 1, charter));
        expect(helper, PodListening.sensed(pod), "a listener and a sensor do not show on the scanner");
        expect(
                helper,
                PodListening.range(pod) == ListeningTuning.DEFAULT.sensorRangeBlocks(),
                "with the sensor it hears %s, not %s",
                PodListening.range(pod),
                ListeningTuning.DEFAULT.sensorRangeBlocks());
        PodEntity alone = TestEntities.create(PodRegistry.PROSPECTOR, level);
        PodComponents.register(alone, charter);
        PodComponents.install(alone, ComponentItems.mint(server, ComponentTrack.FOSSIL_SENSOR, 1, charter));
        expect(
                helper,
                !PodListening.sensed(alone) && PodListening.range(alone) == ListeningTuning.DEFAULT.rangeBlocks(),
                "a sensor alone does something");
        expect(
                helper,
                !Chassis.MOLE.takes(ComponentTrack.FOSSIL_SENSOR),
                "a Mole, with no navigator seat, takes the sensor");
        PlinthBlockEntity bones = stand(helper, director, PLINTH);
        completeSet(helper, director, bones, FindKind.FOSSILS);
        ItemStack sensor = new ItemStack(PartUnits.unit(ComponentTrack.FOSSIL_SENSOR));
        useEmpty(helper, director, bones);
        useEmpty(helper, director, bones);
        useEmpty(helper, crew, bones);
        expect(helper, count(director, sensor) == 1, "the director holds %s sensors", count(director, sensor));
        expect(helper, count(crew, sensor) == 1, "the crew holds %s sensors", count(crew, sensor));
        pod.discard();
        alone.discard();
        helper.succeed();
    }

    /**
     * The sync rides the real events: a player who joins the charter after its sets were whole is
     * sent the perk and the vault's mark (CharterEvents.JOINED), one who logs in is sent them
     * (ServerPlayerEvents.JOIN), and one who leaves is sent nothing (CharterEvents.LEFT).
     */
    @GameTest(maxTicks = 20)
    public void aLateMemberIsSentTheRewardsAndALeaverLosesThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer director = MockPlayers.join(helper, "sets-sync").player();
        MockPlayer late = MockPlayers.join(helper, "sets-sync-late");
        late.announceChannel(FindSetsSyncPayload.TYPE);
        CharterId charter = found(helper, director);
        AtomicReference<Optional<GlobalPos>> vault = new AtomicReference<>(Optional.empty());
        WorldData.with(server, FindSetData.TYPE, new FindSetData(), () -> {
            completeSet(helper, director, stand(helper, director, PLINTH), FindKind.CLAIM_TOOLS);
            completeSet(helper, director, stand(helper, director, OTHER_PLINTH), FindKind.COLONY_RELICS);
            vault.set(FindSetData.get(server).vault(charter).map(FindSetData.Vault::pos));
            expectDone(helper, Charters.apply(server, late.player().getUUID(), charter), "applying");
            expectDone(
                    helper,
                    Charters.approve(server, director.getUUID(), late.player().getUUID()),
                    "approving");
            ServerPlayerEvents.JOIN.invoker().onJoin(late.player());
            expectDone(helper, Charters.leave(server, late.player().getUUID()), "leaving");
        });
        FindSetsSyncPayload whole =
                new FindSetsSyncPayload(EnumSet.of(FindKind.CLAIM_TOOLS, FindKind.COLONY_RELICS), vault.get());
        helper.startSequence()
                .thenWaitUntil(() -> {
                    if (late.payloadsOf(FindSetsSyncPayload.class).size() < 3) {
                        throw helper.assertionException("not every sync has arrived yet");
                    }
                })
                .thenExecute(() -> {
                    List<FindSetsSyncPayload> sent = late.payloadsOf(FindSetsSyncPayload.class);
                    List<FindSetsSyncPayload> last = sent.subList(sent.size() - 3, sent.size());
                    expect(helper, vault.get().isPresent(), "the relics set made no vault");
                    expect(
                            helper,
                            last.equals(List.of(whole, whole, FindSetsSyncPayload.NONE)),
                            "the joiner, login and leaver were sent %s",
                            last);
                })
                .thenSucceed();
    }

    /**
     * The saved ids are permanent (m2-rules #20): every find's and every kind's, as literals. A new find or kind adds a
     * row; a changed id fails here before it loses a saved record.
     */
    @GameTest
    public void everyFindAndKindIdIsPinned(GameTestHelper helper) {
        Map<Find, String> finds = new LinkedHashMap<>();
        finds.put(Find.TRIPOD_LEGS, "tripod_legs");
        finds.put(Find.CRANK_WHEEL, "crank_wheel");
        finds.put(Find.DRILL_ROD, "drill_rod");
        finds.put(Find.STAR_BIT, "star_bit");
        finds.put(Find.CLAIM_LANTERN, "claim_lantern");
        finds.put(Find.CLAIM_STAKE, "claim_stake");
        finds.put(Find.HEADFRAME_LEG, "headframe_leg");
        finds.put(Find.HEADFRAME_BRACE, "headframe_brace");
        finds.put(Find.WINDING_WHEEL, "winding_wheel");
        finds.put(Find.CABLE_DRUM, "cable_drum");
        finds.put(Find.PIT_BELL, "pit_bell");
        finds.put(Find.COLONY_NAMEPLATE, "colony_nameplate");
        finds.put(Find.FOSSIL_SKULL, "fossil_skull");
        finds.put(Find.FOSSIL_NECK, "fossil_neck");
        finds.put(Find.FOSSIL_RIBCAGE, "fossil_ribcage");
        finds.put(Find.FOSSIL_FORELIMB, "fossil_forelimb");
        finds.put(Find.FOSSIL_HIND_LIMB, "fossil_hind_limb");
        finds.put(Find.FOSSIL_TAIL, "fossil_tail");
        Map<FindKind, String> kinds = new LinkedHashMap<>();
        kinds.put(FindKind.CLAIM_TOOLS, "claim_tools");
        kinds.put(FindKind.COLONY_RELICS, "colony_relics");
        kinds.put(FindKind.FOSSILS, "fossils");
        expect(helper, finds.size() == Find.values().length, "%s finds, %s pinned", Find.values().length, finds.size());
        expect(helper, kinds.size() == FindKind.values().length, "a kind is not pinned");
        finds.forEach((find, id) -> expect(helper, find.id().equals(id), "%s's id is %s, not %s", find, find.id(), id));
        kinds.forEach((kind, id) -> expect(helper, kind.id().equals(id), "%s's id is %s, not %s", kind, kind.id(), id));
        helper.succeed();
    }

    /** Each find kind's set is its layer's: the layer the kind names is the one whose zone fills place its block. */
    @GameTest
    public void eachSetIsTheLayerItsFindsComeFrom(GameTestHelper helper) {
        for (FindKind kind : FindKind.values()) {
            expect(
                    helper,
                    kind.layer() == FindBlocks.layerOf(kind),
                    "%s names layer %s, its block is in %s",
                    kind,
                    kind.layer(),
                    FindBlocks.layerOf(kind));
        }
        helper.succeed();
    }

    /**
     * Unreadable find sets refuse a placed find (it stays in the hand) and send no reward, and an unreadable strongbox
     * weighs nothing and keeps its data through a wreck; none of it throws on a use, a sync, a tick or a wreck.
     */
    @GameTest
    public void unreadableSetsAndStrongboxesNeverThrow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerPlayer director = MockPlayers.join(helper, "sets-unreadable").player();
        found(helper, director);
        PlinthBlockEntity plinth = stand(helper, director, PLINTH);
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put(
                "place",
                () -> expect(
                        helper, !offer(helper, director, plinth, Find.STAR_BIT).isEmpty(), "a find was taken"));
        paths.put("use", () -> useEmpty(helper, director, plinth));
        paths.put(
                "sync",
                () -> expect(
                        helper,
                        FindSetsSyncPayload.of(server, director.getUUID()).equals(FindSetsSyncPayload.NONE),
                        "a reward was sent"));
        paths.put("tick", () -> {
            BlockEntityTicker<PlinthBlockEntity> ticker =
                    plinth.getBlockState().getTicker(level, PlinthRegistry.PLINTH_ENTITY);
            if (ticker != null) {
                for (int i = 0; i < 40; i++) {
                    ticker.tick(level, plinth.getBlockPos(), plinth.getBlockState(), plinth);
                }
            }
        });
        UnreadableChecks.assertSavedDataNoThrow(helper, "find sets", server, FindSetData.TYPE, paths);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        UnreadableChecks.makeUnreadable(pod, PodStrongbox.STATE);
        UnreadableChecks.assertNoThrow(
                helper,
                "strongbox",
                Map.of(
                        "mass",
                                () -> expect(
                                        helper, PodEvents.extraMass(pod) == 0f, "an unreadable box weighs something"),
                        "wreck", () -> pod.damageHull(pod.maxHull())));
        expect(
                helper,
                pod.getAttached(PodStrongbox.STATE) instanceof Versioned.Unreadable<PodStrongbox>,
                "an unreadable strongbox is left as it was read");
        pod.discard();
        helper.succeed();
    }
}
