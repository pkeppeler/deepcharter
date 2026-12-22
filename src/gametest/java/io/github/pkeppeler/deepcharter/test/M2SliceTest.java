package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.FounderStatue;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrderData;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ColonyChunks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.M2SliceEndState;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTest for #85: the scripted run of the evidence scenario {@code m2-slice}, without a client. Two players on one charter
 * do what the nine chapters ask, in the order the scenario does them, through the real terminals, pod events and crossings, and the
 * run ends in {@link M2SliceEndState}, which the scenario asks for too. Where the scenario drives a pod with keys, this test sets
 * the pod's state and runs the same trigger poll the game runs, as the tests of each chapter do. A chapter, directive or work order
 * added to the game fails this test until the slice covers it.
 */
public class M2SliceTest {
    static {
        M2SliceEndState.watchCrossings();
    }

    private static final double X = 9300.5;
    private static final double Z = 9300.5;
    private static final BlockPos TERMINAL = new BlockPos(0, 1, 0);
    private static final long FUNDS = 50_000;

    /**
     * The end state says whether a descent changed anyone's dimension: a crossing in place (both levels the same) passes it by, and one
     * that moved a player fails it before it looks at anything else. In the campaign world no crossing moves anyone (ADR 0061).
     */
    @GameTest
    public void theEndStateFailsWhenACrossingMovedAPlayer(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel campaign = TestLayers.level(server, 1);
        MockPlayer mock = MockPlayers.join(helper, "end-state-moved");
        try {
            mock.teleportTo(campaign, new Vec3(X, TestLayers.worldY(1, 40), Z), 0, 0);
            PodEntity pod = TestEntities.create(PodRegistry.POD, campaign);
            BreachEvents.CROSSED.invoker().onCrossed(mock.player(), campaign, campaign, 1, 2);
            CharterId charter = foundFor(helper, server, mock);
            AssertionError inPlace = endStateFailure(server, charter, pod);
            if (inPlace instanceof M2SliceEndState.PlayerMoved) {
                throw failure(helper, "a crossing in place counted as a move: %s", inPlace.getMessage());
            }
            BreachEvents.CROSSED.invoker().onCrossed(mock.player(), campaign, server.overworld(), 1, 2);
            AssertionError moved = endStateFailure(server, charter, pod);
            if (!(moved instanceof M2SliceEndState.PlayerMoved)) {
                throw failure(helper, "a crossing that moved a player passed: %s", moved);
            }
        } finally {
            M2SliceEndState.forgetCrossings(mock.player().getUUID());
            mock.leave();
        }
        helper.succeed();
    }

