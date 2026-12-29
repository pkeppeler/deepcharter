package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.CrawlerTuning;
import io.github.pkeppeler.deepcharter.pod.HardRockTuning;
import io.github.pkeppeler.deepcharter.pod.HotRock;
import io.github.pkeppeler.deepcharter.pod.HotRockTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodHeatShieldTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for lava that burns hotter in layer 6 (#2717, ADR 0311): what a hull loses to it there, parked or
 * crewed, what it leaves a pod time for, what the heat shield's bricks buy, and that a crew is told before the breach.
 */
public class DeepLavaTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int X = 33720;
    private static final int Z = 33400;
    private static final int BURN_TICKS = 40;
    private static final int DEEP = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_6) + 1;
    private static final String TOLD = "deepcharter.suit.heat_below.";

    /** The least a pod that works in layer 6 has in its lava, from a full hull, with no radiator. */
    private static final float LEAST_SECONDS = 8f;

    private static final Map<UUID, Integer> POD_TICKS = new ConcurrentHashMap<>();

    static {
        PodEvents.AFTER_TICK.register(pod -> POD_TICKS.computeIfPresent(pod.getUUID(), (id, ticks) -> ticks + 1));
    }

    /**
     * Layers 1 to 5 burn as they always did, and layer 6 leaves the smallest pod that works there time to climb out.
     */
    @GameTest
    public void lavaLeavesAPodThatWorksThereTimeToClimbOut(GameTestHelper helper) {
        LayerTuning tuning = LayerTuning.DEFAULT;
        for (int layer = 0; layer < DEEP; layer++) {
            expect(helper, tuning.lavaTimes(layer, 1e6f) == 1f, "lava burns hotter in layer %s", layer);
        }
        expect(helper, tuning.lavaTimes(DEEP, 1e6f) > 1f, "lava burns no hotter in layer %s", DEEP);
        for (Chassis chassis : Chassis.drawn()) {
            PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), helper.getLevel());
            boolean works = chassis.cap(ComponentTrack.DRILL) >= HardRockTuning.DEFAULT.scoriaTier();
            if (works) {
                MockPlayer owner = MockPlayers.join(helper, "deep-lava-" + chassis.id());
                ScannerPods.fit(
                        helper.getLevel().getServer(),
                        owner.player(),
                        pod,
                        ComponentTrack.HULL,
                        chassis.cap(ComponentTrack.HULL));
            }
            float seconds = pod.maxHull() / tuning.lavaHullPerSecond() / tuning.lavaTimes(DEEP, pod.maxHull());
            expect(
                    helper,
                    seconds >= (works ? LEAST_SECONDS : tuning.lavaLeastSeconds() - 1e-3f),
                    "a %s with %s hull lasts %s s in layer 6's lava",
                    chassis.id(),
                    pod.maxHull(),
                    seconds);
        }
        helper.succeed();
    }

    /** A pod with a hull that can take it loses the table's rate, with nobody aboard too. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aParkedPodBurnsAsFastAsLayerSixSays(GameTestHelper helper) {
        inLava(helper, X, PodRegistry.HAULER, pod -> {}, pod -> {
            float perSecond = LayerTuning.DEFAULT.lavaHullPerSecond() * LayerTuning.DEFAULT.lavaTimes(DEEP, 1e6f);
            expect(
                    helper,
                    LayerTuning.DEFAULT.lavaTimes(DEEP, pod.maxHull()) > 1f,
                    "a stock Hauler burns no faster than at the top");
            expectLoss(helper, pod, Math.min(perSecond, pod.maxHull() / LayerTuning.DEFAULT.lavaLeastSeconds()));
        });
    }

    /** The rescue tug's thin hull lasts the least time the tuning gives, and no less. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aRescueTugLastsTheLeastTime(GameTestHelper helper) {
        inLava(
                helper,
                X + 32,
                PodRegistry.TUG,
                pod -> {},
                pod -> expectLoss(helper, pod, pod.maxHull() / LayerTuning.DEFAULT.lavaLeastSeconds()));
    }

    /**
     * Hotter lava spends a shield's bricks no faster: each one buys the seconds it buys at the top. The sum of the
     * ticks may round one brick over.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aBrickBuysTheSameSecondsInLayerSix(GameTestHelper helper) {
        int rack = 20;
        MockPlayer owner = MockPlayers.join(helper, "deep-lava-shield");
        inLava(
                helper,
                X + 64,
                PodRegistry.HAULER,
                pod -> {
                    ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod, ComponentTrack.HEAT_SHIELD, 1);
                    PodLining.modify(pod, state -> LiningStocks.state(0, rack, 0, false, false));
                },
                pod -> {
                    float atTheTop = ticks(pod) * LayerTuning.DEFAULT.lavaHullPerSecond() / 20f;
                    int due = (int) Math.ceil(
                            atTheTop / PodHeatShieldTuning.DEFAULT.tier(1).hullPerBrick() - 1e-3f);
                    int burned = rack - PodLining.of(pod).bricks();
                    expect(
                            helper,
                            (burned == due || burned == due + 1) && pod.hull() == pod.maxHull(),
                            "%s bricks burned in %s ticks, not %s, hull %s of %s",
                            burned,
                            ticks(pod),
                            due,
                            pod.hull(),
                            pod.maxHull());
                });
    }

    /**
     * A Hauler's wreck in the middle of a river, which is a block deep, can still be fetched: from brick laid out to
     * it a person
     * hooks it to a rescue tug that waits on the bank, and the tug lifts it out and never touches the lava.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aTugOnTheBankLiftsAWreckOutOfARiver(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = new BlockPos(X + 128, CampaignBands.LAYER_6.maxY() - 60, Z);
        MockPlayer person = MockPlayers.join(helper, "river-tow");
        person.player().setPermanentlyInvulnerable(true);
        PodEntity[] pods = {null, null};
        FarChunks.awaitEntityTicking(helper, level, bed, () -> {
            RoomCarver.carve(
                    level, bed.offset(-9, -2, -4), bed.offset(9, 0, 4), LayerBlocks.SCORIA.defaultBlockState());
            RoomCarver.carve(level, bed.offset(-9, 1, -4), bed.offset(9, 20, 4), Blocks.AIR.defaultBlockState());
            BlockPos.betweenClosed(bed.offset(-5, 0, -4), bed.offset(5, 0, 4))
                    .forEach(pos -> level.setBlockAndUpdate(pos, Blocks.LAVA.defaultBlockState()));
            BlockPos.betweenClosed(bed.offset(3, 0, 0), bed.offset(5, 0, 0))
                    .forEach(pos -> level.setBlockAndUpdate(pos, SlagBrick.BLOCK.defaultBlockState()));
            pods[0] = TestEntities.create(PodRegistry.TUG, level);
            pods[0].setPos(Vec3.atBottomCenterOf(bed.offset(7, 1, 0)));
            pods[1] = TestEntities.create(PodRegistry.HAULER, level);
            pods[1].setPos(Vec3.atBottomCenterOf(bed));
            pods[1].setHull(0f);
            for (PodEntity pod : pods) {
                level.addFreshEntity(pod);
            }
            person.teleportTo(level, Vec3.atBottomCenterOf(bed.offset(4, 1, 0)), 180f, 0f);
            person.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            for (PodEntity pod : pods) {
                expect(helper, person.player().isWithinEntityInteractionRange(pod, 0), "%s is out of reach", pod);
                UseEntity.on(person.player(), level, InteractionHand.MAIN_HAND, pod);
            }
            expect(helper, PodTowing.isTowed(pods[1]), "the wreck took no cable: %s", person.actionBarMessages());
            expect(helper, person.player().startRiding(pods[0], true, false), "the pilot could not board");
            person.setInput(Inputs.JUMP);
        });
        TestTicks.each(helper, () -> {
            if (pods[0] == null || !pods[0].isAlive() || pods[1].getY() < bed.getY() + 3) {
                return;
            }
            expect(
                    helper,
                    pods[0].hull() == pods[0].maxHull() && PodTowing.isTowed(pods[1]) && Wrecks.isWreck(pods[1]),
                    "the tug has %s of %s hull",
                    pods[0].hull(),
                    pods[0].maxHull());
            pods[0].discard();
            pods[1].discard();
            helper.succeed();
        });
    }

    /** What is left of a pod down there stays: a wreck has no hull for the lava to take. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aWreckStaysInLayerSixsLava(GameTestHelper helper) {
        inLava(
                helper,
                X + 96,
                PodRegistry.HAULER,
                pod -> pod.setHull(0f),
                pod -> expect(
                        helper,
                        Wrecks.isWreck(pod) && !pod.isRemoved() && !pod.hullBurning(),
                        "a wreck in layer 6's lava is gone or burns"));
    }

    /** A radiator cuts what a slab of scoria costs, a thin hull is spared, and no other rock costs any. */
    @GameTest
    public void aBetterRadiatorCutsWhatHotRockCosts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        HotRockTuning tuning = HotRockTuning.DEFAULT;
        BlockState scoria = LayerBlocks.SCORIA.defaultBlockState();
        MockPlayer owner = MockPlayers.join(helper, "hot-rock-owner");
        PodEntity bare = TestEntities.create(PodRegistry.HAULER, level);
        expect(
                helper,
                Math.abs(HotRock.hullPerSlab(bare, scoria) - bare.maxHull() * tuning.mostShare()) < 1e-3f,
                "a stock hull of %s pays %s",
                bare.maxHull(),
                HotRock.hullPerSlab(bare, scoria));
        expect(helper, HotRock.hullPerSlab(bare, LayerBlocks.HORNFELS.defaultBlockState()) == 0f, "hornfels is hot");
        PodEntity thick = TestEntities.create(PodRegistry.HAULER, level);
        ScannerPods.fit(level.getServer(), owner.player(), thick, ComponentTrack.HULL, 5);
        float before = HotRock.hullPerSlab(thick, scoria);
        expect(helper, before == tuning.hullPerSlab().getFirst(), "a tier 5 hull pays %s", before);
        for (int tier = 1; tier <= 5; tier++) {
            ScannerPods.fit(level.getServer(), owner.player(), thick, ComponentTrack.RADIATOR, tier);
            float now = HotRock.hullPerSlab(thick, scoria);
            expect(helper, now < before, "radiator %s pays %s, the one under it %s", tier, now, before);
            before = now;
        }
        helper.succeed();
    }

    /** A Crawler with the same parts pays its share of the heat for a slab, and its hull is thicker too (ADR 0314). */
    @GameTest
    public void hotRockCostsACrawlerItsShare(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState scoria = LayerBlocks.SCORIA.defaultBlockState();
        MockPlayer owner = MockPlayers.join(helper, "hot-crawler-owner");
        PodEntity hauler = TestEntities.create(PodRegistry.HAULER, level);
        PodEntity crawler = TestEntities.create(PodRegistry.CRAWLER, level);
        for (PodEntity pod : List.of(hauler, crawler)) {
            ScannerPods.fit(level.getServer(), owner.player(), pod, ComponentTrack.HULL, 5);
        }
        for (int tier = 1; tier <= 5; tier++) {
            for (PodEntity pod : List.of(hauler, crawler)) {
                ScannerPods.fit(level.getServer(), owner.player(), pod, ComponentTrack.RADIATOR, tier);
            }
            float share = HotRock.hullPerSlab(crawler, scoria) / HotRock.hullPerSlab(hauler, scoria);
            expect(
                    helper,
                    Math.abs(share - CrawlerTuning.DEFAULT.heatShare()) < 1e-3f,
                    "with radiator %s a Crawler pays %s of a Hauler's",
                    tier,
                    share);
        }
        helper.succeed();
    }

    /** Over the last crust above layer 6 a crew is told once how hot it is below, and nobody higher up is. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aCrewIsToldOnceOverTheBreachHowHotItIsBelow(GameTestHelper helper) {
        int last = Zones.count(DEEP - 1) - 1;
        Zones.Span zone = Zones.span(TestLayers.band(helper.getLevel(), DEEP - 1), last);
        BlockPos higher = new BlockPos(X, zone.high() + 20, Z);
        BlockPos over = new BlockPos(X, zone.low() + 40, Z);
        ServerLevel level = helper.getLevel();
        MockPlayer person = MockPlayers.join(helper, "deep-lava-told");
        person.player().setPermanentlyInvulnerable(true);
        FarChunks.awaitEntityTicking(helper, level, higher, () -> {
            person.teleportTo(level, Vec3.atBottomCenterOf(higher), 0f, 0f);
            helper.startSequence()
                    .thenIdle(45)
                    .thenExecute(() -> {
                        expect(helper, told(person) == 0, "a crew far over the breach is told of the heat");
                        person.teleportTo(level, Vec3.atBottomCenterOf(over), 0f, 0f);
                    })
                    .thenIdle(65)
                    .thenExecute(() ->
                            expect(helper, told(person) == 2, "told %s lines over the breach, not two", told(person)))
                    .thenSucceed();
        });
    }

    private static long told(MockPlayer person) {
        return person.chatMessages().stream()
                .filter(message -> message.getContents() instanceof TranslatableContents contents
                        && contents.getKey().startsWith(TOLD))
                .count();
    }

    private static void expectLoss(GameTestHelper helper, PodEntity pod, float perSecond) {
        float due = ticks(pod) * perSecond / 20f;
        float lost = pod.maxHull() - pod.hull();
        expect(
                helper,
                Math.abs(lost - due) < 1e-3f * Math.max(1f, due),
                "%s ticks in lava took %s hull of %s, not %s",
                ticks(pod),
                lost,
                pod.maxHull(),
                due);
    }

    private static int ticks(PodEntity pod) {
        return POD_TICKS.getOrDefault(pod.getUUID(), 0);
    }

    /** Stands a pod of {@code type} in a lava cell in a room of layer 6, and runs {@code check} on it a while later. */
    private static void inLava(
            GameTestHelper helper,
            int x,
            EntityType<PodEntity> type,
            Consumer<PodEntity> ready,
            Consumer<PodEntity> check) {
        ServerLevel level = helper.getLevel();
        BlockPos feet = new BlockPos(x, CampaignBands.LAYER_6.maxY() - 40, Z);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            RoomCarver.carve(
                    level, feet.offset(-3, -1, -3), feet.offset(3, -1, 3), LayerBlocks.SCORIA.defaultBlockState());
            RoomCarver.carve(level, feet.offset(-3, 0, -3), feet.offset(3, 5, 3), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(feet, Blocks.LAVA.defaultBlockState());
            pod[0] = TestEntities.create(type, level);
            pod[0].setPos(Vec3.atBottomCenterOf(feet));
            pod[0].setHull(pod[0].maxHull());
            ready.accept(pod[0]);
            POD_TICKS.put(pod[0].getUUID(), 0);
            level.addFreshEntity(pod[0]);
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null || ticks(pod[0]) < BURN_TICKS) {
                return;
            }
            check.accept(pod[0]);
            POD_TICKS.remove(pod[0].getUUID());
            pod[0].discard();
            helper.succeed();
        });
    }
}
