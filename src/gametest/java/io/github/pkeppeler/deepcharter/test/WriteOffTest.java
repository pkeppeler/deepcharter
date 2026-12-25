package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectRefused;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.give;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.data;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.joinCharter;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.press;
import static io.github.pkeppeler.deepcharter.test.MoleSlotTest.stash;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.LossTuning;
import io.github.pkeppeler.deepcharter.hangar.LostPods;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.WriteOff;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.test.support.balance.Entries;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2419 (ADR 0250): any pod a crew had can be given up for debt priced by the depth it was lost
 * at, with a bare one of its kind at once, or brought home for a tenth of that; a wreck a crew finds keeps its price.
 *
 * <p>A pod is moved to the depth it is lost at and back within one tick, so nothing falls or burns down there. The
 * GameTest level counts depth from sea level, as the campaign does.
 */
public class WriteOffTest {
    private static final long DEEPEST_DEBT = 1_000_000_000L;
    private static final int LAYER_THREE = 700;
    /** Blocks east of the bay's middle where a pod stands that the bay has no room for: the game's own number. */
    private static final int BEFORE_BAY = 13;

    /** One test's console, its director and the pods it makes. */
    private record Scene(GameTestHelper helper, MockPlayer director, BlockPos console) {
        CharterId charter() {
            return charterOf(helper, director).id();
        }

        long debt() {
            return charterOf(helper, director).debt();
        }

        HangarView view(MockPlayer viewer) {
            return HangarTerminal.view(
                    server(helper), viewer.player(), Optional.of(charterOf(helper, viewer)), console);
        }

        MockPlayer crew(String name) {
            MockPlayer crew = MockPlayers.join(helper, name);
            crew.player().setGameMode(GameType.SURVIVAL);
            stand(helper, crew, console);
            joinCharter(helper, director, crew);
            return crew;
        }

        /** A pod on the floor by the console, of the charter when {@code owned}. */
        PodEntity pod(Chassis chassis, boolean owned) {
            PodEntity pod =
                    TestEntities.create(PodRegistry.typeOf(chassis), helper.getLevel(), EntitySpawnReason.TRIGGERED);
            pod.setPos(home());
            if (owned) {
                PodComponents.register(pod, charter());
            }
            helper.getLevel().addFreshEntity(pod);
            return pod;
        }

        Vec3 home() {
            return helper.absoluteVec(new Vec3(5.5, 2, 5.5));
        }

        /** The director's own Mole, issued. */
        PodEntity mole() {
            stand(helper, director, hangarAnchor(helper));
            expect(helper, MoleIssue.issue(server(helper), director.player()), "a Mole should be issued");
            stand(helper, director, console);
            return podOf(data(helper)
                    .slotOf(director.player().getUUID())
                    .orElseThrow()
                    .pod());
        }

        PodEntity podOf(UUID id) {
            return Hangar.podOf(server(helper), id).orElseThrow();
        }

        void lose(PodEntity pod, int depth) {
            sink(pod, depth);
            pod.damageHull(pod.maxHull());
            expect(helper, Wrecks.isWreck(pod), "the pod should be a wreck");
        }

        void sink(PodEntity pod, int depth) {
            Vec3 home = home();
            pod.setPos(home.x, LayerTuning.DEFAULT.seaLevel() - depth, home.z);
        }

        /** Both presses for {@code pod}. */
        void giveUp(MockPlayer presser, UUID pod) {
            expectDone(helper, press(presser, console, HangarTerminal.WRITE_OFF, pod), "the first press");
            WriteOff.ageArming(presser.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
            expectDone(helper, press(presser, console, HangarTerminal.CONFIRM_WRITE_OFF, pod), "the second press");
        }

        /** The working pods of the charter that are not in {@code before}. */
        List<PodEntity> bare(Set<UUID> before) {
            return data(helper).held(charter()).stream()
                    .filter(id -> !before.contains(id))
                    .map(this::podOf)
                    .toList();
        }

        Set<UUID> held() {
            return new HashSet<>(data(helper).held(charter()));
        }

        void leaveNothing() {
            for (UUID id : held()) {
                for (Entity pod : new Entity[] {
                    server(helper).overworld().getEntity(id), helper.getLevel().getEntity(id)
                }) {
                    if (pod != null) {
                        pod.discard();
                    }
                }
            }
        }
    }

