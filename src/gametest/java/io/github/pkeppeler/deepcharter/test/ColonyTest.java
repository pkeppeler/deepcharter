package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.colony.ColonyEvents;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.CrashSiteData;
import io.github.pkeppeler.deepcharter.colony.CrashSitePlan;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.terminal.TerminalActivity;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlockEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.ColonyChunks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #64: the colony is built once at world spawn, its anchors persist, its terminals start offline, the world
 * spawn is the Continuity Office, and the Conduit is in every layer and cannot be broken. The colony is built when the test
 * server starts, so these tests read the world as it is. A test that swaps the world's {@link ColonySite} puts it back in the
 * same tick.
 */
public class ColonyTest {
    private static final int DRILL_MARGIN_TICKS = 1000;
    private static final int DRILL_MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + DRILL_MARGIN_TICKS;
    private static final float EAST = -90f;
    /** The world spawn right after the colony was built. */
    private static final AtomicReference<@Nullable GlobalPos> SPAWN_AT_START = new AtomicReference<>();

    static {
        // Only the first build: tests that fire BUILT again later see the spawn the game test server moved.
        ColonyEvents.BUILT.register((server, colony) ->
                SPAWN_AT_START.compareAndSet(null, server.getRespawnData().globalPos()));
    }

    /** The layout {@code json} decodes to, as {@link ColonyLayout#read} decodes the layout file. */
    private static ColonyLayout layout(JsonObject json) {
        return ColonyLayout.CODEC
                .parse(JsonOps.INSTANCE, json)
                .getOrThrow(message -> new IllegalStateException("the layout does not decode: " + message));
    }

    /** A layout file's JSON with every anchor at the pad's centre and, when {@code facings} is not null, that map. */
    private static JsonObject layoutJson(@Nullable JsonObject facings) {
        JsonObject anchors = new JsonObject();
        for (ColonyAnchor anchor : ColonyAnchor.values()) {
            JsonArray at = new JsonArray();
            at.add(0);
            at.add(0);
            at.add(0);
            anchors.add(anchor.getSerializedName(), at);
        }
        JsonObject layout = new JsonObject();
        layout.add("pieces", new JsonArray());
        layout.add("later", new JsonArray());
        layout.add("anchors", anchors);
        if (facings != null) {
            layout.add("facings", facings);
        }
        return layout;
    }

    /**
     * #1435: a layout file from before the service apron, with no {@code facings}, still reads, and every terminal in
     * it faces south, toward the square, as every terminal did then. A layout that names a facing is read as it says.
     */
    @GameTest
    public void aLayoutWithNoFacingsReadsWithEveryTerminalFacingSouth(GameTestHelper helper) {
        ColonyLayout old = layout(layoutJson(null));
        for (ColonyAnchor anchor : ColonyAnchor.values()) {
            expect(
                    helper,
                    old.facing(anchor) == Direction.SOUTH,
                    "a layout without facings should face %s south, faces %s",
                    anchor.getSerializedName(),
                    old.facing(anchor));
        }
        JsonObject facings = new JsonObject();
        facings.addProperty("ore_processor", "west");
        ColonyLayout named = layout(layoutJson(facings));
        expect(
                helper,
                named.facing(ColonyAnchor.ORE_PROCESSOR) == Direction.WEST
                        && named.facing(ColonyAnchor.FUEL_PUMP) == Direction.SOUTH,
                "a layout facing the processor west should face it west and the pump south, faces %s and %s",
                named.facing(ColonyAnchor.ORE_PROCESSOR),
                named.facing(ColonyAnchor.FUEL_PUMP));
        helper.succeed();
    }

    /** #1435: a layout that faces a terminal up or down is refused: a terminal stands on the ground, facing a side. */
    @GameTest
    public void aLayoutThatFacesATerminalUpIsRefused(GameTestHelper helper) {
        JsonObject facings = new JsonObject();
        facings.addProperty("fuel_pump", "up");
        try {
            ColonyLayout layout = layout(layoutJson(facings));
            throw failure(helper, "a layout facing the pump up should be refused, read %s", layout.facings());
        } catch (IllegalArgumentException | IllegalStateException refused) {
            expect(
                    helper,
                    String.valueOf(refused.getMessage()).contains("fuel_pump"),
                    "the refusal should name the pump, says %s",
                    refused.getMessage());
        }
        helper.succeed();
    }

    @GameTest
    public void theColonyIsBuiltOnceAndASecondStartDoesNotRebuildIt(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel overworld = server.overworld();
        ColonySite.Placed before = placed(helper);
        if (!before.anchors().keySet().containsAll(List.of(ColonyAnchor.values()))) {
            throw failure(helper, "the colony is missing anchors: %s", before.anchors());
        }
        // A colony that was changed after the build must stay as it is: a rebuild would put the Host's plinth back.
        BlockPos plinth = TestColony.anchor(before, ColonyAnchor.STATUE).below();
        BlockState original = overworld.getBlockState(plinth);
        // room-carver: removes the top of the overworld statue's plinth to test a rebuild
        overworld.setBlock(plinth, Blocks.AIR.defaultBlockState(), 2);
        try {
            if (ColonyBuilder.buildIfNeeded(server)) {
                throw failure(helper, "a second start built the colony again");
            }
            if (!overworld.getBlockState(plinth).isAir()) {
                throw failure(helper, "a second start rebuilt the colony: the plinth block is back");
            }
            if (!placed(helper).equals(before)) {
                throw failure(helper, "a second start changed the colony's record");
            }
        } finally {
            overworld.setBlock(plinth, original, 2);
        }
        helper.succeed();
    }