    /** A charter for the mock, so the end state, which looks only at that charter's players, sees it. */
    private static CharterId foundFor(GameTestHelper helper, MinecraftServer server, MockPlayer mock) {
        if (Charters.found(
                        server,
                        mock.player().getUUID(),
                        "End State " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding a charter for the end state's player should succeed");
        }
        return Charters.charterOfOrThrow(server, mock.player().getUUID())
                .orElseThrow()
                .id();
    }

    /** The end state's failure for a world where nothing of the slice was done; null when it does not fail. */
    private static @Nullable AssertionError endStateFailure(
            MinecraftServer server, CharterId charter, PodEntity prospector) {
        try {
            M2SliceEndState.require(server, charter, prospector);
            return null;
        } catch (AssertionError failure) {
            return failure;
        }
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 400)
    public void theScriptedSliceReachesItsEndState(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel one = TestLayers.level(server, 1);
        ServerLevel two = TestLayers.level(server, 2);
        AtomicInteger ready = new AtomicInteger();
        // The colony's chunk too: a pod there is found by its UUID, which a cable needs, only once the chunk
        // ticks entities.
        List<Awaited> awaited = List.of(
                new Awaited(one, BlockPos.containing(X, zoneY(one, 1, 2), Z)),
                new Awaited(two, BlockPos.containing(X, zoneY(two, 2, 2), Z)),
                new Awaited(
                        server.overworld(), Colony.placed(server).orElseThrow().center()),
                // The Host's chunk, whose displays the end state inspects: the colony's centre is in it, and this
                // names it.
                new Awaited(
                        server.overworld(),
                        Colony.anchor(server, ColonyAnchor.STATUE).orElseThrow()));
        Runnable allArrived = () -> runTheSlice(helper, server, one, two, awaited);
        Runnable arrived = () -> {
            if (ready.incrementAndGet() == awaited.size()) {
                allArrived.run();
            }
        };
        awaited.forEach(wait -> FarChunks.awaitEntityTicking(helper, wait.level(), wait.pos(), arrived));
    }

    /** A chunk that the test waits for, and lets go of when it is done (a chunk forced before the test, such as the pad's, stays). */
    private record Awaited(ServerLevel level, BlockPos pos) {
        void release(GameTestHelper helper) {
            FarChunks.release(helper, level, pos.getX() >> 4, pos.getZ() >> 4);
        }
    }

    private static double zoneY(ServerLevel level, int layer, int index) {
        LayerChain.Band band = TestLayers.band(level, layer);
        Zones.Span span = Zones.span(band, index);
        return span.low() + span.size() / 2.0;
    }

    private static void expectDone(GameTestHelper helper, java.util.Optional<TerminalRefusal> refusal, String what) {
        expect(helper, refusal.isEmpty(), "%s should succeed, was refused: %s", what, refusal);
    }

    private static void poll(PodEntity pod) {
        pod.tickCount = 0;
        PodEvents.AFTER_TICK.invoker().afterTick(pod);
    }

    private static void repair(GameTestHelper helper, ServerPlayer player, BlockPos terminal, TerminalType type) {
        TerminalBlock.place(helper.getLevel(), terminal, type.block().defaultBlockState(), 3);
        for (var part : type.parts()) {
            player.getInventory().add(new net.minecraft.world.item.ItemStack(part));
            expectDone(helper, TerminalParts.insert(player, terminal, part), "putting " + part + " into " + type.id());
        }
    }

    private static void runTheSlice(
            GameTestHelper helper, MinecraftServer server, ServerLevel one, ServerLevel two, List<Awaited> awaited) {
        // The statue's hands are shared with the world, so the test puts back what it found.
        WorldData.swap(server)
                .with(RepairState.TYPE, new RepairState())
                .with(HangarData.TYPE, new HangarData())
                .with(Serials.TYPE, new Serials())
                .with(WorkOrderData.TYPE, new WorkOrderData())
                .run(() -> {
                    boolean hadHands = !FounderStatue.hands(server).isEmpty();
                    List<PodEntity> pods = new ArrayList<>();
                    MockPlayer director = MockPlayers.join(helper, "Director");
                    MockPlayer crew = MockPlayers.join(helper, "Crew");
                    try {
                        ServerPlayer first = director.player();
                        ServerPlayer second = crew.player();
                        first.setGameMode(GameType.SURVIVAL);
                        second.setGameMode(GameType.SURVIVAL);
                        BlockPos terminal = helper.absolutePos(TERMINAL);
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        HandbookChaptersOneToFiveTest.stand(helper, crew, terminal);

                        // The charter: the director founds it, the crewmate joins, and it has money.
                        expect(
                                helper,
                                Charters.found(server, first.getUUID(), HandbookChaptersOneToFiveTest.uniqueName())
                                        .isEmpty(),
                                "founding should succeed");
                        CharterId charter = Charters.charterOfOrThrow(server, first.getUUID())
                                .orElseThrow()
                                .id();
                        expect(
                                helper,
                                Charters.apply(server, second.getUUID(), charter)
                                                .isEmpty()
                                        && Charters.approve(server, first.getUUID(), second.getUUID())
                                                .isEmpty()
                                        && Charters.deposit(server, charter, FUNDS)
                                                .isEmpty(),
                                "the crewmate should join the charter, which is then funded");

                        // Chapter 1.
                        for (var item : List.of(
                                HandbookChaptersOneToFiveTest.ours("fungal_stalk"),
                                Items.CRAFTING_TABLE,
                                Items.STONE_PICKAXE,
                                HandbookChaptersOneToFiveTest.ours("scrap_iron"),
                                Items.CHARCOAL,
                                Items.IRON_INGOT,
                                Items.TORCH)) {
                            HandbookChaptersOneToFiveTest.give(first, item);
                        }

                        // Chapter 2, and the repair station, which the hull repair of chapter 7 needs.
                        repair(helper, first, terminal, TerminalTypes.FUEL_PUMP);
                        repair(helper, first, terminal, TerminalTypes.ORE_PROCESSOR);
                        repair(helper, first, terminal, TerminalTypes.UPGRADE_TERMINAL);
                        repair(helper, first, terminal, TerminalTypes.REPAIR_STATION);

                        // Chapter 3: the hangar console, then boarding the Mole.
                        PodEntity mole = helper.spawn(PodRegistry.POD, 2, 1, 2);
                        pods.add(mole);
                        PodComponents.register(mole, charter);
                        // The Company's issue of the Mole, which the hangar fires (#2196).
                        HangarEvents.ISSUED.invoker().onIssued(server, second, mole);
                        expect(helper, first.startRiding(mole, true, false), "the player should board the Mole");
                        poll(mole);

                        // Chapter 4: the pump, flight, the bore and home.
                        first.stopRiding();
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                TerminalTypes.FUEL_PUMP.block().defaultBlockState(),
                                3);
                        mole.setPos(Vec3.atBottomCenterOf(terminal).add(2, 0, 2));
                        mole.setFuel(0f);
                        expectDone(
                                helper,
                                Terminals.act(first, terminal, FuelPump.FILL, new CompoundTag()),
                                "filling the tank");
                        first.startRiding(mole, true, false);
                        mole.setFlying(true);
                        poll(mole);
                        ColonySite.Placed colony = Colony.placed(server).orElseThrow();
                        mole.setFlying(false);
                        mole.setDrilling(true);
                        mole.setDrillDirection(Direction.DOWN);
                        mole.setPos(
                                mole.getX(), colony.groundY() - HandbookTuning.DEFAULT.drillDownBlocks(), mole.getZ());
                        poll(mole);
                        mole.setDrilling(false);
                        mole.setPos(Vec3.atBottomCenterOf(colony.center()));
                        poll(mole);

                        // Chapter 5: the drill puts ore in the bay (#853), sell ore, buy a part.
                        mole.cargo().tryAdd(mole, OreRegistry.stack(OreType.IRONIUM));
                        poll(mole);
                        first.stopRiding();
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        mole.setPos(Vec3.atBottomCenterOf(terminal).add(2, 0, 2));
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                                3);
                        first.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
                        expectDone(
                                helper,
                                Terminals.act(first, terminal, OreProcessor.SELL_INVENTORY, new CompoundTag()),
                                "selling the ore");

                        // Chapter 5 again: a part is bought at the upgrade terminal (tier 1 of every part is crafted,
                        // so the first purchase is a tier 2).
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                TerminalTypes.UPGRADE_TERMINAL.block().defaultBlockState(),
                                3);
                        CompoundTag args = new CompoundTag();
                        args.putString(UpgradeTerminal.TRACK_KEY, ComponentTrack.LIGHTS.id());
                        args.putInt(UpgradeTerminal.TIER_KEY, 2); // tier 1 is crafted and not sold (#536)
                        // Tier 2 is sold over the crafted tier 1 (#1610).
                        PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.LIGHTS, 1, charter));
                        expectDone(helper, Terminals.act(first, terminal, UpgradeTerminal.BUY, args), "buying lights");