    private static void scene(GameTestHelper helper, String name, Consumer<Scene> body) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer director = member(helper, name);
                    Scene scene = new Scene(helper, director, console(helper, director));
                    try {
                        body.accept(scene);
                    } finally {
                        scene.leaveNothing();
                    }
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /**
     * With nothing in the account and the deepest debt, each kind of pod comes back at once, bare, full and working.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void everyKindOfPodIsGivenUpWithNoMoneyForABareOneAtOnce(GameTestHelper helper) {
        scene(helper, "Deep Debtor", scene -> {
            TestMoney.borrow(server(helper), scene.charter(), DEEPEST_DEBT);
            for (Chassis chassis : Chassis.all()) {
                PodEntity lost = chassis.equals(Chassis.MOLE) ? scene.mole() : scene.pod(chassis, true);
                scene.lose(lost, LAYER_THREE);
                lost.setFuel(0f);
                Set<UUID> before = scene.held();
                long owed = scene.debt();

                scene.giveUp(scene.director(), lost.getUUID());

                long price = LossTuning.DEFAULT.givenUpAt(LAYER_THREE);
                expect(
                        helper,
                        balance(helper, scene.director()) == 0 && scene.debt() - owed == price,
                        "a %s lost at %s m is $%s of debt, got %s",
                        chassis.id(),
                        LAYER_THREE,
                        price,
                        scene.debt() - owed);
                expect(helper, lost.isRemoved(), "the wreck of a %s is gone", chassis.id());
                List<PodEntity> bare = scene.bare(before);
                expect(
                        helper,
                        bare.size() == 1
                                && bare.getFirst().chassis().equals(chassis)
                                && !Wrecks.isWreck(bare.getFirst())
                                && bare.getFirst().fuel()
                                        == PodTuning.DEFAULT.shell().fullFuel()
                                && scene.director().player().startRiding(bare.getFirst()),
                        "one working, full %s that its pilot can board, got %s",
                        chassis.id(),
                        bare);
                scene.director().player().stopRiding();
                stand(helper, scene.director(), scene.console());
                expect(
                        helper,
                        scene.view(scene.director()).lost().isEmpty(),
                        "nothing is left to give up: %s",
                        scene.view(scene.director()).lost());
                expectRefused(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.CONFIRM_WRITE_OFF, lost.getUUID()),
                        "giving the same pod up again");
            }
        });
    }

    /** A tow up saves nothing, a fall costs more and asks anew, and above ground is the least there is. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theDepthIsTheDeepestTheWreckHasLain(GameTestHelper helper) {
        scene(helper, "Depth Payer", scene -> {
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            scene.lose(pod, 400);
            scene.sink(pod, 150);
            pod.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            HangarView.Lost seen = scene.view(scene.director()).lost().getFirst();
            expect(helper, seen.depth() == 400 && !seen.own(), "towed up to 150 m it is still 400 m deep: %s", seen);

            PodEntity fallen = scene.pod(Chassis.PROSPECTOR, true);
            scene.lose(fallen, 400);
            expectDone(
                    helper,
                    press(scene.director(), scene.console(), HangarTerminal.WRITE_OFF, fallen.getUUID()),
                    "the first press");
            WriteOff.ageArming(scene.director().player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
            scene.sink(fallen, 600);
            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(fallen, helper.getLevel());
            expectDone(
                    helper,
                    press(scene.director(), scene.console(), HangarTerminal.CONFIRM_WRITE_OFF, fallen.getUUID()),
                    "a second press at another price");
            expect(
                    helper,
                    scene.debt() == 0 && !fallen.isRemoved(),
                    "a price the player was not asked is not charged, owed %s",
                    scene.debt());
            scene.giveUp(scene.director(), fallen.getUUID());
            expect(
                    helper,
                    scene.debt() == LossTuning.DEFAULT.givenUpAt(600),
                    "it costs what 600 m does, owed %s",
                    scene.debt());

            PodEntity high = scene.pod(Chassis.BADGER, true);
            scene.lose(high, -40);
            long owed = scene.debt();
            scene.giveUp(scene.director(), high.getUUID());
            expect(helper, scene.debt() - owed == 2_000, "above ground it is $2,000, owed %s", scene.debt() - owed);
        });
    }

    /**
     * A wreck whose chunk is not loaded, whose pilot is away with their pack in it: given up at once, off the map and
     * out of every list, and gone when it loads, but only once its pilot is back for the pack.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFarWreckWhosePilotIsAwayGoesOnceAndGivesThePackToThemAlone(GameTestHelper helper) {
        scene(helper, "Far Writer", scene -> {
            MockPlayer pilot = scene.crew("Away Pilot");
            UUID pilotId = pilot.player().getUUID();
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            scene.lose(pod, 500);
            stash(pod, pilotId, new ItemStack(Items.EMERALD, 5));
            UUID id = pod.getUUID();
            pilot.leave();
            pod.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            expect(helper, WreckSightings.find(server(helper), id).isPresent(), "the wreck is on the map");
            Set<UUID> before = scene.held();

            scene.giveUp(scene.director(), id);

            expect(
                    helper,
                    scene.debt() == LossTuning.DEFAULT.givenUpAt(500)
                            && scene.bare(before).size() == 1,
                    "one bare pod for $%s, owed %s",
                    LossTuning.DEFAULT.givenUpAt(500),
                    scene.debt());
            expect(helper, WreckSightings.find(server(helper), id).isEmpty(), "the wreck is off the map");
            expect(helper, scene.view(scene.director()).lost().isEmpty(), "it is on no list");

            PodEntity back =
                    TestEntities.create(PodRegistry.PROSPECTOR, helper.getLevel(), EntitySpawnReason.TRIGGERED);
            back.setUUID(id);
            back.setHull(0f);
            back.setPos(scene.home());
            PodComponents.register(back, scene.charter());
            stash(back, pilotId, new ItemStack(Items.EMERALD, 5));
            helper.getLevel().addFreshEntity(back);
            expect(helper, !back.isRemoved(), "it is kept while the pack's owner is away");
            expect(
                    helper,
                    !scene.director().player().getInventory().hasAnyMatching(stack -> stack.is(Items.EMERALD)),
                    "nobody else is handed the pack");
            expect(
                    helper,
                    WreckSightings.find(server(helper), id).isEmpty()
                            && scene.view(scene.director()).lost().isEmpty(),
                    "loaded again, it is still on no map and no list");
            // Not whether it is refused: a neighbour test's ownerless wreck may lie in the console's reach.
            act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK);
            expect(helper, Wrecks.isWreck(back), "what was given up is not restored");

            MockPlayer again = MockPlayers.join(helper, "Away Pilot", pilotId);
            again.player().setGameMode(GameType.SURVIVAL);
            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(back, helper.getLevel());
            expect(
                    helper,
                    back.isRemoved() && again.player().getInventory().countItem(Items.EMERALD) == 5,
                    "the pilot has the pack and the wreck is gone");
        });
    }

    /** Every member sees the crew's lost pod alike, nobody another's Mole; two who press at once pay once. */
    @GameTest(maxTicks = MAX_TICKS)
    public void twoMembersPressingAtOncePayOnce(GameTestHelper helper) {
        scene(helper, "First Presser", scene -> {
            MockPlayer second = scene.crew("Second Presser");
            PodEntity mole = scene.mole();
            scene.lose(mole, 200);
            PodEntity pod = scene.pod(Chassis.BADGER, true);
            scene.lose(pod, 900);
            UUID id = pod.getUUID();
            List<HangarView.Lost> theirs = scene.view(second).lost();
            List<HangarView.Lost> own = scene.view(scene.director()).lost();
            expect(
                    helper,
                    own.size() == 2 && own.getFirst().own() && theirs.equals(own.subList(1, 2)),
                    "the crew's Badger is the same to both and the Mole its owner's alone: %s and %s",
                    own,
                    theirs);
            expectRefused(
                    helper,
                    press(second, scene.console(), HangarTerminal.WRITE_OFF, mole.getUUID()),
                    "giving up another member's Mole");

            Set<UUID> before = scene.held();
            for (MockPlayer presser : List.of(scene.director(), second)) {
                expectDone(helper, press(presser, scene.console(), HangarTerminal.WRITE_OFF, id), "a first press");
                WriteOff.ageArming(presser.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
            }
            expectDone(
                    helper,
                    press(scene.director(), scene.console(), HangarTerminal.CONFIRM_WRITE_OFF, id),
                    "the first");
            expectRefused(
                    helper, press(second, scene.console(), HangarTerminal.CONFIRM_WRITE_OFF, id), "the one after");
            expect(
                    helper,
                    scene.debt() == LossTuning.DEFAULT.givenUpAt(900)
                            && scene.bare(before).size() == 1,
                    "one debt and one Badger, owed %s",
                    scene.debt());
        });
    }

    /** On somebody's cable, it goes from the cable. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWreckOnACableIsGivenUpAndItsTowerIsFree(GameTestHelper helper) {
        scene(helper, "Cable Writer", scene -> {
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            scene.lose(pod, 300);
            pod.setPos(scene.home());
            PodEntity tower = scene.pod(Chassis.BADGER, true);
            tower.setPos(scene.home().add(0, 0, -4));
            PodTowing.attach(tower, pod);
            expect(helper, PodTowing.towed(tower).equals(List.of(pod)), "the wreck is on the cable");
            scene.giveUp(scene.director(), pod.getUUID());
            expect(
                    helper,
                    pod.isRemoved() && PodTowing.towed(tower).isEmpty() && !tower.isRemoved(),
                    "the wreck is gone and the tower tows nothing");
        });
    }

    /** A find costs its kind's price and ore. From then on it is the crew's: a tenth of giving it up, on debt. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFoundWreckIsBoughtOnceAndIsTheCrewsAfter(GameTestHelper helper) {
        scene(helper, "Finder", scene -> {
            for (Chassis chassis : List.of(Chassis.PROSPECTOR, Chassis.BADGER)) {
                HangarTuning.RestoreCost price = HangarTuning.DEFAULT.restoreCost(chassis);
                PodEntity found = scene.pod(chassis, false);
                scene.lose(found, 500);
                found.setPos(scene.home());
                expect(helper, scene.view(scene.director()).lost().isEmpty(), "a find is nobody's to give up");
                expectRefused(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.WRITE_OFF, found.getUUID()),
                        "giving up a find");
                expectRefused(
                        helper,
                        act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                        "a find with no money");
                deposit(helper, scene.director(), price.money());
                OreType ore = price.catalyst().orElseThrow().ore();
                expectRefused(
                        helper,
                        act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                        "a find with no ore");
                give(scene.director().player(), OreRegistry.item(ore), 1);
                long owed = scene.debt();
                expectDone(
                        helper,
                        act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                        "buying the find");
                // The Prospector's first restore brings a message with a bonus.
                long bonus = chassis.equals(Chassis.PROSPECTOR)
                        ? Entries.of("bonus/b3").dollars()
                        : 0;
                expect(
                        helper,
                        balance(helper, scene.director()) == bonus && scene.debt() == owed,
                        "it cost $%s and no debt, left %s",
                        price.money(),
                        balance(helper, scene.director()));
                if (bonus > 0) {
                    TestMoney.spend(server(helper), scene.charter(), bonus);
                }

                scene.lose(found, LAYER_THREE);
                found.setPos(scene.home());
                long restore = LossTuning.DEFAULT.restoredAt(LAYER_THREE);
                HangarView.Restore offer =
                        scene.view(scene.director()).restore().orElseThrow();
                expect(
                        helper,
                        offer.own() && offer.dollars() == restore,
                        "the console asks $%s for the crew's own, got %s",
                        restore,
                        offer);
                expectDone(
                        helper,
                        act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                        "restoring the crew's own with no money and no ore");
                expect(
                        helper,
                        scene.debt() - owed == restore
                                && !Wrecks.isWreck(found)
                                && found.fuel() == PodTuning.DEFAULT.shell().fullFuel(),
                        "it is $%s of debt and full, owed %s",
                        restore,
                        scene.debt() - owed);
                expect(
                        helper,
                        Math.abs(HangarTuning.DEFAULT.tugPrice()
                                        + restore
                                        - LossTuning.DEFAULT.givenUpAt(LAYER_THREE) / 10.0)
                                <= 10,
                        "tug and restore are a tenth of giving it up");
                expect(helper, scene.view(scene.director()).lost().isEmpty(), "a restored pod is not lost");
                found.discard();
                scene.giveUp(scene.director(), found.getUUID());
            }
        });
    }

    /** A wreck whose charter has nobody left is a find for another crew, which has it from then on. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aGoneChartersWreckIsAFindAndThenTheFinders(GameTestHelper helper) {
        scene(helper, "Next Crew", scene -> {
            MockPlayer gone = member(helper, "Gone Crew");
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, false);
            PodComponents.register(pod, charterOf(helper, gone).id());
            scene.lose(pod, 500);
            pod.setPos(scene.home());
            expect(
                    helper,
                    Charters.leave(server(helper), gone.player().getUUID()).isEmpty(),
                    "the last member leaves");
            expect(
                    helper,
                    scene.view(scene.director()).lost().isEmpty()
                            && !scene.view(scene.director())
                                    .restore()
                                    .orElseThrow()
                                    .own(),
                    "it is a find, not the crew's");
            HangarTuning.RestoreCost price = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR);
            deposit(helper, scene.director(), price.money());
            give(
                    scene.director().player(),
                    OreRegistry.item(price.catalyst().orElseThrow().ore()),
                    1);
            expectDone(
                    helper,
                    act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                    "buying the find");
            scene.lose(pod, 600);
            List<HangarView.Lost> lost = scene.view(scene.director()).lost();
            expect(helper, lost.size() == 1 && lost.getFirst().depth() == 600, "lost again, it is theirs: %s", lost);
        });
    }

    /** With the bay full the bare pod stands before its door; with no room there either, the press costs nothing. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFullBayPutsTheBarePodBeforeTheDoorAndNoRoomAtAllCostsNothing(GameTestHelper helper) {
        scene(helper, "Crowded Writer", scene -> {
            BlockPos bay = hangarAnchor(helper);
            List<PodEntity> parked = new ArrayList<>();
            try {
                fill(helper, bay, parked);
                PodEntity first = scene.pod(Chassis.PROSPECTOR, true);
                scene.lose(first, 300);
                Set<UUID> before = scene.held();
                scene.giveUp(scene.director(), first.getUUID());
                long owed = LossTuning.DEFAULT.givenUpAt(300);
                List<PodEntity> bare = scene.bare(before);
                expect(
                        helper,
                        bare.size() == 1
                                && !Hangar.inBay(server(helper), bare.getFirst())
                                && bare.getFirst().getX() > bay.getX()
                                && scene.debt() == owed,
                        "one bare pod east of the full bay for $%s, got %s, owed %s",
                        owed,
                        bare,
                        scene.debt());

                fill(helper, bay.east(BEFORE_BAY), parked);
                PodEntity second = scene.pod(Chassis.PROSPECTOR, true);
                scene.lose(second, 300);
                Set<UUID> now = scene.held();
                UUID id = second.getUUID();
                expectDone(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.WRITE_OFF, id),
                        "the first press");
                WriteOff.ageArming(scene.director().player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
                expectRefused(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.CONFIRM_WRITE_OFF, id),
                        "a write-off with nowhere to put the pod");
                expect(
                        helper,
                        scene.debt() == owed
                                && !second.isRemoved()
                                && scene.held().equals(now)
                                && scene.view(scene.director()).lost().size() == 1,
                        "the refusal costs nothing and the wreck is still theirs, owed %s",
                        scene.debt());

                parked.removeLast().discard();
                expectDone(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.CONFIRM_WRITE_OFF, id),
                        "the same press once a pod has left");
                expect(helper, second.isRemoved() && scene.debt() == 2 * owed, "then it goes, owed %s", scene.debt());
            } finally {
                parked.forEach(PodEntity::discard);
            }
        });
    }

    /** Parks a Prospector of nobody's on every free place round {@code middle}. */
    private static void fill(GameTestHelper helper, BlockPos middle, List<PodEntity> parked) {
        ServerLevel level = server(helper).overworld();
        for (Optional<Vec3> free = Hangar.freeSlot(level, middle, Chassis.PROSPECTOR);
                free.isPresent();
                free = Hangar.freeSlot(level, middle, Chassis.PROSPECTOR)) {
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level, EntitySpawnReason.TRIGGERED);
            pod.setPos(free.get());
            level.addFreshEntity(pod);
            parked.add(pod);
        }
    }

