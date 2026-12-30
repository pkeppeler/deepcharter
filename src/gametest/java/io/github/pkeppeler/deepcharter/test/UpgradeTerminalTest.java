package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.pod.TugTuning;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.DriveAway;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.upgrade.TierRefusal;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeRefusal;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeStat;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #73: a purchase debits the price less the trade-in of the part it replaces, which is used up
 * (#1661); a new hull refills the hull and a new tank the fuel; a tier above the pod's cap is refused (#1672); tiers
 * are sold in order from tier 1 (#1610, #2195); a refused purchase changes nothing.
 *
 * <p>Every purchase goes through {@link Terminals#act}, so the checks of the terminal framework apply. The town's power
 * is swapped on for the length of a test, which does all its work in its first tick.
 */
public class UpgradeTerminalTest {
    private static final AtomicInteger CHARTERS = new AtomicInteger();
    private static final float EPSILON = 0.001f;
    private static final BlockPos TERMINAL = new BlockPos(0, 1, 0);

    /** A founded charter with a mock player standing at the terminal and a pod of the charter parked beside it. */
    private record Scene(MockPlayer mock, ServerPlayer player, CharterId charter, BlockPos terminal, PodEntity pod) {}

    /**
     * #1661: the old part is traded in, used up for a quarter of its price off the new one; nothing drops or is given.
     */
    @GameTest
    public void anUpgradeTradesInTheOldPartForAQuarterOfItsPrice(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000, PodRegistry.PROSPECTOR);
            try {
                int carriedBefore = carried(scene.player());
                fitUnit(helper, scene, ComponentTrack.HULL);
                expectDone(helper, buy(scene, ComponentTrack.HULL, 2), "buying a tier 2 hull over the tier 1");
                // Tier 1 is $500, so a quarter of it comes off.
                expectEqual(
                        helper, "account after the 1,000 hull less the 125 trade-in", 9_125, balance(helper, scene));
                PartLabel first =
                        PodComponents.partOf(scene.pod(), ComponentTrack.HULL).orElseThrow();
                if (first.tier() != 2 || !first.charter().equals(scene.charter())) {
                    throw failure(helper, "the hull should be a tier 2 part of the charter, got %s", first);
                }

                expectEqual(
                        helper,
                        "a tier 2 hull trades in for a quarter of its $1,000",
                        250,
                        UpgradeTuning.DEFAULT.tradeInCredit(ComponentTrack.HULL, 2));
                expectDone(helper, buy(scene, ComponentTrack.HULL, 3), "buying a tier 3 hull");
                expectEqual(
                        helper, "account after the 4,200 hull less the 250 trade-in", 5_175, balance(helper, scene));
                PartLabel second =
                        PodComponents.partOf(scene.pod(), ComponentTrack.HULL).orElseThrow();
                if (second.tier() != 3 || second.serial().equals(first.serial())) {
                    throw failure(helper, "the hull should be a new tier 3 part, got %s after %s", second, first);
                }
                if (!drops(helper, scene).isEmpty() || carried(scene.player()) != carriedBefore) {
                    throw failure(
                            helper,
                            "a traded-in part is used up: dropped %s, carried %s of %s",
                            drops(helper, scene),
                            carried(scene.player()),
                            carriedBefore);
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void aNewHullRefillsTheHullAndANewTankRefillsTheFuel(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            PodEntity pod = scene.pod();
            try {
                // The shared install keeps litres and damage: only a purchase refills.
                pod.setHull(40f);
                pod.setFuel(30f);
                PodComponents.install(
                        pod,
                        ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.HULL, 1, scene.charter()));
                expectEqual(helper, "a plain install keeps the damage", 40f + 80f, pod.hull());
                expectEqual(helper, "a plain install keeps the fuel", 30f, pod.fuel());

                pod.setHull(40f);
                expectDone(helper, buy(scene, ComponentTrack.HULL, 2), "buying a hull");
                expectEqual(helper, "hull refilled to the new maximum", 350f, pod.hull());
                expectEqual(helper, "a hull does not refill the tank", 30f, pod.fuel());

                pod.setHull(50f);
                fitUnit(helper, scene, ComponentTrack.FUEL_TANK);
                pod.setFuel(30f);
                expectDone(helper, buy(scene, ComponentTrack.FUEL_TANK, 2), "buying a tank");
                expectEqual(helper, "tank refilled", 100f, pod.fuel());
                expectEqual(helper, "a tank does not repair the hull", 50f, pod.hull());
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void aNewHullDoesNotRepairAWreck(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                fitUnit(helper, scene, ComponentTrack.HULL);
                scene.pod().setHull(0f);
                expectDone(helper, buy(scene, ComponentTrack.HULL, 2), "buying a hull for a wreck");
                expectEqual(helper, "a wreck stays a wreck", 0f, scene.pod().hull());
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #1672: the terminal does not sell a tier above the pod's chassis cap, and says the cap and the chassis that takes
     * it.
     */
    @GameTest
    public void aTierAboveTheCapIsRefusedNamingTheCapAndTheChassis(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 50_000);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                fitUnit(helper, scene, ComponentTrack.ENGINE);
                expectDone(helper, buy(scene, ComponentTrack.ENGINE, 2), "buying a tier 2 engine for a Mole");
                long before = balance(helper, scene);
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.ENGINE, 3),
                        "a tier 3 engine for a Mole");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.ENGINE, 3),
                        Optional.of(Component.translatable(
                                "deepcharter.upgrade.refusal.over_cap",
                                2,
                                3,
                                Component.translatable("deepcharter.chassis.prospector"))),
                        "the reason names the Mole's cap and the Prospector");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.ENGINE, 4),
                        Optional.of(Component.translatable(
                                "deepcharter.upgrade.refusal.over_cap",
                                2,
                                4,
                                Component.translatable("deepcharter.chassis.badger"))),
                        "the reason for tier 4 names the Badger, the smallest chassis that takes it");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.ENGINE, 5),
                        Optional.of(Component.translatable(
                                "deepcharter.upgrade.refusal.over_cap",
                                2,
                                5,
                                Component.translatable("deepcharter.chassis.hauler"))),
                        "the reason for tier 5 names the Hauler");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.ENGINE, 6),
                        Optional.of(Component.translatable("deepcharter.upgrade.refusal.over_cap.none", 2, 6)),
                        "the reason for a tier no shipped chassis takes");
                expectEqual(helper, "nothing was charged", before, balance(helper, scene));
                expectEqual(
                        helper,
                        "the tier 2 engine stays",
                        2,
                        PodComponents.partOf(scene.pod(), ComponentTrack.ENGINE)
                                .orElseThrow()
                                .tier());

                // A part above the cap can still reach a Mole, swapped back by the hangar's Move Parts (#1681): the
                // view shows it working at the cap.
                PodComponents.install(
                        scene.pod(), ComponentItems.mint(server, ComponentTrack.HULL, 3, scene.charter()));
                UpgradeView.Pod shown = UpgradeTerminal.view(
                                server,
                                scene.player(),
                                Charters.charterOfOrThrow(server, scene.player().getUUID()),
                                scene.terminal())
                        .pod()
                        .orElseThrow();
                expectEqual(helper, "the view shows the cap", 2, shown.cap());
                UpgradeView.Slot hull = shown.slots().stream()
                        .filter(slot -> slot.track() == ComponentTrack.HULL)
                        .findFirst()
                        .orElseThrow();
                if (hull.installed() != 3 || hull.effective() != 2) {
                    throw failure(helper, "the view should show a tier 3 hull working as tier 2, got %s", hull);
                }
                expectEqual(
                        helper,
                        "maximum hull of a capped part",
                        350f,
                        PodStats.of(scene.pod()).maxHull());
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #713: a chassis held on one track is sold less of that track alone. The tier 4 chassis held to tier 2 drills gets
     * a tier 3 hull and no tier 3 drill, and the view shows both caps.
     */
    @GameTest
    public void aChassisHeldOnOneTrackIsRefusedThatTrackAlone(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 50_000, OddPods.HELD_TYPE);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                for (ComponentTrack track : List.of(ComponentTrack.DRILL, ComponentTrack.HULL)) {
                    fitUnit(helper, scene, track);
                    expectDone(helper, buy(scene, track, 2), "buying tier 2 of " + track.id());
                }
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.DRILL, 3),
                        Optional.of(Component.translatable(
                                "deepcharter.upgrade.refusal.over_cap",
                                2,
                                3,
                                Component.translatable("deepcharter.chassis.prospector"))),
                        "a tier 3 drill for a chassis held to tier 2 drills");
                expectDone(helper, buy(scene, ComponentTrack.HULL, 3), "buying a tier 3 hull for it");
                UpgradeView.Pod shown = UpgradeTerminal.view(
                                server,
                                scene.player(),
                                Charters.charterOfOrThrow(server, scene.player().getUUID()),
                                scene.terminal())
                        .pod()
                        .orElseThrow();
                expectSame(
                        helper,
                        shown.slots().stream()
                                .filter(slot ->
                                        slot.track() == ComponentTrack.DRILL || slot.track() == ComponentTrack.HULL)
                                .map(UpgradeView.Slot::cap)
                                .toList(),
                        List.of(2, 4),
                        "the caps the screen is told, the drill's and the hull's");
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * The tier rules apply in one order: a find set's reward is not sold; a part as good or better is no upgrade (a
     * tier 3 swapped back to a Mole by Move Parts); a tier over the cap is refused before a skipped one. A line renders
     * with its arguments in place, and every shipped chassis has a name to give.
     */
    @GameTest
    public void theTierRulesApplyInOrderAndTheirLinesRenderTheirArguments(GameTestHelper helper) {
        ComponentTrack hull = ComponentTrack.HULL;
        expectSame(helper, kind(hull, 1, 0, 2), Optional.empty(), "tier 1 over the stock part");
        expectSame(
                helper,
                kind(ComponentTrack.STRONGBOX, 1, 0, 2),
                Optional.of(TierRefusal.Kind.NOT_SOLD),
                "a find set's reward");
        expectSame(
                helper, kind(hull, 3, 3, 2), Optional.of(TierRefusal.Kind.NOT_AN_UPGRADE), "a held tier 3 on a Mole");
        expectSame(helper, kind(hull, 4, 1, 2), Optional.of(TierRefusal.Kind.OVER_CAP), "over the cap and skipping");
        expectSame(helper, kind(hull, 3, 1, 3), Optional.of(TierRefusal.Kind.SKIPS_TIER), "skipping tier 2");
        expectSame(helper, kind(hull, 2, 0, 2), Optional.of(TierRefusal.Kind.SKIPS_TIER), "tier 2 with no tier 1");
        expectSame(helper, kind(hull, 2, 1, 2), Optional.empty(), "tier 2 over tier 1");
        expectSame(
                helper,
                new TierRefusal(TierRefusal.Kind.OVER_CAP, ComponentTrack.ENGINE, 3, 2)
                        .message()
                        .getString(),
                "This pod takes up to tier 2: tier 3 needs a Prospector",
                "the over-cap line, rendered");
        expectSame(
                helper,
                new TierRefusal(TierRefusal.Kind.SKIPS_TIER, ComponentTrack.DRILL, 4, 3)
                        .message()
                        .getString(),
                "Buy tier 3 first: the terminal sells tiers in order",
                "the skipped-tier line, rendered");
        for (Chassis chassis : Chassis.all()) {
            if (!Language.getInstance().has(TierRefusal.chassisKey(chassis))) {
                throw failure(
                        helper, "the chassis %s has no name under %s", chassis.id(), TierRefusal.chassisKey(chassis));
            }
        }
        helper.succeed();
    }

    private static Optional<TierRefusal.Kind> kind(ComponentTrack track, int tier, int held, int cap) {
        return TierRefusal.of(track, tier, held, cap, true).map(TierRefusal::kind);
    }

    /**
     * #2195: under a third of what a stock Mole's first layer 1 dive earns buys a scanner at the terminal, and with the
     * rest of that dive the cargo bay's tier 1 is bought too: of the main parts it is the one still under a first haul
     * (#2267).
     */
    @GameTest
    public void aThirdOfTheFirstHaulBuysAScannerAndTheRestACargoBay(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            double haul = Dives.first().net();
            long third = (long) (0.28 * haul);
            Scene scene = scene(helper, third);
            try {
                expectDone(
                        helper,
                        buy(scene, ComponentTrack.SCANNER, 1),
                        "the scanner with under a third of the first haul");
                expectEqual(
                        helper,
                        "the scanner is fitted",
                        1,
                        PodComponents.effectiveTier(scene.pod(), ComponentTrack.SCANNER));
                if (TestMoney.deposit(helper.getLevel().getServer(), scene.charter(), (long) (0.84 * haul) - third)
                        .isPresent()) {
                    throw failure(helper, "depositing the rest of the haul should succeed");
                }
                expectDone(helper, buy(scene, ComponentTrack.CARGO_BAY, 1), "a cargo bay with the rest of it");
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /** A trade-in only takes money off a price, so buying parts never gains money (#2195). */
    @GameTest
    public void noTradeInIsWorthMoreThanThePriceItComesOff(GameTestHelper helper) {
        for (ComponentTrack track : ComponentTrack.values()) {
            for (int tier = 2; tier <= track.maxTier(); tier++) {
                long credit = UpgradeTuning.DEFAULT.tradeInCredit(track, tier - 1);
                long paid = UpgradeTuning.DEFAULT.priceOver(track, tier, tier - 1);
                if (credit > UpgradeTuning.DEFAULT.price(track, tier - 1) || paid <= 0) {
                    throw failure(helper, "%s tier %d: credit $%d, paid $%d", track.id(), tier, credit, paid);
                }
            }
        }
        helper.succeed();
    }

    /** #1672: on a Prospector (cap 3) the same tier 3 engine is sold, over tier 2; tier 4 needs a Badger (#2164). */
    @GameTest
    public void aProspectorBuysTheTierAMoleIsRefused(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 50_000, PodRegistry.PROSPECTOR);
            try {
                fitUnit(helper, scene, ComponentTrack.ENGINE);
                expectDone(helper, buy(scene, ComponentTrack.ENGINE, 2), "buying a tier 2 engine for a Prospector");
                expectDone(helper, buy(scene, ComponentTrack.ENGINE, 3), "buying a tier 3 engine for a Prospector");
                expectEqual(
                        helper,
                        "the Prospector works it in full",
                        3,
                        PodComponents.effectiveTier(scene.pod(), ComponentTrack.ENGINE));
                expectSame(
                        helper,
                        UpgradeTerminal.buy(
                                helper.getLevel().getServer(),
                                scene.player(),
                                scene.terminal(),
                                ComponentTrack.ENGINE,
                                4),
                        Optional.of(Component.translatable(
                                "deepcharter.upgrade.refusal.over_cap",
                                3,
                                4,
                                Component.translatable("deepcharter.chassis.badger"))),
                        "tier 4 needs a Badger");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(
                                helper.getLevel().getServer(),
                                scene.player(),
                                scene.terminal(),
                                ComponentTrack.ENGINE,
                                6),
                        Optional.of(Component.translatable("deepcharter.upgrade.refusal.over_cap.none", 3, 6)),
                        "tier 6 is above every shipped chassis");
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #1028: the passive listener is sold from tier 1 (the user's decision of
     * 2026-12-04). A Prospector buys it at its price over nothing and works it; a Mole, which has no navigator seat,
     * is refused with the reason, charged nothing and fitted nothing. The view tells the screen which pod has the seat.
     */
    @GameTest
    public void aProspectorBuysThePassiveListenerAtTierOneAndAMoleIsRefusedIt(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            MinecraftServer server = helper.getLevel().getServer();
            long price = UpgradeTuning.DEFAULT.price(ComponentTrack.LISTENER, 1);
            Scene mole = scene(helper, 50_000);
            try {
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, mole.player(), mole.terminal(), ComponentTrack.LISTENER, 1),
                        Optional.of(UpgradeRefusal.NO_NAVIGATOR_SEAT.message()),
                        "a passive listener on a Mole");
                expectEqual(helper, "nothing was charged the Mole", 50_000, balance(helper, mole));
                expectEqual(
                        helper,
                        "nothing fitted on the Mole",
                        0,
                        PodComponents.partOf(mole.pod(), ComponentTrack.LISTENER)
                                .map(PartLabel::tier)
                                .orElse(0));
                UpgradeView.Pod view = UpgradeTerminal.view(
                                server,
                                mole.player(),
                                Charters.readableCharterOf(server, mole.player().getUUID()),
                                mole.terminal())
                        .pod()
                        .orElseThrow();
                expect(helper, !view.navigatorSeat(), "a Mole's view says it has no navigator seat");
            } finally {
                clean(helper, mole);
            }
            Scene prospector = scene(helper, 50_000, PodRegistry.PROSPECTOR);
            try {
                expectDone(
                        helper,
                        buy(prospector, ComponentTrack.LISTENER, 1),
                        "buying a passive listener for a Prospector");
                expectEqual(helper, "the listener's price was charged", 50_000 - price, balance(helper, prospector));
                expectEqual(
                        helper,
                        "the Prospector works the listener",
                        1,
                        PodComponents.effectiveTier(prospector.pod(), ComponentTrack.LISTENER));
                expectSame(
                        helper,
                        UpgradeTerminal.buy(
                                server, prospector.player(), prospector.terminal(), ComponentTrack.LISTENER, 1),
                        Optional.of(Component.translatable("deepcharter.upgrade.refusal.not_an_upgrade")),
                        "a second listener");
                expectEqual(helper, "the second was not charged", 50_000 - price, balance(helper, prospector));
                helper.succeed();
            } finally {
                clean(helper, prospector);
            }
        });
    }

    /**
     * #1627: on a rescue tug the terminal sells the fuel tank ladder at the Mole's prices and nothing else. A part of
     * any other track is refused with no money spent and nothing fitted; tier 2 and 3 tanks are fitted and hold the
     * tug's share of a Mole's litres. The view tells the screen the pod is a tug.
     */
    @GameTest
    public void aTugBuysTanksAtTheTerminalAndIsRefusedEveryOtherPart(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            MinecraftServer server = helper.getLevel().getServer();
            Scene scene = scene(helper, 50_000, PodRegistry.TUG);
            try {
                for (ComponentTrack track : ComponentTrack.values()) {
                    if (track == ComponentTrack.FUEL_TANK || track.maxTier() < 2) {
                        continue;
                    }
                    expectSame(
                            helper,
                            UpgradeTerminal.buy(server, scene.player(), scene.terminal(), track, 2),
                            Optional.of(UpgradeRefusal.TUG_TANK_ONLY.message()),
                            "a tier 2 " + track.id() + " on a tug");
                    expectEqual(helper, "nothing was charged for " + track.id(), 50_000, balance(helper, scene));
                    expectEqual(
                            helper,
                            "nothing fitted on the " + track.id(),
                            0,
                            PodComponents.partOf(scene.pod(), track)
                                    .map(PartLabel::tier)
                                    .orElse(0));
                }
                fitUnit(helper, scene, ComponentTrack.FUEL_TANK);
                long paid = 0;
                for (int tier = 2; tier <= Chassis.TUG.tierCap(); tier++) {
                    long price = UpgradeTuning.DEFAULT.priceOver(ComponentTrack.FUEL_TANK, tier, tier - 1);
                    expectDone(helper, buy(scene, ComponentTrack.FUEL_TANK, tier), "a tier " + tier + " tank on a tug");
                    paid += price;
                    expectEqual(helper, "the account after tier " + tier, 50_000 - paid, balance(helper, scene));
                    float litres = UpgradeStat.TANK.value(tier).orElseThrow() * TugTuning.DEFAULT.tankShare();
                    expectEqual(
                            helper,
                            "the tug's litres with a tier " + tier + " tank",
                            litres,
                            PodStats.of(scene.pod()).tankLitres());
                }
                expect(
                        helper,
                        UpgradeTerminal.view(
                                        server,
                                        scene.player(),
                                        Charters.charterOfOrThrow(
                                                server, scene.player().getUUID()),
                                        scene.terminal())
                                .pod()
                                .map(UpgradeView.Pod::tug)
                                .orElse(false),
                        "the view marks the parked pod as a tug");
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #1610: tier N is sold only over the charter's tier N-1; a skipped tier is refused, naming the tier to buy first.
     */
    @GameTest
    public void aSkippedTierIsRefusedNamingTheTierToBuyFirst(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 50_000, PodRegistry.PROSPECTOR);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                fitUnit(helper, scene, ComponentTrack.DRILL);
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.DRILL, 3),
                        "a tier 3 drill over tier 1");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.DRILL, 3),
                        Optional.of(Component.translatable("deepcharter.upgrade.refusal.skips_tier", 2)),
                        "the reason names tier 2");
                expectEqual(helper, "nothing was charged", 50_000, balance(helper, scene));
                expectDone(helper, buy(scene, ComponentTrack.DRILL, 2), "tier 2 over tier 1");
                expectDone(helper, buy(scene, ComponentTrack.DRILL, 3), "tier 3 over tier 2");
                expectEqual(helper, "the drill", 3, PodComponents.effectiveTier(scene.pod(), ComponentTrack.DRILL));
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void anInsufficientAccountRefusesAndChangesNothing(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 874);
            PodEntity pod = scene.pod();
            try {
                fitUnit(helper, scene, ComponentTrack.HULL);
                pod.setHull(40f);
                pod.setFuel(30f);
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.HULL, 2),
                        "an $875 hull (1,000 less the 125 trade-in) for 874");
                expectEqual(helper, "the account", 874, balance(helper, scene));
                expectEqual(helper, "hull", 40f, pod.hull());
                expectEqual(helper, "fuel", 30f, pod.fuel());
                if (PodComponents.partOf(pod, ComponentTrack.HULL)
                                        .map(PartLabel::tier)
                                        .orElse(0)
                                != 1
                        || !drops(helper, scene).isEmpty()) {
                    throw failure(helper, "a refused purchase must install and drop nothing");
                }
                expectSame(
                        helper,
                        UpgradeTerminal.buy(
                                helper.getLevel().getServer(),
                                scene.player(),
                                scene.terminal(),
                                ComponentTrack.HULL,
                                2),
                        Optional.of(TestMoney.spend(helper.getLevel().getServer(), scene.charter(), 875)
                                .orElseThrow()
                                .message()),
                        "the reason");
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void aPodOfAnotherCharterNoPodAndAFarPodAreRefused(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            PodEntity foreign = null;
            try {
                MinecraftServer server = helper.getLevel().getServer();
                foreign = helper.spawn(PodRegistry.POD, 1, 1, 1);
                PodComponents.register(foreign, otherCharter(helper));
                fitUnit(helper, scene, ComponentTrack.DRILL);
                // Two pods are parked: the player's own is used, the other charter's is left alone.
                expectDone(helper, buy(scene, ComponentTrack.DRILL, 2), "buying with both pods parked");
                if (PodComponents.partOf(foreign, ComponentTrack.DRILL).isPresent()
                        || PodComponents.partOf(scene.pod(), ComponentTrack.DRILL)
                                .isEmpty()) {
                    throw failure(helper, "the part belongs in the player's own pod");
                }

                // Only the other charter's pod is parked.
                scene.pod().setPos(scene.pod().position().add(20, 0, 0));
                long before = balance(helper, scene);
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.ENGINE, 2),
                        "a purchase for a pod of another charter");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.ENGINE, 2),
                        Optional.of(UpgradeRefusal.NOT_YOUR_POD.message()),
                        "the reason");
                expectEqual(helper, "the account", before, balance(helper, scene));
                if (PodComponents.partOf(foreign, ComponentTrack.ENGINE).isPresent()) {
                    throw failure(helper, "a pod of another charter must not get the part");
                }
                UpgradeView view = UpgradeTerminal.view(
                        server,
                        scene.player(),
                        Charters.charterOfOrThrow(server, scene.player().getUUID()),
                        scene.terminal());
                if (view.pod().isPresent() || !view.foreignPod()) {
                    throw failure(helper, "the view should say another charter's pod is parked, got %s", view);
                }

                // Nothing parked at all.
                foreign.setPos(foreign.position().add(20, 0, 0));
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.ENGINE, 2),
                        Optional.of(UpgradeRefusal.NO_POD.message()),
                        "the reason with no pod near");
                expectEqual(helper, "the account", before, balance(helper, scene));
                helper.succeed();
            } finally {
                clean(helper, scene);
                if (foreign != null) {
                    foreign.discard();
                }
            }
        });
    }

    @GameTest
    public void badArgumentsAreRefusedAndChangeNothing(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                expectRefused(helper, TerminalRefusal.ACTION_REFUSED, act(scene, new CompoundTag()), "no arguments");
                for (String track : List.of("", "warp_drive", "HULL")) {
                    expectRefused(
                            helper,
                            TerminalRefusal.ACTION_REFUSED,
                            act(scene, args(track, 1)),
                            "the track '" + track + "'");
                }
                for (int tier : List.of(-1, 0, 7, Integer.MAX_VALUE)) {
                    expectRefused(
                            helper,
                            TerminalRefusal.ACTION_REFUSED,
                            act(scene, args("hull", tier)),
                            "hull tier " + tier);
                }
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        act(scene, args("radiator", 6)),
                        "radiator tier 6, whose best is 5");
                CompoundTag text = new CompoundTag();
                text.putString("track", "hull");
                text.putString("tier", "1");
                expectRefused(helper, TerminalRefusal.ACTION_REFUSED, act(scene, text), "a tier sent as text");
                expectEqual(helper, "the account", 10_000, balance(helper, scene));

                fitUnit(helper, scene, ComponentTrack.HULL);
                expectDone(helper, buy(scene, ComponentTrack.HULL, 2), "buying a tier 2 hull");
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.HULL, 2),
                        "the same tier again");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(
                                helper.getLevel().getServer(),
                                scene.player(),
                                scene.terminal(),
                                ComponentTrack.HULL,
                                2),
                        Optional.of(Component.translatable("deepcharter.upgrade.refusal.not_an_upgrade")),
                        "the reason for the same tier");
                expectEqual(helper, "only the one purchase was charged", 10_000 - 875, balance(helper, scene));
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #2195: the terminal sells tier 1 of every sold track at its price, and tier 2 only over it; a find set's reward
     * is refused whatever the account holds.
     */
    @GameTest
    public void tierOneOfEveryTrackIsSoldAndTierTwoOnlyOverIt(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 1_000_000, PodRegistry.PROSPECTOR);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                long spent = 0;
                for (ComponentTrack track : ComponentTrack.values()) {
                    if (track.source() == ComponentTrack.Source.FIND_SET) {
                        expectRefused(
                                helper, TerminalRefusal.ACTION_REFUSED, buy(scene, track, 1), "a tier 1 " + track);
                        expectSame(
                                helper,
                                UpgradeTerminal.buy(server, scene.player(), scene.terminal(), track, 1),
                                Optional.of(Component.translatable("deepcharter.upgrade.refusal.not_sold")),
                                "the reason for " + track);
                        continue;
                    }
                    if (track.maxTier() > 1) {
                        expectSame(
                                helper,
                                UpgradeTerminal.buy(server, scene.player(), scene.terminal(), track, 2),
                                Optional.of(Component.translatable("deepcharter.upgrade.refusal.skips_tier", 1)),
                                "tier 2 " + track + " with no tier 1 fitted");
                    }
                    expectDone(helper, buy(scene, track, 1), "buying tier 1 " + track);
                    spent += UpgradeTuning.DEFAULT.price(track, 1);
                    expectEqual(helper, track + " at its price", 1_000_000 - spent, balance(helper, scene));
                    if (track.maxTier() > 1) {
                        expectDone(helper, buy(scene, track, 2), "buying tier 2 " + track + " over tier 1");
                        spent += UpgradeTuning.DEFAULT.priceOver(track, 2, 1);
                        expectEqual(helper, track + " less the trade-in", 1_000_000 - spent, balance(helper, scene));
                    }
                }
                if (!drops(helper, scene).isEmpty()) {
                    throw failure(helper, "every tier 1 was traded in, but %s dropped", drops(helper, scene));
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /** #2311: the larger slag rack is sold at its price, keeps the bricks of the stock one and holds a slot more. */
    @GameTest
    public void theLargerSlagRackIsSoldAndKeepsTheBricksThere(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                ComponentTrack track = ComponentTrack.BRICK_RACK;
                PodLining.modify(scene.pod(), state -> state.racking(24));
                expectEqual(helper, "the stock rack", 24, PodLining.rackSize(scene.pod()));
                expectDone(helper, buy(scene, track, 1), "buying the larger slag rack");
                expectEqual(
                        helper,
                        "the rack at its price",
                        10_000 - UpgradeTuning.DEFAULT.price(track, 1),
                        balance(helper, scene));
                expectEqual(helper, "the larger rack", 48, PodLining.rackSize(scene.pod()));
                expectEqual(
                        helper,
                        "the bricks in it",
                        24,
                        PodLining.of(scene.pod()).bricks());
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #2508: the brick press is sold to a pod with a spoil hopper. One without is refused by name and charged nothing,
     * and a rescue tug takes none.
     */
    @GameTest
    public void theBrickPressIsSoldOverASpoilHopper(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                ComponentTrack track = ComponentTrack.BRICK_PRESS;
                expectSame(
                        helper,
                        UpgradeTerminal.buy(helper.getLevel().getServer(), scene.player(), scene.terminal(), track, 1),
                        Optional.of(Component.translatable(
                                "deepcharter.upgrade.refusal.needs_part",
                                Component.translatable("deepcharter.upgrade.track.spoil_hopper"))),
                        "the reason for a press with no hopper");
                expectEqual(helper, "nothing was charged", 10_000, balance(helper, scene));
                expectDone(helper, buy(scene, ComponentTrack.SPOIL_HOPPER, 1), "buying the hopper");
                long before = balance(helper, scene);
                expectDone(helper, buy(scene, track, 1), "buying the press");
                expectEqual(
                        helper,
                        "the press at its price",
                        before - UpgradeTuning.DEFAULT.price(track, 1),
                        balance(helper, scene));
                expectEqual(helper, "the press works", 1, PodComponents.effectiveTier(scene.pod(), track));
                for (Chassis chassis : Chassis.all()) {
                    expectSame(helper, chassis.takes(track), !chassis.isTug(), chassis.id() + " takes a press");
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #1275: the return gauge is a shop part from tier 1, as the passive listener is. Tier 1 is bought outright, tier 2
     * is bought over it at its price less the trade-in, and the pod works the tier bought.
     */
    @GameTest
    public void theReturnGaugeIsSoldFromTierOneAndTierTwoOverIt(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                ComponentTrack track = ComponentTrack.RETURN_GAUGE;
                expectDone(helper, buy(scene, track, 1), "buying tier 1 of the return gauge");
                long spent = UpgradeTuning.DEFAULT.price(track, 1);
                expectEqual(helper, "tier 1 at its price", 10_000 - spent, balance(helper, scene));
                expectEqual(helper, "tier 1 works", 1, PodComponents.effectiveTier(scene.pod(), track));
                expectDone(helper, buy(scene, track, 2), "buying tier 2 of the return gauge over tier 1");
                spent += UpgradeTuning.DEFAULT.priceOver(track, 2, 1);
                expectEqual(helper, "tier 2 at its price over tier 1", 10_000 - spent, balance(helper, scene));
                expectEqual(helper, "tier 2 works", 2, PodComponents.effectiveTier(scene.pod(), track));
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * #2264: a Mole buys the four map parts in order. One whose part below is missing is refused by name and charged
     * nothing, and what the pod shows of the map grows with each.
     */
    @GameTest
    public void theMapPartsAreSoldOneOverTheOtherToAMole(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 60_000);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.MAP_OUTLINES, 1),
                        Optional.of(Component.translatable(
                                "deepcharter.upgrade.refusal.needs_part",
                                Component.translatable("deepcharter.upgrade.track.map_above"))),
                        "the reason for outlines with no view from above");
                expectEqual(helper, "nothing was charged", 60_000, balance(helper, scene));
                expectSame(
                        helper,
                        MapFeatures.of(scene.pod()),
                        new MapFeatures(false, false, false, false, false),
                        "a stock Mole");
                expectDone(helper, buy(scene, ComponentTrack.MAP_MEMORY, 1), "buying Map memory");
                expectSame(
                        helper,
                        MapFeatures.of(scene.pod()),
                        new MapFeatures(true, false, false, false, false),
                        "Map memory");
                expectDone(helper, buy(scene, ComponentTrack.MAP_ABOVE, 1), "buying the view from above");
                expectSame(
                        helper,
                        MapFeatures.of(scene.pod()),
                        new MapFeatures(true, true, false, false, false),
                        "from above");
                expectDone(helper, buy(scene, ComponentTrack.MAP_OUTLINES, 1), "buying outlines");
                expectSame(
                        helper,
                        MapFeatures.of(scene.pod()),
                        new MapFeatures(true, true, true, false, false),
                        "outlines");
                expectDone(helper, buy(scene, ComponentTrack.MAP_CREW, 1), "buying the crew map");
                expectSame(
                        helper,
                        MapFeatures.of(scene.pod()),
                        new MapFeatures(true, true, true, true, false),
                        "the crew map");
                expectDone(helper, buy(scene, ComponentTrack.MAP_XRAY, 1), "buying the x-ray");
                expectSame(
                        helper,
                        MapFeatures.of(scene.pod()),
                        new MapFeatures(true, true, true, true, true),
                        "the x-ray");
                expectEqual(
                        helper,
                        "all five at their prices",
                        60_000 - 250 - 750 - 1000 - 2500 - 50_000,
                        balance(helper, scene));
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /** #483: the tiers above tier 1 need tier 1 fitted to the pod (and working for the charter) first. */
    @GameTest
    public void aHigherScannerTierIsBoughtAfterTierOneIsFitted(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.SCANNER, 2),
                        Optional.of(Component.translatable("deepcharter.upgrade.refusal.skips_tier", 1)),
                        "the reason for tier 2 with no scanner");
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.SCANNER, 2),
                        "tier 2 with no scanner");
                expectEqual(helper, "nothing was charged", 10_000, balance(helper, scene));

                // A void scanner of another charter is not the first tier.
                PodComponents.install(
                        scene.pod(), ComponentItems.mint(server, ComponentTrack.SCANNER, 1, otherCharter(helper)));
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.SCANNER, 2),
                        "tier 2 over a void scanner");
                expectEqual(helper, "nothing was charged for the void scanner", 10_000, balance(helper, scene));

                PodComponents.install(
                        scene.pod(), ComponentItems.mint(server, ComponentTrack.SCANNER, 1, scene.charter()));
                expectDone(helper, buy(scene, ComponentTrack.SCANNER, 2), "buying tier 2 over the fitted tier 1");
                expectEqual(
                        helper,
                        "tier 2 is charged at its price",
                        10_000 - UpgradeTuning.DEFAULT.priceOver(ComponentTrack.SCANNER, 2, 1),
                        balance(helper, scene));
                expectEqual(
                        helper,
                        "the pod scans at tier 2",
                        2,
                        PodComponents.effectiveTier(scene.pod(), ComponentTrack.SCANNER));
                if (!drops(helper, scene).isEmpty()) {
                    throw failure(helper, "the tier 1 scanner is traded in, but %s dropped", drops(helper, scene));
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /** #2372: a fuel tank fitted to a wreck, bought or by hand, brings no fuel with it. */
    @GameTest
    public void aTankPartPutsNoFuelIntoAWreck(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                PodEntity pod = scene.pod();
                fitUnit(helper, scene, ComponentTrack.FUEL_TANK);
                pod.setFuel(5f);
                pod.setStranded(true);
                pod.damageHull(pod.maxHull());
                float before = FuelPump.litres(pod);
                expectDone(helper, buy(scene, ComponentTrack.FUEL_TANK, 2), "buying a tank for a wreck");
                expectEqual(helper, "litres after a bought tank", before, FuelPump.litres(pod));
                PartFitting.fit(
                        scene.player(), pod, new PartFitting.Fittable(ComponentTrack.FUEL_TANK, 3, Optional.empty()));
                expectEqual(helper, "litres after a fitted tank", before, FuelPump.litres(pod));
                if (!pod.stranded()) {
                    throw failure(helper, "the wreck is no longer stranded");
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * A void part of another charter unlocks no tier and is not traded in (#1610, #1661): tier 1 goes over
     * it, and it drops, being that charter's property; then tier 2 sells over the unit.
     */
    @GameTest
    public void aVoidPartOfAnotherCharterUnlocksNothingAndIsNotTradedIn(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                PodComponents.install(
                        scene.pod(), ComponentItems.mint(server, ComponentTrack.ENGINE, 2, otherCharter(helper)));
                PartLabel foreign =
                        PodComponents.partOf(scene.pod(), ComponentTrack.ENGINE).orElseThrow();
                expectEqual(
                        helper,
                        "a void part does nothing",
                        0,
                        PodComponents.effectiveTier(scene.pod(), ComponentTrack.ENGINE));
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.ENGINE, 2),
                        "tier 2 over a void tier 2");
                expectEqual(helper, "nothing charged", 10_000, balance(helper, scene));
                PartFitting.Fittable unit = new PartFitting.Fittable(ComponentTrack.ENGINE, 1, Optional.empty());
                if (PartFitting.check(scene.player(), scene.pod(), unit).isPresent()) {
                    throw failure(helper, "the unit should fit over the void part");
                }
                PartFitting.fit(scene.player(), scene.pod(), unit);
                expectDone(helper, buy(scene, ComponentTrack.ENGINE, 2), "buying tier 2 over the fitted unit");
                expectEqual(
                        helper,
                        "the pod works the bought part",
                        2,
                        PodComponents.effectiveTier(scene.pod(), ComponentTrack.ENGINE));
                expectEqual(helper, "the account, less the unit's trade-in", 8_750, balance(helper, scene));
                expectSame(helper, drops(helper, scene), List.of(foreign), "only the void part drops");
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /** A pod that ran dry and gets a tank at the terminal has its power back (#2280). */
    @GameTest(maxTicks = 100)
    public void aDryPodThatGetsAFuelTankCanDriveAgain(GameTestHelper helper) {
        Scene[] sold = new Scene[1];
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            scene.pod().setFuel(0f);
            scene.pod().setStranded(true);
            fitUnit(helper, scene, ComponentTrack.FUEL_TANK);
            expectDone(helper, buy(scene, ComponentTrack.FUEL_TANK, 2), "buying a tank for a dry pod");
            sold[0] = scene;
        });
        DriveAway.expect(helper, () -> Optional.ofNullable(sold[0]).map(Scene::pod), () -> sold[0].mock(), () -> {
            clean(helper, sold[0]);
            helper.succeed();
        });
    }

    /** An unowned pod is anyone's to park (the canMount rule) but takes no purchase: its parts would be void and a refill a repair. */
    @GameTest
    public void anUnregisteredPodIsRefusedAndTheViewHasNoSerial(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                scene.pod().discard();
                PodEntity unowned = helper.spawn(PodRegistry.POD, 2, 1, 2);
                Scene bare = new Scene(scene.mock(), scene.player(), scene.charter(), scene.terminal(), unowned);
                MinecraftServer server = helper.getLevel().getServer();
                UpgradeView.Pod shown = UpgradeTerminal.view(
                                server,
                                scene.player(),
                                Charters.charterOfOrThrow(server, scene.player().getUUID()),
                                scene.terminal())
                        .pod()
                        .orElseThrow();
                if (!shown.serial().isEmpty()) {
                    throw failure(helper, "an unowned pod has no serial, got %s", shown.serial());
                }
                unowned.setHull(40f);
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(bare, ComponentTrack.HULL, 2),
                        "a purchase for an unregistered pod");
                expectSame(
                        helper,
                        UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.HULL, 2),
                        Optional.of(UpgradeRefusal.NOT_REGISTERED.message()),
                        "the reason");
                expectEqual(helper, "the account", 10_000, balance(helper, bare));
                expectEqual(helper, "a refused hull is no repair", 40f, unowned.hull());
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    /**
     * A dormant charter's pod parked beside the player's own never stands in for theirs, even when it is the one they
     * last flew (#2217).
     */
    @GameTest
    public void aDormantChartersPodBesideTheOwnOneDoesNotBlockTheSale(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            PodEntity dormantPod = null;
            try {
                MinecraftServer server = helper.getLevel().getServer();
                UUID founder = UUID.randomUUID();
                if (Charters.found(
                                server,
                                founder,
                                "Left " + UUID.randomUUID().toString().substring(0, 8))
                        .isPresent()) {
                    throw failure(helper, "founding should succeed");
                }
                CharterId dormant =
                        Charters.charterOfOrThrow(server, founder).orElseThrow().id();
                Charters.leave(server, founder);
                dormantPod = helper.spawn(PodRegistry.POD, 2, 1, 2);
                PodComponents.register(dormantPod, dormant);
                scene.player()
                        .setAttached(
                                PodPick.LAST_PILOTED,
                                Versioned.of(new PodPick.LastPiloted(Optional.of(dormantPod.getUUID()))));
                expectDone(helper, buy(scene, ComponentTrack.DRILL, 1), "buying with a dormant pod parked too");
                if (PodComponents.partOf(scene.pod(), ComponentTrack.DRILL).isEmpty()) {
                    throw failure(helper, "the own pod should hold the drill");
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
                if (dormantPod != null) {
                    dormantPod.discard();
                }
            }
        });
    }

    /**
     * A pod whose owner is dormant or gone is anyone's to use, but a part sold there would be stamped for the buyer and
     * count for nothing, so the terminal sells none and says whose the pod is.
     */
    @GameTest
    public void aPodOfADormantOrMissingOwnerIsSoldNoPart(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            PodEntity dormantPod = null;
            try {
                MinecraftServer server = helper.getLevel().getServer();
                scene.pod().discard();
                // Missing: the owner id belongs to no charter.
                PodEntity missing = helper.spawn(PodRegistry.POD, 2, 1, 2);
                PodComponents.register(missing, CharterId.random());
                expectNoSale(
                        helper,
                        new Scene(scene.mock(), scene.player(), scene.charter(), scene.terminal(), missing),
                        "a pod whose owner charter is gone");
                missing.discard();

                // Dormant: the only member left.
                UUID founder = UUID.randomUUID();
                if (Charters.found(
                                server,
                                founder,
                                "Dormant " + UUID.randomUUID().toString().substring(0, 8))
                        .isPresent()) {
                    throw failure(helper, "founding should succeed");
                }
                CharterId dormant =
                        Charters.charterOfOrThrow(server, founder).orElseThrow().id();
                Charters.leave(server, founder);
                if (!Charters.findOrThrow(server, dormant).orElseThrow().dormant()) {
                    throw failure(helper, "the charter should be dormant");
                }
                dormantPod = helper.spawn(PodRegistry.POD, 2, 1, 2);
                PodComponents.register(dormantPod, dormant);
                expectNoSale(
                        helper,
                        new Scene(scene.mock(), scene.player(), scene.charter(), scene.terminal(), dormantPod),
                        "a pod whose owner charter is dormant");
                helper.succeed();
            } finally {
                clean(helper, scene);
                if (dormantPod != null) {
                    dormantPod.discard();
                }
            }
        });
    }

    private static void expectNoSale(GameTestHelper helper, Scene scene, String what) {
        MinecraftServer server = helper.getLevel().getServer();
        long before = balance(helper, scene);
        expectSame(
                helper,
                UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.DRILL, 1),
                Optional.of(Component.translatable("deepcharter.upgrade.refusal.not_your_pod")),
                "buying for " + what);
        expectEqual(helper, what + ": nothing charged", before, balance(helper, scene));
        if (PodComponents.partOf(scene.pod(), ComponentTrack.DRILL).isPresent()) {
            throw failure(helper, "%s: no part should be fitted", what);
        }
        UpgradeView view = UpgradeTerminal.view(
                server,
                scene.player(),
                Charters.charterOfOrThrow(server, scene.player().getUUID()),
                scene.terminal());
        if (view.pod().isPresent() || !view.foreignPod()) {
            throw failure(helper, "%s: the screen should say the pod is another charter's, got %s", what, view);
        }
    }

    /** #2195: tier 1 over another charter's void part drops that part with its label; the account pays once. */
    @GameTest
    public void tierOneOverAVoidPartDropsItAndChargesOnce(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                MinecraftServer server = helper.getLevel().getServer();
                CharterId other = otherCharter(helper);
                PodComponents.install(scene.pod(), ComponentItems.mint(server, ComponentTrack.HULL, 2, other));
                PartLabel voided =
                        PodComponents.partOf(scene.pod(), ComponentTrack.HULL).orElseThrow();
                expectDone(helper, buy(scene, ComponentTrack.HULL, 1), "buying tier 1 over a void part");
                expectEqual(
                        helper,
                        "tier 1 is paid once",
                        10_000 - UpgradeTuning.DEFAULT.price(ComponentTrack.HULL, 1),
                        balance(helper, scene));
                List<PartLabel> dropped = drops(helper, scene);
                if (!dropped.equals(List.of(voided))) {
                    throw failure(helper, "the void part %s should drop, dropped %s", voided, dropped);
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void theNearerOfTwoOwnPodsGetsThePart(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            PodEntity farther = null;
            try {
                farther = helper.spawn(PodRegistry.POD, 6, 1, 2);
                PodComponents.register(farther, scene.charter());
                fitUnit(helper, scene, ComponentTrack.CARGO_BAY);
                expectDone(helper, buy(scene, ComponentTrack.CARGO_BAY, 2), "buying with two own pods parked");
                if (PodComponents.effectiveTier(scene.pod(), ComponentTrack.CARGO_BAY) != 2
                        || PodComponents.partOf(farther, ComponentTrack.CARGO_BAY)
                                .isPresent()) {
                    throw failure(helper, "the nearer pod should get the part, and only it");
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
                if (farther != null) {
                    farther.discard();
                }
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theParkedRadiusIsHonouredAtItsEdge(GameTestHelper helper) {
        // The radius reaches past the structure, into a chunk that may not take entities yet: a pod there is not found.
        double radius = TerminalTuning.DEFAULT.parkedRadius();
        Vec3 centre = Vec3.atCenterOf(helper.absolutePos(TERMINAL));
        List<BlockPos> edges = List.of(
                BlockPos.containing(centre.add(radius - 0.1, 0, 0)),
                BlockPos.containing(centre.add(radius + 0.1, 0, 0)));
        FarChunks.awaitAllEntityTicking(
                helper,
                helper.getLevel(),
                edges,
                () -> withRepairedTerminal(helper, () -> {
                    Scene scene = scene(helper, 10_000);
                    try {
                        fitUnit(helper, scene, ComponentTrack.DRILL);
                        scene.pod().setPos(centre.x + radius + 0.1, centre.y, centre.z);
                        expectParked(helper, scene, false, "just outside");
                        scene.pod().setPos(centre.x + radius - 0.1, centre.y, centre.z);
                        expectParked(helper, scene, true, "just inside");
                        helper.succeed();
                    } finally {
                        clean(helper, scene);
                    }
                }));
    }

    /** Checks that the scene's pod, where it is now, is or is not parked at the terminal; failures name the distance, the radius and the other pods. */
    private static void expectParked(GameTestHelper helper, Scene scene, boolean inside, String where) {
        double radius = TerminalTuning.DEFAULT.parkedRadius();
        Vec3 centre = Vec3.atCenterOf(scene.terminal());
        double distance = scene.pod().position().distanceTo(centre);
        List<PodEntity> parked = Terminals.parkedPods(helper.getLevel(), scene.terminal());
        List<String> others = helper
                .getLevel()
                .getEntitiesOfClass(
                        PodEntity.class, new AABB(scene.terminal()).inflate(radius + 1), pod -> pod != scene.pod())
                .stream()
                .map(pod -> pod.position() + " " + pod.getUUID())
                .toList();
        String context = "(distance " + distance + ", radius " + radius + ", other pods within " + (radius + 1) + ": "
                + others + ")";
        if (parked.contains(scene.pod()) != inside) {
            throw failure(
                    helper,
                    "a pod %s the radius should %sbe parked, parked: %s %s",
                    where,
                    inside ? "" : "not ",
                    parked,
                    context);
        }
        if (inside) {
            expectDone(helper, buy(scene, ComponentTrack.DRILL, 2), "a pod " + where + " the radius " + context);
            return;
        }
        // Outside the radius the terminal has no pod of ours; an unowned stray inside it would be offered instead, and
        // refused as unregistered.
        Optional<Component> refusal = UpgradeTerminal.buy(
                helper.getLevel().getServer(), scene.player(), scene.terminal(), ComponentTrack.DRILL, 2);
        if (refusal.isEmpty() || PodComponents.effectiveTier(scene.pod(), ComponentTrack.DRILL) != 1) {
            throw failure(
                    helper,
                    "a pod %s the radius should be refused and get nothing, got %s %s",
                    where,
                    refusal,
                    context);
        }
        if (others.isEmpty()) {
            expectSame(
                    helper,
                    refusal,
                    Optional.of(UpgradeRefusal.NO_POD.message()),
                    "a pod " + where + " the radius " + context);
        }
    }

    @GameTest
    public void theOwnPodWinsOverANearerUnownedOne(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            PodEntity stray = helper.spawn(PodRegistry.POD, 1, 1, 0);
            try {
                Vec3 centre = Vec3.atCenterOf(scene.terminal());
                if (stray.position().distanceTo(centre)
                        >= scene.pod().position().distanceTo(centre)) {
                    throw failure(
                            helper,
                            "the unowned pod should be nearer: %s against %s",
                            stray.position(),
                            scene.pod().position());
                }
                UpgradeView view = UpgradeTerminal.view(
                        helper.getLevel().getServer(),
                        scene.player(),
                        Charters.charterOfOrThrow(
                                helper.getLevel().getServer(), scene.player().getUUID()),
                        scene.terminal());
                String serial =
                        PodComponents.registration(scene.pod()).orElseThrow().serial();
                if (!view.pod().map(UpgradeView.Pod::serial).equals(Optional.of(serial))) {
                    throw failure(helper, "the view should show the own pod %s, got %s", serial, view);
                }
                fitUnit(helper, scene, ComponentTrack.DRILL);
                expectDone(helper, buy(scene, ComponentTrack.DRILL, 2), "buying with an unowned pod parked nearer");
                if (PodComponents.effectiveTier(scene.pod(), ComponentTrack.DRILL) != 2
                        || PodComponents.partOf(stray, ComponentTrack.DRILL).isPresent()) {
                    throw failure(
                            helper,
                            "the part should go in the own pod only: own %s, unowned %s",
                            PodComponents.partOf(scene.pod(), ComponentTrack.DRILL),
                            PodComponents.partOf(stray, ComponentTrack.DRILL));
                }
                helper.succeed();
            } finally {
                stray.discard();
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void unreadableSerialsRefuseBeforeTheSpend(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            MinecraftServer server = helper.getLevel().getServer();
            Scene scene = scene(helper, 10_000);
            try {
                int carriedBefore = carried(scene.player());
                fitUnit(helper, scene, ComponentTrack.HULL);
                scene.pod().setHull(40f);
                Map<String, Runnable> paths = new LinkedHashMap<>();
                paths.put(
                        "purchase",
                        () -> expectRefused(
                                helper,
                                TerminalRefusal.ACTION_REFUSED,
                                buy(scene, ComponentTrack.HULL, 2),
                                "a purchase with unreadable serials"));
                paths.put(
                        "purchase reason",
                        () -> expectSame(
                                helper,
                                UpgradeTerminal.buy(server, scene.player(), scene.terminal(), ComponentTrack.HULL, 2),
                                Optional.of(UpgradeRefusal.SERIALS_UNREADABLE.message()),
                                "the reason"));
                UnreadableChecks.assertSavedDataNoThrow(helper, "serials", server, Serials.TYPE, paths);
                expectEqual(helper, "the account", 10_000, balance(helper, scene));
                expectEqual(helper, "the hull", 40f, scene.pod().hull());
                if (PodComponents.partOf(scene.pod(), ComponentTrack.HULL)
                                        .map(PartLabel::tier)
                                        .orElse(0)
                                != 1
                        || !drops(helper, scene).isEmpty()
                        || carried(scene.player()) != carriedBefore) {
                    throw failure(
                            helper,
                            "a refused purchase must install, drop and give nothing: part %s, drops %s, carried %s of %s",
                            PodComponents.partOf(scene.pod(), ComponentTrack.HULL),
                            drops(helper, scene),
                            carried(scene.player()),
                            carriedBefore);
                }
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void anUnreadablePodIsRefusedAndNotThrownOn(GameTestHelper helper) {
        withRepairedTerminal(helper, () -> {
            Scene scene = scene(helper, 10_000);
            try {
                scene.pod().setAttached(PodComponents.STATE, new Versioned.Unreadable<>(new CompoundTag()));
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(scene, ComponentTrack.HULL, 2),
                        "a purchase for a pod with unreadable parts");
                expectEqual(helper, "the account", 10_000, balance(helper, scene));
                // The view is built on a request path: it must not throw either.
                UpgradeTerminal.view(
                        helper.getLevel().getServer(),
                        scene.player(),
                        Charters.charterOfOrThrow(
                                helper.getLevel().getServer(), scene.player().getUUID()),
                        scene.terminal());
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void aTerminalWithNoPowerSellsNothing(GameTestHelper helper) {
        WorldData.with(helper.getLevel().getServer(), TownPower.TYPE, new TownPower(), () -> {
            Scene scene = scene(helper, 10_000);
            try {
                expectRefused(
                        helper,
                        TerminalRefusal.NO_POWER,
                        buy(scene, ComponentTrack.HULL, 2),
                        "a purchase at an offline terminal");
                expectEqual(helper, "the account", 10_000, balance(helper, scene));
                helper.succeed();
            } finally {
                clean(helper, scene);
            }
        });
    }

    @GameTest
    public void theViewSurvivesTheWire(GameTestHelper helper) {
        UpgradeView view = new UpgradeView(
                Optional.of(new UpgradeView.Pod(
                        "MOLE-0001",
                        Chassis.MOLE.id(),
                        2,
                        true,
                        false,
                        List.of(
                                new UpgradeView.Slot(ComponentTrack.HULL, 4, 2, 2),
                                new UpgradeView.Slot(ComponentTrack.LIGHTS, 0, 0, 2)))),
                false,
                List.of(new UpgradeView.Fuse("pay_office", true)));
        ByteBuf buffer = Unpooled.buffer();
        UpgradeView.STREAM_CODEC.encode(buffer, view);
        UpgradeView decoded = UpgradeView.STREAM_CODEC.decode(buffer);
        if (!decoded.equals(view) || buffer.isReadable()) {
            throw failure(helper, "the view should round-trip, got %s from %s", decoded, view);
        }
        helper.succeed();
    }

    private static void withRepairedTerminal(GameTestHelper helper, Runnable body) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.with(server, TownPower.TYPE, TownPowers.on(), body);
    }

    private static Scene scene(GameTestHelper helper, long account) {
        return scene(helper, account, PodRegistry.POD);
    }

    private static Scene scene(GameTestHelper helper, long account, EntityType<PodEntity> chassis) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "Upgrader" + CHARTERS.incrementAndGet());
        ServerPlayer player = mock.player();
        player.setGameMode(GameType.SURVIVAL);
        if (Charters.found(
                        server,
                        player.getUUID(),
                        "Upgrade " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        if (TestMoney.deposit(server, charter, account).isPresent()) {
            throw failure(helper, "funding the account should succeed");
        }
        TerminalBlock.place(
                helper.getLevel(),
                helper.absolutePos(TERMINAL),
                TerminalTypes.UPGRADE_TERMINAL.block().defaultBlockState(),
                3);
        BlockPos terminal = helper.absolutePos(TERMINAL);
        Vec3 centre = Vec3.atCenterOf(terminal);
        mock.teleportTo(helper.getLevel(), new Vec3(centre.x + 2, centre.y - player.getEyeHeight(), centre.z), 0, 0);
        PodEntity pod = helper.spawn(chassis, 2, 1, 2);
        PodComponents.register(pod, charter);
        return new Scene(mock, player, charter, terminal, pod);
    }

    /**
     * Fits the charter's tier 1 of {@code track}, as a purchase would: the tier the terminal sells tier 2 over
     * (#1610).
     */
    private static void fitUnit(GameTestHelper helper, Scene scene, ComponentTrack track) {
        PodComponents.install(
                scene.pod(), ComponentItems.mint(helper.getLevel().getServer(), track, 1, scene.charter()));
    }

    private static CharterId otherCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID founder = UUID.randomUUID();
        if (Charters.found(
                        server, founder, "Other " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding the other charter should succeed");
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow().id();
    }

    private static void clean(GameTestHelper helper, Scene scene) {
        scene.pod().discard();
        // Only the parts, as drops() counts them: the box reaches the tests beside this one, and taking their items
        // fails them (#1889).
        helper.getLevel()
                .getEntitiesOfClass(
                        ItemEntity.class,
                        new AABB(Vec3.atCenterOf(scene.terminal()), Vec3.atCenterOf(scene.terminal())).inflate(60),
                        item -> ComponentItems.labelOf(item.getItem()).isPresent())
                .forEach(ItemEntity::discard);
        scene.mock().leave();
    }

    private static Optional<TerminalRefusal> buy(Scene scene, ComponentTrack track, int tier) {
        return act(scene, args(track.id(), tier));
    }

    private static Optional<TerminalRefusal> act(Scene scene, CompoundTag args) {
        return Terminals.act(scene.player(), scene.terminal(), UpgradeTerminal.BUY, args);
    }

    private static CompoundTag args(String track, int tier) {
        CompoundTag args = new CompoundTag();
        args.putString(UpgradeTerminal.TRACK_KEY, track);
        args.putInt(UpgradeTerminal.TIER_KEY, tier);
        return args;
    }

    /** How many items the player carries. */
    private static int carried(ServerPlayer player) {
        int total = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            total += player.getInventory().getItem(slot).getCount();
        }
        return total;
    }

    private static long balance(GameTestHelper helper, Scene scene) {
        return Charters.findOrThrow(helper.getLevel().getServer(), scene.charter())
                .orElseThrow()
                .account();
    }

    /** The labels of the part items lying around the terminal. */
    private static List<PartLabel> drops(GameTestHelper helper, Scene scene) {
        return helper
                .getLevel()
                .getEntitiesOfClass(
                        ItemEntity.class,
                        new AABB(Vec3.atCenterOf(scene.terminal()), Vec3.atCenterOf(scene.terminal())).inflate(60))
                .stream()
                .flatMap(item -> ComponentItems.labelOf(item.getItem()).stream())
                .toList();
    }

    private static void expectEqual(GameTestHelper helper, String what, long expected, long actual) {
        if (expected != actual) {
            throw failure(helper, "%s: expected %s, got %s", what, expected, actual);
        }
    }

    private static void expectEqual(GameTestHelper helper, String what, float expected, float actual) {
        if (Math.abs(expected - actual) > EPSILON) {
            throw failure(helper, "%s: expected %s, got %s", what, expected, actual);
        }
    }

    private static void expectSame(GameTestHelper helper, Object actual, Object expected, String what) {
        if (!expected.equals(actual)) {
            throw failure(helper, "%s: expected %s, got %s", what, expected, actual);
        }
    }
}
