package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HaulerTuning;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLore;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Hauler (#2550): its three seats, its size, its tier cap, its lean toward cargo weighed with
 * real ore, and its first restore for money and Lymphium. Where its wreck lies is {@code ConvoyNineTest}'s.
 */
public class HaulerChassisTest {
    private static final AtomicInteger CHARTERS = new AtomicInteger();
    private static final long PRICE = 25_000;

    @GameTest
    public void theHaulerIsAFourByFourBoxAndTakesPartsUpToTierFive(GameTestHelper helper) {
        CharterId charter = charter(helper);
        PodEntity hauler = helper.spawn(PodRegistry.HAULER, new Vec3(4, 2, 4));
        try {
            expect(
                    helper,
                    hauler.getBbWidth() == 3.9f && hauler.getBbHeight() == 3.9f,
                    "the Hauler's hitbox is 3.9 x 3.9, it is %s x %s",
                    hauler.getBbWidth(),
                    hauler.getBbHeight());
            expect(
                    helper,
                    Chassis.HAULER.boreWidth() == 4 && Chassis.HAULER.boreHeight() == 4,
                    "it bores 4 x 4, through the colony's 4 x 4 doors");
            PodComponents.register(hauler, charter);
            for (ComponentTrack track : List.of(ComponentTrack.HULL, ComponentTrack.CARGO_BAY)) {
                PodComponents.install(
                        hauler, ComponentItems.mint(helper.getLevel().getServer(), track, track.maxTier(), charter));
                expect(
                        helper,
                        PodComponents.effectiveTier(hauler, track) == 5,
                        "the best %s works at tier 5, it works at %s",
                        track.id(),
                        PodComponents.effectiveTier(hauler, track));
            }
            expect(
                    helper,
                    PodComponents.registration(hauler).orElseThrow().serial().startsWith("HAULER-"),
                    "a Hauler's serial starts with HAULER, it is %s",
                    PodComponents.registration(hauler).orElseThrow().serial());
            helper.succeed();
        } finally {
            hauler.discard();
        }
    }

    @GameTest
    public void threePlayersTakeItsThreeSeatsAndAFourthFindsNone(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.HAULER, new Vec3(4, 2, 4));
        List<MockPlayer> crew = List.of(
                MockPlayers.join(helper, "HaulerPilot"),
                MockPlayers.join(helper, "HaulerNavigator"),
                MockPlayers.join(helper, "HaulerOperator"));
        MockPlayer fourth = MockPlayers.join(helper, "HaulerStowaway");
        try {
            for (int seat = 0; seat < crew.size(); seat++) {
                expect(helper, crew.get(seat).player().startRiding(pod), "seat %s takes a rider", seat);
                expect(
                        helper,
                        PodSeat.find(pod, crew.get(seat).player()).equals(Optional.of(PodSeat.values()[seat])),
                        "rider %s aboard is the %s",
                        seat,
                        PodSeat.values()[seat]);
            }
            expect(helper, !fourth.player().startRiding(pod), "a fourth player cannot board a Hauler");
            helper.succeed();
        } finally {
            pod.ejectPassengers();
            pod.discard();
        }
    }

    /** Its hull is thicker than another chassis' with the same part, at every tier a Badger takes too. */
    @GameTest
    public void itsHullIsThickerWithTheSamePart(GameTestHelper helper) {
        CharterId charter = charter(helper);
        PodEntity hauler = helper.spawn(PodRegistry.HAULER, new Vec3(4, 2, 4));
        PodEntity badger = helper.spawn(PodRegistry.BADGER, new Vec3(4, 7, 4));
        try {
            for (int tier = 0; tier <= Chassis.BADGER.tierCap(); tier++) {
                for (PodEntity pod : List.of(hauler, badger)) {
                    if (tier == 0) {
                        PodComponents.register(pod, charter);
                    } else {
                        PodComponents.install(
                                pod,
                                ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.HULL, tier, charter));
                    }
                }
                expect(
                        helper,
                        Math.abs(hauler.maxHull() - HaulerTuning.DEFAULT.hullTimes() * badger.maxHull()) < 0.01f,
                        "with a tier %s hull part a Hauler has %s hull and a Badger %s",
                        tier,
                        hauler.maxHull(),
                        badger.maxHull());
            }
            helper.succeed();
        } finally {
            hauler.discard();
            badger.discard();
        }
    }

    /**
     * The lean (SPEC section 7), weighed: the same ore in the same bay puts its share on a Hauler's rotor, any tier.
     */
    @GameTest
    public void theSameOreInTheSameBayWeighsLessOnAHauler(GameTestHelper helper) {
        CharterId charter = charter(helper);
        PodEntity hauler = helper.spawn(PodRegistry.HAULER, new Vec3(4, 2, 4));
        PodEntity badger = helper.spawn(PodRegistry.BADGER, new Vec3(4, 7, 4));
        float share = HaulerTuning.DEFAULT.oreWeightShare();
        try {
            for (int tier = 0; tier <= 4; tier++) {
                for (PodEntity pod : List.of(hauler, badger)) {
                    if (tier == 0) {
                        PodComponents.register(pod, charter);
                        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.LAWRENCIUM));
                    } else {
                        PodComponents.install(
                                pod,
                                ComponentItems.mint(
                                        helper.getLevel().getServer(), ComponentTrack.CARGO_BAY, tier, charter));
                    }
                }
                expect(
                        helper,
                        badger.cargoMass() > 0 && Math.abs(hauler.cargoMass() - share * badger.cargoMass()) < 1e-3f,
                        "in a tier %s bay the ore weighs %s on a Hauler and %s on a Badger, a share of %s",
                        tier,
                        hauler.cargoMass(),
                        badger.cargoMass(),
                        share);
                expect(
                        helper,
                        PodStats.of(hauler).cargoSlots() == PodStats.of(badger).cargoSlots(),
                        "the lean is weight and not slots");
            }
            helper.succeed();
        } finally {
            hauler.discard();
            badger.discard();
        }
    }

    /**
     * HAULER-0009 restores for $25,000 and 1 Lymphium and keeps its number; short of the Lymphium it is refused and
     * nothing is spent.
     */
    @GameTest(maxTicks = FoundingMoleHangarTest.MAX_TICKS)
    public void restoringTheHaulerTakesMoneyAndLymphiumAndKeepsItsNumber(GameTestHelper helper) {
        FoundingMoleHangarTest.inTheHangar(
                helper,
                before -> FoundingMoleHangarTest.withFreshWorld(helper, () -> {
                    FoundingMoleHangarTest.foundTheHangar(helper);
                    MockPlayer owner = FoundingMoleHangarTest.member(helper, "HaulerRestorer");
                    BlockPos console = FoundingMoleHangarTest.console(helper, owner);
                    PodEntity wreck = helper.spawn(PodRegistry.HAULER, new Vec3(6, 2, 6));
                    PodComponents.markLore(wreck, Serials.FAMOUS_HAULER);
                    wreck.damageHull(wreck.maxHull());
                    FoundingMoleHangarTest.deposit(helper, owner, PRICE + 1);
                    long had = FoundingMoleHangarTest.balance(helper, owner);

                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a Hauler with no Lymphium");
                    expect(
                            helper,
                            Wrecks.isWreck(wreck) && FoundingMoleHangarTest.balance(helper, owner) == had,
                            "a refused restore spends nothing and leaves the wreck: balance %s",
                            FoundingMoleHangarTest.balance(helper, owner));

                    // The one who presses has to carry it: a crewmate at the console who does is named.
                    MockPlayer mate = MockPlayers.join(helper, "HaulerMate");
                    TestCharters.join(
                            helper,
                            helper.getLevel().getServer(),
                            FoundingMoleHangarTest.charterOf(helper, owner).id(),
                            owner.player(),
                            mate.player());
                    mate.teleportTo(owner.player().level(), owner.player().position(), 0f, 0f);
                    FoundingMoleHangarTest.give(mate.player(), LayerItems.LYMPHIUM, 1);
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring with the Lymphium in a crewmate's pack");
                    mate.player().getInventory().clearContent();

                    FoundingMoleHangarTest.give(owner.player(), LayerItems.LYMPHIUM, 2);
                    expectDone(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring the Hauler");
                    expect(
                            helper,
                            FoundingMoleHangarTest.balance(helper, owner) == had - PRICE
                                    && FoundingMoleHangarTest.count(owner.player(), LayerItems.LYMPHIUM) == 1,
                            "it takes $25,000 and 1 Lymphium: %s of %s left, %s in the pack",
                            FoundingMoleHangarTest.balance(helper, owner),
                            had,
                            FoundingMoleHangarTest.count(owner.player(), LayerItems.LYMPHIUM));
                    expect(
                            helper,
                            !Wrecks.isWreck(wreck)
                                    && PodComponents.registration(wreck)
                                            .orElseThrow()
                                            .serial()
                                            .equals(Serials.FAMOUS_HAULER),
                            "HAULER-0009 is whole and keeps its number: %s",
                            PodComponents.registration(wreck));
                    wreck.discard();
                    // Another found one is the next crew's.
                    PodEntity second = helper.spawn(PodRegistry.HAULER, new Vec3(6, 2, 6));
                    second.damageHull(second.maxHull());
                    FoundingMoleHangarTest.deposit(helper, owner, PRICE);
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a second found Hauler");
                    expect(
                            helper,
                            Wrecks.isWreck(second)
                                    && FoundingMoleHangarTest.count(owner.player(), LayerItems.LYMPHIUM) == 1,
                            "a crew that has had its Hauler restores no second one, and keeps its Lymphium");
                    second.discard();
                    FoundingMoleHangarTest.clearFloor(helper);
                    // The mock reads what the console sent it on its own tick.
                    helper.runAfterDelay(3, () -> {
                        String line = "deepcharter.hangar.refusal.catalyst_with_crewmate";
                        expect(
                                helper,
                                owner.actionBarMessages().toString().contains(line)
                                        || owner.payloadsOf(TerminalViewPayload.class)
                                                .toString()
                                                .contains(line),
                                "the refusal names the crewmate who carries the Lymphium, the player read %s",
                                owner.actionBarMessages());
                        helper.succeed();
                    });
                }));
    }

    /** The counter never hands out a number of lore: the ninth Hauler is HAULER-0010. */
    @GameTest
    public void theCounterSkipsHaulerNine(GameTestHelper helper) {
        Serials serials = new Serials();
        List<String> issued =
                Stream.generate(() -> serials.next("HAULER")).limit(9).toList();
        expect(
                helper,
                issued.getFirst().equals("HAULER-0001") && issued.getLast().equals("HAULER-0010"),
                "nine serials skip HAULER-0009: %s",
                issued);
        helper.succeed();
    }

    /**
     * A mark saved before a Hauler could have one (version 1) still tells the story Prospector, and is written as 2.
     */
    @GameTest
    public void aLoreMarkOfVersionOneStillTellsTheProspector(GameTestHelper helper) {
        for (boolean famous : new boolean[] {true, false}) {
            CompoundTag old = new CompoundTag();
            old.putInt("version", 1);
            old.putBoolean("famous_prospector", famous);
            var codec = Objects.requireNonNull(PodComponents.LORE.persistenceCodec());
            var read = codec.parse(NbtOps.INSTANCE, old).getOrThrow();
            CompoundTag again =
                    (CompoundTag) codec.encodeStart(NbtOps.INSTANCE, read).getOrThrow();
            Optional<String> expected = famous ? Optional.of(Serials.FAMOUS_PROSPECTOR) : Optional.empty();
            expect(
                    helper,
                    again.getInt("version").equals(Optional.of(PodLore.VERSION))
                            && again.getString("serial").equals(expected),
                    "a version 1 mark, famous %s, is written as %s",
                    famous,
                    again);
        }
        helper.succeed();
    }

    private static CharterId charter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID founder = UUID.randomUUID();
        if (Charters.found(server, founder, "Hauler " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow().id();
    }

    /** A limpet can seal onto every chassis that drills: each spot has a plate, and it lies on the hull's own side. */
    @GameTest
    public void everyChassisHasPlatesForLimpets(GameTestHelper helper) {
        for (Chassis chassis : Chassis.all()) {
            for (HullSpot spot : HullSpot.values()) {
                Vec3 plate = spot.plate(chassis, 0);
                expect(
                        helper,
                        plate.dot(spot.outward(0)) > 0 && plate.y > 0 && plate.y < chassis.height(),
                        "a limpet at the %s of a %s sits at %s",
                        spot,
                        chassis.id(),
                        plate);
            }
        }
        helper.succeed();
    }
}