    /** A pod that the void or a command took leaves no wreck, and is still given up for one of its kind. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatLeftNoWreckStillComesBack(GameTestHelper helper) {
        scene(helper, "Void Payer", scene -> {
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            scene.sink(pod, LAYER_THREE);
            pod.discard();
            HangarView.Lost lost = scene.view(scene.director()).lost().getFirst();
            expect(helper, lost.gone() && lost.depth() == LAYER_THREE, "it is lost at that depth: %s", lost);
            Set<UUID> before = scene.held();
            scene.giveUp(scene.director(), pod.getUUID());
            expect(
                    helper,
                    scene.bare(before).size() == 1
                            && scene.debt() == LossTuning.DEFAULT.givenUpAt(LAYER_THREE)
                            && data(helper).state().condemned().isEmpty(),
                    "one bare pod, and no wreck is waited for");
        });
    }

    /** Scrapping a deep wreck and buying a new Mole costs no less than restoring it would have. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aMoleBoughtAfterAScrapCostsWhatTheRestoreWould(GameTestHelper helper) {
        scene(helper, "Scrap Saver", scene -> {
            PodEntity mole = scene.mole();
            scene.lose(mole, 500);
            mole.setPos(scene.home());
            expectDone(
                    helper,
                    act(scene.director().player(), scene.console(), HangarTerminal.SCRAP_WRECK),
                    "scrapping the wreck");
            expect(helper, scene.view(scene.director()).lastMole() == 500, "the console prices the next by 500 m");
            expectDone(
                    helper,
                    act(scene.director().player(), scene.console(), HangarTerminal.TAKE_MOLE),
                    "buying the next");
            expect(
                    helper,
                    scene.debt() == LossTuning.DEFAULT.restoredAt(500)
                            && scene.view(scene.director()).lastMole() == 0,
                    "it costs what the restore would, once: owed %s",
                    scene.debt());
        });
    }

    /**
     * A world saved before lost pods were recorded: a Mole that is not loaded is priced where it was last seen, and any
     * other wreck of the crew's is recorded as it loads.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void anOlderWorldsWrecksCanBeGivenUp(GameTestHelper helper) {
        scene(helper, "Old Hand", scene -> {
            PodEntity mole = scene.mole();
            scene.lose(mole, 350);
            mole.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            scene.lose(pod, 450);
            WorldData.with(server(helper), LostPods.TYPE, new LostPods(), () -> {
                List<HangarView.Lost> lost = scene.view(scene.director()).lost();
                expect(
                        helper,
                        lost.size() == 1
                                && lost.getFirst().own()
                                && lost.getFirst().depth() == 350,
                        "the Mole lies where it was last seen: %s",
                        lost);
                ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(pod, helper.getLevel());
                List<HangarView.Lost> now = scene.view(scene.director()).lost();
                expect(
                        helper,
                        now.size() == 2
                                && now.getLast().chassis().equals(Chassis.PROSPECTOR)
                                && now.getLast().depth() == 450,
                        "the Prospector is recorded as it loads: %s",
                        now);
                scene.giveUp(scene.director(), mole.getUUID());
                expect(
                        helper,
                        scene.debt() == LossTuning.DEFAULT.givenUpAt(350),
                        "the old Mole is given up at its depth, owed %s",
                        scene.debt());
            });
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void lostPodsAreSavedAndANewerVersionsAreKeptAndRefused(GameTestHelper helper) {
        scene(helper, "Saver", scene -> {
            PodEntity pod = scene.pod(Chassis.BADGER, true);
            scene.lose(pod, 950);
            LostPods live = server(helper).getDataStorage().computeIfAbsent(LostPods.TYPE);
            CompoundTag saved = (CompoundTag)
                    LostPods.CODEC.encodeStart(NbtOps.INSTANCE, live).getOrThrow();
            LostPods loaded = LostPods.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
            List<HangarView.Lost> before = scene.view(scene.director()).lost();
            WorldData.with(
                    server(helper),
                    LostPods.TYPE,
                    loaded,
                    () -> expect(
                            helper,
                            scene.view(scene.director()).lost().equals(before) && before.size() == 1,
                            "what is lost survives a save: %s",
                            before));

            CompoundTag future = saved.copy();
            future.putInt("version", UnreadableChecks.FUTURE_VERSION);
            LostPods newer = LostPods.CODEC.parse(NbtOps.INSTANCE, future).getOrThrow();
            WorldData.with(server(helper), LostPods.TYPE, newer, () -> {
                expectRefused(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.WRITE_OFF, pod.getUUID()),
                        "a write-off with records of a newer version");
                expect(
                        helper,
                        scene.view(scene.director()).lost().isEmpty(),
                        "the console lists nothing it cannot read");
                pod.setPos(scene.home());
                ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(pod, helper.getLevel());
                expectDone(
                        helper,
                        act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                        "a restore, priced where the wreck lies");
            });
            expect(
                    helper,
                    LostPods.CODEC
                            .encodeStart(NbtOps.INSTANCE, newer)
                            .getOrThrow()
                            .equals(future),
                    "the newer records are written back as they were");
        });
    }

    /** A pod that still works, dry or not, is never given up: a stranding stays the player's to get home. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStrandedPodIsNoLoss(GameTestHelper helper) {
        scene(helper, "Stranded Pilot", scene -> {
            PodEntity mole = scene.mole();
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            for (PodEntity dry : List.of(mole, pod)) {
                scene.sink(dry, 500);
                dry.setFuel(0f);
                dry.setStranded(true);
                expectRefused(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.WRITE_OFF, dry.getUUID()),
                        "giving up a dry " + dry.chassis().id());
            }
            expect(helper, scene.view(scene.director()).lost().isEmpty() && scene.debt() == 0, "nothing is lost");
        });
    }
}