    @GameTest
    public void theAnchorsPersistThroughASaveAndARestart(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ColonySite.Placed before = placed(helper);
        Path dir = tempDir();
        try {
            saveCopy(server, dir);
            try (SavedDataStorage second = storage(server, dir)) {
                ColonySite reloaded = second.computeIfAbsent(ColonySite.TYPE);
                if (!reloaded.placed().equals(Optional.of(before))) {
                    throw failure(
                            helper, "the anchors changed over a save: %s, reloaded %s", before, reloaded.placed());
                }
                // The restart itself: the reloaded record is the world's, and the start finds the colony built.
                WorldData.with(server, ColonySite.TYPE, reloaded, () -> {
                    if (ColonyBuilder.buildIfNeeded(server)) {
                        throw failure(helper, "a start with the reloaded record built the colony again");
                    }
                });
            }
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    /**
     * Vanilla runs saved data through its fixers by {@code DataVersion}, and ours carries a version of its own, so the fixers
     * must find nothing to change (ADR 0007). Keep it green on every Minecraft bump.
     */
    @GameTest
    public void aFileFromAnOlderMinecraftLoadsUnchanged(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        int olderDataVersion = 4000;
        Path dir = tempDir();
        try {
            saveCopy(server, dir);
            Path file = savedFile(dir);
            CompoundTag stamped = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            if (NbtUtils.getDataVersion(stamped) <= olderDataVersion) {
                throw failure(
                        helper,
                        "the test needs a saved DataVersion above %s, got %s",
                        olderDataVersion,
                        NbtUtils.getDataVersion(stamped));
            }
            Tag savedBody = Objects.requireNonNull(stamped.get("data"), "the stamped save has no data tag");
            NbtIo.writeCompressed(NbtUtils.addDataVersion(stamped, olderDataVersion), file);
            try (SavedDataStorage second = storage(server, dir)) {
                ColonySite loaded = second.computeIfAbsent(ColonySite.TYPE);
                Tag reloaded =
                        ColonySite.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
                if (!reloaded.equals(savedBody) || !loaded.placed().equals(Optional.of(placed(helper)))) {
                    throw failure(helper, "the fixer changed the colony: saved %s, loaded %s", savedBody, reloaded);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD)
    public void dataOfAnotherVersionIsKeptAndTheCallbackPathsSkipIt(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ColonySite unreadable = ColonySite.CODEC
                .parse(NbtOps.INSTANCE, UnreadableChecks.futureData())
                .getOrThrow();
        try {
            unreadable.isBuilt();
            throw failure(helper, "an explicit use of unreadable data should throw");
        } catch (IllegalStateException expected) {
            // Explicit API calls throw; tick, join and callback paths do not.
        }

        Map<String, Runnable> paths = new LinkedHashMap<>();
        // A start, the lookups of other features, and a chunk load (the far chunk is made by asking for it).
        paths.put("start", () -> {
            if (ColonyBuilder.buildIfNeeded(server)) {
                throw new IllegalStateException("a colony was built over unreadable data");
            }
        });
        paths.put("lookups", () -> {
            if (Colony.placed(server).isPresent()
                    || Colony.anchor(server, ColonyAnchor.CONDUIT).isPresent()
                    || Colony.respawnPoint(server).isPresent()) {
                throw new IllegalStateException("unreadable data answered a lookup");
            }
        });
        // sync-load: the case is the chunk load itself, asked for while the colony's saved data is unreadable
        paths.put("chunk load", () -> TestLayers.level(server, 1).getChunk(7000 >> 4, 7000 >> 4));
        UnreadableChecks.assertSavedDataNoThrow(helper, "colony", server, ColonySite.TYPE, paths);
        helper.succeed();
    }

    @GameTest
    public void theTerminalsStartOffline(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel overworld = server.overworld();
        ColonySite.Placed placed = placed(helper);
        if (TownPower.get(server).powered()) {
            throw failure(helper, "a new world's town should have no power");
        }
        for (TerminalType type : List.of(
                TerminalTypes.FUEL_PUMP,
                TerminalTypes.ORE_PROCESSOR,
                TerminalTypes.UPGRADE_TERMINAL,
                TerminalTypes.REPAIR_STATION)) {
            ColonyAnchor anchor = ColonyAnchor.forTerminal(type).orElseThrow();
            BlockPos pos = TestColony.anchor(placed, anchor);
            if (!overworld.getBlockState(pos).is(type.block())
                    || !(overworld.getBlockEntity(pos) instanceof TerminalBlockEntity terminal)
                    || terminal.type() != type) {
                throw failure(
                        helper,
                        "%s should stand on its plinth at %s, the block there is %s",
                        type.id(),
                        pos.toShortString(),
                        overworld.getBlockState(pos));
            }
            // A test beside this one that powers a swapped world lights every loaded terminal until the next sync.
            TerminalActivity.sync(overworld, pos);
            if (overworld.getBlockState(pos).getValue(TextureProperties.ACTIVE)) {
                throw failure(helper, "%s should start offline, with no power", type.id());
            }
        }
        // The contract terminal is #72's. Until it registers one, its plinth is bare; after, the colony stands one
        // on it.
        BlockPos contract = TestColony.anchor(placed, ColonyAnchor.CONTRACT_TERMINAL);
        BlockState onPlinth = overworld.getBlockState(contract);
        if (!onPlinth.isAir() && TerminalTypes.of(onPlinth.getBlock()).isEmpty()) {
            throw failure(helper, "the contract plinth at %s holds %s", contract.toShortString(), onPlinth);
        }
        if (overworld.getBlockState(contract.below()).isAir()) {
            throw failure(helper, "the contract terminal has no plinth under %s", contract.toShortString());
        }
        helper.succeed();
    }

    @GameTest
    public void theWorldSpawnIsTheContinuityOffice(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel overworld = server.overworld();
        BlockPos office = TestColony.anchor(placed(helper), ColonyAnchor.CONTINUITY_OFFICE);
        // The game test server moves the world spawn to a random far place before its first test, so the spawn the
        // colony set is the one seen when it was built.
        GlobalPos spawn = SPAWN_AT_START.get();
        if (spawn == null
                || !spawn.dimension().equals(Level.OVERWORLD)
                || !spawn.pos().equals(office)) {
            throw failure(
                    helper,
                    "the world spawn when the colony was built was %s, expected %s in the overworld",
                    spawn,
                    office);
        }
        if (!Colony.respawnPoint(server).equals(Optional.of(GlobalPos.of(Level.OVERWORLD, office)))) {
            throw failure(
                    helper,
                    "Colony.respawnPoint should give the Continuity Office, gave %s",
                    Colony.respawnPoint(server));
        }
        if (server.getGameRules().get(GameRules.RESPAWN_RADIUS) != 0) {
            throw failure(
                    helper,
                    "the respawn radius should be 0 so a new player stands in the office, it is %s",
                    server.getGameRules().get(GameRules.RESPAWN_RADIUS));
        }
        // Mojang deprecated BlockStateBase.isSolid but keeps it as the stand-on-it test
        @SuppressWarnings("deprecation")
        boolean floorSolid = overworld.getBlockState(office.below()).isSolid();
        if (!floorSolid
                || !overworld.getBlockState(office).isAir()
                || !overworld.getBlockState(office.above()).isAir()) {
            throw failure(helper, "a player cannot stand at the world spawn %s", office.toShortString());
        }
        helper.succeed();
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void aSpawnInWaterMakesTheBuildSearchForDryGround(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        // A lake 181 blocks across on the flat ground, far from every other test.
        int lake = 9000;
        int half = 90;
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(level, lake - half, lake - half, lake + half, lake + half),
                () -> aSpawnInWaterMakesTheBuildSearch(helper, level, lake, half));
    }

    private static void aSpawnInWaterMakesTheBuildSearch(GameTestHelper helper, ServerLevel level, int lake, int half) {
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, lake, lake);
        for (int x = lake - half; x <= lake + half; x++) {
            for (int z = lake - half; z <= lake + half; z++) {
                level.setBlock(new BlockPos(x, surface, z), Blocks.WATER.defaultBlockState(), 2);
            }
        }
        BlockPos wet = new BlockPos(lake, 0, lake);
        Optional<BlockPos> found = ColonyBuilder.findDryGround(level, wet);
        if (found.isEmpty()) {
            throw failure(helper, "no dry ground was found beside a lake of %s blocks", 2 * half + 1);
        }
        BlockPos centre = found.get();
        int padHalf = ColonyTuning.DEFAULT.padSize() / 2;
        if (Math.abs(centre.getX() - lake) <= half + padHalf - 1
                && Math.abs(centre.getZ() - lake) <= half + padHalf - 1) {
            throw failure(helper, "the dry ground %s still reaches into the lake", centre.toShortString());
        }
        if (!level.getFluidState(new BlockPos(
                        centre.getX(),
                        level.getHeight(Heightmap.Types.WORLD_SURFACE, centre.getX(), centre.getZ()) - 1,
                        centre.getZ()))
                .isEmpty()) {
            throw failure(helper, "the centre %s of the dry ground is in water", centre.toShortString());
        }
        // On dry ground the spawn itself is the centre.
        BlockPos dry = TestLayers.pos(TestLayers.SURFACE, 9500, 0, 9500);
        if (!ColonyBuilder.findDryGround(level, dry).equals(Optional.of(dry))) {
            throw failure(
                    helper,
                    "a spawn on dry ground should be the centre, got %s",
                    ColonyBuilder.findDryGround(level, dry));
        }
        helper.succeed();
    }

    /** The pad's volume, from its ground up to the height the build clears. */
    private static AABB padBox(ColonySite.Placed colony) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        BlockPos centre = colony.center();
        return new AABB(
                centre.getX() - half,
                centre.getY(),
                centre.getZ() - half,
                centre.getX() + half,
                centre.getY() + ColonyTuning.DEFAULT.clearHeight(),
                centre.getZ() + half);
    }

    /** The colony record as it stands now, with its build marked unfinished, as after a build that stopped half way. */
    private static ColonySite unfinishedCopy(MinecraftServer server) {
        return unfinishedCopy(server, true);
    }

    /** As {@link #unfinishedCopy(MinecraftServer)}, with the edge counted as graded or not. */
    private static ColonySite unfinishedCopy(MinecraftServer server, boolean edgeGraded) {
        CompoundTag unfinished = ((CompoundTag) ColonySite.CODEC
                        .encodeStart(NbtOps.INSTANCE, ColonySite.get(server))
                        .getOrThrow())
                .copy();
        unfinished.getCompound("colony").orElseThrow().putBoolean("finished", false);
        unfinished.getCompound("colony").orElseThrow().putBoolean("edgeGraded", edgeGraded);
        return ColonySite.CODEC.parse(NbtOps.INSTANCE, unfinished).getOrThrow();
    }

    /** Runs {@code body} once, when every chunk of the pad ticks: a rebuild takes the first try's displays away only in chunks that tick. */
    private static void whenThePadTicks(GameTestHelper helper, ColonySite.Placed colony, Runnable body) {
        whenThePadTicks(helper, colony, () -> true, body);
    }

    /** As above, and once {@code also} holds. */
    private static void whenThePadTicks(
            GameTestHelper helper, ColonySite.Placed colony, BooleanSupplier also, Runnable body) {
        MinecraftServer server = helper.getLevel().getServer();
        ColonyChunks.whenTicking(
                helper,
                server.overworld(),
                ColonyChunks.of(colony),
                () -> also.getAsBoolean()
                        && ColonyChunks.displaysOnThePad(server.overworld(), colony) == ColonyChunks.displaysOf(server),
                body);
    }

    /** The chunks of {@link #eastLand}, which reaches past the chunks of the pad. */
    private static List<FarChunks.At> eastLandChunks(ServerLevel level, ColonySite.Placed colony) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        BlockPos centre = colony.center();
        return FarChunks.overBlocks(
                level, centre.getX() + half + 1, centre.getZ() - 20, centre.getX() + half + 32, centre.getZ() + 20);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aBuildThatStoppedHalfWayIsBuiltAgainAtTheSameGround(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel overworld = server.overworld();
        ColonySite.Placed before = placed(helper);
        whenThePadTicks(helper, before, () -> {
            ColonySite interrupted = unfinishedCopy(server);
            int displaysBefore = overworld
                    .getEntitiesOfClass(Display.BlockDisplay.class, padBox(before))
                    .size();
            if (displaysBefore == 0) {
                throw failure(
                        helper,
                        "the colony should stand with block displays on its pad: the Host, the sheave wheels, the conveyor");
            }
            if (interrupted.isBuilt() || interrupted.started().isEmpty()) {
                throw failure(helper, "the interrupted record should be begun and not finished");
            }
            var spawn = server.getRespawnData();
            // The build stopped between the Haul Road's grade and its end: it finishes the road it did not record.
            HaulRoad road = HaulRoad.of(server).orElseThrow();
            HaulRoadData graded = HaulRoadData.TYPE.constructor().get();
            graded.gradedLand();
            WorldData.swap(server)
                    .with(ColonySite.TYPE, interrupted)
                    .with(HaulRoadData.TYPE, graded)
                    .run(() -> {
                        try {
                            if (!ColonyBuilder.buildIfNeeded(server)) {
                                throw failure(helper, "an unfinished colony should be built again");
                            }
                            if (!ColonySite.get(server).placed().equals(Optional.of(before))) {
                                throw failure(
                                        helper,
                                        "the rebuilt colony differs: %s, expected %s",
                                        ColonySite.get(server).placed(),
                                        before);
                            }
                            if (!HaulRoad.of(server).equals(Optional.of(road))) {
                                throw failure(helper, "the finished build recorded the road %s", HaulRoad.of(server));
                            }
                            // Built over itself at the recorded ground: the plinth is where it was, no display
                            // is doubled, and no second pad sits above the first.
                            BlockPos plinth = TestColony.anchor(before, ColonyAnchor.STATUE)
                                    .below();
                            if (!overworld.getBlockState(plinth).is(ColonyKit.BRASS_TRIM)) {
                                throw failure(
                                        helper,
                                        "the statue's plinth is not at %s after the rebuild",
                                        plinth.toShortString());
                            }
                            int displaysAfter = overworld
                                    .getEntitiesOfClass(Display.BlockDisplay.class, padBox(before))
                                    .size();
                            if (displaysAfter != displaysBefore) {
                                throw failure(
                                        helper,
                                        "the rebuild left %s block displays on the pad, there were %s",
                                        displaysAfter,
                                        displaysBefore);
                            }
                            for (BlockPos corner : List.of(
                                    before.center().offset(9, 1, 9),
                                    before.center().offset(-38, 1, -38),
                                    before.center().offset(38, 1, 38))) {
                                if (!overworld.getBlockState(corner).isAir()) {
                                    throw failure(
                                            helper,
                                            "a second pad sits above the first at %s: %s",
                                            corner.toShortString(),
                                            overworld.getBlockState(corner));
                                }
                            }
                        } finally {
                            server.setRespawnData(LevelData.RespawnData.of(
                                    spawn.dimension(), spawn.pos(), spawn.yaw(), spawn.pitch()));
                        }
                    });
        });
    }

    /**
     * #1938: a build that stopped half way under the layout of two pipe stubs finishes with the overhead run. The
     * rebuild clears the pad and places every piece of the current layout, so the old stubs, out of the casing into the
     * ground and out of the ground behind the processor, are gone, and the run leaves the casing and enters the
     * processor.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aBuildThatStoppedHalfWayUnderTheOldPipeStubsFinishesWithTheRun(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel overworld = server.overworld();
        ColonySite.Placed before = placed(helper);
        BlockPos conduit = TestColony.anchor(before, ColonyAnchor.CONDUIT);
        BlockPos processor = TestColony.anchor(before, ColonyAnchor.ORE_PROCESSOR);
        // Main's stubs before #1938: two blocks south of the casing and down into the ground; up out of the ground
        // behind the processor.
        List<BlockPos> stubs = List.of(
                conduit.offset(0, 1, 2),
                conduit.offset(0, 1, 3),
                conduit.offset(0, 0, 3),
                conduit.offset(0, -1, 3),
                processor.offset(0, -1, -1),
                processor.offset(0, 0, -1));
        whenThePadTicks(helper, before, () -> {
            for (BlockPos stub : stubs) {
                overworld.setBlockAndUpdate(stub, ColonyKit.PIPE_BRASS.defaultBlockState());
            }
            var spawn = server.getRespawnData();
            WorldData.with(server, ColonySite.TYPE, unfinishedCopy(server), () -> {
                try {
                    if (!ColonyBuilder.buildIfNeeded(server)) {
                        throw failure(helper, "an unfinished colony should be built again");
                    }
                    for (BlockPos stub : stubs) {
                        if (overworld.getBlockState(stub).is(ColonyKit.PIPE_BRASS)) {
                            throw failure(helper, "an old pipe stub is left at %s", stub.toShortString());
                        }
                    }
                    BlockPos casingEnd = conduit.offset(-1, 1, 2);
                    BlockPos processorEnd = processor.offset(0, 1, -1);
                    if (!overworld.getBlockState(casingEnd).is(ColonyKit.PIPE_BRASS)
                            || !overworld.getBlockState(processorEnd).is(ColonyKit.PIPE_BRASS_JOINT)) {
                        throw failure(
                                helper,
                                "the run does not leave the casing at %s and enter the processor at %s: %s, %s",
                                casingEnd.toShortString(),
                                processorEnd.toShortString(),
                                overworld.getBlockState(casingEnd),
                                overworld.getBlockState(processorEnd));
                    }
                } finally {
                    server.setRespawnData(
                            LevelData.RespawnData.of(spawn.dimension(), spawn.pos(), spawn.yaw(), spawn.pitch()));
                }
            });
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aBuildThatStoppedHalfWayKeepsTheHangarConsoleAndItsDerelict(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel overworld = server.overworld();
        BlockPos console = HangarConsole.find(server).orElseThrow(() -> failure(helper, "the colony has no hangar"));
        whenThePadTicks(helper, placed(helper), () -> rebuildKeepingTheHangar(helper, server, overworld, console));
    }

    private static void rebuildKeepingTheHangar(
            GameTestHelper helper, MinecraftServer server, ServerLevel overworld, BlockPos console) {
        AABB bay = new AABB(console).inflate(40);
        Optional<UUID> derelict = HangarData.get(server).state().derelict();
        int pods = overworld.getEntitiesOfClass(PodEntity.class, bay).size();
        var spawn = server.getRespawnData();
        WorldData.swap(server).with(ColonySite.TYPE, unfinishedCopy(server)).run(() -> {
            try {
                if (!ColonyBuilder.buildIfNeeded(server)) {
                    throw failure(helper, "an unfinished colony should be built again");
                }
                if (!overworld.getBlockState(console).is(HangarTerminal.TYPE.block())
                        || !(overworld.getBlockEntity(console) instanceof TerminalBlockEntity)) {
                    throw failure(
                            helper,
                            "the rebuilt colony has no hangar console at %s: %s",
                            console.toShortString(),
                            overworld.getBlockState(console));
                }
                if (!HangarData.get(server).state().derelict().equals(derelict)
                        || overworld.getEntitiesOfClass(PodEntity.class, bay).size() != pods) {
                    throw failure(helper, "the rebuild placed a second derelict Mole in the hangar");
                }
                MockPlayer mock = MockPlayers.join(helper, "rebuilt-console");
                // The founded charter stays in the shared world: its name is unique, and the other founding
                // tests leave theirs too.
                if (Charters.found(
                                server,
                                mock.player().getUUID(),
                                "Rebuilt Console "
                                        + UUID.randomUUID().toString().substring(0, 8))
                        .isPresent()) {
                    throw failure(helper, "founding a charter should succeed");
                }
                Vec3 beside = Vec3.atCenterOf(console).add(2, -mock.player().getEyeHeight(), 0);
                mock.teleportTo(overworld, beside, 0, 0);
                // Powered only now: the rebuild itself runs with the town as it was, and draws it dark.
                List<Optional<TerminalRefusal>> answers = new ArrayList<>();
                WorldData.with(
                        server,
                        TownPower.TYPE,
                        TownPowers.on(),
                        () -> answers.add(Terminals.open(mock.player(), console)));
                Optional<TerminalRefusal> opened = answers.getFirst();
                if (opened.isPresent()) {
                    throw failure(
                            helper, "a charter member should open the rebuilt console, it was refused: %s", opened);
                }
            } finally {
                server.setRespawnData(
                        LevelData.RespawnData.of(spawn.dimension(), spawn.pos(), spawn.yaw(), spawn.pitch()));
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConduitFillsEveryLayerWhenItsChunkLoads(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        BlockPos centre = TestColony.anchor(placed(helper), ColonyAnchor.CONDUIT);
        int layers = LayerChain.count(server.registryAccess());
        int[] loaded = {0};
        for (int layer = 0; layer <= layers; layer++) {
            ServerLevel level = TestLayers.level(helper, layer);
            // The corners of the casing: they name every chunk that holds a part of it.
            for (BlockPos corner : corners(centre)) {
                FarChunks.awaitEntityTicking(
                        helper, level, corner.atY(TestLayers.band(level, layer).minY() + 8), () -> loaded[0]++);
            }
        }
        helper.succeedWhen(() -> {
            if (loaded[0] < (layers + 1) * 4) {
                throw failure(helper, "waiting for the Conduit's chunks to tick");
            }
            for (int layer = 0; layer <= layers; layer++) {
                ServerLevel level = TestLayers.level(helper, layer);
                int top = layer == LayerChain.SURFACE
                        ? placed(helper).groundY() + ColonyTuning.DEFAULT.conduitStack()
                        : TestLayers.band(level, layer).maxY();
                int radius = ColonyTuning.DEFAULT.conduitRadius();
                for (int x = centre.getX() - radius; x <= centre.getX() + radius; x++) {
                    for (int z = centre.getZ() - radius; z <= centre.getZ() + radius; z++) {
                        for (int y = TestLayers.band(level, layer).minY(); y <= top; y++) {
                            if (!level.getBlockState(new BlockPos(x, y, z)).is(ColonyBlocks.CONDUIT)) {
                                throw failure(helper, "layer %s has no Conduit at (%s, %s, %s)", layer, x, y, z);
                            }
                        }
                    }
                }
                // Same X and Z in every layer, and the casing ends at its top in the overworld (the headframe's collar
                // stands on it).
                if (layer == LayerChain.SURFACE
                        && level.getBlockState(new BlockPos(centre.getX(), top + 1, centre.getZ()))
                                .is(ColonyBlocks.CONDUIT)) {
                    throw failure(helper, "the Conduit rises past its top in the overworld");
                }
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theConduitCannotBeBrokenByHandInAnyLayer(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        BlockPos centre = TestColony.anchor(placed(helper), ColonyAnchor.CONDUIT);
        int layers = LayerChain.count(server.registryAccess());
        MockPlayer mock = MockPlayers.join(helper, "conduit-hands");
        int[] loaded = {0};
        for (int layer = 0; layer <= layers; layer++) {
            ServerLevel level = TestLayers.level(helper, layer);
            FarChunks.awaitEntityTicking(
                    helper, level, centre.atY(TestLayers.band(level, layer).minY() + 8), () -> loaded[0]++);
        }
        helper.succeedWhen(() -> {
            if (loaded[0] < layers + 1) {
                throw failure(helper, "waiting for the Conduit's chunks to tick");
            }
            ServerPlayer player = mock.player();
            // Creative while it waited at the join point inside the colony's foundation, where survival
            // could suffocate.
            player.setGameMode(GameType.SURVIVAL);
            for (int layer = 0; layer <= layers; layer++) {
                ServerLevel level = TestLayers.level(helper, layer);
                player.teleportTo(
                        level,
                        centre.getX() + 0.5,
                        TestLayers.band(level, layer).minY() + 20,
                        centre.getZ() + 4.5,
                        Set.of(),
                        0,
                        0,
                        true);
                int highest = layer == LayerChain.SURFACE
                        ? placed(helper).groundY() + 5
                        : TestLayers.band(level, layer).maxY() - 2;
                for (int y : new int[] {
                    TestLayers.band(level, layer).minY() + 5,
                    TestLayers.band(level, layer).minY() + 8,
                    TestLayers.band(level, layer).minY() + 20,
                    highest
                }) {
                    BlockPos pos = centre.atY(y);
                    if (!level.getBlockState(pos).is(ColonyBlocks.CONDUIT)) {
                        throw failure(helper, "layer %s has no Conduit at %s", layer, pos.toShortString());
                    }
                    if (level.getBlockState(pos).getDestroyProgress(player, level, pos) != 0.0F) {
                        throw failure(helper, "a survival player makes progress on the Conduit in layer %s", layer);
                    }
                    player.gameMode.handleBlockBreakAction(
                            pos,
                            ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                            Direction.UP,
                            TestLayers.band(level, layer).maxY(),
                            0);
                    player.gameMode.handleBlockBreakAction(
                            pos,
                            ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                            Direction.UP,
                            TestLayers.band(level, layer).maxY(),
                            1);
                    if (!level.getBlockState(pos).is(ColonyBlocks.CONDUIT)) {
                        throw failure(
                                helper,
                                "a survival player broke the Conduit in layer %s at %s",
                                layer,
                                pos.toShortString());
                    }
                }
            }
        });
    }

    @GameTest(maxTicks = DRILL_MAX_TICKS)
    public void aPodCannotDrillTheConduitInLayerOne(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        podMeetsTheConduit(helper, 1);
    }

    @GameTest(maxTicks = DRILL_MAX_TICKS)
    public void aPodCannotDrillTheConduitInLayerTwo(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        podMeetsTheConduit(helper, 2);
    }

    /**
     * A pod in a room west of the Conduit, pushing east into it. The pod must reach the casing, never start to drill, and leave
     * every block of it standing.
     */
    private static void podMeetsTheConduit(GameTestHelper helper, int layer) {
        ServerLevel level = TestLayers.level(helper, layer);
        BlockPos centre = TestColony.anchor(placed(helper), ColonyAnchor.CONDUIT);
        int radius = ColonyTuning.DEFAULT.conduitRadius();
        int floor = TestLayers.worldY(layer, 60);
        int roomFrom = centre.getX() - radius - 8;
        int roomTo = centre.getX() - radius - 1;
        // Stone under the room, air over it, and the casing east of it, which the chunk load has set.
        for (int x = roomFrom; x <= roomTo; x++) {
            for (int z = centre.getZ() - 4; z <= centre.getZ() + 4; z++) {
                level.setBlock(new BlockPos(x, floor - 1, z), Blocks.STONE.defaultBlockState(), 2);
            }
        }
        RoomCarver.carve(level, roomFrom, roomTo, floor, floor + 10, centre.getZ() - 4, centre.getZ() + 4, Blocks.AIR);
        Vec3 start = new Vec3(roomFrom + 1.3, floor, centre.getZ() + 0.3);
        MockPlayer pilot = MockPlayers.join(helper, "conduit-drill-" + layer);
        pilot.teleportTo(level, start, EAST, 0f);
        PodEntity[] pod = {null};
        // The pod starts once every chunk it can meet ticks: its own and the ones that hold the casing.
        int[] ticking = {0};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> ticking[0]++);
        for (BlockPos corner : corners(centre)) {
            FarChunks.awaitEntityTicking(helper, level, corner.atY(floor), () -> ticking[0]++);
        }
        TestTicks.each(helper, () -> {
            if (pod[0] == null && ticking[0] == 5) {
                PodEntity created = TestEntities.create(PodRegistry.POD, level);
                created.setPos(start);
                created.setYRot(EAST);
                level.addFreshEntity(created);
                if (!pilot.player().startRiding(created)) {
                    throw failure(helper, "the pilot could not mount the pod");
                }
                pilot.setInput(FORWARD);
                pod[0] = created;
            }
            if (pod[0] == null) {
                return;
            }
            if (pod[0].drilling()) {
                throw failure(
                        helper, "the pod started drilling the Conduit in layer %s at %s", layer, pod[0].position());
            }
            if (pod[0].tickCount < 300) {
                return;
            }
            if (!pod[0].horizontalCollision || pod[0].getX() < centre.getX() - radius - 3) {
                throw failure(
                        helper,
                        "the pod is not pressing against the Conduit, so the test proved nothing: %s",
                        pod[0].position());
            }
            for (int x = centre.getX() - radius; x <= centre.getX() + radius; x++) {
                for (int z = centre.getZ() - radius; z <= centre.getZ() + radius; z++) {
                    for (int y = floor; y <= floor + 10; y++) {
                        if (!level.getBlockState(new BlockPos(x, y, z)).is(ColonyBlocks.CONDUIT)) {
                            throw failure(
                                    helper, "a Conduit block at (%s, %s, %s) in layer %s was bored", x, y, z, layer);
                        }
                    }
                }
            }
            pod[0].discard();
            helper.succeed();
        });
    }

    private static List<BlockPos> corners(BlockPos centre) {
        int radius = ColonyTuning.DEFAULT.conduitRadius();
        return List.of(
                centre.offset(-radius, 0, -radius),
                centre.offset(radius, 0, -radius),
                centre.offset(-radius, 0, radius),
                centre.offset(radius, 0, radius));
    }

    /** A colony saved as version 1, before the edge was graded, loads as it was and counts its edge as graded: an older world's land is left alone. */
    @GameTest
    public void aColonyOfVersionOneLoadsWithItsEdgeCountedAsGraded(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ColonySite.Placed colony = placed(helper);
        for (boolean finished : new boolean[] {true, false}) {
            CompoundTag old = ((CompoundTag) ColonySite.CODEC
                            .encodeStart(NbtOps.INSTANCE, ColonySite.get(server))
                            .getOrThrow())
                    .copy();
            old.putInt("version", 1);
            old.getCompound("colony").orElseThrow().remove("edgeGraded");
            old.getCompound("colony").orElseThrow().putBoolean("finished", finished);
            ColonySite loaded = ColonySite.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow();
            Optional<ColonySite.Placed> read = loaded.started();
            if (read.isEmpty()
                    || !read.get().edgeGraded()
                    || read.get().finished() != finished
                    || !read.get().center().equals(colony.center())
                    || !read.get().anchors().equals(colony.anchors())) {
                throw failure(
                        helper,
                        "a version 1 colony (finished %s) should load as it was with its edge graded, got %s",
                        finished,
                        read);
            }
            CompoundTag saved = (CompoundTag)
                    ColonySite.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
            if (saved.getIntOr("version", 0) != ColonySite.VERSION
                    || !saved.getCompound("colony").orElseThrow().getBooleanOr("edgeGraded", false)) {
                throw failure(
                        helper,
                        "a version 1 colony should be saved as version %s with its edge graded, got %s",
                        ColonySite.VERSION,
                        saved);
            }
        }
        helper.succeed();
    }

    /** The land beside the east edge of the pad that the tests below change: its blocks from the pad's ground down 3 to up 8, to put back. */
    private static Map<BlockPos, BlockState> eastLand(ServerLevel level, ColonySite.Placed colony) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        BlockPos centre = colony.center();
        Map<BlockPos, BlockState> land = new LinkedHashMap<>();
        for (BlockPos at : BlockPos.betweenClosed(centre.offset(half + 1, -3, -20), centre.offset(half + 32, 8, 20))) {
            // sync-load: the caller waited for the strip's chunks with FarChunks.whenBlocksLoaded (eastLandChunks)
            level.getChunk(at.getX() >> 4, at.getZ() >> 4);
            land.put(at.immutable(), level.getBlockState(at));
        }
        return land;
    }

    private static void putBack(ServerLevel level, Map<BlockPos, BlockState> land) {
        land.forEach((at, state) -> level.setBlock(at, state, 2));
    }

    private static boolean sameLand(ServerLevel level, Map<BlockPos, BlockState> land) {
        return land.entrySet().stream()
                .allMatch(entry -> level.getBlockState(entry.getKey()).equals(entry.getValue()));
    }

    /**
     * The edge is graded once. A build that runs again (a restart after a build that stopped half way) leaves the land as it finds it:
     * a hill and a surface block planted on the margin are still there. A colony whose record does not say the edge is graded cuts the
     * hill, which shows the test would notice.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aBuildRunAgainDoesNotGradeTheEdgeAgain(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = placed(helper);
        boolean[] stripLoaded = {false};
        FarChunks.whenBlocksLoaded(helper, eastLandChunks(level, colony), () -> stripLoaded[0] = true);
        whenThePadTicks(helper, colony, () -> stripLoaded[0], () -> {
            int half = ColonyTuning.DEFAULT.padSize() / 2;
            BlockPos centre = colony.center();
            Map<BlockPos, BlockState> original = eastLand(level, colony);
            var spawn = server.getRespawnData();
            try {
                for (int up = 1; up <= 6; up++) {
                    level.setBlock(centre.offset(half + 10, up, 5), Blocks.STONE.defaultBlockState(), 2);
                }
                level.setBlock(centre.offset(half + 14, 0, -5), SurfaceBlocks.OCHRE_REGOLITH.defaultBlockState(), 2);
                level.setBlock(centre.offset(half + 15, 0, -5), SurfaceBlocks.BASALT_OUTCROP.defaultBlockState(), 2);
                Map<BlockPos, BlockState> planted = eastLand(level, colony);
                WorldData.with(server, ColonySite.TYPE, unfinishedCopy(server, true), () -> {
                    if (!ColonyBuilder.buildIfNeeded(server)) {
                        throw failure(helper, "an unfinished colony should be built again");
                    }
                });
                if (!sameLand(level, planted)) {
                    throw failure(helper, "a build run again changed the land of the margin");
                }
                WorldData.with(server, ColonySite.TYPE, unfinishedCopy(server, false), () -> {
                    if (!ColonyBuilder.buildIfNeeded(server)) {
                        throw failure(helper, "an unfinished colony should be built again");
                    }
                });
                if (!level.getBlockState(centre.offset(half + 10, 6, 5)).isAir()) {
                    throw failure(
                            helper,
                            "a colony with an ungraded edge should cut the hill, there is %s",
                            level.getBlockState(centre.offset(half + 10, 6, 5)));
                }
            } finally {
                putBack(level, original);
                server.setRespawnData(
                        LevelData.RespawnData.of(spawn.dimension(), spawn.pos(), spawn.yaw(), spawn.pitch()));
            }
        });
    }

    /**
     * The build itself chooses the crashed lander's place and sets it down (#471), once: a build run again leaves the
     * same wreck in the same place, and one that stopped after the place was saved and before anything was set down
     * finishes there.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aBuildInAYardSetsTheCrashedLanderDownOnceAndAStoppedOneFinishesIt(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = placed(helper);
        CrashSitePlan plan = CrashedLanderTest.plan(helper);
        whenThePadTicks(helper, colony, () -> {
            AbsoluteWrites.restoreOnFinish(helper);
            var spawn = server.getRespawnData();
            WorldData.with(
                    server, CrashSiteData.TYPE, CrashSiteData.TYPE.constructor().get(), () -> {
                        try {
                            rebuildInAYard(helper, server, false);
                            CrashSite site = CrashSite.of(server)
                                    .orElseThrow(
                                            () -> failure(helper, "a build in a yard chose no place for the lander"));
                            expectOneLander(helper, level, plan, site);

                            rebuildInAYard(helper, server, true);
                            if (!CrashSite.of(server).equals(Optional.of(site))) {
                                throw failure(helper, "a build run again moved the lander: %s", CrashSite.of(server));
                            }
                            expectOneLander(helper, level, plan, site);

                            // Across the road from where the first build chose, so only the saved place can put it
                            // there.
                            BlockPos centre = colony.center();
                            CrashSite across = CrashSite.at(
                                    plan,
                                    site.foot()
                                            .atY(site.foot().getY())
                                            .offset(
                                                    0,
                                                    0,
                                                    2
                                                            * (centre.getZ()
                                                                    - site.foot()
                                                                            .getZ())),
                                    site.mirrored() ? 1 : -1);
                            CrashSiteData stopped =
                                    CrashSiteData.TYPE.constructor().get();
                            stopped.choose(across);
                            WorldData.replace(server, CrashSiteData.TYPE, stopped);
                            rebuildInAYard(helper, server, true);
                            expectOneLander(helper, level, plan, across);
                        } finally {
                            server.setRespawnData(LevelData.RespawnData.of(
                                    spawn.dimension(), spawn.pos(), spawn.yaw(), spawn.pitch()));
                        }
                    });
        });
    }

    private static void rebuildInAYard(GameTestHelper helper, MinecraftServer server, boolean edgeGraded) {
        WorldData.with(
                server,
                ColonySite.TYPE,
                unfinishedCopy(server, edgeGraded),
                () -> SalvageLots.inAYard(() -> {
                    if (!ColonyBuilder.buildIfNeeded(server)) {
                        throw failure(helper, "an unfinished colony should be built again");
                    }
                }));
    }

    /** Every block of the wreck where {@code site} puts it, and no other block of one over its ground. */
    private static void expectOneLander(GameTestHelper helper, ServerLevel level, CrashSitePlan plan, CrashSite site) {
        Map<BlockPos, BlockState> wanted = CrashedLanderTest.blocks(helper, plan, site);
        wanted.forEach((pos, state) -> {
            if (!level.getBlockState(pos).equals(state)) {
                throw failure(helper, "at %s there is %s, not %s", pos, level.getBlockState(pos), state);
            }
        });
        int y = site.foot().getY();
        for (BoundingBox area : site.areas()) {
            for (BlockPos pos :
                    BlockPos.betweenClosed(area.minX(), y - 4, area.minZ(), area.maxX(), y + 32, area.maxZ())) {
                if (CrashedLanderTest.ofTheWreck(level.getBlockState(pos)) && !wanted.containsKey(pos)) {
                    throw failure(helper, "a second wreck's block stands at %s", pos);
                }
            }
        }
    }

    /**
     * A pond and a lava pool in a rise of stone on the margin, grading the rise cuts air beside them. No fluid is left bordering
     * the air the build made, so nothing flows into the cut: the fluid is sealed with rock where it would, and the columns that hold it
     * are left as they are.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aPondAndALavaPoolOnTheMarginAreSealedWhereTheGradeCutsBesideThem(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = placed(helper);
        boolean[] stripLoaded = {false};
        FarChunks.whenBlocksLoaded(helper, eastLandChunks(level, colony), () -> stripLoaded[0] = true);
        whenThePadTicks(helper, colony, () -> stripLoaded[0], () -> {
            int half = ColonyTuning.DEFAULT.padSize() / 2;
            BlockPos centre = colony.center();
            Map<BlockPos, BlockState> original = eastLand(level, colony);
            var spawn = server.getRespawnData();
            try {
                BlockPos corner = centre.offset(half + 8, 0, -6);
                for (BlockPos at : BlockPos.betweenClosed(corner.offset(0, 1, 0), corner.offset(12, 5, 12))) {
                    level.setBlock(at, Blocks.STONE.defaultBlockState(), 2);
                }
                for (BlockPos at : BlockPos.betweenClosed(corner.offset(4, 1, 1), corner.offset(8, 3, 5))) {
                    level.setBlock(at, Blocks.WATER.defaultBlockState(), 2);
                }
                for (BlockPos at : BlockPos.betweenClosed(corner.offset(4, 4, 1), corner.offset(8, 5, 5))) {
                    level.setBlock(
                            at,
                            Blocks.AIR.defaultBlockState(),
                            2); // room-carver: surface stone the test placed itself, not layer rock
                }
                for (BlockPos at : BlockPos.betweenClosed(corner.offset(4, 3, 7), corner.offset(8, 5, 11))) {
                    level.setBlock(
                            at,
                            Blocks.AIR.defaultBlockState(),
                            2); // room-carver: surface stone the test placed itself, not layer rock
                }
                for (BlockPos at : BlockPos.betweenClosed(corner.offset(4, 1, 7), corner.offset(8, 2, 11))) {
                    level.setBlock(at, Blocks.LAVA.defaultBlockState(), 2);
                }
                Map<BlockPos, BlockState> planted = eastLand(level, colony);
                WorldData.with(server, ColonySite.TYPE, unfinishedCopy(server, false), () -> {
                    if (!ColonyBuilder.buildIfNeeded(server)) {
                        throw failure(helper, "an unfinished colony should be built again");
                    }
                });
                List<String> problems = new ArrayList<>();
                int water = 0;
                int lava = 0;
                for (BlockPos at : planted.keySet()) {
                    BlockState now = level.getBlockState(at);
                    if (now.getFluidState().isEmpty()) {
                        continue;
                    }
                    if (now.getFluidState().is(FluidTags.WATER)) {
                        water++;
                    } else {
                        lava++;
                    }
                    for (Direction side : Direction.values()) {
                        BlockPos next = at.relative(side);
                        // Air the build made: a block of the land as it was that is air now.
                        if (planted.containsKey(next)
                                && !planted.get(next).isAir()
                                && planted.get(next).getFluidState().isEmpty()
                                && level.getBlockState(next).isAir()) {
                            problems.add(now.getBlock() + " at " + at.toShortString()
                                    + " borders air that the build made at " + next.toShortString());
                        }
                    }
                }
                if (water == 0 || lava == 0) {
                    problems.add("the pond and the lava pool should stay: " + water + " water, " + lava + " lava");
                }
                if (!planted.keySet().stream()
                        .anyMatch(at -> Objects.requireNonNull(planted.get(at), "planted.get(at) is absent")
                                                .isAir()
                                        == false
                                && level.getBlockState(at).isAir())) {
                    problems.add("the grade should cut some of the rise, so the test has air to border");
                }
                if (!problems.isEmpty()) {
                    throw failure(
                            helper,
                            "%s problem(s):\n  %s",
                            problems.size(),
                            String.join("\n  ", problems.subList(0, Math.min(5, problems.size()))));
                }
            } finally {
                putBack(level, original);
                server.setRespawnData(
                        LevelData.RespawnData.of(spawn.dimension(), spawn.pos(), spawn.yaw(), spawn.pitch()));
            }
        });
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ColonySite.Placed placed(GameTestHelper helper) {
        return Colony.placed(server(helper))
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
    }

    /** Writes the world's colony record to a file of its own under {@code dir}. */
    private static void saveCopy(MinecraftServer server, Path dir) {
        ColonySite world = ColonySite.get(server);
        world.setDirty();
        try (SavedDataStorage first = storage(server, dir)) {
            first.set(ColonySite.TYPE, world);
            first.saveAndJoin();
        }
    }

    private static SavedDataStorage storage(MinecraftServer server, Path dir) {
        return new SavedDataStorage(dir, server.getFixerUpper(), server.registryAccess());
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("colony-saved-data");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path savedFile(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(path -> path.toString().endsWith(".dat"))
                    .findFirst()
                    .orElseThrow();
        }
    }

    private static void deleteTree(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
