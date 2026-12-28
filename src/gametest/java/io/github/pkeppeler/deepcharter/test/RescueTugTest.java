package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.TugTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1627, the rescue tug (ADR 0129): one seat, no drill, a fuel tank its one kind of part, a
 * cable for any pod a Mole can tow (#2276) at one load whatever it holds, lost and not wrecked when its hull runs
 * out, what it carries dropped, and fuel burned as any pod burns it, to a dry, stranded tank. {@link
 * RescueTugHangarTest} has the purchase, the bay and the dock.
 *
 * <p>The range test drives the real tug up a room of layer 1 with a wreck in tow and measures the litres a metre; from
 * that, the tank tiers are held to the depths they are tuned for (a model, with its assumptions named there).
 */
public class RescueTugTest {
    private static final int ROOM_X = 27000;
    private static final int ROOM_Z = 27000;
    private static final int ROOM_SIDE = 12;
    private static final int ROOM_HEIGHT = 45;
    private static final int ROOM_FLOOR = TestLayers.worldY(1, 60);
    /**
     * Blocks the tug must climb before the burn is measured, so its rotor has reached its speed, and before it stops.
     */
    private static final double CLIMB_START = 2;

    private static final double CLIMB_END = 38;
    /** Seconds of driving the range model adds to each round trip, to find the wreck along the bores. */
    private static final float SEARCH_SECONDS = 60f;
    /** Ticks after which a mock has recorded a line the server sent it, and a retired tug is gone. */
    private static final int MESSAGE_TICKS = 4;
    /** Ticks after which a refused pilot has been sent the drill line. */
    private static final int LINE_TICKS = 81;
    /** Ticks a dry tug's pilot sits aboard before the test looks. */
    private static final int DRY_TICKS = 40;

    private static final float EPSILON = 1e-4f;

    @GameTest
    public void aTugHasOneSeatTakesOnlyAFuelTankAndFitsEveryBore(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        MockPlayer pilot = MockPlayers.join(helper, "tug-pilot");
        MockPlayer second = MockPlayers.join(helper, "tug-stowaway");
        try {
            Chassis chassis = tug.chassis();
            expect(
                    helper,
                    chassis.isTug()
                            && chassis.seats() == 1
                            && chassis.takes(ComponentTrack.FUEL_TANK)
                            && !chassis.takes(ComponentTrack.DRILL)
                            && tug.getBbWidth() == 0.95f
                            && tug.getBbHeight() == 1.9f
                            && chassis.boreWidth() == 1,
                    "the tug is one seat, a fuel tank its only part, in a 0.95 x 1.9 hitbox, got %s",
                    chassis);
            expect(
                    helper,
                    !Chassis.all().contains(chassis),
                    "the tug is no working chassis: Chassis.all() leaves it out");
            expect(helper, Chassis.drawn().contains(chassis), "the tug is drawn, so it has a look and a model");
            expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
            expect(
                    helper,
                    !second.player().startRiding(tug, true, false)
                            && tug.getPassengers().size() == 1,
                    "a second player finds no seat, the tug carries %s",
                    tug.getPassengers());
            CharterId charter = foundCharter(helper, pilot);
            PodComponents.register(tug, charter);
            PartFitting.Fittable drill = new PartFitting.Fittable(ComponentTrack.DRILL, 1, Optional.empty());
            expect(
                    helper,
                    PartFitting.check(pilot.player(), tug, drill)
                            .equals(Optional.of(PartFitting.Refusal.TUG_TANK_ONLY)),
                    "a drill unit is refused on a tug, got %s",
                    PartFitting.check(pilot.player(), tug, drill));
            PartFitting.Fittable tank = new PartFitting.Fittable(ComponentTrack.FUEL_TANK, 1, Optional.empty());
            expect(
                    helper,
                    PartFitting.check(pilot.player(), tug, tank).isEmpty(),
                    "a fuel tank unit fits a tug, got %s",
                    PartFitting.check(pilot.player(), tug, tank));
            helper.succeed();
        } finally {
            pilot.leave();
            second.leave();
            tug.discard();
            clearFloor(helper);
        }
    }

    /** A tug's tank is a share of what the fuel tank part holds at every tier, up to the tug's cap of 3. */
    @GameTest
    public void aTugsTankIsAShareOfThePartsTankAtEveryTier(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        MockPlayer owner = MockPlayers.join(helper, "tug-tanks");
        try {
            CharterId charter = foundCharter(helper, owner);
            PodComponents.register(tug, charter);
            float share = TugTuning.DEFAULT.tankShare();
            for (int tier = 0; tier <= Chassis.TUG.tierCap(); tier++) {
                if (tier > 0) {
                    ItemStack part =
                            ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.FUEL_TANK, tier, charter);
                    PodComponents.install(tug, part);
                }
                float tugTank = PodStats.of(tug).tankLitres();
                // The part's own ladder, not a Mole's tank: a Mole holds a tier 3 tank to its cap of 2.
                float expected = PodStats.base().tankLitres()
                        * UpgradeTuning.DEFAULT.ratio(ComponentTrack.FUEL_TANK, tier)
                        * share;
                expect(
                        helper,
                        Math.abs(tugTank - expected) < EPSILON,
                        "with a tier %s tank the tug holds %s L, not %s: %s of the part's tank",
                        tier,
                        tugTank,
                        expected,
                        share);
            }
            helper.succeed();
        } finally {
            owner.leave();
            tug.discard();
            clearFloor(helper);
        }
    }

    @GameTest(maxTicks = LINE_TICKS + 20)
    public void aTugsPilotCannotDrillAndIsToldWhy(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        MockPlayer pilot = MockPlayers.join(helper, "tug-driller");
        expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
        // Sprint with no direction held is the drill's key for down.
        pilot.setInput(Inputs.SPRINT);
        helper.runAfterDelay(LINE_TICKS, () -> {
            try {
                expect(
                        helper,
                        helper.getBlockState(new BlockPos(1, 1, 1)).is(Blocks.STONE) && !tug.drilling(),
                        "the tug must not bore the floor under it, it drills %s",
                        tug.drilling());
                expectTold(helper, pilot.actionBarMessages(), "deepcharter.pod.tug.no_drill");
                helper.succeed();
            } finally {
                pilot.leave();
                tug.discard();
                clearFloor(helper);
            }
        });
    }

    /** #2276: a tug tows any pod a Mole can, a working one too, at the one load whatever that pod holds. */
    @GameTest
    public void aTugTowsAWorkingPodAndAWreckAtOneLoadWhateverTheyHold(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        PodEntity working = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 1.5));
        PodEntity wreck = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 5.5));
        wreck.damageHull(wreck.maxHull());
        working.setFuel(0f);
        working.setStranded(true);
        while (HoldLoads.add(working, OreRegistry.stack(OreType.values()[0]))) {
            // Fill the hold.
        }
        MockPlayer person = MockPlayers.join(helper, "tug-hooker");
        Runnable end = () -> {
            person.leave();
            tug.discard();
            working.discard();
            wreck.discard();
            clearFloor(helper);
        };
        try {
            person.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            expect(
                    helper,
                    PodTowing.refusal(tug, wreck).isEmpty()
                            && PodTowing.refusal(tug, working).isEmpty(),
                    "a tug may tow a wreck and a working pod, got %s and %s",
                    PodTowing.refusal(tug, wreck),
                    PodTowing.refusal(tug, working));
            expect(helper, use(person, tug) == InteractionResult.SUCCESS, "picking the tug on foot works");
            expect(helper, use(person, working) == InteractionResult.SUCCESS, "the tug hooks the working pod");
            expect(helper, PodTowing.towerId(working).equals(Optional.of(tug.getUUID())), "it hangs from the tug");
            expect(
                    helper,
                    Math.abs(PodEvents.extraMass(tug) - TugTuning.DEFAULT.towLoad()) < EPSILON,
                    "a loaded pod weighs the tug's tow load %s, it weighs %s",
                    TugTuning.DEFAULT.towLoad(),
                    PodEvents.extraMass(tug));
            helper.succeed();
        } finally {
            end.run();
        }
    }

    /** A tug is no lift for a pod loaded past what that pod can climb with: the line says how much to take out. */
    @GameTest
    public void aTugRefusesAWorkingPodTooHeavyToClimbAndTowsItWrecked(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        PodEntity heavy = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 1.5));
        float limit = PodLoad.of(heavy).climbLimit();
        expect(helper, HoldLoads.add(heavy, OreRegistry.stack(OreType.values()[0]), limit + 4), "loading");
        try {
            expect(
                    helper,
                    PodTowing.refusal(tug, heavy).equals(Optional.of(PodTowing.Refusal.TOO_HEAVY_FOR_TUG)),
                    "a tug refuses a pod over its own limit, got %s",
                    PodTowing.refusal(tug, heavy));
            Component line = PodTowing.Refusal.TOO_HEAVY_FOR_TUG.message(heavy);
            expect(
                    helper,
                    line.getContents() instanceof TranslatableContents told
                            && told.getArgs().length == 3
                            && told.getArgs()[2].equals(5),
                    "the line says to take 5 out, got %s",
                    line);
            heavy.damageHull(heavy.maxHull());
            expect(helper, PodTowing.refusal(tug, heavy).isEmpty(), "a wreck is towed whatever it holds");
            helper.succeed();
        } finally {
            tug.discard();
            heavy.discard();
            clearFloor(helper);
        }
    }

    /** The rules on whose pod may be towed are the same for a tug as for a Mole. */
    @GameTest
    public void aTugTowsNoPodOfAnotherCharter(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        PodEntity theirs = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 1.5));
        MockPlayer mine = MockPlayers.join(helper, "tug-mine");
        MockPlayer other = MockPlayers.join(helper, "tug-theirs");
        try {
            PodComponents.register(tug, foundCharter(helper, mine));
            PodComponents.register(theirs, foundCharter(helper, other));
            mine.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            expect(helper, use(mine, tug) == InteractionResult.SUCCESS, "picking the own tug");
            expect(helper, use(mine, theirs) == InteractionResult.FAIL, "another charter's working pod is refused");
            expect(helper, !PodTowing.isTowed(theirs), "it stays off the cable");
            helper.succeed();
        } finally {
            mine.leave();
            other.leave();
            tug.discard();
            theirs.discard();
            clearFloor(helper);
        }
    }

    @GameTest
    public void aTugWhoseHullRunsOutIsLostLeavesNoWreckAndDropsWhatItCarried(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        PodEntity wreck = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 5.5));
        wreck.damageHull(wreck.maxHull());
        PodTowing.attach(tug, wreck);
        MockPlayer pilot = MockPlayers.join(helper, "tug-lost");
        AABB around = tug.getBoundingBox().inflate(2);
        OreType ore = OreType.values()[0];
        Runnable end = () -> {
            pilot.leave();
            tug.discard();
            wreck.discard();
            helper.getLevel().getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);
            clearFloor(helper);
        };
        try {
            CharterId charter = foundCharter(helper, pilot);
            PodComponents.register(tug, charter);
            PodFuelSlot.container(tug).setItem(0, new ItemStack(Items.COAL, 5));
            expect(helper, HoldLoads.add(tug, OreRegistry.stack(ore)), "the tug's hold takes an ore");
            PodLining.modify(tug, state -> LiningStocks.state(0, 3, 0, false, false));
            expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
            tug.damageHull(tug.maxHull());
            expect(helper, !PodTowing.isTowed(wreck), "the wreck it towed is off the cable");
            expect(
                    helper,
                    HangarData.readable(helper.getLevel().getServer())
                            .flatMap(data -> data.slotOf(pilot.player().getUUID()))
                            .isEmpty(),
                    "the tug held no Mole place for its pilot");
            expect(helper, !pilot.player().isAlive(), "the pilot meets a wrecked pod's crew's fate");
        } catch (RuntimeException failed) {
            end.run();
            throw failed;
        }
        // The tug goes at the end of its tick, and the mock records what it was told a tick after.
        helper.runAfterDelay(MESSAGE_TICKS, () -> {
            try {
                List<PodEntity> tugs = helper.getLevel()
                        .getEntitiesOfClass(PodEntity.class, around, pod -> pod.getType() == PodRegistry.TUG);
                expect(helper, tug.isRemoved() && tugs.isEmpty(), "the tug is gone and leaves no wreck: %s", tugs);
                List<ItemStack> dropped = helper.getLevel().getEntitiesOfClass(ItemEntity.class, around).stream()
                        .map(ItemEntity::getItem)
                        .toList();
                expect(
                        helper,
                        dropped.stream().anyMatch(stack -> stack.is(Items.COAL) && stack.getCount() == 5)
                                && dropped.stream().anyMatch(stack -> stack.is(OreRegistry.item(ore)))
                                && dropped.stream()
                                        .anyMatch(stack -> stack.is(SlagBrick.item()) && stack.getCount() == 3),
                        "the fuel slot's coal, the hold's ore and the rack's brick drop where the tug was lost, dropped %s",
                        dropped);
                expectTold(helper, pilot.chatMessages(), "deepcharter.wreck.tug_lost");
                helper.succeed();
            } finally {
                end.run();
            }
        });
    }

    /** A tug burns fuel as any pod does: no reserve is kept, and a dry tug strands, dark, until it is refuelled. */
    @GameTest(maxTicks = DRY_TICKS + 20)
    public void aTugBurnsItsTankDryAndStrandsAsAnyPodDoes(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        MockPlayer pilot = MockPlayers.join(helper, "tug-dry");
        expect(helper, pilot.player().startRiding(tug, true, false), "the pilot boards the tug");
        // A sliver: a few ticks of idling burns it.
        tug.setFuel(0.01f);
        helper.runAfterDelay(DRY_TICKS, () -> {
            try {
                expect(
                        helper,
                        tug.fuel() == 0f && tug.stranded() && !PodEvents.isPowered(tug),
                        "a tug idling on a sliver of fuel runs dry and strands, has %s%%, stranded %s",
                        tug.fuel(),
                        tug.stranded());
                helper.succeed();
            } finally {
                pilot.leave();
                tug.discard();
                clearFloor(helper);
            }
        });
    }

    /**
     * The tug's range, measured and modelled. Measured: the litres a metre a tug burns climbing a room of layer 1 with
     * a wreck in tow. Modelled from it, for a wreck at the floor of each layer: the way down costs what the way up does
     * (the pilot feathers the rotor), and {@link #SEARCH_SECONDS} of driving finds the wreck. A stock tug makes the
     * round trip to layer 1's floor and not layer 2's; a tier 2 tank makes layer 2's, a tier 3 tank the last layer's,
     * and so does a stock tank with a full fuel can.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aTugsTankTiersReachTheLayersTheyAreTunedFor(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 start = room(level);
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        float[] from = {Float.NaN, Float.NaN};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            pods[0] = spawn(level, PodRegistry.TUG, start);
            pods[1] = spawn(level, PodRegistry.POD, start.add(0, 0, 4));
            pods[1].damageHull(pods[1].maxHull());
            PodTowing.attach(pods[0], pods[1]);
            pilot[0] = MockPlayers.join(level.getServer(), "tug-climber", level, start);
            expect(helper, pilot[0].player().startRiding(pods[0], true, false), "the pilot boards the tug");
            pilot[0].setInput(Inputs.JUMP);
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            if (tug == null) {
                return;
            }
            try {
                double climbed = tug.getY() - start.y;
                if (Float.isNaN(from[0])) {
                    if (climbed >= CLIMB_START) {
                        from[0] = litres(tug);
                        from[1] = (float) tug.getY();
                    } else if (tug.tickCount > 100) {
                        throw failure(helper, "a tug with a wreck in tow must climb, it is %s up", climbed);
                    }
                    return;
                }
                if (climbed < CLIMB_END) {
                    if (tug.tickCount > 250) {
                        throw failure(helper, "the tug should have climbed %s blocks, it is %s up", CLIMB_END, climbed);
                    }
                    return;
                }
                PodStats stats = PodStats.of(tug);
                float perMetre = (from[0] - litres(tug)) / (float) (tug.getY() - from[1]);
                expect(helper, perMetre > 0f, "the climb burns fuel, %s L a metre", perMetre);
                float search = SEARCH_SECONDS * stats.movingLitresPerSecond();
                float stock = stats.tankLitres();
                UpgradeTuning upgrades = UpgradeTuning.DEFAULT;
                float tierTwo = stock * upgrades.ratio(ComponentTrack.FUEL_TANK, 2);
                float tierThree = stock * upgrades.ratio(ComponentTrack.FUEL_TANK, 3);
                expectReach(helper, "a stock tug", stock, perMetre, search, 1, true);
                expectReach(helper, "a stock tug", stock, perMetre, search, 2, false);
                expectReach(helper, "a tier 2 tank", tierTwo, perMetre, search, 2, true);
                expectReach(helper, "a tier 3 tank", tierThree, perMetre, search, CampaignBands.lastLayer(), true);
                // What the write-off screen promises (#2267): a stock tug and a full fuel can bring a wreck home from
                // layers 2 to 5, and with a second can from layer 6 (#2717), and the cans do not pin the tug that tows.
                FuelTuning.Can can = FuelTuning.DEFAULT.can();
                for (int layer = 2; layer <= CampaignBands.lastLayer(); layer++) {
                    int cans = layer <= 5 ? 1 : 2;
                    expectReach(
                            helper,
                            "a stock tug with %d full cans".formatted(cans),
                            stock + cans * can.litres(),
                            perMetre,
                            search,
                            layer,
                            true);
                }
                expectReach(helper, "a stock tug with one full can", stock + can.litres(), perMetre, search, 6, false);
                float load = TugTuning.DEFAULT.towLoad() + 2 * can.fullMass();
                float limit = PodLoad.of(tug, stats).climbLimit();
                expect(helper, load < limit, "a tow and two full cans weigh %s, the tug climbs with %s", load, limit);
                end(pods, pilot);
                helper.succeed();
            } catch (RuntimeException failed) {
                end(pods, pilot);
                throw failed;
            }
        });
    }

    /** The saved launch mark survives a save and a load, so a restart mid-trip still docks the tug. */
    @GameTest
    public void aTugsLaunchMarkSurvivesASaveAndALoad(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        PodTug.markLaunched(tug);
        ServerLevel level = helper.getLevel();
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        tug.saveWithoutId(output);
        tug.discard();
        CompoundTag saved = output.buildResult();
        PodEntity loaded = (PodEntity) EntityType.create(
                        PodRegistry.TUG,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved tug did not load"));
        try {
            expect(helper, PodTug.launched(loaded), "a launched tug is still launched after a save and a load");
            expect(helper, loaded.chassis().isTug(), "it loads as a tug");
            helper.succeed();
        } finally {
            loaded.discard();
            clearFloor(helper);
        }
    }

    /**
     * A launch mark of another version is kept as it was read and never throws: such a tug reads as never launched, so
     * it never docks, and it still ticks.
     */
    @GameTest
    public void aTugsLaunchMarkOfAnotherVersionIsKeptAndNeverThrows(GameTestHelper helper) {
        floor(helper);
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 2, 1.5));
        try {
            UnreadableChecks.makeUnreadable(tug, PodTug.STATE);
            UnreadableChecks.assertNoThrow(
                    helper,
                    "rescue tug",
                    Map.of(
                            "launched", () -> PodTug.launched(tug),
                            "mark launched", () -> PodTug.markLaunched(tug),
                            "the tick", () -> PodEvents.AFTER_TICK.invoker().afterTick(tug),
                            "the stats", () -> PodStats.of(tug)));
            expect(
                    helper,
                    tug.getAttached(PodTug.STATE) instanceof Versioned.Unreadable<PodTug.State>
                            && !PodTug.launched(tug),
                    "an unreadable launch mark is left as it was read, and reads as not launched");
            helper.succeed();
        } finally {
            tug.discard();
            clearFloor(helper);
        }
    }

    /** The handbook's tug page takes the price from the tuning, so a retune cannot leave the text behind. */
    @GameTest
    public void theHandbookTugPageQuotesTheTunedPrice(GameTestHelper helper) {
        String page = HandbookChaptersOneToFiveTest.lang()
                .get("deepcharter.handbook.chapter.deepcharter.fuel_is_life.text.5")
                .getAsString();
        expect(helper, page.contains("$%s"), "the tug page takes its price as an argument");
        expect(helper, !page.contains("RANGE"), "the tug page names no RANGE tab: the tug shows fuel as a Mole does");
        helper.succeed();
    }

    private static void expectReach(
            GameTestHelper helper, String what, float tank, float perMetre, float search, int layer, boolean reaches) {
        int depth = LayerTuning.DEFAULT.seaLevel() - CampaignBands.layer(layer).minY();
        float trip = 2 * depth * perMetre + search;
        expect(
                helper,
                (tank >= trip) == reaches,
                "%s of %s L %s the round trip to layer %s's floor, %s m down, which takes %s L",
                what,
                tank,
                reaches ? "should make" : "should not make",
                layer,
                depth,
                trip);
    }

    private static float litres(PodEntity tug) {
        return tug.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(tug).tankLitres();
    }

    /** The test's room: a stone bed and open air over it; returns the middle of its floor. */
    private static Vec3 room(ServerLevel level) {
        int x = ROOM_X;
        RoomCarver.carve(
                level, x, x + ROOM_SIDE, ROOM_FLOOR - 2, ROOM_FLOOR - 1, ROOM_Z, ROOM_Z + ROOM_SIDE, Blocks.STONE);
        RoomCarver.carve(
                level, x, x + ROOM_SIDE, ROOM_FLOOR, ROOM_FLOOR + ROOM_HEIGHT, ROOM_Z, ROOM_Z + ROOM_SIDE, Blocks.AIR);
        return new Vec3(x + ROOM_SIDE / 2 + 0.5, ROOM_FLOOR, ROOM_Z + ROOM_SIDE / 2 + 0.5);
    }

    private static PodEntity spawn(ServerLevel level, EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static void end(PodEntity[] pods, MockPlayer[] pilot) {
        if (pilot[0] != null) {
            pilot[0].leave();
        }
        for (PodEntity pod : pods) {
            if (pod != null) {
                pod.discard();
            }
        }
    }

    private static InteractionResult use(MockPlayer person, PodEntity pod) {
        return UseEntity.on(person.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    private static CharterId foundCharter(GameTestHelper helper, MockPlayer founder) {
        if (Charters.found(
                        helper.getLevel().getServer(),
                        founder.player().getUUID(),
                        "Tug Test " + founder.player().getUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        return Charters.charterOfOrThrow(
                        helper.getLevel().getServer(), founder.player().getUUID())
                .orElseThrow()
                .id();
    }

    private static void expectTold(GameTestHelper helper, List<Component> told, String key) {
        expect(
                helper,
                told.stream()
                        .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals(key)),
                "the player should be told %s, was told %s",
                key,
                told);
    }

    /** A stone floor under the test's pods, at y 1 of the structure. */
    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private static void clearFloor(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.AIR);
            }
        }
    }
}
