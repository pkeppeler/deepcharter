package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.CoolantPump;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the coolant system (#1666): lava that touches a pod with the part is quenched once it has
 * touched for the tier's prime, the pod's own cells to air and the cells around them to the layer's rock, a quench to a
 * lava cell; with the rack dry the lava burns the hull as before. A drilling pod of tier 2 quenches the lava of the
 * slab it bores before it opens it. The fuel pump loads canisters, apart from fuel, and refuses a pod with no coolant
 * system.
 */
public class PodCoolantTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(PodCoolantTest.class);
    /**
     * The staged bores, measured and pinned (they are deterministic): coolant 2 alone spends 3 quenches and loses no
     * hull; with a liner 2 beside it, 0 quenches and no hull.
     */
    private static final float STAGED_HULL_MOST = 0.001f;

    private static final int STAGED_ALONE_QUENCHES = 3;
    private static final int STAGED_LINED_QUENCHES_MOST = 0;
    private static final int LAVA_TICKS = 60;
    private static final float EPSILON = 1e-3f;
    private static final AtomicInteger OWNERS = new AtomicInteger();

    private static float lavaPerTick() {
        return LayerTuning.DEFAULT.lavaHullPerSecond() / 20f;
    }

    private record Scene(PodEntity pod, MockPlayer owner) {}

    /** Fits a coolant system of {@code tier}; tier 0 fits a scanner instead, a part that is not coolant. */
    private static void fitCoolant(MinecraftServer server, MockPlayer owner, PodEntity pod, int tier) {
        ScannerPods.fit(
                server,
                owner.player(),
                pod,
                tier > 0 ? ComponentTrack.COOLANT : ComponentTrack.SCANNER,
                Math.max(tier, 1));
    }

    /** A stone floor at Y 1 from X 0 to 7 and Z 0 to {@code lastZ}, inside the test's 8 by 8 structure. */
    private static void stoneFloor(GameTestHelper helper, int lastZ) {
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= lastZ; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    /**
     * A Mole on a stone floor with lava in one of its cells and in one cell beside its box, fitted with a coolant
     * system of {@code tier} (0 for none) and a rack of {@code quenches}.
     */
    private static Scene lavaScene(GameTestHelper helper, int tier, int quenches) {
        stoneFloor(helper, 6);
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.LAVA);
        helper.setBlock(new BlockPos(5, 2, 3), Blocks.LAVA);
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(4.0, 2, 4.0));
        MockPlayer owner = MockPlayers.join(helper, "Coolant owner " + OWNERS.incrementAndGet());
        fitCoolant(helper.getLevel().getServer(), owner, pod, tier);
        PodCoolant.setQuenches(pod, quenches);
        return new Scene(pod, owner);
    }

    @GameTest(maxTicks = LAVA_TICKS + 20)
    public void tierOneQuenchesTheLavaAtTheHullAfterItsPrime(GameTestHelper helper) {
        Scene scene = lavaScene(helper, 1, PodCoolant.capacityAt(1));
        helper.runAfterDelay(LAVA_TICKS, () -> {
            PodEntity pod = scene.pod();
            int prime = PodCoolantTuning.DEFAULT.tier(1).primeTicks();
            float lost = pod.maxHull() - pod.hull();
            float expected = prime * lavaPerTick();
            if (Math.abs(lost - expected) > lavaPerTick() + EPSILON) {
                throw failure(helper, "a %d tick prime should cost about %s hull, lost %s", prime, expected, lost);
            }
            if (!helper.getBlockState(new BlockPos(3, 2, 3)).isAir()) {
                throw failure(
                        helper,
                        "the lava in the pod's cell should boil off to air, found %s",
                        helper.getBlockState(new BlockPos(3, 2, 3)));
            }
            if (!helper.getBlockState(new BlockPos(5, 2, 3)).is(PodCoolant.rockAt(pod))) {
                throw failure(
                        helper,
                        "the lava beside the pod should set to the layer's rock, found %s",
                        helper.getBlockState(new BlockPos(5, 2, 3)));
            }
            int spent = PodCoolant.capacityAt(1) - PodCoolant.quenches(pod);
            if (spent != 2 || pod.hullBurning()) {
                throw failure(
                        helper,
                        "two lava cells should spend 2 quenches and leave the hull cool, spent %d, burning %s",
                        spent,
                        pod.hullBurning());
            }
            pod.discard();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = LAVA_TICKS + 20)
    public void aDryRackLetsTheLavaBurnTheHull(GameTestHelper helper) {
        Scene scene = lavaScene(helper, 1, 0);
        helper.runAfterDelay(LAVA_TICKS, () -> {
            PodEntity pod = scene.pod();
            float lost = pod.maxHull() - pod.hull();
            if (lost < (LAVA_TICKS - 5) * lavaPerTick()
                    || !helper.getBlockState(new BlockPos(3, 2, 3)).is(Blocks.LAVA)) {
                throw failure(
                        helper,
                        "a dry rack quenches nothing, so the hull burns: lost %s in %d ticks",
                        lost,
                        LAVA_TICKS);
            }
            pod.discard();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = LAVA_TICKS + 20)
    public void tierTwoPrimesFasterThanTierOne(GameTestHelper helper) {
        Scene scene = lavaScene(helper, 2, PodCoolant.capacityAt(2));
        helper.runAfterDelay(LAVA_TICKS, () -> {
            PodEntity pod = scene.pod();
            float lost = pod.maxHull() - pod.hull();
            float expected = PodCoolantTuning.DEFAULT.tier(2).primeTicks() * lavaPerTick();
            if (Math.abs(lost - expected) > lavaPerTick() + EPSILON
                    || expected >= PodCoolantTuning.DEFAULT.tier(1).primeTicks() * lavaPerTick()) {
                throw failure(
                        helper,
                        "tier 2 should cost about %s hull a contact, less than tier 1, lost %s",
                        expected,
                        lost);
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** #2770: the first burn's line says the coolant is priming only while the rack holds some. */
    @GameTest(maxTicks = LAVA_TICKS + 20)
    public void aDryRackIsNotSaidToBePriming(GameTestHelper helper) {
        firstBurnSays(helper, 0, 0, List.of("deepcharter.layer.first_lava_burn"));
    }

    @GameTest(maxTicks = LAVA_TICKS + 20)
    public void aLoadedRackIsSaidToBePriming(GameTestHelper helper) {
        firstBurnSays(helper, PodCoolant.capacityAt(1), 0, List.of("deepcharter.layer.first_lava_burn_coolant"));
    }

    /**
     * #2792: a pilot with brick aboard is told to lay it, coolant or not: up is the way that closes in layer 4. What
     * the coolant needs is said after, and nothing of where brick comes from.
     */
    @GameTest(maxTicks = LAVA_TICKS + 20)
    public void aPilotWithBrickIsToldToLayIt(GameTestHelper helper) {
        firstBurnSays(
                helper,
                PodCoolant.capacityAt(1),
                4,
                List.of("deepcharter.layer.first_lava_burn_brick", "deepcharter.layer.lava_brick.coolant"));
    }

    private static void firstBurnSays(GameTestHelper helper, int quenches, int bricks, List<String> wanted) {
        Scene scene = lavaScene(helper, 1, quenches);
        PodLining.modify(scene.pod(), state -> state.racking(bricks));
        MockPlayer rider = scene.owner();
        rider.teleportTo(helper.getLevel(), scene.pod().position(), 0f, 0f);
        if (!rider.player().startRiding(scene.pod(), true, false)) {
            throw failure(helper, "the rider could not board the pod");
        }
        helper.runAfterDelay(LAVA_TICKS / 2, () -> {
            List<String> said = rider.chatMessages().stream()
                    .map(Component::getContents)
                    .filter(TranslatableContents.class::isInstance)
                    .map(line -> ((TranslatableContents) line).getKey())
                    .filter(key -> key.startsWith("deepcharter.layer.first_lava_burn")
                            || (bricks > 0 && key.startsWith("deepcharter.layer.lava_brick")))
                    .toList();
            if (!said.equals(wanted)) {
                throw failure(helper, "with %s quenches the first burn says %s, not %s", quenches, said, wanted);
            }
            scene.pod().discard();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = LAVA_TICKS + 20)
    public void aPartTradedDownKeepsNoMoreThanItsRackHolds(GameTestHelper helper) {
        Scene scene = lavaScene(helper, 2, PodCoolant.capacityAt(2));
        ScannerPods.fit(helper.getLevel().getServer(), scene.owner().player(), scene.pod(), ComponentTrack.COOLANT, 1);
        if (PodCoolant.quenches(scene.pod()) != PodCoolant.capacityAt(1)) {
            throw failure(
                    helper,
                    "a tier 1 rack holds %d quenches, read %d",
                    PodCoolant.capacityAt(1),
                    PodCoolant.quenches(scene.pod()));
        }
        scene.pod().discard();
        helper.succeed();
    }

    /**
     * A tier 2 Mole drills down through stone with a lava cell beside the second slab below it. The coolant quenches
     * it to rock while the drill bores that slab, before the slab opens it to the bore: the hull never burns. A tier
     * 1 has no reach ahead, so the same lava flows in, touches it and costs its prime.
     */
    @GameTest(maxTicks = 400)
    public void tierTwoQuenchesTheSlabItBoresBeforeItOpens(GameTestHelper helper) {
        drillThroughLava(helper, 2, true);
    }

    @GameTest(maxTicks = 400)
    public void tierOneMeetsTheSameLavaAtTheHull(GameTestHelper helper) {
        drillThroughLava(helper, 1, false);
    }

    private static void drillThroughLava(GameTestHelper helper, int tier, boolean dry) {
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                for (int y = 1; y <= 4; y++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
        helper.setBlock(new BlockPos(5, 3, 4), Blocks.LAVA);
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(4.0, 5, 4.0));
        MockPlayer pilot = MockPlayers.join(helper, "Coolant driller " + OWNERS.incrementAndGet());
        pilot.player().setGameMode(GameType.SURVIVAL);
        ScannerPods.fit(helper.getLevel().getServer(), pilot.player(), pod, ComponentTrack.COOLANT, tier);
        PodCoolant.setQuenches(pod, PodCoolant.capacityAt(tier));
        pilot.teleportTo(helper.getLevel(), pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw failure(helper, "the pilot could not board the pod");
        }
        pilot.setInput(SPRINT);
        BlockPos lava = helper.absolutePos(new BlockPos(5, 3, 4));
        // A wrong reading keeps polling and fails at the limit with its message: the drill may still be on its way.
        helper.succeedWhen(() -> {
            int feet = PodFootprint.of(pod).feetY();
            float lost = pod.maxHull() - pod.hull();
            if (feet > lava.getY() - 1) {
                throw helper.assertionException("the pod is still above the lava's slab, feet at " + feet);
            }
            if (dry ? lost > EPSILON : lost < lavaPerTick()) {
                throw helper.assertionException("tier " + tier + " drilling through lava lost " + lost + " hull");
            }
            if (PodCoolant.quenches(pod) >= PodCoolant.capacityAt(tier)) {
                throw helper.assertionException("tier " + tier + " spent no coolant on the lava");
            }
            pod.discard();
        });
    }

    @GameTest
    public void theAheadCellsAreEachSlabAndTheRingAroundIt(GameTestHelper helper) {
        PodFootprint foot = new PodFootprint(10, 20, 2, 2, 30);
        int down = PodCoolant.ahead(foot, Direction.DOWN, 2).size();
        int east = PodCoolant.ahead(foot, Direction.EAST, 1).size();
        // Each slab ahead, the one the drill bores first, is 4 x 4 with the ring.
        if (down != 2 * 16 || east != 16) {
            throw failure(helper, "2 slabs down should be 32 cells and 1 slab east 16, got %d and %d", down, east);
        }
        if (!PodCoolant.ahead(foot, Direction.DOWN, 1).contains(new BlockPos(9, 29, 19))
                || !PodCoolant.ahead(foot, Direction.EAST, 1).contains(new BlockPos(12, 32, 22))) {
            throw failure(helper, "the ring's corners are missing from the cells ahead");
        }
        helper.succeed();
    }

    // ---- a staged bore through lava, in layer 1 (the liner works only in a layer) ----

    private static final int BORE_Z = 48416;
    private static final int BORE_FLOOR = TestLayers.worldY(1, 60);
    private static final int BORE_RADIUS = 4;
    private static final int BORE_DEPTH = 14;
    private static final int BORE_SLABS = 12;
    private static final int BORE_TICKS = 2600;

    /** What a staged bore cost: quenches spent and hull lost to lava. */
    private record BoreCost(int quenches, float hull) {}

    /**
     * The liner's staged shaft (PodLinerTest): a stone bed under an open room, an open column down the east side of
     * the pod's bore, and lava poured into it at 5, 9 and 12 slabs down, so it floods the column the bore passes. A
     * Mole with a tier 2 coolant system and a full rack drills {@value #BORE_SLABS} slabs down it, with a tier 2 liner
     * and plenty of brick when {@code liner}; {@code check} gets what the bore cost.
     */
    private static void stagedBore(GameTestHelper helper, int x, boolean liner, Consumer<BoreCost> check) {
        ServerLevel level = TestLayers.level(helper, 1);
        MockPlayer pilot = MockPlayers.join(helper, "Coolant bore " + OWNERS.incrementAndGet());
        pilot.player().setGameMode(GameType.SURVIVAL);
        Vec3 at = new Vec3(x, BORE_FLOOR, BORE_Z);
        PodEntity[] seated = {null};
        int[] start = {0};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(at), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            RoomCarver.carve(
                    level,
                    x - BORE_RADIUS,
                    x + BORE_RADIUS + 1,
                    BORE_FLOOR - BORE_DEPTH,
                    BORE_FLOOR - 1,
                    BORE_Z - BORE_RADIUS,
                    BORE_Z + BORE_RADIUS,
                    Blocks.STONE);
            RoomCarver.carve(
                    level,
                    x - BORE_RADIUS,
                    x + BORE_RADIUS + 1,
                    BORE_FLOOR,
                    BORE_FLOOR + 10,
                    BORE_Z - BORE_RADIUS,
                    BORE_Z + BORE_RADIUS,
                    Blocks.AIR);
            RoomCarver.carve(
                    level, x + 1, x + 1, BORE_FLOOR - BORE_DEPTH, BORE_FLOOR - 1, BORE_Z - 1, BORE_Z, Blocks.AIR);
            for (int down : new int[] {5, 9, 12}) {
                level.setBlock(new BlockPos(x + 2, BORE_FLOOR - down, BORE_Z), Blocks.LAVA.defaultBlockState(), 3);
            }
            // The pilot arrives after the room is cut: a survival player waiting inside the rock would suffocate.
            pilot.teleportTo(level, at, 0f, 0f);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(at);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod)) {
                throw failure(helper, "the pilot could not mount the pod");
            }
            MinecraftServer server = helper.getLevel().getServer();
            ScannerPods.fit(server, pilot.player(), pod, ComponentTrack.COOLANT, 2);
            PodCoolant.setQuenches(pod, PodCoolant.capacityAt(2));
            if (liner) {
                ScannerPods.fit(server, pilot.player(), pod, ComponentTrack.LINER, 2);
                PodLining.modify(pod, state -> LiningStocks.state(0, 200, 0, false, false));
            }
            pilot.setInput(SPRINT);
            start[0] = PodFootprint.of(pod).feetY();
            seated[0] = pod;
        });
        boolean[] done = {false};
        TestTicks.each(helper, () -> {
            PodEntity pod = seated[0];
            if (pod == null || done[0] || PodFootprint.of(pod).feetY() > start[0] - BORE_SLABS) {
                return;
            }
            done[0] = true;
            pilot.releaseInput();
            BoreCost cost =
                    new BoreCost(PodCoolant.capacityAt(2) - PodCoolant.quenches(pod), pod.maxHull() - pod.hull());
            pod.discard();
            check.accept(cost);
            helper.succeed();
        });
    }

    /**
     * The key claim of the coolant table (mechanics.md), pinned on a staged bore: a tier 2 rack carries a Mole through
     * the lava of a flooded column with hull to spare, and a liner beside it cuts what the coolant spends, since the
     * bricks hold off the lava the nozzles would otherwise quench.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + BORE_TICKS)
    public void aTierTwoRackCarriesAStagedBoreThroughItsLava(GameTestHelper helper) {
        stagedBore(helper, 48000, false, cost -> {
            LOGGER.info("[coolant] staged bore, coolant 2 alone: {}", cost);
            if (cost.quenches() != STAGED_ALONE_QUENCHES || cost.hull() > STAGED_HULL_MOST) {
                throw failure(
                        helper,
                        "a tier 2 rack should quench %s cells of the column's lava and lose no hull: %s",
                        STAGED_ALONE_QUENCHES,
                        cost);
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + BORE_TICKS)
    public void aLinerBesideTheCoolantCutsWhatTheCoolantSpends(GameTestHelper helper) {
        stagedBore(helper, 48048, true, cost -> {
            LOGGER.info("[coolant] staged bore, liner 2 and coolant 2: {}", cost);
            if (cost.quenches() > STAGED_LINED_QUENCHES_MOST || cost.hull() > STAGED_HULL_MOST) {
                throw failure(
                        helper,
                        "with a liner the coolant should spend at most %s quenches: %s",
                        STAGED_LINED_QUENCHES_MOST,
                        cost);
            }
        });
    }

    // The pump.

    private record PumpScene(MockPlayer mock, BlockPos pump, PodEntity pod, CharterId charter) {}

    private static PumpScene pumpScene(GameTestHelper helper, long balance, int tier) {
        MinecraftServer server = helper.getLevel().getServer();
        stoneFloor(helper, 7);
        BlockPos pump = helper.absolutePos(new BlockPos(1, 2, 1));
        helper.getLevel().setBlock(pump, TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        MockPlayer mock = MockPlayers.join(helper, "coolant-buyer-" + OWNERS.incrementAndGet());
        mock.player().setGameMode(GameType.SURVIVAL);
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(4.5, 2, 1.5));
        fitCoolant(server, mock, pod, tier);
        CharterId charter = Charters.charterOfOrThrow(server, mock.player().getUUID())
                .orElseThrow()
                .id();
        if (balance > 0 && TestMoney.deposit(server, charter, balance).isPresent()) {
            throw failure(helper, "the deposit should succeed");
        }
        Vec3 centre = Vec3.atCenterOf(pump);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 1, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
        return new PumpScene(mock, pump, pod, charter);
    }

    private static Optional<TerminalRefusal> load(PumpScene scene) {
        return Terminals.act(scene.mock().player(), scene.pump(), CoolantPump.LOAD, new CompoundTag());
    }

    private static long balance(GameTestHelper helper, CharterId charter) {
        return Charters.findOrThrow(helper.getLevel().getServer(), charter)
                .orElseThrow()
                .account();
    }

    private static void withRepairedPump(GameTestHelper helper, PumpScene scene, Runnable body) {
        try {
            WorldData.with(helper.getLevel().getServer(), TownPower.TYPE, TownPowers.on(), body);
            helper.succeed();
        } finally {
            scene.pod().discard();
        }
    }

    @GameTest
    public void thePumpLoadsCanistersApartFromFuelAndChargesForEach(GameTestHelper helper) {
        PumpScene scene = pumpScene(helper, 1000, 1);
        withRepairedPump(helper, scene, () -> {
            float fuel = scene.pod().fuel();
            if (load(scene).isPresent()) {
                throw failure(helper, "loading an empty rack should succeed");
            }
            long rack = PodCoolantTuning.DEFAULT.tier(1).canisters();
            long paid = 1000 - balance(helper, scene.charter());
            if (PodCoolant.quenches(scene.pod()) != PodCoolant.capacityAt(1)
                    || paid != rack * PodCoolantTuning.DEFAULT.canisterPrice()
                    || scene.pod().fuel() != fuel) {
                throw failure(
                        helper,
                        "a full rack of %d canisters should cost $%d and leave the fuel, paid $%d, rack %d,"
                                + " fuel %s -> %s",
                        rack,
                        rack * PodCoolantTuning.DEFAULT.canisterPrice(),
                        paid,
                        PodCoolant.quenches(scene.pod()),
                        fuel,
                        scene.pod().fuel());
            }
            if (load(scene).isEmpty()) {
                throw failure(helper, "a full rack should be refused");
            }
            // A part-used canister is topped up for its share.
            int half = PodCoolantTuning.DEFAULT.quenchesPerCanister() / 2;
            PodCoolant.setQuenches(scene.pod(), PodCoolant.capacityAt(1) - half);
            long before = balance(helper, scene.charter());
            if (load(scene).isPresent()
                    || before - balance(helper, scene.charter())
                            != CoolantPump.price(half).dollars()
                    || CoolantPump.price(half).dollars() * 2 < PodCoolantTuning.DEFAULT.canisterPrice()) {
                throw failure(
                        helper,
                        "half a canister should cost half its price, rounded up, paid $%d",
                        before - balance(helper, scene.charter()));
            }
        });
    }

    @GameTest
    public void thePumpRefusesAPodWithNoCoolantSystemAndAnEmptyAccount(GameTestHelper helper) {
        PumpScene bare = pumpScene(helper, 1000, 0);
        withRepairedPump(helper, bare, () -> {
            if (load(bare).isEmpty() || balance(helper, bare.charter()) != 1000) {
                throw failure(helper, "a pod with no coolant system should be refused and charged nothing");
            }
            bare.pod().discard();
            PumpScene poor = pumpScene(helper, 0, 1);
            try {
                if (load(poor).isEmpty() || PodCoolant.quenches(poor.pod()) != 0) {
                    throw failure(helper, "an empty account should be refused and load nothing");
                }
            } finally {
                poor.pod().discard();
            }
        });
    }

    @GameTest(maxTicks = 60)
    public void anUnreadableCoolantStateNeverThrowsOnTheTickPathAndQuenchesNothing(GameTestHelper helper) {
        Scene scene = lavaScene(helper, 1, PodCoolant.capacityAt(1));
        UnreadableChecks.makeUnreadable(scene.pod(), PodCoolant.STATE);
        if (PodCoolant.quenches(scene.pod()) != 0 || PodCoolant.isReadable(scene.pod())) {
            throw failure(helper, "an unreadable rack reads as empty");
        }
        helper.runAfterDelay(30, () -> {
            if (!helper.getBlockState(new BlockPos(3, 2, 3)).is(Blocks.LAVA)
                    || PodComponents.effectiveTier(scene.pod(), ComponentTrack.COOLANT) != 1) {
                throw failure(helper, "an unreadable rack quenches nothing");
            }
            scene.pod().discard();
            helper.succeed();
        });
    }
}
