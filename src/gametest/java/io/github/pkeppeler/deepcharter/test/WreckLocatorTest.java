package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.layer.TestSiteChunks;
import io.github.pkeppeler.deepcharter.layer.UnvisitedWrecks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.test.mixin.ChunkHolderAccess;
import io.github.pkeppeler.deepcharter.test.mixin.ChunkMapAccess;
import io.github.pkeppeler.deepcharter.test.mixin.ServerChunkCacheAccess;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.ShrineData;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import io.github.pkeppeler.deepcharter.wreck.WreckHold;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for the wreck locator (#1676), in layer 1. Each test has its own X, at least 700 blocks from the
 * next, so no test's wrecks are in another's reach (tier 2 reaches 256). The locating Mole stands at ({@code x}, {@link
 * #FEET}, {@link #Z}); the wrecks lie at offsets from it. Wrecks are Moles at hull 0, which become wrecks as they enter
 * the world.
 */
public class WreckLocatorTest {
    private static final AtomicInteger OWNERS = new AtomicInteger();
    private static final int Z = -5200;
    private static final int FEET = TestLayers.worldY(1, 40);
    /** Ticks the locator gets to take its first reading through its own tick. */
    private static final int READ_TICKS = 60;

    /** Rows the generator's noise may put the shrine's floor from where the features leave it. */
    private static final int SHRINE_ESTIMATE_SLACK = 8;

    private static MockPlayer owner(GameTestHelper helper) {
        MockPlayer owner = MockPlayers.join(helper, "Locator owner " + OWNERS.incrementAndGet());
        owner.player().setGameMode(GameType.SURVIVAL);
        return owner;
    }

    private static CharterId charterOf(GameTestHelper helper, MockPlayer player) {
        return Charters.charterOfOrThrow(
                        helper.getLevel().getServer(), player.player().getUUID())
                .orElseThrow()
                .id();
    }

    /**
     * A Mole at the site's middle with a locator of {@code tier} (0 for none), registered to {@code owner}'s charter.
     */
    private static PodEntity locating(GameTestHelper helper, ServerLevel level, int x, int tier, MockPlayer owner) {
        return locatingAt(helper, level, new BlockPos(x, FEET, Z), tier, owner);
    }

    /** As {@link #locating}, at {@code at}. */
    private static PodEntity locatingAt(
            GameTestHelper helper, ServerLevel level, BlockPos at, int tier, MockPlayer owner) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(Vec3.atBottomCenterOf(at));
        pod.setNoGravity(true);
        level.addFreshEntity(pod);
        // A pod is owned by its first part's charter: a scanner for the pod with no locator.
        ScannerPods.fit(
                helper.getLevel().getServer(),
                owner.player(),
                pod,
                tier == 0 ? ComponentTrack.SCANNER : ComponentTrack.LOCATOR,
                Math.max(1, tier));
        return pod;
    }

    /** A wrecked Mole at the offset from the site's middle, registered to {@code owner} (null for nobody's). */
    private static PodEntity wreck(ServerLevel level, int x, BlockPos offset, @Nullable CharterId owner) {
        return wreckAt(level, new BlockPos(x, FEET, Z).offset(offset), owner);
    }

    /** As {@link #wreck}, at {@code at}. */
    private static PodEntity wreckAt(ServerLevel level, BlockPos at, @Nullable CharterId owner) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(Vec3.atBottomCenterOf(at));
        pod.setNoGravity(true);
        if (owner != null) {
            PodComponents.register(pod, owner);
        }
        pod.setHull(0f);
        level.addFreshEntity(pod);
        return pod;
    }

    /**
     * Loads the columns of the site and of every offset, then runs {@code body} with the level and a list to put pods
     * in, discards those pods and succeeds.
     */
    private static void site(
            GameTestHelper helper, int x, List<BlockPos> offsets, BiConsumer<ServerLevel, List<Entity>> body) {
        ServerLevel level = TestLayers.level(helper, 1);
        List<BlockPos> columns = new ArrayList<>();
        columns.add(new BlockPos(x, FEET, Z));
        offsets.forEach(offset -> columns.add(new BlockPos(x, FEET, Z).offset(offset)));
        FarChunks.awaitAllEntityTicking(helper, level, columns, () -> {
            List<Entity> made = new ArrayList<>();
            try {
                body.accept(level, made);
            } finally {
                made.forEach(Entity::discard);
            }
            helper.succeed();
        });
    }

    /** Blocks each step of {@link #clearOfWreckSites} moves the pod along x. */
    private static final int CLEAR_STEP = 64;

    /** Blocks past the locator's reach that {@link #clearOfWreckSites} keeps a site, for the pod's own offsets. */
    private static final int CLEAR_MARGIN = 8;

    /** Steps either way {@link #clearOfWreckSites} tries, all inside this class's claim. */
    private static final int CLEAR_STEPS = 6;

    /**
     * An x near {@code wanted} where a tier 2 locator at {@link #FEET} reaches no wreck site's Prospector. Every
     * spacing cell of Prospector's Run, in the same level 200-odd blocks below, holds one, drawn and sighted with the
     * column the test loads, and where each lands follows the world seed and the site's size (#1678 moved them).
     */
    private static int clearOfWreckSites(GameTestHelper helper, int wanted) {
        ServerLevel level = TestLayers.level(helper, StructureKind.WRECK.layer());
        LayerChain.Band band = TestLayers.band(level, StructureKind.WRECK.layer());
        BlockPos conduit = Colony.anchor(level.getServer(), ColonyAnchor.CONDUIT)
                .orElseThrow(() -> failure(helper, "the colony was not built"));
        int spacing = LayerTuning.DEFAULT.structureSpacing();
        int reach = WreckTuning.DEFAULT.locatorRanges().getLast() + CLEAR_MARGIN;
        for (int step = 0; step <= 2 * CLEAR_STEPS; step++) {
            int x = wanted + (step % 2 == 0 ? 1 : -1) * ((step + 1) / 2) * CLEAR_STEP;
            BlockPos pod = new BlockPos(x, FEET, Z);
            boolean clear = true;
            for (int cellX = Math.floorDiv(x - reach, spacing); cellX <= Math.floorDiv(x + reach, spacing); cellX++) {
                for (int cellZ = Math.floorDiv(Z - reach, spacing);
                        cellZ <= Math.floorDiv(Z + reach, spacing);
                        cellZ++) {
                    BlockPos origin = StructureSite.in(
                                    level.getSeed(),
                                    StructureKind.WRECK,
                                    band.minY(),
                                    band.height(),
                                    cellX,
                                    cellZ,
                                    conduit)
                            .origin();
                    clear &= origin.distSqr(pod) > (double) reach * reach;
                }
            }
            if (clear) {
                return x;
            }
        }
        throw failure(
                helper, "no x within %d blocks of %d is clear of every wreck site", CLEAR_STEPS * CLEAR_STEP, wanted);
    }

    private static void expectFound(GameTestHelper helper, WreckLocator.Reading reading, BlockPos offset) {
        if (!reading.found()
                || reading.dx() != offset.getX()
                || reading.dy() != offset.getY()
                || reading.dz() != offset.getZ()) {
            throw failure(helper, "the locator should point to the wreck at %s, it reads %s", offset, reading);
        }
    }

    /**
     * #2565, #2573: a wreck within the console's reach is at home, whoever owns it, loaded or only noted. The lost one
     * is read instead, up to the last block of the reach, and a parked one towed past it is a wreck like any other.
     */
    @GameTest(maxTicks = FoundingMoleHangarTest.MAX_TICKS)
    public void aWreckAtHomeIsPassedOverForTheLostOne(GameTestHelper helper) {
        MockPlayer owner = owner(helper);
        MockPlayer crew = owner(helper);
        ServerLevel town = helper.getLevel().getServer().overworld();
        BlockPos console =
                Hangar.consolePos(town.getServer()).orElseThrow(() -> failure(helper, "the colony has a console"));
        // Blocks east of the console: the reach is 24, so 23 is the last block at home.
        BlockPos lostAt = console.east(30);
        boolean[] streetTicks = {false};
        FarChunks.awaitEntityTicking(helper, town, lostAt, () -> streetTicks[0] = true);
        FoundingMoleHangarTest.inTheHangar(helper, () -> streetTicks[0], before -> {
            MinecraftServer server = helper.getLevel().getServer();
            List<Entity> made = new ArrayList<>();
            try {
                List<PodEntity> seekers = new ArrayList<>();
                for (MockPlayer pilot : List.of(owner, crew)) {
                    for (int tier = 1; tier <= 2; tier++) {
                        PodEntity seeker =
                                locatingAt(helper, town, console.east(22).above(3), tier, pilot);
                        made.add(seeker);
                        seekers.add(seeker);
                    }
                }
                // Both parked ones are nearer to every seeker than the lost one.
                PodEntity parked = wreckAt(town, console.east(23), charterOf(helper, owner));
                made.add(parked);
                PodEntity unowned = wreckAt(town, console.east(21), null);
                made.add(unowned);
                PodEntity lost = wreckAt(town, lostAt, null);
                made.add(lost);

                expectEachFinds(helper, town, seekers, lostAt);
                for (PodEntity wreck : List.of(parked, unowned, lost)) {
                    wreck.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                }
                expectEachFinds(helper, town, seekers, lostAt);
                // With no readable record nothing is home. The unowned one wins its tie with the other by its lower X.
                WorldData.with(
                        server,
                        HangarData.TYPE,
                        unreadableHangar(),
                        () -> expectEachFinds(helper, town, seekers.subList(0, 1), console.east(21)));

                WreckSightings.forget(server, parked.getUUID());
                PodEntity towedOut = wreckAt(town, console.east(24), charterOf(helper, owner));
                made.add(towedOut);
                List<PodEntity> owners = seekers.subList(0, 2);
                expectEachFinds(helper, town, owners, towedOut.blockPosition());
                towedOut.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                expectEachFinds(helper, town, owners, console.east(24));
            } finally {
                // An unloaded pod leaves a sighting that a discard does not take off the map.
                made.forEach(entity -> WreckSightings.forget(server, entity.getUUID()));
                made.forEach(Entity::discard);
            }
            helper.succeed();
        });
    }

    private static void expectEachFinds(
            GameTestHelper helper, ServerLevel level, List<PodEntity> seekers, BlockPos wreck) {
        for (PodEntity seeker : seekers) {
            expectFound(helper, WreckLocator.locate(level, seeker), wreck.subtract(seeker.blockPosition()));
        }
    }

    private static HangarData unreadableHangar() {
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.putInt("version", Integer.MAX_VALUE);
        return HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    /** #2573: an unowned wreck on another crew's cable is theirs to bring in; a pilot's own wreck stays shown. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void anUnownedWreckOnAnotherCrewsCableIsPassedOver(GameTestHelper helper) {
        int x = -1450;
        BlockPos towed = new BlockPos(3, 0, 0);
        BlockPos farther = new BlockPos(0, -8, 20);
        MockPlayer owner = owner(helper);
        MockPlayer crew = owner(helper);
        site(helper, x, List.of(towed, farther), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            PodEntity mate = locating(helper, level, x + 4, 1, owner);
            PodEntity stranger = locating(helper, level, x - 4, 1, crew);
            made.addAll(List.of(pod, mate, stranger));
            PodEntity unowned = wreck(level, x, towed, null);
            made.add(unowned);
            made.add(wreck(level, x, farther, charterOf(helper, owner)));
            PodTowing.attach(mate, unowned);
            expectFound(helper, WreckLocator.locate(level, pod), towed);
            PodTowing.detach(unowned);
            PodTowing.attach(stranger, unowned);
            expectFound(helper, WreckLocator.locate(level, pod), farther);
            PodTowing.detach(unowned);
            unowned.discard();
            PodEntity own = wreck(level, x, towed, charterOf(helper, owner));
            made.add(own);
            PodTowing.attach(stranger, own);
            expectFound(helper, WreckLocator.locate(level, pod), towed);
            PodTowing.detach(own);
            own.discard();
            PodEntity kept = wreck(level, x, towed, null);
            made.add(kept);
            PodTowing.attach(stranger, kept);
            expectFound(helper, WreckLocator.locate(level, pod), farther);
            // A tower that dies keeps the cable and brings nothing in.
            stranger.setHull(0f);
            expectFound(helper, WreckLocator.locate(level, pod), towed);
        });
    }

    // ---- what it reads: bearing and depth ----

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + READ_TICKS + 40)
    public void aWreckAtAKnownOffsetReadsItsBearingAndDepthThroughThePodsTick(GameTestHelper helper) {
        int x = 0;
        // 30 east, 40 north, 12 below: 50 m away across, bearing 37 degrees (NE), 12 m down.
        BlockPos offset = new BlockPos(30, -12, -40);
        MockPlayer owner = owner(helper);
        ServerLevel level = TestLayers.level(helper, 1);
        PodEntity[] pods = new PodEntity[2];
        FarChunks.awaitAllEntityTicking(
                helper, level, List.of(new BlockPos(x, FEET, Z), new BlockPos(x, FEET, Z).offset(offset)), () -> {
                    pods[0] = locating(helper, level, x, 1, owner);
                    pods[1] = wreck(level, x, offset, charterOf(helper, owner));
                });
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (pods[0] == null || ++ticks[0] < READ_TICKS) {
                return;
            }
            if (ticks[0] == READ_TICKS) {
                try {
                    if (!Wrecks.isWreck(pods[1])) {
                        throw failure(helper, "a Mole that enters the world at hull 0 is a wreck");
                    }
                    WreckLocator.Reading reading = WreckLocator.reading(pods[0])
                            .orElseThrow(() -> failure(helper, "a pod with a locator has a reading"));
                    expectFound(helper, reading, offset);
                    if (reading.metresAcross() != 50) {
                        throw failure(helper, "the wreck is 50 m away across, the locator reads %s", reading);
                    }
                    if (bearing(reading) != 37
                            || !WreckLocator.Reading.compassPoint(reading.dx(), reading.dz())
                                    .equals("NE")) {
                        throw failure(
                                helper,
                                "the wreck bears 37 degrees, NE, the locator reads %s degrees, %s",
                                bearing(reading),
                                WreckLocator.Reading.compassPoint(reading.dx(), reading.dz()));
                    }
                    if (reading.metresDown() != 12) {
                        throw failure(helper, "the wreck is 12 m down, the locator reads %s", reading.metresDown());
                    }
                } finally {
                    pods[0].discard();
                    pods[1].discard();
                }
                helper.succeed();
            }
        });
    }

    @GameTest
    public void theBearingRunsClockwiseFromNorth(GameTestHelper helper) {
        record Case(int dx, int dz, int degrees, String point) {}
        List<Case> cases = List.of(
                new Case(0, -10, 0, "N"),
                new Case(10, 0, 90, "E"),
                new Case(0, 10, 180, "S"),
                new Case(-10, 0, 270, "W"),
                new Case(-10, -10, 315, "NW"),
                new Case(10, 10, 135, "SE"));
        for (Case c : cases) {
            WreckLocator.Reading reading = new WreckLocator.Reading(
                    true, c.dx(), 3, c.dz(), false, WreckLocator.Whose.NOBODY, Optional.empty(), Optional.empty());
            if (bearing(reading) != c.degrees()
                    || !WreckLocator.Reading.compassPoint(reading.dx(), reading.dz())
                            .equals(c.point())) {
                throw failure(
                        helper,
                        "a wreck %s east and %s south bears %s (%s), the reading says %s (%s)",
                        c.dx(),
                        c.dz(),
                        c.degrees(),
                        c.point(),
                        bearing(reading),
                        WreckLocator.Reading.compassPoint(reading.dx(), reading.dz()));
            }
            if (reading.metresUp() != 3 || reading.metresDown() != 0) {
                throw failure(helper, "a wreck 3 blocks up reads 3 m up and 0 down: %s", reading);
            }
        }
        helper.succeed();
    }

    // ---- tier 1 against tier 2: reach and ownership ----

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void tierOneFindsOwnAndUnownedWrecksAndTierTwoFindsAny(GameTestHelper helper) {
        int x = 800;
        BlockPos foreignNear = new BlockPos(10, 0, 0);
        BlockPos ownFar = new BlockPos(-40, -5, 20);
        MockPlayer owner = owner(helper);
        MockPlayer stranger = owner(helper);
        site(helper, x, List.of(foreignNear, ownFar), (level, made) -> {
            PodEntity strangers = locating(helper, level, x + 3, 1, stranger);
            made.add(strangers);
            PodEntity tierOne = locating(helper, level, x, 1, owner);
            made.add(tierOne);
            made.add(wreck(level, x, foreignNear, charterOf(helper, stranger)));
            made.add(wreck(level, x, ownFar, charterOf(helper, owner)));
            expectWhose(helper, level, tierOne, ownFar, WreckLocator.Whose.OWN);
            PodEntity nobodys = wreck(level, x, new BlockPos(0, 0, 25), null);
            made.add(nobodys);
            expectWhose(helper, level, tierOne, new BlockPos(0, 0, 25), WreckLocator.Whose.NOBODY);
            if (WreckLocator.locate(level, tierOne).hold().isPresent()) {
                throw failure(helper, "a tier 1 locator reads no hold");
            }
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), tierOne, ComponentTrack.LOCATOR, 2);
            expectWhose(helper, level, tierOne, foreignNear, WreckLocator.Whose.OTHER);
        });
    }

    private static void expectWhose(
            GameTestHelper helper, ServerLevel level, PodEntity pod, BlockPos offset, WreckLocator.Whose whose) {
        WreckLocator.Reading reading = WreckLocator.locate(level, pod);
        expectFound(helper, reading, offset);
        if (reading.whose() != whose) {
            throw failure(helper, "the wreck at %s is %s, the locator reads %s", offset, whose, reading.whose());
        }
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void tierTwoReadsTheHoldOfAWreckAndKeepsItWhenTheChunkUnloads(GameTestHelper helper) {
        int x = 400;
        BlockPos offset = new BlockPos(20, 0, 0);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(offset), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 2, owner);
            made.add(pod);
            PodEntity lost = wreck(level, x, offset, charterOf(helper, owner));
            made.add(lost);
            expectHold(helper, level, pod, new WreckHold(true, List.of(), 0));
            for (OreType ore : List.of(OreType.IRONIUM, OreType.IRONIUM, OreType.GOLDIUM, OreType.BRONZIUM)) {
                lost.cargo().tryAdd(lost, HoldReason.MINED, OreRegistry.stack(ore));
            }
            // Goldium is worth the most, then the two Ironium; Bronzium is the one more.
            WreckHold full = new WreckHold(true, List.of(kind(OreType.GOLDIUM, 1), kind(OreType.IRONIUM, 2)), 1);
            expectHold(helper, level, pod, full);
            if (!WreckLocator.locate(level, pod).chassis().equals(Optional.of("mole"))) {
                throw failure(helper, "the wreck is a Mole, it reads %s", WreckLocator.locate(level, pod));
            }
            // What the hopper and the rack keep is salvaged too: 5 stone and 3 bricks outnumber the Ironium.
            PodLining.modify(lost, state -> LiningStocks.state(5, 3, 0, false, false));
            WreckHold lined = new WreckHold(true, List.of(kind(OreType.GOLDIUM, 1), kind(OreType.IRONIUM, 2)), 3);
            expectHold(helper, level, pod, lined);
            lost.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            expectHold(helper, level, pod, lined);
        });
    }

    private static WreckHold.Kind kind(OreType ore, int count) {
        return new WreckHold.Kind(
                BuiltInRegistries.ITEM.getKey(OreRegistry.stack(ore).getItem()), count);
    }

    private static void expectHold(GameTestHelper helper, ServerLevel level, PodEntity pod, WreckHold hold) {
        Optional<WreckHold> read = WreckLocator.locate(level, pod).hold();
        if (!read.equals(Optional.of(hold))) {
            throw failure(helper, "the hold reads %s, not %s", read, hold);
        }
    }

    /**
     * A wreck site nobody has been to is found from the world's seed without generating it; once its chunk is drawn
     * only the pod the server has counts, so one that is gone is not found where it was. PROSPECTOR-0002 is never
     * found. Logs what a reading costs.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS * 2 + 40)
    public void aWreckSiteNobodyHasVisitedIsFoundAndForgottenOnceItsWreckIsGone(GameTestHelper helper) {
        int layer = StructureKind.WRECK.layer();
        ServerLevel level = TestLayers.level(helper, layer);
        LayerChain.Band band = TestLayers.band(level, layer);
        BlockPos conduit = Colony.anchor(level.getServer(), ColonyAnchor.CONDUIT)
                .orElseThrow(() -> failure(helper, "the colony was not built"));
        // A cell no other test goes to.
        BlockPos origin = StructureSite.in(
                        level.getSeed(), StructureKind.WRECK, band.minY(), band.height(), 120, -120, conduit)
                .origin();
        ChunkPos chunk = ChunkPos.containing(origin);
        MockPlayer owner = owner(helper);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(origin.getX() - 100 + 0.5, origin.getY(), origin.getZ() + 0.5);
        ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod, ComponentTrack.LOCATOR, 1);
        boolean[] drawing = {false};
        boolean[] drawn = {false};
        // Started when the chunk is asked for, so what other tests of the batch do before then is not counted.
        FarChunks.Deadline[] deadline = new FarChunks.Deadline[1];
        TestTicks.each(helper, () -> {
            if (drawing[0]) {
                return;
            }
            WreckLocator.Reading reading = WreckLocator.locate(level, pod);
            if (!reading.found()) {
                return;
            }
            drawing[0] = true;
            expectFound(helper, reading, new BlockPos(100, 0, 0));
            if (reading.whose() != WreckLocator.Whose.NOBODY
                    || !reading.chassis().equals(Optional.of("prospector"))
                    || level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null) {
                throw failure(helper, "the site is nobody's and its chunk is left ungenerated, it reads %s", reading);
            }
            long start = System.nanoTime();
            for (int i = 0; i < 1000; i++) {
                WreckLocator.locate(level, pod);
            }
            DeepCharter.LOGGER.info("A locator reading takes {} us", (System.nanoTime() - start) / 1_000_000.0);
            StructureSite famous = LayerStructures.prospector(level)
                    .orElseThrow(() -> failure(helper, "there is a PROSPECTOR-0002 site"));
            if (UnvisitedWrecks.prospectors(level, famous.origin(), 256).contains(famous.origin())) {
                throw failure(helper, "PROSPECTOR-0002 is left to the Notes");
            }
            FarChunks.force(helper, level, chunk.x(), chunk.z());
            deadline[0] = FarChunks.deadline();
        });
        TestTicks.each(helper, () -> {
            if (deadline[0] == null || drawn[0]) {
                return;
            }
            List<PodEntity> placed =
                    level.getEntitiesOfClass(PodEntity.class, new AABB(origin).inflate(2), Wrecks::isWreck);
            if (placed.size() != 1) {
                deadline[0].await(
                        helper,
                        level,
                        false,
                        () -> "the site's Prospector was not placed at " + origin + ": " + placed.size());
                return;
            }
            placed.getFirst().discard();
            FarChunks.release(helper, level, chunk.x(), chunk.z());
            drawn[0] = true;
        });
        TestTicks.each(helper, () -> {
            if (!drawn[0]) {
                return;
            }
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null) {
                deadline[0].await(helper, level, false, () -> "the chunk " + chunk + " did not unload");
                return;
            }
            if (WreckLocator.locate(level, pod).found()) {
                throw failure(helper, "a wreck that is gone is not found where the seed put it");
            }
            helper.succeed();
        });
    }

    /**
     * The Badger's shrine nobody has been to is found from the world's seed without generating it, its column exact and
     * its height near the floor the shrine is then laid on; once its chunk is drawn only the pod the server has counts,
     * so a Badger towed out of reach is not found at the shrine. In {@code campaign_full}, where no other test goes to
     * the shrine.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS * 2 + 40)
    public void theBadgersShrineNobodyHasVisitedIsFoundAndForgottenOnceTheBadgerIsTowed(GameTestHelper helper) {
        ServerLevel level = TestLevels.deepcharter(helper.getLevel().getServer(), "campaign_full");
        Zones.Span quiet = Zones.span(TestLayers.band(level, BadgerShrine.LAYER), BadgerShrine.ZONE);
        ChunkPos chunk = BadgerShrine.chunk(level.getSeed());
        BlockPos from = BadgerShrine.at(chunk, -100, quiet.low() + 20, 0);
        MockPlayer owner = owner(helper);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
        ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod, ComponentTrack.LOCATOR, 1);
        int[] estimate = {Integer.MIN_VALUE};
        // One wait for the reading, then one from when the shrine's chunk is asked for.
        FarChunks.Deadline[] deadline = {FarChunks.deadline()};
        TestTicks.each(helper, () -> {
            if (estimate[0] == Integer.MIN_VALUE) {
                WreckLocator.Reading reading = WreckLocator.locate(level, pod);
                if (!reading.found()) {
                    deadline[0].await(helper, level, false, () -> "the shrine at " + chunk + " was not found");
                    return;
                }
                if (reading.dx() != 100
                        || reading.dz() != 0
                        || reading.whose() != WreckLocator.Whose.NOBODY
                        || !reading.chassis().equals(Optional.of("badger"))) {
                    throw failure(helper, "the Badger lies 100 blocks east and is nobody's, it reads %s", reading);
                }
                if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null) {
                    throw failure(helper, "the shrine's chunk is left ungenerated");
                }
                WorldData.with(level.getServer(), ShrineData.TYPE, new ShrineData(), () -> {
                    ShrineWreck.serve(level.getServer(), charterOf(helper, owner));
                    WreckLocator.Reading had = WreckLocator.locate(level, pod);
                    if (had.found()) {
                        throw failure(helper, "a charter that has had its Badger is led to another: %s", had);
                    }
                });
                estimate[0] = from.getY() + reading.dy();
                FarChunks.force(helper, level, chunk.x(), chunk.z());
                deadline[0] = FarChunks.deadline();
                return;
            }
            List<PodEntity> placed = level.getEntitiesOfClass(
                    PodEntity.class,
                    new AABB(BadgerShrine.at(chunk, 0, quiet.low(), 0)).inflate(4, quiet.size(), 4),
                    Wrecks::isWreck);
            if (placed.size() != 1) {
                deadline[0].await(helper, level, false, () -> "the Badger was not set on its shrine: " + placed.size());
                return;
            }
            PodEntity badger = placed.getFirst();
            int floor = badger.getBlockY();
            DeepCharter.LOGGER.info("The shrine's floor was estimated at {} and laid at {}", estimate[0], floor);
            if (Math.abs(floor - estimate[0]) > SHRINE_ESTIMATE_SLACK) {
                throw failure(helper, "the floor was estimated at %s and laid at %s", estimate[0], floor);
            }
            expectFound(helper, WreckLocator.locate(level, pod), new BlockPos(100, floor - from.getY(), 0));
            // Towed away: the note of where it went is all that is left.
            badger.setPos(badger.getX() + 1000, badger.getY(), badger.getZ());
            badger.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            if (WreckLocator.locate(level, pod).found()) {
                throw failure(helper, "a Badger that was towed away is not found at its shrine");
            }
            helper.succeed();
        });
    }

    /** What an earlier run left on disk: a finished chunk is told from one never generated, without loading either. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS * 2 + 40)
    public void aSavedChunkIsToldFromOneNeverGenerated(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        ChunkPos saved = new ChunkPos(-1875, -1875);
        ChunkPos never = new ChunkPos(-2500, -2500);
        // Started at the release: the load before it has a wait of its own.
        FarChunks.Deadline[] deadline = new FarChunks.Deadline[1];
        FarChunks.whenBlocksLoaded(helper, List.of(new FarChunks.At(level, saved.x(), saved.z())), () -> {
            FarChunks.release(helper, level, saved.x(), saved.z());
            deadline[0] = FarChunks.deadline();
        });
        TestTicks.each(helper, () -> {
            if (deadline[0] == null) {
                return;
            }
            if (level.getChunkSource().getChunkNow(saved.x(), saved.z()) != null) {
                deadline[0].await(helper, level, false, () -> "the chunk " + saved + " did not unload");
                return;
            }
            Optional<Boolean> there = TestSiteChunks.isFinished(level, saved);
            Optional<Boolean> absent = TestSiteChunks.isFinished(level, never);
            if (there.isEmpty() || absent.isEmpty()) {
                deadline[0].await(helper, level, false, () -> "the saved chunks were not read");
                return;
            }
            if (!there.get() || absent.get()) {
                throw failure(helper, "the saved chunk reads %s and the ungenerated one %s", there, absent);
            }
            helper.succeed();
        });
    }

    /**
     * A chunk on its way out is not loaded, and not saved yet either: asked in between, it reads as finished, and after
     * the unload the disk says the same.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS * 2 + 40)
    public void aChunkAskedAboutWhileItUnloadsReadsAsFinished(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        ChunkPos chunk = new ChunkPos(-1850, -1850);
        ChunkMapAccess map = (ChunkMapAccess) level.getChunkSource().chunkMap;
        askWhileUnsaved(
                helper, level, chunk, () -> map.deepcharter$pendingUnloads().containsKey(chunk.pack()), () -> {});
    }

    /** As the chunk that unloads: past the edge of what is loaded the chunk map keeps a finished chunk, unsaved. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS * 2 + 40)
    public void aFinishedChunkAtTheEdgeOfTheLoadedGroundReadsAsFinished(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        ChunkPos chunk = new ChunkPos(-1825, -1825);
        // A ticket three chunks off keeps the chunk in the map, one level past what is loaded.
        FarChunks.force(helper, level, chunk.x() + 3, chunk.z());
        askWhileUnsaved(
                helper,
                level,
                chunk,
                () -> level.getChunkSource().chunkMap.getUpdatingChunkIfPresent(chunk.pack()) != null,
                () -> FarChunks.release(helper, level, chunk.x() + 3, chunk.z()));
    }

    /**
     * Has {@code chunk} generated, its save held back from before it is finished, lets it go, and asks about it once
     * it is not loaded and {@code held}. Then the save is let through, and once the chunk map no longer has the chunk
     * it is asked about again, from the disk.
     */
    private static void askWhileUnsaved(
            GameTestHelper helper, ServerLevel level, ChunkPos chunk, BooleanSupplier held, Runnable letGo) {
        ChunkMap chunks = level.getChunkSource().chunkMap;
        CompletableFuture<Void> save = new CompletableFuture<>();
        TestCleanups.onFinish(helper, () -> save.complete(null));
        // Loaded by the workers over ticks: a getChunk here holds the server thread for tens of seconds (#2823).
        FarChunks.force(helper, level, chunk.x(), chunk.z());
        // The save is held back now, before the server thread runs any of the chunk's work: another test's load in this
        // tick can finish the chunk before the next one, and a finished chunk may be saved already.
        ((ServerChunkCacheAccess) level.getChunkSource()).deepcharter$runDistanceManagerUpdates();
        if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null) {
            throw failure(helper, "the chunk %s was finished before its save was held back", chunk);
        }
        ((ChunkHolderAccess) Objects.requireNonNull(chunks.getUpdatingChunkIfPresent(chunk.pack())))
                .deepcharter$addSaveDependency(save);
        boolean[] loaded = {false};
        boolean[] askedTheDisk = {false};
        boolean[] failed = {false};
        // One wait for the load, then one from when the chunk is let go.
        FarChunks.Deadline[] deadline = {FarChunks.deadline()};
        TestTicks.each(helper, () -> {
            // The test still ticks once after it fails, and the later message would hide the first.
            if (failed[0]) {
                return;
            }
            if (!loaded[0]) {
                if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) {
                    deadline[0].await(helper, level, false, () -> "the chunk " + chunk + " was not loaded");
                    return;
                }
                FarChunks.release(helper, level, chunk.x(), chunk.z());
                loaded[0] = true;
                deadline[0] = FarChunks.deadline();
                return;
            }
            if (!save.isDone()) {
                if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null || !held.getAsBoolean()) {
                    deadline[0].await(helper, level, false, () -> "the chunk " + chunk + " was not let go");
                    return;
                }
                Optional<Boolean> finished = TestSiteChunks.isFinished(level, chunk);
                if (finished.isEmpty()) {
                    deadline[0].await(helper, level, false, () -> "nothing is said of the unsaved chunk " + chunk);
                    return;
                }
                save.complete(null);
                if (!finished.get()) {
                    failed[0] = true;
                    throw failure(helper, "a finished chunk that is not saved yet reads %s", finished);
                }
                letGo.run();
                return;
            }
            if (isInChunkMap(level, chunk)) {
                deadline[0].await(helper, level, false, () -> "the chunk " + chunk + " did not unload");
                return;
            }
            Optional<Boolean> finished = TestSiteChunks.isFinished(level, chunk);
            if (!askedTheDisk[0]) {
                askedTheDisk[0] = true;
                if (finished.isPresent()) {
                    throw failure(helper, "the unloaded chunk reads %s before the disk was read", finished);
                }
            }
            if (finished.isEmpty()) {
                deadline[0].await(helper, level, false, () -> "the chunk " + chunk + " was not read");
                return;
            }
            if (!finished.get()) {
                throw failure(helper, "a finished chunk that was saved reads as never generated");
            }
            helper.succeed();
        });
    }

    /** Whether the chunk map still has {@code chunk}: in use, or waiting to be saved. */
    private static boolean isInChunkMap(ServerLevel level, ChunkPos chunk) {
        ChunkMap chunks = level.getChunkSource().chunkMap;
        return chunks.getUpdatingChunkIfPresent(chunk.pack()) != null
                || ((ChunkMapAccess) chunks).deepcharter$pendingUnloads().containsKey(chunk.pack());
    }

    /**
     * A chunk that generates while its saved data is still being read is finished, whatever the read says. In an
     * environment of its own: its getChunk also works off the chunks a batch has waiting, and holds them all up.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40, environment = "deepcharter-test:isolated_wreck_read")
    public void aChunkThatGeneratesWhileItIsBeingReadIsFinished(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        ChunkPos chunk = new ChunkPos(-1900, -1900);
        if (TestSiteChunks.isFinished(level, chunk).isPresent()) {
            throw failure(helper, "the chunk's saved data is still being read");
        }
        // sync-load: the case is a chunk that generates in the tick that asked about it, before the read answers
        level.getChunk(chunk.x(), chunk.z());
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            // Gone from the chunk map, not only unloaded: a chunk still in memory is known without the read.
            if (isInChunkMap(level, chunk)) {
                deadline.await(helper, level, false, () -> "the chunk " + chunk + " did not unload");
                return;
            }
            Optional<Boolean> finished = TestSiteChunks.isFinished(level, chunk);
            if (finished.isEmpty()) {
                deadline.await(helper, level, false, () -> "the chunk " + chunk + " was not read");
                return;
            }
            if (!finished.get()) {
                throw failure(helper, "the chunk that generated during the read reads as never generated");
            }
            helper.succeed();
        });
    }

    /**
     * A chunk saved part way through generation has no structures yet. The saved form is planted: a test server does
     * not write one out on its own in any set time.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aPartlyGeneratedSavedChunkIsNotFinished(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        ChunkPos chunk = new ChunkPos(-1950, -1950);
        CompoundTag saved = NbtUtils.addCurrentDataVersion(new CompoundTag());
        saved.putString("Status", "minecraft:features");
        var _ = level.getChunkSource().chunkMap.write(chunk, saved);
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            Optional<Boolean> finished = TestSiteChunks.isFinished(level, chunk);
            if (finished.isEmpty()) {
                deadline.await(helper, level, false, () -> "the chunk " + chunk + " was not read");
                return;
            }
            if (finished.get()) {
                throw failure(helper, "a chunk saved part way through generation is not finished");
            }
            helper.succeed();
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void tierOneReachesOneHundredAndTwentyEightBlocksAndTierTwoTwoHundredAndFiftySix(GameTestHelper helper) {
        int x = 1600;
        BlockPos pastOne = new BlockPos(140, 0, 0);
        BlockPos pastTwo = new BlockPos(0, 0, 262);
        MockPlayer owner = owner(helper);
        if (WreckTuning.DEFAULT.locatorRange(1) != 128 || WreckTuning.DEFAULT.locatorRange(2) != 256) {
            throw failure(helper, "tier 1 reaches 128 blocks and tier 2 256");
        }
        site(helper, x, List.of(pastOne, pastTwo), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            made.add(wreck(level, x, pastOne, charterOf(helper, owner)));
            made.add(wreck(level, x, pastTwo, charterOf(helper, owner)));
            WreckLocator.Reading one = WreckLocator.locate(level, pod);
            if (one.found()) {
                throw failure(helper, "tier 1 finds nothing 140 blocks off, it reads %s", one);
            }
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod, ComponentTrack.LOCATOR, 2);
            expectFound(helper, WreckLocator.locate(level, pod), pastOne);
        });
    }

    // ---- nothing in range, and what it never points to ----

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void withNothingInRangeTheReadingSaysSo(GameTestHelper helper) {
        int x = clearOfWreckSites(helper, 2400);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 2, owner);
            made.add(pod);
            WreckLocator.Reading reading = WreckLocator.locate(level, pod);
            if (reading.found() || !reading.equals(WreckLocator.Reading.NONE)) {
                throw failure(helper, "with no wreck in reach the locator reads none, it reads %s", reading);
            }
            if (WreckLocator.reach(pod) != 256) {
                throw failure(helper, "a tier 2 locator reaches 256 blocks, it reaches %s", WreckLocator.reach(pod));
            }
            PodEntity bare = locating(helper, level, x + 4, 0, owner);
            made.add(bare);
            if (WreckLocator.reading(bare).isPresent()) {
                throw failure(helper, "a pod with no locator has no reading");
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void theStoryProspectorIsLeftToTheNotes(GameTestHelper helper) {
        int x = clearOfWreckSites(helper, 3200);
        BlockPos story = new BlockPos(20, -6, 0);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(story), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 2, owner);
            made.add(pod);
            PodEntity lore = TestEntities.create(PodRegistry.PROSPECTOR, level);
            lore.setPos(x + story.getX() + 0.5, FEET + story.getY(), Z + story.getZ() + 0.5);
            lore.setNoGravity(true);
            lore.setHull(0f);
            PodComponents.markLore(lore, Serials.FAMOUS_PROSPECTOR);
            level.addFreshEntity(lore);
            made.add(lore);
            WreckLocator.Reading reading = WreckLocator.locate(level, pod);
            if (reading.found()) {
                throw failure(helper, "the story Prospector is found by its Notes, not the locator: %s", reading);
            }
            lore.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            if (WreckLocator.locate(level, pod).found()) {
                throw failure(helper, "nor is it found where it was last seen");
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aKnownWreckWhoseChunkIsNotLoadedIsStillFound(GameTestHelper helper) {
        int x = 4000;
        BlockPos offset = new BlockPos(-30, 4, -30);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(offset), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            PodEntity lost = wreck(level, x, offset, charterOf(helper, owner));
            // As its chunk unloading does: the entity leaves the level and is kept on disk.
            lost.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            if (level.getEntity(lost.getUUID()) != null) {
                throw failure(helper, "the unloaded wreck is out of the level");
            }
            expectFound(helper, WreckLocator.locate(level, pod), offset);
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aWreckRemovedForGoodOrRestoredIsForgotten(GameTestHelper helper) {
        int x = 4800;
        BlockPos scrapped = new BlockPos(12, 0, 0);
        BlockPos restored = new BlockPos(0, 0, 16);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(scrapped, restored), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            wreck(level, x, scrapped, charterOf(helper, owner)).discard();
            PodEntity fixed = wreck(level, x, restored, charterOf(helper, owner));
            made.add(fixed);
            Wrecks.restore(fixed, 10f);
            WreckLocator.Reading reading = WreckLocator.locate(level, pod);
            if (reading.found()) {
                throw failure(helper, "a scrapped wreck and a restored pod are not wrecks to find: %s", reading);
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aWreckOnThePodsOwnCableIsNotTheOneItPointsTo(GameTestHelper helper) {
        int x = -800;
        BlockPos towed = new BlockPos(3, 0, 0);
        BlockPos farther = new BlockPos(0, -8, 30);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(towed, farther), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            PodEntity onCable = wreck(level, x, towed, charterOf(helper, owner));
            made.add(onCable);
            made.add(wreck(level, x, farther, charterOf(helper, owner)));
            expectFound(helper, WreckLocator.locate(level, pod), towed);
            PodTowing.attach(pod, onCable);
            expectFound(helper, WreckLocator.locate(level, pod), farther);
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + READ_TICKS + 40)
    public void aPodWithNoPowerSaysSoAndNotThatNothingIsInReach(GameTestHelper helper) {
        int x = -1200;
        BlockPos offset = new BlockPos(10, 0, 10);
        MockPlayer owner = owner(helper);
        ServerLevel level = TestLayers.level(helper, 1);
        PodEntity[] pods = new PodEntity[2];
        FarChunks.awaitAllEntityTicking(
                helper, level, List.of(new BlockPos(x, FEET, Z), new BlockPos(x, FEET, Z).offset(offset)), () -> {
                    pods[0] = locating(helper, level, x, 1, owner);
                    pods[1] = wreck(level, x, offset, charterOf(helper, owner));
                    pods[0].setStranded(true);
                });
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (pods[0] == null || ++ticks[0] < READ_TICKS) {
                return;
            }
            if (ticks[0] == READ_TICKS) {
                try {
                    WreckLocator.Reading reading = WreckLocator.reading(pods[0])
                            .orElseThrow(() -> failure(helper, "a pod with a locator has a reading"));
                    if (!reading.equals(WreckLocator.Reading.NO_POWER)) {
                        throw failure(helper, "a stranded pod's locator reads no power, it reads %s", reading);
                    }
                } finally {
                    pods[0].discard();
                    pods[1].discard();
                }
                helper.succeed();
            }
        });
    }

    /** #1700: a wreck that comes into reach pings once for a rider, by the locator's own event and not the sonar's. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + READ_TICKS + 40)
    public void aWreckThatComesIntoReachPingsOnceForTheRider(GameTestHelper helper) {
        int x = 4400;
        BlockPos offset = new BlockPos(20, 0, 0);
        MockPlayer owner = owner(helper);
        ServerLevel level = TestLayers.level(helper, 1);
        FarChunks.awaitAllEntityTicking(
                helper, level, List.of(new BlockPos(x, FEET, Z), new BlockPos(x, FEET, Z).offset(offset)), () -> {
                    PodEntity pod = locating(helper, level, x, 1, owner);
                    // Only now: on foot in the rock while the chunks loaded, the owner would suffocate.
                    owner.teleportTo(level, pod.position(), 0f, 0f);
                    if (!owner.player().startRiding(pod)) {
                        throw failure(helper, "the owner should board the pod");
                    }
                    PodEntity lost = wreck(level, x, offset, charterOf(helper, owner));
                    helper.runAfterDelay(READ_TICKS, () -> {
                        List<String> pings = owner.soundsHeardAtPlaces().stream()
                                .filter(sound -> sound.at().closerThan(pod.position(), 2))
                                .map(sound -> sound.id().getPath())
                                .filter(path -> path.startsWith("scanner."))
                                .toList();
                        owner.leave();
                        pod.discard();
                        lost.discard();
                        if (!pings.equals(List.of("scanner.locator"))) {
                            throw failure(helper, "a wreck in reach should ping as the locator once, heard %s", pings);
                        }
                        helper.succeed();
                    });
                });
    }

    @GameTest
    public void theTiersHaveTheirPrices(GameTestHelper helper) {
        long one = UpgradeTuning.DEFAULT.price(ComponentTrack.LOCATOR, 1);
        long two = UpgradeTuning.DEFAULT.price(ComponentTrack.LOCATOR, 2);
        if (one != 400 || two != 1500 || ComponentTrack.LOCATOR.maxTier() != 2) {
            throw failure(
                    helper,
                    "the locator's tier 1 costs $400 and tier 2 costs $1,500 over 2 tiers, it costs $%s and $%s over %s",
                    one,
                    two,
                    ComponentTrack.LOCATOR.maxTier());
        }
        helper.succeed();
    }
    /** PROSPECTOR-0002's site, never generated in {@code campaign_full}, is left to the Notes. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void theStoryProspectorsUnvisitedSiteIsNotPlacedFromTheSeed(GameTestHelper helper) {
        ServerLevel level = TestLevels.deepcharter(helper.getLevel().getServer(), "campaign_full");
        BlockPos famous = LayerStructures.prospector(level)
                .orElseThrow(() -> failure(helper, "there is a PROSPECTOR-0002 site"))
                .origin();
        ChunkPos chunk = ChunkPos.containing(famous);
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            Optional<Boolean> finished = TestSiteChunks.isFinished(level, chunk);
            if (finished.isEmpty()) {
                deadline.await(helper, level, false, () -> "the chunk " + chunk + " was not read");
                return;
            }
            if (finished.get()) {
                throw failure(helper, "no test goes to PROSPECTOR-0002's site in campaign_full");
            }
            if (UnvisitedWrecks.prospectors(level, famous, 256).contains(famous)) {
                throw failure(helper, "PROSPECTOR-0002 is left to the Notes");
            }
            helper.succeed();
        });
    }

    /** A charter that is gone or dormant owns nothing: tier 1 finds its wreck as nobody's. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void theWreckOfADormantOrMissingCharterIsNobodys(GameTestHelper helper) {
        int x = -400;
        BlockPos dormants = new BlockPos(12, 0, 0);
        BlockPos missings = new BlockPos(0, 0, 20);
        MockPlayer owner = owner(helper);
        MockPlayer other = owner(helper);
        site(helper, x, List.of(dormants, missings), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            Charters.found(helper.getLevel().getServer(), other.player().getUUID(), "Locator dormant");
            CharterId gone = charterOf(helper, other);
            made.add(wreck(level, x, dormants, gone));
            if (WreckLocator.locate(level, pod).found()) {
                throw failure(helper, "tier 1 does not find another charter's wreck");
            }
            Charters.leave(helper.getLevel().getServer(), other.player().getUUID());
            expectWhose(helper, level, pod, dormants, WreckLocator.Whose.NOBODY);
            made.getLast().discard();
            made.add(wreck(level, x, missings, CharterId.random()));
            expectWhose(helper, level, pod, missings, WreckLocator.Whose.NOBODY);
        });
    }

    /** A wreck whose saved parts cannot be read is not the charter's or nobody's to take: tier 1 passes it over. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aWreckWhosePartsCannotBeReadIsAnotherCrewsToTheLocator(GameTestHelper helper) {
        int x = 2000;
        BlockPos offset = new BlockPos(18, 0, 0);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(offset), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            PodEntity lost = wreck(level, x, offset, charterOf(helper, owner));
            made.add(lost);
            CompoundTag newer = new CompoundTag();
            newer.putInt("version", 99);
            lost.setAttached(
                    PodComponents.STATE,
                    Objects.requireNonNull(PodComponents.STATE.persistenceCodec())
                            .parse(NbtOps.INSTANCE, newer)
                            .getOrThrow());
            if (WreckLocator.locate(level, pod).found()) {
                throw failure(helper, "tier 1 does not find a loaded wreck it cannot read");
            }
            WreckSightings.note(level, lost);
            lost.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            if (WreckLocator.locate(level, pod).found()) {
                throw failure(helper, "nor one it cannot read where it was last seen");
            }
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod, ComponentTrack.LOCATOR, 2);
            expectWhose(helper, level, pod, offset, WreckLocator.Whose.OTHER);
        });
    }

    /** A wreck changed while loaded, and still loaded at the stop, is noted as it is then: nothing unloads it. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void everyLoadedWreckIsNotedAtTheStop(GameTestHelper helper) {
        int x = 3600;
        BlockPos offset = new BlockPos(22, 0, 0);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(offset), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 2, owner);
            made.add(pod);
            PodEntity lost = wreck(level, x, offset, null);
            made.add(lost);
            lost.cargo().tryAdd(lost, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
            WreckSightings.noteLoaded(helper.getLevel().getServer());
            WreckHold noted = WreckSightings.find(helper.getLevel().getServer(), lost.getUUID())
                    .orElseThrow(() -> failure(helper, "the wreck is on record"))
                    .hold();
            if (!noted.equals(new WreckHold(true, List.of(kind(OreType.GOLDIUM, 1)), 0))) {
                throw failure(helper, "the hold is noted as it is at the stop, got %s", noted);
            }
        });
    }

    /** Of two wrecks equally far, the one at the lower block position, whichever was made first. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void ofTwoWrecksEquallyFarTheLowerPositionWins(GameTestHelper helper) {
        int x = 1200;
        BlockPos east = new BlockPos(14, 0, 0);
        BlockPos west = new BlockPos(-14, 0, 0);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(east, west), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            made.add(wreck(level, x, east, charterOf(helper, owner)));
            made.add(wreck(level, x, west, charterOf(helper, owner)));
            expectFound(helper, WreckLocator.locate(level, pod), west);
        });
    }

    /** The compass bearing the needle shows a pod that faces north, in whole degrees from 0 to 359. */
    private static int bearing(WreckLocator.Reading reading) {
        return Math.floorMod((int) Math.round(reading.relativeDegrees(180f)), 360);
    }
}
