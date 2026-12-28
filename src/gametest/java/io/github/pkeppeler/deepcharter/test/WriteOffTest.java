package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.balance;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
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
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.LossTuning;
import io.github.pkeppeler.deepcharter.hangar.LostPods;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.WriteOff;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.test.support.balance.Entries;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrailData;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.WreckState;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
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
    private static final int FAR_DEPTH = 43;
    /** Ticks for a chat line to reach a mock client. */
    private static final int TELL_TICKS = 20;
    /** How often a loaded given-up wreck is tried again ({@code MoleIssue}'s check). */
    private static final int PASS_TICKS = 20;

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

        /** The pod {@code id} as a crash brings it back: from an older save of its chunk. */
        PodEntity back(UUID id) {
            PodEntity back =
                    TestEntities.create(PodRegistry.PROSPECTOR, helper.getLevel(), EntitySpawnReason.TRIGGERED);
            back.setUUID(id);
            back.setPos(home());
            PodComponents.register(back, charter());
            helper.getLevel().addFreshEntity(back);
            return back;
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

        /** The first press for {@code pod}, then the wait before the second may come. */
        void arm(MockPlayer presser, UUID pod) {
            WriteOffTest.arm(helper, presser, console, pod);
        }

        /** Both presses for {@code pod}. */
        void giveUp(MockPlayer presser, UUID pod) {
            WriteOffTest.giveUp(helper, presser, console, pod);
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

    private static void arm(GameTestHelper helper, MockPlayer presser, BlockPos console, UUID pod) {
        expectDone(helper, press(presser, console, HangarTerminal.WRITE_OFF, pod), "the first press");
        WriteOff.ageArming(presser.player().getUUID(), HangarView.CONFIRM_DELAY_TICKS);
    }

    private static void giveUp(GameTestHelper helper, MockPlayer presser, BlockPos console, UUID pod) {
        arm(helper, presser, console, pod);
        expectDone(helper, press(presser, console, HangarTerminal.CONFIRM_WRITE_OFF, pod), "the second press");
    }

    private static void scene(GameTestHelper helper, String name, Consumer<Scene> body) {
        scene(helper, name, body, helper::succeed);
    }

    /** As the other, with {@code end} to say when the test succeeds. */
    private static void scene(GameTestHelper helper, String name, Consumer<Scene> body, Runnable end) {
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
                    end.run();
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
            scene.arm(scene.director(), fallen.getUUID());
            scene.sink(fallen, 600);
            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(fallen, helper.getLevel());
            expectRefused(
                    helper,
                    press(scene.director(), scene.console(), HangarTerminal.CONFIRM_WRITE_OFF, fallen.getUUID()),
                    "a second press at another price");
            expect(helper, scene.view(scene.director()).asked().isPresent(), "the console asks again at the new price");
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
            PodEntity seeker = scene.pod(Chassis.MOLE, false);
            seeker.setPos(back.position().add(4, 0, 0));
            ScannerPods.fit(server(helper), scene.director().player(), seeker, ComponentTrack.LOCATOR, 2);
            WreckLocator.Reading reading = WreckLocator.locate(helper.getLevel(), seeker);
            expect(
                    helper,
                    !reading.found()
                            || !seeker.blockPosition()
                                    .offset(reading.dx(), reading.dy(), reading.dz())
                                    .equals(back.blockPosition()),
                    "the locator does not point to what was given up: %s",
                    reading);
            seeker.discard();
            // A neighbour test's ownerless wreck may lie in the console's reach: then a press would restore that one.
            Optional<HangarView.Restore> offer = scene.view(scene.director()).restore();
            String serial = PodComponents.registration(back).orElseThrow().serial();
            expect(
                    helper,
                    offer.flatMap(HangarView.Restore::serial)
                            .filter(serial::equals)
                            .isEmpty(),
                    "the console offers to restore what was given up: %s",
                    offer);
            if (offer.isEmpty()) {
                expectRefused(
                        helper,
                        act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                        "a restore of what was given up");
            }
            expect(helper, Wrecks.isWreck(back), "what was given up is not restored");

            MockPlayer again = MockPlayers.join(helper, "Away Pilot", pilotId);
            again.player().setGameMode(GameType.SURVIVAL);
            inTheOpen(helper, again);
            ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(back, helper.getLevel());
            expect(
                    helper,
                    back.isRemoved() && again.player().getInventory().countItem(Items.EMERALD) == 5,
                    "the pilot has the pack and the wreck is gone");
        });
    }

    private static long told(MockPlayer mock, String key) {
        return mock.chatMessages().stream()
                .filter(message -> message.getContents() instanceof TranslatableContents line
                        && line.getKey().equals("deepcharter.hangar." + key))
                .count();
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
                scene.arm(presser, id);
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

    /**
     * What the way to another Prospector goes by (#2648): a bare pod stands in for the one given up, so the crew has
     * one still, and only a scrap leaves it without.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aCrewIsWithoutAProspectorOnlyOnceItIsScrapped(GameTestHelper helper) {
        scene(helper, "Trail Scrapper", scene -> {
            ProspectorTrailData trail = new ProspectorTrailData();
            WorldData.with(server(helper), ProspectorTrailData.TYPE, trail, () -> {
                PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
                expectBiggerPods(helper, trail, List.of(pod.getUUID()), "a Prospector of theirs");
                scene.lose(pod, 300);
                expectBiggerPods(helper, trail, List.of(pod.getUUID()), "a lost one is still theirs");
                Set<UUID> before = scene.held();
                scene.giveUp(scene.director(), pod.getUUID());
                PodEntity bare = scene.bare(before).getFirst();
                expectBiggerPods(helper, trail, List.of(bare.getUUID()), "given up for a bare one");
                scene.lose(bare, 300);
                bare.setPos(scene.home());
                expectDone(helper, MoleSlotTest.scrap(helper, scene.director(), scene.console()), "the scrap");
                expectBiggerPods(helper, trail, List.of(), "scrapped");
            });
        });
    }

    /** The crews of the world's own record, as saved. */
    private static Stream<JsonObject> crewsOnRecord(GameTestHelper helper) {
        ProspectorTrailData trail = server(helper).getDataStorage().computeIfAbsent(ProspectorTrailData.TYPE);
        return ProspectorTrailData.CODEC
                .encodeStart(JsonOps.INSTANCE, trail)
                .getOrThrow()
                .getAsJsonObject()
                .getAsJsonArray("crews")
                .asList()
                .stream()
                .map(JsonElement::getAsJsonObject);
    }

    /** Whether the world's own record has any pod bigger than a Mole for {@code charter}. */
    private static boolean hasTrailPods(GameTestHelper helper, CharterId charter) {
        JsonElement id = CharterId.CODEC.encodeStart(JsonOps.INSTANCE, charter).getOrThrow();
        return crewsOnRecord(helper)
                .filter(crew -> crew.get("charter").equals(id))
                .findFirst()
                .map(crew -> !crew.getAsJsonArray("pods").isEmpty())
                .orElse(false);
    }

    /** Whether the world's own record has {@code pod} among some crew's pods bigger than a Mole. */
    private static boolean isOnTheTrail(GameTestHelper helper, UUID pod) {
        return crewsOnRecord(helper)
                .anyMatch(crew ->
                        crew.has("pods") && crew.getAsJsonArray("pods").contains(new JsonPrimitive(pod.toString())));
    }

    private static void expectBiggerPods(
            GameTestHelper helper, ProspectorTrailData trail, List<UUID> pods, String when) {
        String saved = ProspectorTrailData.CODEC
                .encodeStart(JsonOps.INSTANCE, trail)
                .getOrThrow()
                .getAsJsonObject()
                .toString();
        String wanted = "\"pods\":" + pods.stream().map(id -> "\"" + id + "\"").toList();
        expect(helper, saved.contains(wanted), "%s: %s should be on record, there is %s", when, wanted, saved);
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
            for (Chassis chassis : List.of(Chassis.PROSPECTOR, Chassis.BADGER, Chassis.HAULER)) {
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
                Item rare = price.rare().orElseThrow().item();
                expectRefused(
                        helper,
                        act(scene.director().player(), scene.console(), HangarTerminal.RESTORE_WRECK),
                        "a find with nothing rare");
                give(scene.director().player(), rare, 1);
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
            CharterId former = charterOf(helper, gone).id();
            PodComponents.register(pod, former);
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
            expect(
                    helper,
                    isOnTheTrail(helper, pod.getUUID()) && !hasTrailPods(helper, former),
                    "the way to another Prospector knows it is theirs");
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
                parked.addAll(HangarPods.fill(server(helper), false));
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

                parked.addAll(HangarPods.fill(server(helper), true));
                PodEntity second = scene.pod(Chassis.PROSPECTOR, true);
                scene.lose(second, 300);
                Set<UUID> now = scene.held();
                UUID id = second.getUUID();
                scene.arm(scene.director(), id);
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
                    scene.bare(before).size() == 1 && scene.debt() == LossTuning.DEFAULT.givenUpAt(LAYER_THREE),
                    "one bare pod for one debt, owed %s",
                    scene.debt());

            PodEntity back = scene.back(pod.getUUID());
            expect(helper, back.isRemoved(), "one that a crash brings back after it was given up goes");

            // A wreck that then left the world: its place goes off the map with it, so nothing waits for its chunk,
            // and once it is given up no record of it stays.
            PodEntity wreck = scene.pod(Chassis.BADGER, true);
            scene.lose(wreck, LAYER_THREE);
            UUID id = wreck.getUUID();
            expect(helper, WreckSightings.find(server(helper), id).isPresent(), "a wreck is on the map");
            wreck.discard();
            expect(
                    helper,
                    WreckSightings.find(server(helper), id).isEmpty(),
                    "a wreck that left the world is off the map");
            scene.giveUp(scene.director(), id);
            String records = LostPods.CODEC
                    .encodeStart(
                            NbtOps.INSTANCE, server(helper).getDataStorage().computeIfAbsent(LostPods.TYPE))
                    .getOrThrow()
                    .toString();
            expect(
                    helper,
                    !records.contains(UUIDUtil.CODEC
                            .encodeStart(NbtOps.INSTANCE, id)
                            .getOrThrow()
                            .toString()),
                    "no lost pod and no wait for a chunk is left on record: %s",
                    records);
        });
    }

    /** A record a crash left of a pod that works is forgotten: the pod is neither given up nor destroyed. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatWorksIsNeverDestroyedByAStaleRecord(GameTestHelper helper) {
        scene(helper, "Stale Record", scene -> {
            PodEntity mole = scene.mole();
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            for (PodEntity working : List.of(mole, pod)) {
                scene.lose(working, 300);
                Versioned.modifyOrThrow(working, WreckRegistry.STATE, state -> WreckState.INTACT);
                expect(helper, scene.view(scene.director()).lost().size() == 1, "the record is stale");
                expectRefused(
                        helper,
                        press(scene.director(), scene.console(), HangarTerminal.WRITE_OFF, working.getUUID()),
                        "giving up a working " + working.chassis().id());
                expect(
                        helper,
                        scene.view(scene.director()).lost().isEmpty() && !working.isRemoved() && scene.debt() == 0,
                        "the record goes and the pod stays");
            }

            PodEntity gone = scene.pod(Chassis.BADGER, true);
            gone.discard();
            expect(helper, scene.view(scene.director()).lost().size() == 1, "a pod that left the world is lost");
            PodEntity back = scene.back(gone.getUUID());
            expect(
                    helper,
                    !back.isRemoved() && scene.view(scene.director()).lost().isEmpty(),
                    "one that a crash brings back is no loss");
            back.discard();
        });
    }

    /** A parked tug is moved off a place for a bigger pod too, and nobody gets a pod built round them. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theBarePodStandsClearOfTugsAndPlayers(GameTestHelper helper) {
        scene(helper, "Tidy Writer", scene -> {
            BlockPos bay = hangarAnchor(helper);
            ServerLevel level = server(helper).overworld();
            MockPlayer bystander = scene.crew("Bystander");
            Vec3 first = Hangar.freeSlot(level, bay, Chassis.PROSPECTOR).orElseThrow();
            stand(helper, bystander, BlockPos.containing(first));
            PodEntity pod = scene.pod(Chassis.PROSPECTOR, true);
            scene.lose(pod, 300);
            Set<UUID> before = scene.held();
            scene.giveUp(scene.director(), pod.getUUID());
            PodEntity bare = scene.bare(before).getFirst();
            expect(
                    helper,
                    Hangar.inBay(server(helper), bare)
                            && !bare.getBoundingBox()
                                    .intersects(bystander.player().getBoundingBox()),
                    "the pod is in the bay and not round the player at %s: %s",
                    first,
                    bare);
            stand(helper, bystander, scene.console());

            List<PodEntity> parked = new ArrayList<>();
            try {
                parked.addAll(HangarPods.fill(server(helper), false));
                PodEntity last = parked.removeLast();
                last.discard();
                PodEntity tug = TestEntities.create(PodRegistry.TUG, level, EntitySpawnReason.TRIGGERED);
                tug.setPos(last.position());
                level.addFreshEntity(tug);
                parked.add(tug);
                expect(
                        helper,
                        Hangar.freeSlot(level, bay, Chassis.PROSPECTOR).isEmpty(),
                        "the tug stands on the last place");
                PodEntity second = scene.pod(Chassis.PROSPECTOR, true);
                scene.lose(second, 300);
                Set<UUID> now = scene.held();
                scene.giveUp(scene.director(), second.getUUID());
                expect(
                        helper,
                        Hangar.inBay(server(helper), scene.bare(now).getFirst()),
                        "the tug makes way and the pod stands in the bay, not before it");
            } finally {
                parked.forEach(PodEntity::discard);
            }
        });
    }

    /** Every member hears once who gave which pod up, from what depth, and which bare one stands where. */
    @GameTest(maxTicks = MAX_TICKS + TELL_TICKS)
    public void theWholeCrewIsToldOnceAndTheConsoleSaysWhatWasDone(GameTestHelper helper) {
        MockPlayer[] crew = {null, null};
        String[] serials = {"", ""};
        scene(
                helper,
                "Told Writer",
                scene -> {
                    crew[0] = scene.director();
                    crew[1] = scene.crew("Told Crew");
                    PodEntity mole = scene.mole();
                    scene.lose(mole, 731);
                    serials[0] = PodComponents.registration(mole).orElseThrow().serial();
                    expect(
                            helper,
                            TerminalNotices.collect(
                                            server(helper),
                                            scene.director().player(),
                                            Optional.empty(),
                                            scene.console())
                                    .isEmpty(),
                            "nothing is said before");
                    scene.giveUp(scene.director(), mole.getUUID());
                    serials[1] = data(helper)
                            .slotOf(scene.director().player().getUUID())
                            .orElseThrow()
                            .serial()
                            .orElseThrow();
                    List<Component> said = TerminalNotices.collect(
                            server(helper), scene.director().player(), Optional.empty(), scene.console());
                    expect(
                            helper,
                            said.size() == 1
                                    && TerminalNotices.isGood(said.getFirst())
                                    && said.getFirst().getContents() instanceof TranslatableContents done
                                    && done.getKey().equals("screen.deepcharter.hangar.write_off.done")
                                    && args(done).equals(List.of(serials[0], serials[1])),
                            "the console says which goes and which stands there: %s",
                            said);
                },
                () -> helper.runAfterDelay(TELL_TICKS - 1, () -> {
                    for (MockPlayer member : crew) {
                        List<TranslatableContents> told = member.chatMessages().stream()
                                .map(Component::getContents)
                                .filter(TranslatableContents.class::isInstance)
                                .map(TranslatableContents.class::cast)
                                .filter(line -> line.getKey().startsWith("deepcharter.hangar.gave_up"))
                                .toList();
                        expect(
                                helper,
                                told.size() == 1
                                        && args(told.getFirst())
                                                .containsAll(List.of("Told Writer", serials[0], "731", serials[1])),
                                "one line names who, which, how deep and which stands there: %s",
                                told);
                    }
                    helper.succeed();
                }));
    }

    /** #2534: a press on a pod that is gone by then names it, since it can stand above another pod's terms. */
    @GameTest(maxTicks = MAX_TICKS + TELL_TICKS)
    public void aPressOnAPodThatIsGoneNamesIt(GameTestHelper helper) {
        MockPlayer[] director = {null};
        String[] serial = {""};
        scene(
                helper,
                "Late Presser",
                scene -> {
                    director[0] = scene.director();
                    PodEntity prospector = scene.pod(Chassis.PROSPECTOR, true);
                    serial[0] =
                            PodComponents.registration(prospector).orElseThrow().serial();
                    scene.lose(prospector, 40);
                    scene.view(scene.director());
                    scene.giveUp(scene.director(), prospector.getUUID());
                    expectRefused(
                            helper,
                            press(scene.director(), scene.console(), HangarTerminal.WRITE_OFF, prospector.getUUID()),
                            "a press on the pod just given up");
                },
                () -> helper.runAfterDelay(TELL_TICKS - 1, () -> {
                    List<Object> named = director[0].actionBarMessages().stream()
                            .map(Component::getContents)
                            .filter(TranslatableContents.class::isInstance)
                            .map(TranslatableContents.class::cast)
                            .filter(line -> line.getKey().equals("deepcharter.hangar.refusal.write_off_gone_named"))
                            .map(line -> line.getArgs()[0])
                            .toList();
                    expect(
                            helper,
                            named.size() == 1 && named.getFirst().toString().contains(serial[0]),
                            "the refusal names %s: %s",
                            serial[0],
                            director[0].actionBarMessages());
                    helper.succeed();
                }));
    }

    /** A pod lost above ground is said to be that, and not lost 0 m down. */
    @GameTest(maxTicks = MAX_TICKS + TELL_TICKS)
    public void aPodLostAboveGroundIsNotSaidToLieZeroMetresDown(GameTestHelper helper) {
        MockPlayer[] writer = {null};
        scene(
                helper,
                "Ground Writer",
                scene -> {
                    writer[0] = scene.director();
                    PodEntity mole = scene.mole();
                    scene.lose(mole, 0);
                    scene.giveUp(scene.director(), mole.getUUID());
                },
                () -> helper.runAfterDelay(TELL_TICKS - 1, () -> {
                    List<String> told = writer[0].chatMessages().stream()
                            .map(Component::getContents)
                            .filter(TranslatableContents.class::isInstance)
                            .map(line -> ((TranslatableContents) line).getKey())
                            .filter(key -> key.startsWith("deepcharter.hangar.gave_up"))
                            .toList();
                    expect(
                            helper,
                            told.size() == 1 && told.getFirst().endsWith("_above_ground"),
                            "one line says it was lost above ground: %s",
                            told);
                    helper.succeed();
                }));
    }

    private static List<String> args(TranslatableContents line) {
        return Stream.of(line.getArgs())
                .map(arg -> arg instanceof Component text ? text.getString() : String.valueOf(arg))
                .toList();
    }

    /**
     * A wreck in a chunk that nobody has loaded, whose pilot is away: the press asks for the chunk and keeps the pack,
     * and the pilot's return asks for it again, so the pack and the strongbox come home and the wreck goes.
     */
    @GameTest(maxTicks = 5 * FarChunks.AWAIT_BUDGET_TICKS)
    public void aPackAndAStrongboxComeHomeFromAChunkNobodyHasLoaded(GameTestHelper helper) {
        FarWreck far = new FarWreck(helper, 171016, 171016);
        MockPlayer[] pilot = {null};
        far.lost(
                pod -> {
                    pilot[0] = MockPlayers.join(helper, "Far Pilot");
                    joinCharter(helper, far.director, pilot[0]);
                    stash(pod, pilot[0].player().getUUID(), new ItemStack(Items.EMERALD, 5));
                    pod.setAttached(
                            PodStrongbox.STATE,
                            Versioned.of(PodStrongbox.EMPTY.with(0, new ItemStack(Items.DIAMOND, 3))));
                    pilot[0].leave();
                    // Not in the world, as one on ground that is not loaded.
                    PodEntity tug = TestEntities.create(PodRegistry.TUG, pod.level());
                    tug.setPos(pod.position());
                    PodTowing.attach(tug, pod);
                },
                () -> {
                    MinecraftServer server = server(helper);
                    expect(helper, PodTowing.isOnCable(server, far.id), "the wreck left her cable as she unloaded");
                    Set<UUID> before = new HashSet<>(data(helper).held(far.charter()));
                    WorldData.with(
                            server,
                            TownPower.TYPE,
                            TownPowers.on(),
                            () -> giveUp(helper, far.director, far.console, far.id));
                    expect(helper, !PodTowing.isOnCable(server, far.id), "a tug still waits for the wreck given up");
                    data(helper).held(far.charter()).stream()
                            .filter(id -> !before.contains(id))
                            .forEach(id -> Hangar.podOf(server, id).ifPresent(PodEntity::discard));
                },
                List.of(
                        // Kept for its pack, it is off the cable the tick it loads.
                        new Step(
                                "the press to load the chunk",
                                far::isLoaded,
                                () -> expect(
                                        helper,
                                        !PodTowing.isTowed(Hangar.podOf(server(helper), far.id)
                                                .orElseThrow()),
                                        "the wreck given up is still on a cable")),
                        new Step("the chunk to unload with the pack still in it", () -> !far.isLoaded(), () -> {
                            pilot[0] = MockPlayers.join(
                                    helper, "Far Pilot", pilot[0].player().getUUID());
                            pilot[0].player().setGameMode(GameType.SURVIVAL);
                            inTheOpen(helper, pilot[0]);
                        }),
                        new Step(
                                "the pack, the strongbox's line and the end of the wreck",
                                () -> pilot[0].player().getInventory().countItem(Items.EMERALD) == 5
                                        && far.director.chatMessages().stream()
                                                .anyMatch(message -> message.getContents()
                                                                instanceof TranslatableContents line
                                                        && line.getKey().equals("deepcharter.find_set.strongbox_home"))
                                        && !data(helper).state().condemned().contains(far.id)
                                        && !far.isLoaded(),
                                () -> expect(
                                        helper,
                                        !isOnTheTrail(helper, far.id),
                                        "the pod given up came back onto the crew's books as it loaded"))));
    }

    /**
     * A wreck in a chunk that nobody has loaded, whose pilot is on the death screen as it is given up: the pack is
     * kept, and the respawn alone asks for the chunk again, so it comes home with nobody joining (#2707). It runs in an
     * environment of its own: a mock joining in a test beside it would ask for the chunk too.
     */
    @GameTest(maxTicks = 5 * FarChunks.AWAIT_BUDGET_TICKS, environment = "deepcharter-test:write_off_alone")
    public void aDeadPilotsRespawnBringsThePackFromAChunkNobodyHasLoaded(GameTestHelper helper) {
        FarWreck far = new FarWreck(helper, 171656, 171016);
        MockPlayer[] pilot = {null};
        far.lost(
                pod -> {
                    pilot[0] = MockPlayers.join(helper, "Late Pilot");
                    pilot[0].player().setGameMode(GameType.SURVIVAL);
                    inTheOpen(helper, pilot[0]);
                    joinCharter(helper, far.director, pilot[0]);
                    stash(pod, pilot[0].player().getUUID(), new ItemStack(Items.EMERALD, 5));
                },
                () -> {
                    pilot[0].player().kill(helper.getLevel());
                    expect(helper, pilot[0].player().isDeadOrDying(), "the pilot should be dead");
                    far.giveUp();
                },
                List.of(
                        new Step("the line that the pack waits", () -> told(pilot[0], "pack_waits") == 1, () -> {}),
                        new Step("the chunk to unload with the pack still in it", () -> !far.isLoaded(), () -> {
                            pilot[0].respawn();
                            inTheOpen(helper, pilot[0]);
                        }),
                        new Step(
                                "the pack and the end of the wreck",
                                () -> pilot[0].player().getInventory().countItem(Items.EMERALD) == 5
                                        && !data(helper).state().condemned().contains(far.id)
                                        && !far.isLoaded(),
                                () -> {})));
    }

    /**
     * Two pilots' packs in a wreck whose ground stays loaded, one pilot dead and one away as it is given up. Every look
     * is past the pass that tries a loaded wreck every second: the crew reads once that the pack waits, and each pilot
     * gets their own, once (#2707). Whoever paid to give it up is told of each as it goes home, by name, and at the
     * next login when away (#2736).
     */
    @GameTest(maxTicks = 5 * FarChunks.AWAIT_BUDGET_TICKS)
    public void aLoadedWreckKeepsEachPilotsPackForThemAndSaysSoOnce(GameTestHelper helper) {
        FarWreck far = new FarWreck(helper, 171976, 171016);
        MockPlayer[] dead = {null};
        MockPlayer[] away = {null};
        MockPlayer[] director = {null};
        long[] since = {0};
        far.kept(
                pod -> {
                    dead[0] = MockPlayers.join(helper, "Dead Pilot");
                    dead[0].player().setGameMode(GameType.SURVIVAL);
                    inTheOpen(helper, dead[0]);
                    joinCharter(helper, far.director, dead[0]);
                    away[0] = MockPlayers.join(helper, "Gone Pilot");
                    joinCharter(helper, far.director, away[0]);
                    stash(pod, dead[0].player().getUUID(), new ItemStack(Items.EMERALD, 5));
                    stash(pod, away[0].player().getUUID(), new ItemStack(Items.GOLD_INGOT, 4));
                    away[0].leave();
                },
                () -> {
                    dead[0].player().kill(helper.getLevel());
                    expect(helper, dead[0].player().isDeadOrDying(), "the pilot should be dead");
                    far.giveUp();
                    since[0] = helper.getTick();
                },
                List.of(
                        new Step(
                                "two passes over the wreck",
                                () -> helper.getTick() >= since[0] + 2 * PASS_TICKS,
                                () -> {
                                    expect(
                                            helper,
                                            told(dead[0], "pack_waits") == 1,
                                            "the line should be read once, not %s times",
                                            told(dead[0], "pack_waits"));
                                    expect(
                                            helper,
                                            told(dead[0], "pack_returned") == 0
                                                    && dead[0].player()
                                                                    .getInventory()
                                                                    .countItem(Items.EMERALD)
                                                            == 0,
                                            "a dead pilot is handed nothing");
                                    dead[0].respawn();
                                    inTheOpen(helper, dead[0]);
                                }),
                        new Step(
                                "the dead pilot's pack",
                                () -> dead[0].player().getInventory().countItem(Items.EMERALD) == 5,
                                () -> {
                                    expect(helper, far.isLoaded(), "the other pack still waits");
                                    expect(
                                            helper,
                                            wentHome(far.director).equals(List.of("Dead Pilot")),
                                            "who paid should be told of the dead pilot's pack once, heard %s",
                                            wentHome(far.director));
                                    far.director.leave();
                                    away[0] = MockPlayers.join(
                                            helper,
                                            "Gone Pilot",
                                            away[0].player().getUUID());
                                    away[0].player().setGameMode(GameType.SURVIVAL);
                                    inTheOpen(helper, away[0]);
                                }),
                        new Step("the end of the wreck", () -> !far.isLoaded(), () -> {
                            expect(
                                    helper,
                                    away[0].player().getInventory().countItem(Items.GOLD_INGOT) == 4
                                            && away[0].player().getInventory().countItem(Items.EMERALD) == 0
                                            && dead[0].player().getInventory().countItem(Items.EMERALD) == 5
                                            && dead[0].player().getInventory().countItem(Items.GOLD_INGOT) == 0,
                                    "each pilot has their own pack once");
                            expect(helper, told(dead[0], "pack_waits") == 1, "the line is not said again");
                            director[0] = MockPlayers.join(
                                    helper, "Payer Again", far.director.player().getUUID());
                        }),
                        new Step(
                                "the line for who paid, at the next login",
                                () -> !wentHome(director[0]).isEmpty(),
                                () -> expect(
                                        helper,
                                        wentHome(director[0]).equals(List.of("Gone Pilot")),
                                        "who paid was away, and should read of that pilot once, heard %s",
                                        wentHome(director[0])))));
    }

    /**
     * A restore tells whoever paid of each pack that went home by it, and the holder of an away pilot's stacks whose
     * they are and from which wreck (#2736).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRestoreNamesThePilotToWhoeverPaidAndToTheHolder(GameTestHelper helper) {
        List<Runnable> read = new ArrayList<>();
        Consumer<Scene> restore = scene -> {
            MockPlayer payer = scene.crew("Paying Mate");
            MockPlayer home = scene.crew("Home Pilot");
            MockPlayer away = scene.crew("Away Passenger");
            PodEntity mole = scene.mole();
            String serial = PodComponents.registration(mole).orElseThrow().serial();
            mole.setPos(scene.home());
            mole.damageHull(mole.maxHull());
            expect(helper, Wrecks.isWreck(mole), "the Mole should be a wreck");
            stash(mole, home.player().getUUID(), new ItemStack(Items.EMERALD, 5));
            stash(mole, away.player().getUUID(), new ItemStack(Items.GOLD_INGOT, 4));
            away.leave();

            expectDone(
                    helper, act(payer.player(), scene.console(), HangarTerminal.RESTORE_WRECK), "a crewmate's restore");

            MockPlayer holder = scene.director();
            // A mock reads what it was sent on its own tick.
            read.add(() -> {
                expect(
                        helper,
                        packLine(payer, "pack_went_home").equals(List.of("Home Pilot", serial)),
                        "who paid should read whose pack went home and from which wreck, read %s",
                        packLine(payer, "pack_went_home"));
                expect(
                        helper,
                        packLine(holder, "pack_held").equals(List.of("Away Passenger", serial, "1")),
                        "the holder should read whose stacks they hold and from which wreck, read %s",
                        packLine(holder, "pack_held"));
                expect(
                        helper,
                        told(payer, "pack_went_home") == 1 && told(holder, "pack_went_home") == 0,
                        "only who paid is told, once");
            });
        };
        scene(
                helper,
                "Mole Holder",
                restore,
                () -> helper.runAfterDelay(2, () -> {
                    read.forEach(Runnable::run);
                    helper.succeed();
                }));
    }

    /** The arguments of the one {@code deepcharter.hangar.<key>} line {@code mock} was sent, as text; none if not. */
    private static List<String> packLine(MockPlayer mock, String key) {
        return mock.chatMessages().stream()
                .map(Component::getContents)
                .filter(TranslatableContents.class::isInstance)
                .map(TranslatableContents.class::cast)
                .filter(line -> line.getKey().equals("deepcharter.hangar." + key))
                .flatMap(line -> Arrays.stream(line.getArgs()))
                .map(arg -> arg instanceof Component words ? words.getString() : String.valueOf(arg))
                .toList();
    }

    /** The pilots {@code mock} was told had their pack go home, in order. */
    private static List<Object> wentHome(MockPlayer mock) {
        return mock.chatMessages().stream()
                .map(Component::getContents)
                .filter(TranslatableContents.class::isInstance)
                .map(TranslatableContents.class::cast)
                .filter(line -> line.getKey().equals("deepcharter.hangar.pack_went_home"))
                .map(line -> line.getArgs()[0])
                .toList();
    }

    /**
     * Version 8 listed the condemned pods and, apart, who wrote each off: a save of it loads as one record a wreck,
     * with nobody who paid and nothing owed of a pack (#2736).
     */
    @GameTest
    public void aVersion8SavesCondemnedWrecksKeepTheirWriters(GameTestHelper helper) {
        UUID written = UUID.randomUUID();
        UUID writer = UUID.randomUUID();
        UUID crews = UUID.randomUUID();
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.putInt("version", 8);
        ListTag condemned = new ListTag();
        condemned.add(new IntArrayTag(UUIDUtil.uuidToIntArray(written)));
        condemned.add(new IntArrayTag(UUIDUtil.uuidToIntArray(crews)));
        saved.put("condemned", condemned);
        CompoundTag wrote = new CompoundTag();
        wrote.putIntArray("pod", UUIDUtil.uuidToIntArray(written));
        wrote.putIntArray("player", UUIDUtil.uuidToIntArray(writer));
        ListTag writers = new ListTag();
        writers.add(wrote);
        saved.put("writers", writers);
        HangarData older = HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        List<HangarData.Condemned> expected = List.of(
                new HangarData.Condemned(written, Optional.of(writer), Optional.empty()),
                new HangarData.Condemned(crews, Optional.empty(), Optional.empty()));
        expect(
                helper,
                older.isReadable()
                        && older.state().wrecks().equals(expected)
                        && older.state().owedPackNotices().isEmpty(),
                "version 8 should read as %s, it reads %s",
                expected,
                older.isReadable() ? older.state() : "unreadable");
        CompoundTag written9 = (CompoundTag)
                HangarData.CODEC.encodeStart(NbtOps.INSTANCE, older).getOrThrow();
        HangarData again = HangarData.CODEC.parse(NbtOps.INSTANCE, written9).getOrThrow();
        expect(
                helper,
                written9.getIntOr("version", 0) == HangarData.VERSION
                        && again.state().wrecks().equals(expected),
                "and keep them written as the new version, it reads %s",
                written9);
        helper.succeed();
    }

    /** Who paid for a condemned wreck, and what a player is owed of a pack, survive a save and a load (#2736). */
    @GameTest
    public void whoPaidAndWhatTheyAreOwedSurviveASave(GameTestHelper helper) {
        CompoundTag owed = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        UUID id = UUID.randomUUID();
        CompoundTag wreck = new CompoundTag();
        wreck.putIntArray("pod", UUIDUtil.uuidToIntArray(UUID.randomUUID()));
        wreck.putIntArray("payer", UUIDUtil.uuidToIntArray(id));
        ListTag wrecks = new ListTag();
        wrecks.add(wreck);
        owed.put("condemned_wrecks", wrecks);
        ListTag notices = new ListTag();
        CompoundTag notice = new CompoundTag();
        notice.putIntArray("player", UUIDUtil.uuidToIntArray(id));
        notice.putString("pilot", "Gone Pilot");
        notice.putString("serial", "PROSPECTOR-0003");
        notices.add(notice);
        owed.put("owed_pack_notices", notices);
        HangarData loaded = HangarData.CODEC.parse(NbtOps.INSTANCE, owed).getOrThrow();
        CompoundTag again = (CompoundTag)
                HangarData.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
        expect(
                helper,
                again.getListOrEmpty("condemned_wrecks").equals(wrecks)
                        && again.getListOrEmpty("owed_pack_notices").equals(notices),
                "who paid and what they are owed should survive a save and a load, it reads %s",
                again);
        helper.succeed();
    }

    /** On the floor of a test with a console, clear of every block: a mock joins with its head in the console. */
    private static void inTheOpen(GameTestHelper helper, MockPlayer mock) {
        mock.teleportTo(helper.getLevel(), helper.absoluteVec(new Vec3(3.5, 2, 3.5)), 0f, 0f);
    }

    /** An older world has a crew's wreck on its books and on the map and not as a loss: the start looks for it. */
    @GameTest(maxTicks = 4 * FarChunks.AWAIT_BUDGET_TICKS)
    public void theStartLoadsAnOlderWorldsWreckAndItsLoadRecordsIt(GameTestHelper helper) {
        FarWreck far = new FarWreck(helper, 171336, 171016);
        far.lost(
                pod -> {},
                () -> {
                    int depth = far.view().getFirst().depth();
                    // A restore takes it off both records, and a sighting puts it back on the map alone.
                    WreckEvents.RESTORED.invoker().onRestored(far.pod);
                    WreckSightings.note(server(helper).overworld(), far.pod);
                    expect(helper, far.view().isEmpty(), "it is on no record of losses: %s", far.view());
                    WriteOff.started(server(helper));
                    far.depth = depth;
                },
                List.of(new Step(
                        "the wreck on record as it loads",
                        () -> far.isLoaded()
                                && far.view().size() == 1
                                && far.view().getFirst().depth() == far.depth,
                        () -> Hangar.podOf(server(helper), far.id).ifPresent(PodEntity::discard))));
    }

    /** What a test waits for, and what it does then. */
    private record Step(String what, BooleanSupplier holds, Runnable then) {}

    /**
     * A crew's Prospector, wrecked in a chunk that is then really unloaded, on the world's own records: the waits take
     * many ticks, over which no record may be swapped.
     */
    private static final class FarWreck {
        private final GameTestHelper helper;
        private final BlockPos at;
        private final MockPlayer director;
        private final BlockPos console;
        private final PodEntity pod;
        private final UUID id;
        private int depth;

        FarWreck(GameTestHelper helper, int x, int z) {
            this.helper = helper;
            this.at = new BlockPos(x, LayerTuning.DEFAULT.seaLevel() - FAR_DEPTH, z);
            this.director = member(helper, "Far Crew");
            this.console = console(helper, director);
            // Over the many ticks of a wait, a mock with its feet in the floor suffocates.
            inTheOpen(helper, director);
            this.pod = TestEntities.create(
                    PodRegistry.PROSPECTOR, server(helper).overworld(), EntitySpawnReason.TRIGGERED);
            this.id = pod.getUUID();
        }

        CharterId charter() {
            return charterOf(helper, director).id();
        }

        boolean isLoaded() {
            return Hangar.podOf(server(helper), id).isPresent();
        }

        List<HangarView.Lost> view() {
            return HangarTerminal.view(
                            server(helper), director.player(), Optional.of(charterOf(helper, director)), console)
                    .lost();
        }

        /** Both presses for it, with the bare pod it gives taken away again. */
        void giveUp() {
            Set<UUID> before = new HashSet<>(data(helper).held(charter()));
            WorldData.with(
                    server(helper),
                    TownPower.TYPE,
                    TownPowers.on(),
                    () -> WriteOffTest.giveUp(helper, director, console, id));
            data(helper).held(charter()).stream()
                    .filter(pod -> !before.contains(pod))
                    .forEach(pod -> Hangar.podOf(server(helper), pod).ifPresent(PodEntity::discard));
        }

        /** As {@link #lost}, but its chunk stays loaded. */
        void kept(Consumer<PodEntity> laden, Runnable then, List<Step> steps) {
            run(false, laden, then, steps);
        }

        /** Wrecks it with {@code laden}, runs {@code unloaded} once its chunk is not loaded, then each step in turn. */
        void lost(Consumer<PodEntity> laden, Runnable unloaded, List<Step> steps) {
            run(true, laden, unloaded, steps);
        }

        private void run(boolean unload, Consumer<PodEntity> laden, Runnable ready, List<Step> steps) {
            ServerLevel level = server(helper).overworld();
            int chunkX = at.getX() >> 4;
            int chunkZ = at.getZ() >> 4;
            int[] step = {-3};
            FarChunks.Deadline[] by = {null};
            TestTicks.each(helper, () -> {
                if (step[0] == -3 || step[0] == steps.size()) {
                    return;
                }
                if (step[0] == -2) {
                    for (BlockPos floor : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, -1, 3))) {
                        level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                    }
                    for (BlockPos air : BlockPos.betweenClosed(at.offset(-3, 0, -3), at.offset(3, 4, 3))) {
                        level.setBlockAndUpdate(air, Blocks.AIR.defaultBlockState());
                    }
                    pod.setPos(Vec3.atBottomCenterOf(at));
                    PodComponents.register(pod, charter());
                    level.addFreshEntity(pod);
                    pod.damageHull(pod.maxHull());
                    laden.accept(pod);
                    if (unload) {
                        FarChunks.release(helper, level, chunkX, chunkZ);
                    }
                    by[0] = FarChunks.deadline();
                    step[0] = -1;
                } else if (step[0] == -1) {
                    if (!unload || by[0].awaitUnloaded(helper, level, chunkX, chunkZ)) {
                        expect(helper, isLoaded() != unload, "the wreck is loaded: %s", isLoaded());
                        ready.run();
                        by[0] = FarChunks.deadline();
                        step[0] = 0;
                    }
                } else {
                    Step now = steps.get(step[0]);
                    boolean holds = now.holds().getAsBoolean();
                    by[0].await(helper, level, holds, () -> "waited in vain for " + now.what());
                    if (holds) {
                        now.then().run();
                        by[0] = FarChunks.deadline();
                        if (++step[0] == steps.size()) {
                            clearFloor(helper);
                            helper.succeed();
                        }
                    }
                }
            });
            FarChunks.awaitEntityTicking(helper, level, at, () -> step[0] = -2);
        }
    }

    /** Scrapping a deep wreck and buying a new Mole costs no less than restoring it would have. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aMoleBoughtAfterAScrapCostsWhatTheRestoreWould(GameTestHelper helper) {
        scene(helper, "Scrap Saver", scene -> {
            PodEntity mole = scene.mole();
            scene.lose(mole, 500);
            mole.setPos(scene.home());
            expectDone(helper, MoleSlotTest.scrap(helper, scene.director(), scene.console()), "scrapping the wreck");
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
     * #2482: the price of the next Mole goes with the player who lost it, so one who scraps, leaves the charter its
     * parts and founds another still pays it, and the parts stay the old charter's.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void leavingTheCharterAfterAScrapDoesNotLeaveTheNextMolesPriceBehind(GameTestHelper helper) {
        scene(helper, "Scrap Stayers", scene -> {
            MockPlayer leaver = scene.crew("Scrap Leaver");
            stand(helper, leaver, hangarAnchor(helper));
            expect(helper, MoleIssue.issue(server(helper), leaver.player()), "the member's Mole should be issued");
            stand(helper, leaver, scene.console());
            PodEntity mole = scene.podOf(
                    data(helper).slotOf(leaver.player().getUUID()).orElseThrow().pod());
            scene.lose(mole, 500);
            mole.setPos(scene.home());
            expectDone(helper, MoleSlotTest.scrap(helper, leaver, scene.console()), "scrapping the wreck");
            expect(
                    helper,
                    Charters.leave(server(helper), leaver.player().getUUID()).isEmpty(),
                    "the member leaves");
            TestCharters.found(helper, server(helper), leaver.player());
            expectDone(helper, act(leaver.player(), scene.console(), HangarTerminal.TAKE_MOLE), "buying the next");
            expect(
                    helper,
                    charterOf(helper, leaver).debt() == LossTuning.DEFAULT.restoredAt(500),
                    "the new charter owes what the restore would have cost, owes %s",
                    charterOf(helper, leaver).debt());
        });
    }

    /** #2482: another charter's part drops with the scrap, but the line does not promise the scrapper a part. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aScrapWithOnlyAVoidPartPromisesNoPart(GameTestHelper helper) {
        scene(helper, "Void Scrapper", scene -> {
            PodEntity mole = scene.mole();
            ItemStack theirs =
                    ComponentItems.mint(server(helper), ComponentTrack.DRILL, 1, new CharterId(UUID.randomUUID()));
            PodComponents.installAndDropReplaced(mole, theirs);
            scene.lose(mole, 0);
            mole.setPos(scene.home());
            expectDone(helper, MoleSlotTest.scrap(helper, scene.director(), scene.console()), "scrapping the wreck");
            expect(
                    helper,
                    scene.view(scene.director()).lost().isEmpty()
                            && TerminalNotices.collect(
                                            server(helper),
                                            scene.director().player(),
                                            Optional.of(charterOf(helper, scene.director())),
                                            scene.console())
                                    .stream()
                                    .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                                            && contents.getKey().equals("screen.deepcharter.hangar.scrap.done_bare")),
                    "the line should say only that the hold is in the pack");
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