                        // Chapter 6: a scanner unit is crafted and fitted to the Mole, then ore is in view from
                        // the pilot's seat.
                        HandbookChaptersOneToFiveTest.give(first, ScannerRegistry.SCANNER_UNIT);
                        first.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ScannerRegistry.SCANNER_UNIT));
                        expect(
                                helper,
                                UseEntity.on(first, mole.level(), InteractionHand.MAIN_HAND, mole)
                                        .consumesAction(),
                                "the scanner unit should fit the Mole");
                        BlockPos ore = mole.blockPosition().above(2);
                        helper.getLevel()
                                .setBlock(ore, net.minecraft.world.level.block.Blocks.GOLD_ORE.defaultBlockState(), 3);
                        expect(helper, first.startRiding(mole, true, false), "the player should board the Mole");
                        poll(mole);
                        // room-carver: removes a block this test placed itself in the overworld test structure, not
                        // layer rock
                        helper.getLevel()
                                .setBlock(ore, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);

                        // Chapter 7: the hull is repaired, and the crew reaches the Deep Claim.
                        first.stopRiding();
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                TerminalTypes.REPAIR_STATION.block().defaultBlockState(),
                                3);
                        mole.damageHull(mole.maxHull() / 2);
                        expectDone(
                                helper,
                                Terminals.act(first, terminal, RepairStation.REPAIR_TOTAL, new CompoundTag()),
                                "repairing the hull");
                        // The lava loop (#1667): the hopper fitted from its unit, a brick fused at the processor, and a
                        // slab lined from the seat.
                        PodComponents.install(
                                mole, ComponentItems.mint(server, ComponentTrack.SPOIL_HOPPER, 1, charter));
                        TerminalEvents.ACTED
                                .invoker()
                                .onActed(server, TerminalTypes.ORE_PROCESSOR, first, OreProcessor.FUSE_SPOIL);
                        PodLining.modify(mole, state -> new PodLining.State(0, 3, 1, false, false));
                        expect(helper, first.startRiding(mole, true, false), "the player should board the Mole");
                        poll(mole);
                        first.stopRiding();
                        // The descent starts in the surface band of the campaign level and passes into layer 1
                        // in place.
                        director.teleportTo(
                                one,
                                new Vec3(
                                        X,
                                        TestLayers.band(one, TestLayers.SURFACE).minY() + 6,
                                        Z),
                                0,
                                0);
                        BreachEvents.CROSSED.invoker().onCrossed(first, one, one, TestLayers.SURFACE, 1);
                        director.teleportTo(one, new Vec3(X, zoneY(one, 1, 2), Z), 0, 0);
                        HandbookTriggers.pollPlayer(server, first);

                        // Chapter 8: the first descent into the Old Workings.
                        BreachEvents.CROSSED.invoker().onCrossed(first, one, two, 1, 2);

                        // Chapter 9: find the wreck, tow it into the colony, restore it at the hangar, and fly it to
                        // the floor.
                        director.teleportTo(two, new Vec3(X, zoneY(two, 2, 2), Z), 0, 0);
                        PodEntity wreck = pod(
                                helper,
                                two,
                                PodRegistry.PROSPECTOR,
                                new Vec3(X + HandbookTuning.DEFAULT.findProspectorBlocks() / 2.0, zoneY(two, 2, 2), Z));
                        pods.add(wreck);
                        wreck.damageHull(wreck.maxHull());
                        HandbookTriggers.pollPlayer(server, first);

                        // The wreck found in layer 2 and the one towed into the colony are made apart: a crossing makes
                        // a pod anew, and nothing here follows it.
                        wreck = helper.spawn(PodRegistry.PROSPECTOR, 6, 1, 6);
                        pods.add(wreck);
                        wreck.damageHull(wreck.maxHull());
                        director.teleportTo(server.overworld(), Vec3.atBottomCenterOf(colony.center()), 0, 0);
                        PodEntity tower = helper.spawn(PodRegistry.POD, 4, 1, 4);
                        pods.add(tower);
                        PodComponents.register(tower, charter);
                        tower.setPos(Vec3.atBottomCenterOf(colony.center()));
                        wreck.setPos(Vec3.atBottomCenterOf(colony.center()).add(2, 0, 0));
                        PodTowing.attach(tower, wreck);
                        expect(helper, first.startRiding(tower, true, false), "the player should board the tower");
                        poll(wreck);
                        first.stopRiding();
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);

                        // The hangar console restores it, for money and the Einsteinium of its bay's locker (#1679).
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                HangarTerminal.TYPE.block().defaultBlockState(),
                                3);
                        wreck.setPos(Vec3.atBottomCenterOf(terminal).add(3, 0, 3));
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        first.getInventory().add(OreRegistry.stack(OreType.EINSTEINIUM));
                        expectDone(
                                helper,
                                Terminals.act(first, terminal, HangarTerminal.RESTORE_WRECK, new CompoundTag()),
                                "restoring the wreck");

                        PodEntity restored = (PodEntity) Objects.requireNonNull(
                                wreck.teleport(new net.minecraft.world.level.portal.TeleportTransition(
                                        two,
                                        new Vec3(X, zoneY(two, 2, 2), Z),
                                        Vec3.ZERO,
                                        0f,
                                        0f,
                                        net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING)),
                                "the restored wreck did not teleport");
                        director.teleportTo(two, new Vec3(X, zoneY(two, 2, 2), Z), 0, 0);
                        expect(
                                helper,
                                first.startRiding(restored, true, false),
                                "the player should board the restored Prospector");
                        HandbookTriggers.pollPlayer(server, first);
                        expect(
                                helper,
                                second.startRiding(restored, true, false),
                                "the crewmate should take the navigator's seat");
                        first.stopRiding();
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        second.stopRiding();

                        // The Founder's hands: the player hands in four, the crewmate six.
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                                3);
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        HandbookChaptersOneToFiveTest.stand(helper, crew, terminal);
                        for (int i = 0; i < 4; i++) {
                            first.getInventory().add(OreRegistry.stack(OreType.BRONZIUM));
                        }
                        for (int i = 0; i < 6; i++) {
                            second.getInventory().add(OreRegistry.stack(OreType.BRONZIUM));
                        }
                        CompoundTag order = new CompoundTag();
                        order.putString(
                                WorkOrders.ORDER_KEY,
                                WorkOrder.FOUNDERS_HANDS.id().toString());
                        expectDone(
                                helper,
                                Terminals.act(first, terminal, WorkOrders.DELIVER, order),
                                "the player's delivery");
                        expectDone(
                                helper,
                                Terminals.act(second, terminal, WorkOrders.DELIVER, order),
                                "the crewmate's delivery");

                        try {
                            M2SliceEndState.require(server, charter, restored);
                        } catch (AssertionError open) {
                            throw helper.assertionException(
                                    net.minecraft.network.chat.Component.literal(String.valueOf(open.getMessage())));
                        }
                        pods.add(restored);
                        helper.succeed();
                    } finally {
                        pods.forEach(PodEntity::discard);
                        director.leave();
                        crew.leave();
                        ColonyChunks.removeHands(server);
                        if (hadHands) {
                            FounderStatue.restoreHands(server);
                        }
                        awaited.forEach(wait -> wait.release(helper));
                    }
                });
    }

    private static PodEntity pod(
            GameTestHelper helper, ServerLevel level, net.minecraft.world.entity.EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level, EntitySpawnReason.TRIGGERED);
        expect(helper, pod != null, "the pod should be made");
        pod.setPos(at);
        expect(helper, level.addFreshEntity(pod), "the world should accept the pod at %s", at);
        return pod;
    }
}
