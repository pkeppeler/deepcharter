package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;

import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLines;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveState;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.TowJobData;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.Brickworks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for the objective line (#2202, ADR 0208): a new player's path from sign-on to the first upgrade, a
 * case for each {@link ObjectiveState}, the hiding of the line, and the gate on what a player must read before the
 * first dig.
 */
public class ObjectiveLineTest {
    /** The most words a player must read before the first dig. */
    private static final int MOST_WORDS_BEFORE_THE_DIG = 150;

    private static final int TICKS = FarChunks.AWAIT_BUDGET_TICKS + 80;

    /**
     * What a player must read before the first dig, besides the lines of the steps up to it: the transmissions that
     * hold the screen, the chat that comes with the Mole and by the terminals, the state lines that can stand in that
     * stretch and the hints on what they use. Screens the player opens to do a step (the contract terminal's) are not
     * counted, and nor are popups or book pages.
     */
    private static final List<String> ALSO_BEFORE_THE_DIG = List.of(
            "deepcharter.transmission.t01.body",
            "deepcharter.transmission.t02.body",
            "deepcharter.transmission.t06.body",
            "deepcharter.hangar.issued",
            "deepcharter.hangar.spare_fuel",
            "message.deepcharter.surface.salvage_lot",
            "message.deepcharter.terminal.in_reach.how",
            "deepcharter.objective.fuse.take",
            "deepcharter.objective.mole.get",
            "deepcharter.objective.welcome.walk",
            "deepcharter.objective.dig_ground",
            "hint.deepcharter.right_click_use",
            "hint.deepcharter.right_click_salvage",
            "hint.deepcharter.take_fuse",
            "hint.deepcharter.put_fuse");

    /** One player with their issued Mole, and their charter, in a fresh world's records. */
    private record Scene(
            GameTestHelper helper, MinecraftServer server, MockPlayer pilot, PodEntity mole, Charter charter) {
        ServerPlayer player() {
            return pilot.player();
        }

        void done(String... steps) {
            for (String path : steps) {
                complete(step(path));
            }
        }

        /** A step the crew has done, and what doing it leaves on the pilot's Mole. */
        private void complete(Identifier id) {
            HandbookProgressData.get(server).complete(charter.id(), id);
            if (id.equals(step("seeing_below/install_scanner"))) {
                install(mole, ComponentTrack.SCANNER);
            }
        }

        /** Stands {@code pod} where the upgrade terminal serves it. */
        void park(PodEntity pod) {
            pod.setPos(
                    Vec3.atBottomCenterOf(anchor(ColonyAnchor.UPGRADE_TERMINAL).east(2)));
        }

        /** Fits {@code pod} with the first tier of {@code track}. */
        void install(PodEntity pod, ComponentTrack track) {
            PodComponents.install(pod, ComponentItems.mint(server, track, 1, charter.id()));
        }

        /** Every step of every chapter. */
        void doneAll() {
            HandbookChapters.all(server).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .forEach(entry -> complete(entry.id()));
        }

        /** Every step of every chapter but {@code open}. */
        void doneAllBut(String... open) {
            Set<Identifier> left = Stream.of(open).map(ObjectiveLineTest::step).collect(Collectors.toSet());
            HandbookChapters.all(server).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .map(HandbookChapter.Entry::id)
                    .filter(id -> !left.contains(id))
                    .forEach(this::complete);
        }

        /** Runs {@code body} with every later building shut and no fuse turned up. */
        void shut(Runnable body) {
            WorldData.swap(server)
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .with(FuseFinds.TYPE, new FuseFinds())
                    .run(body);
        }

        void expect(ObjectiveState state, @Nullable String key, String when) {
            ObjectiveLineTest.expect(helper, server, player(), state, key, when);
        }

        /** As {@link #expect} for an open step, with the line's argument {@code index}. */
        void expectArgument(String key, int index, Object argument, String when) {
            ObjectiveLine line = ObjectiveLineTest.expect(helper, server, player(), ObjectiveState.OPEN_STEP, key, when)
                    .orElseThrow();
            Object got = ((TranslatableContents) line.text().getContents()).getArgs()[index];
            if (!got.equals(argument)) {
                throw helper.assertionException("%s: %s should show %s, shows %s", when, key, argument, got);
            }
        }

        /** Seats the player in the Mole. */
        void seat() {
            player().startRiding(mole);
        }

        /** Puts the player and their pod this far under the town's ground. */
        void sink(int depth) {
            int y = Colony.placed(server).orElseThrow().groundY() - depth;
            mole.setPos(mole.getX(), y, mole.getZ());
            player().setPos(mole.getX(), y, mole.getZ());
        }

        BlockPos anchor(ColonyAnchor anchor) {
            return Colony.anchor(server, anchor).orElseThrow();
        }
    }

    /** Runs {@code body} on a player with an issued Mole, standing at the hangar, the fuse in and the Mole boarded. */
    private static void scene(GameTestHelper helper, Consumer<Scene> body) {
        sceneThen(helper, scene -> {
            body.accept(scene);
            return () -> {};
        });
    }

    /** As {@link #scene}; what {@code body} returns runs some ticks later, once the player has what was sent. */
    private static void sceneThen(GameTestHelper helper, Function<Scene, Runnable> body) {
        sceneThen(helper, () -> true, body);
    }

    private static void sceneThen(GameTestHelper helper, BooleanSupplier also, Function<Scene, Runnable> body) {
        inTheHangar(
                helper,
                also,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MinecraftServer server = helper.getLevel().getServer();
                    MockPlayer pilot = member(helper, "Line Pilot");
                    stand(helper, pilot, hangarAnchor(helper));
                    if (!MoleIssue.issue(server, pilot.player())) {
                        throw helper.assertionException("a Mole should be issued");
                    }
                    Charter charter = Charters.charterOfOrThrow(
                                    server, pilot.player().getUUID())
                            .orElseThrow();
                    Scene scene = new Scene(
                            helper,
                            server,
                            pilot,
                            Hangar.moleOf(server, pilot.player().getUUID()).orElseThrow(),
                            charter);
                    // A case moves her out of the bay, where inTheHangar does not look for what to discard (#2610).
                    TestCleanups.onFinish(helper, scene.mole()::discard);
                    sampleDone(server, charter);
                    scene.done("back_online/power_town", "meet_the_mole/board_mole");
                    // Without the spare biofuel of a first issue: each case puts in the pack what it needs.
                    pilot.player().getInventory().clearContent();
                    Runnable after = body.apply(scene);
                    pilot.player().stopRiding();
                    MockPlayers.backToStructure(helper);
                    helper.runAfterDelay(3, () -> {
                        after.run();
                        helper.succeed();
                    });
                }));
    }

    private static Identifier step(String path) {
        return HandbookFirstStepsTest.step(path);
    }

    /** The lang key of the line of {@code step}. */
    private static String lineKey(Identifier step) {
        return "deepcharter.objective."
                + step.getPath().replaceFirst("^handbook/", "").replace('/', '.');
    }

    /** Marks the test pack's sample chapter done: it stands before chapter 1 and is no step of the game's. */
    private static void sampleDone(MinecraftServer server, Charter charter) {
        HandbookProgressData progress = HandbookProgressData.get(server);
        HandbookChapters.all(server).stream()
                .filter(chapter -> chapter.key().identifier().getPath().equals("sample"))
                .flatMap(chapter -> chapter.value().directives().stream())
                .forEach(entry -> progress.complete(charter.id(), entry.id()));
    }

    /** The state and line of {@code player}: the key under {@code deepcharter.objective.}, or null for no line. */
    private static Optional<ObjectiveLine> expect(
            GameTestHelper helper,
            MinecraftServer server,
            ServerPlayer player,
            ObjectiveState state,
            @Nullable String key,
            String when) {
        ObjectiveLine.Verdict verdict = ObjectiveLine.decide(server, player)
                .orElseThrow(() -> helper.assertionException("%s: there should be a verdict", when));
        String got = verdict.line()
                .map(line -> line.text().getContents() instanceof TranslatableContents words
                        ? words.getKey().replaceFirst("^deepcharter\\.objective\\.", "")
                        : line.text().getString())
                .orElse(null);
        if (verdict.state() != state || !java.util.Objects.equals(got, key)) {
            throw helper.assertionException(
                    "%s: expected %s with %s, got %s with %s",
                    when, state, String.valueOf(key), verdict.state(), String.valueOf(got));
        }
        verdict.line().ifPresent(line -> filled(helper, line, when));
        return verdict.line();
    }

    /** Every {@code %s} of a line's words has something to fill it. */
    private static void filled(GameTestHelper helper, ObjectiveLine line, String when) {
        if (line.text().getContents() instanceof TranslatableContents words) {
            int slots = HandbookChaptersOneToFiveTest.lang()
                            .get(words.getKey())
                            .getAsString()
                            .split("%s", -1)
                            .length
                    - 1;
            if (slots != words.getArgs().length) {
                throw helper.assertionException(
                        "%s: %s has %s %%s and %s fillers", when, words.getKey(), slots, words.getArgs().length);
            }
        }
    }

    private static void expectTarget(
            GameTestHelper helper, Optional<ObjectiveLine> line, @Nullable BlockPos target, String when) {
        Optional<BlockPos> got = line.orElseThrow().target();
        if (!got.equals(Optional.ofNullable(target))) {
            throw helper.assertionException("%s: should point at %s, points at %s", when, String.valueOf(target), got);
        }
    }

    @GameTest
    public void aSpectatorAndAPlayerOnNoCharterAreTheFirstTwoStates(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer player = MockPlayers.join(helper, "Newcomer");
        BlockPos town = Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL).orElseThrow();
        BlockPos road = HaulRoad.of(server).orElseThrow().terminal().pos();
        try {
            expect(helper, server, player.player(), ObjectiveState.WALK, "welcome.walk", "not walked yet");
            ObjectiveMemory.change(player.player(), ObjectiveMemory::withWalked);
            WorldData.with(
                    server,
                    TownPower.TYPE,
                    new TownPower(),
                    () -> expectTarget(
                            helper,
                            ObjectiveLine.of(server, player.player()),
                            road,
                            "signing on while the town is dark"));
            player.teleportTo(server.overworld(), Vec3.atBottomCenterOf(town.south()), 0f, 0f);
            WorldData.with(server, TownPower.TYPE, TownPowers.on(), () -> {
                Optional<ObjectiveLine> sign = expect(
                        helper,
                        server,
                        player.player(),
                        ObjectiveState.NO_CHARTER,
                        "welcome.join_charter",
                        "on no charter");
                expectTarget(helper, sign, town, "signing on in a lit town");
            });
            player.player().setGameMode(GameType.SPECTATOR);
            expect(helper, server, player.player(), ObjectiveState.SPECTATOR, null, "a spectator");
        } finally {
            player.leave();
        }
        helper.succeed();
    }

    @GameTest
    public void aNewPlayersLineFollowsTheStateOfTheWorldFromSignOnToTheMole(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        founded(helper, new TownPower(), (founder, charter) -> {
            expect(helper, server, founder, ObjectiveState.OPEN_STEP, "fuse.take", "dark town");
            founder.getInventory().add(new ItemStack(TownFuse.ITEM));
            expect(helper, server, founder, ObjectiveState.OPEN_STEP, "back_online.power_town", "a fuse in hand");
            founder.getInventory().clearContent();
            HandbookProgressData.get(server).complete(charter.id(), step("back_online/power_town"));
            expect(helper, server, founder, ObjectiveState.OPEN_STEP, "mole.get", "on foot with no Mole yet");
        });
    }

    /** In a town already lit, a founder is never asked for a fuse. */
    @GameTest
    public void aFounderInALitTownIsSentToTheirMole(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        founded(helper, TownPowers.on(), (founder, charter) -> {
            HandbookProgressData.get(server).complete(charter.id(), step("back_online/power_town"));
            expect(helper, server, founder, ObjectiveState.OPEN_STEP, "mole.get", "lit town");
        });
    }

    /**
     * Runs {@code body} on the founder of a charter in a town with {@code power} and no transmissions yet. All of it
     * runs inside this one tick, so no other test sees the swapped state.
     */
    private static void founded(GameTestHelper helper, TownPower power, BiConsumer<ServerPlayer, Charter> body) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer founder = MockPlayers.join(helper, "Founder");
        // In town, where a Mole due to them is put in the hangar (#2201).
        BlockPos hangar = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
        founder.teleportTo(server.overworld(), Vec3.atBottomCenterOf(hangar.south(8)), 0f, 0f);
        WorldData.swap(server)
                .with(TownPower.TYPE, power)
                .with(TransmissionData.TYPE, new TransmissionData())
                .run(() -> {
                    try {
                        HandbookChaptersOneToFiveTest.foundCharter(helper, server, founder);
                        Charter charter = Charters.charterOfOrThrow(
                                        server, founder.player().getUUID())
                                .orElseThrow();
                        sampleDone(server, charter);
                        body.accept(founder.player(), charter);
                    } finally {
                        founder.leave();
                    }
                });
        helper.succeed();
    }

    @GameTest(maxTicks = TICKS)
    public void aPassengerHasNoLine(GameTestHelper helper) {
        scene(helper, scene -> {
            MockPlayer mate = MockPlayers.join(helper, "Mate");
            Charters.signOn(
                    scene.server(), mate.player().getUUID(), scene.charter().id());
            PodEntity prospector = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            scene.player().startRiding(prospector);
            mate.player().startRiding(prospector);
            expect(helper, scene.server(), mate.player(), ObjectiveState.PASSENGER, null, "a passenger");
            mate.player().stopRiding();
            scene.player().stopRiding();
            prospector.discard();
            mate.leave();
        });
    }

    @GameTest(maxTicks = TICKS)
    public void drivingDryBelowLowAndFullHaveTheirOwnLines(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.seat();
            scene.mole().setStranded(true);
            scene.player().getInventory().clearContent();
            scene.expect(ObjectiveState.DRIVING_DRY, "out_of_fuel", "dry, nothing in the pack");
            scene.player().getInventory().add(FuelCan.full());
            scene.expect(ObjectiveState.DRIVING_DRY, "out_of_fuel_can", "dry, a full can in the pack");
            scene.player().getInventory().add(new ItemStack(FuelRegistry.BIOFUEL, 4));
            scene.expect(ObjectiveState.DRIVING_DRY, "out_of_fuel_carried", "dry, biofuel and a can: the slot first");
            scene.player().getInventory().clearContent();
            scene.mole().setStranded(false);
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.sink(40);
            scene.mole().setFuel(PodTuning.DEFAULT.fuel().lowFuelPercent());
            // The first Mole's spare fuel came in the pack (#2254).
            scene.player().getInventory().clearContent();
            scene.expect(ObjectiveState.DRIVING_LOW, "low_fuel", "below, the tone sounding");
            scene.mole().setFuel(PodTuning.DEFAULT.shell().fullFuel());
            scene.mole().setCargoUsed(PodStats.of(scene.mole()).cargoSlots());
            scene.expect(ObjectiveState.DRIVING_HOLD_FULL, "hold_full", "below, a full hold");
            int slots = PodStats.of(scene.mole()).cargoSlots();
            scene.mole().setCargoUsed(slots + 8);
            scene.expect(ObjectiveState.DRIVING_HOLD_FULL, "hold_over", "below, a hold over its bay's size");
            scene.mole().setCargoUsed(0);
        });
    }

    /** The screen opening drops the controls, so with fuel to put in the line says to land first (#2254). */
    @GameTest(maxTicks = TICKS)
    public void lowFuelBelowWithFuelInThePackSaysToLandAndUseIt(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.seat();
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.sink(40);
            scene.mole().setFuel(PodTuning.DEFAULT.fuel().lowFuelPercent());
            scene.player().getInventory().add(new ItemStack(Items.COAL));
            scene.expect(ObjectiveState.DRIVING_LOW_CARRYING, "low_fuel_carried", "the tone, with coal in the pack");
            scene.player().getInventory().clearContent();
            scene.expect(ObjectiveState.DRIVING_LOW, "low_fuel", "the tone, with an empty pack");
            scene.player().getInventory().add(new ItemStack(FuelRegistry.FUEL_CAN));
            scene.expect(ObjectiveState.DRIVING_LOW, "low_fuel", "the tone, with an empty can");
            scene.player().getInventory().clearContent();
            scene.player().getInventory().add(FuelCan.full());
            scene.expect(ObjectiveState.DRIVING_LOW_CARRYING, "low_fuel_can", "the tone, with a full can");
            scene.mole().setStranded(true);
            scene.expect(ObjectiveState.DRIVING_DRY, "out_of_fuel_can", "dry, with a full can");
            scene.mole().setStranded(false);
            scene.player().getInventory().clearContent();
            scene.player().getInventory().add(new ItemStack(Items.COAL));
            scene.mole().setFuel(PodTuning.DEFAULT.fuel().lowFuelPercent() + 1);
            scene.expect(ObjectiveState.OPEN_STEP, "fuel_is_life.fly_mole", "over the low mark");
        });
    }

    @GameTest(maxTicks = TICKS)
    public void controlsArePromptedToEachPlayerWhoHasNotUsedThem(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.done("fuel_is_life/fly_mole", "fuel_is_life/drill_down");
            scene.seat();
            scene.expect(ObjectiveState.DRIVING_NEVER_FLOWN, "fuel_is_life.fly_mole", "never flown");
            scene.mole().setFlying(true);
            ObjectiveLines.observe(scene.server(), scene.player());
            scene.mole().setFlying(false);
            scene.expect(ObjectiveState.DRIVING_NEVER_DRILLED, "dig_ground", "flown, never drilled");
            ObjectiveMemory.change(scene.player(), ObjectiveMemory::withDrilled);
            scene.expect(ObjectiveState.OPEN_STEP, "fuel_is_life.return_to_colony", "used both");
        });
    }

    @GameTest(maxTicks = TICKS)
    public void halfATankInTownSendsThePlayerToThePumpOrToSell(GameTestHelper helper) {
        scene(helper, scene -> {
            stand(helper, scene.pilot(), scene.mole().blockPosition());
            scene.mole().setFuel(10f);
            scene.expect(ObjectiveState.OPEN_STEP, "meet_the_mole.board_mole", "no money and no ore");
            scene.mole().cargo().tryAdd(scene.mole(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            scene.expect(ObjectiveState.LOW_IN_TOWN, "every_sale_counts.sell_ore", "no money, ore aboard");
            TestMoney.deposit(scene.server(), scene.charter().id(), 500);
            scene.expect(ObjectiveState.LOW_IN_TOWN, "fuel_is_life.refuel_mole", "money for the pump");
        });
    }

    @GameTest(maxTicks = TICKS)
    public void aDamagedMoleInTownIsSoldThenRepairedBeforeAnythingIsBought(GameTestHelper helper) {
        scene(helper, scene -> {
            stand(helper, scene.pilot(), scene.mole().blockPosition());
            scene.mole().setHull(scene.mole().maxHull() * 0.6f);
            scene.expect(ObjectiveState.OPEN_STEP, "meet_the_mole.board_mole", "no money and no ore");
            scene.mole().cargo().tryAdd(scene.mole(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            scene.expect(ObjectiveState.REPAIR_IN_TOWN, "every_sale_counts.sell_ore", "damaged, ore aboard");
            scene.mole().cargo().takeAll(scene.mole(), HoldReason.DUMPED);
            TestMoney.deposit(scene.server(), scene.charter().id(), 500);
            scene.expect(ObjectiveState.REPAIR_IN_TOWN, "staying_safe.repair_hull", "damaged, and can pay");
            scene.mole().setFuel(10f);
            scene.expect(ObjectiveState.REPAIR_IN_TOWN, "staying_safe.repair_hull", "repair before the pump");
            // The station serves a parked pod, and a dry one cannot drive there.
            scene.mole().setStranded(true);
            scene.mole().cargo().tryAdd(scene.mole(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            scene.expect(ObjectiveState.FOOT_DRY, "dry.can", "damaged and dry in the bay, money for a can");
            scene.mole().setStranded(false);
            scene.expect(ObjectiveState.REPAIR_IN_TOWN, "every_sale_counts.sell_ore", "fuelled again");
            scene.mole().cargo().takeAll(scene.mole(), HoldReason.DUMPED);
            scene.mole().setHull(scene.mole().maxHull());
            scene.expect(ObjectiveState.LOW_IN_TOWN, "fuel_is_life.refuel_mole", "whole again");
        });
    }

    @GameTest(maxTicks = TICKS)
    public void aWreckADryMoleAndNoMoleComeBeforeTheStep(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.mole().setStranded(true);
            scene.expect(ObjectiveState.FOOT_DRY, "dry.bring", "a dry Mole in the bay, on foot");
            expectTarget(
                    helper,
                    expect(
                            helper,
                            scene.server(),
                            scene.player(),
                            ObjectiveState.FOOT_DRY,
                            "dry.bring",
                            "the way to the dry Mole"),
                    scene.mole().blockPosition(),
                    "the arrow is on the Mole");
            scene.player().getInventory().add(new ItemStack(Items.COAL));
            scene.expect(ObjectiveState.FOOT_DRY, "dry.hand", "a dry Mole in the bay, fuel in the pack");
            scene.player().getInventory().clearContent();
            // The pump's can (#2275): offered only to one who can pay for it, or for a litre in the one they have.
            TestMoney.deposit(scene.server(), scene.charter().id(), 1);
            scene.expect(ObjectiveState.FOOT_DRY, "dry.bring", "$1 buys no can");
            scene.player().getInventory().add(new ItemStack(FuelRegistry.FUEL_CAN));
            scene.expect(ObjectiveState.FOOT_DRY, "dry.fill_can", "$1 puts a litre in the empty can in the pack");
            // #2372: a can another version saved is none, so $1 buys nothing to put a litre in.
            scene.player().getInventory().clearContent();
            ItemStack unread = new ItemStack(FuelRegistry.FUEL_CAN);
            unread.set(FuelRegistry.FUEL_LITRES, new Versioned.Unreadable<>(UnreadableChecks.futureData()));
            scene.player().getInventory().add(unread);
            scene.expect(ObjectiveState.FOOT_DRY, "dry.bring", "$1 and a can that cannot be read");
            scene.player().getInventory().clearContent();
            scene.player().getInventory().add(FuelCan.full());
            scene.expect(ObjectiveState.FOOT_DRY, "dry.hand", "a filled can in the pack");
            scene.player().getInventory().clearContent();
            Vec3 parked = scene.mole().position();
            scene.mole().setPos(parked.add(0, 30, 0));
            scene.expect(ObjectiveState.FOOT_DRY, "dry.away", "a dry Mole away from the bay");
            for (String variant : List.of("dry.away", "dry.away_free", "dry.away_tug")) {
                String words = HandbookChaptersOneToFiveTest.lang()
                        .get("deepcharter.objective." + variant)
                        .getAsString();
                for (String way : List.of("full Fuel Can", "coal", "biofuel", "tug")) {
                    if (!words.contains(way)) {
                        throw helper.assertionException("%s should name %s: %s", variant, way, words);
                    }
                }
            }
            PodEntity bought = buyTug(helper, scene);
            stand(helper, scene.pilot(), hangarAnchor(helper));
            scene.expect(ObjectiveState.FOOT_DRY, "dry.away_tug", "a dry Mole away, with a tug out");
            bought.discard();
            scene.mole().setPos(parked);
            scene.mole().setStranded(false);
            scene.mole().damageHull(scene.mole().maxHull());
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.restore", "a wreck in the bay");
            scene.mole().setPos(helper.absoluteVec(new Vec3(5.5, 2, 200.5)));
            ObjectiveMemory.change(
                    scene.player(),
                    memory -> memory.withMoleAt(
                            GlobalPos.of(Level.OVERWORLD, hangarAnchor(helper).offset(300, 0, 0))));
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.tow", "a wreck far off");
            // It comes before the step even when nothing else is open.
            scene.doneAll();
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.tow", "a wreck with every step done");
            PodEntity tug = helper.spawn(PodRegistry.TUG, 2, 1, 2);
            scene.player().startRiding(tug);
            scene.expect(ObjectiveState.TUG, "wreck.fly", "in a tug far from the wreck");
            scene.player().stopRiding();
            tug.discard();
            HandbookTriggers.pollMet(scene.server(), scene.player());
            if (!HandbookProgress.completedFor(scene.server(), scene.player().getUUID())
                    .contains(step("met/recovery"))) {
                throw helper.assertionException("a wreck should bind the recovery pages");
            }
            scene.mole().setPos(Vec3.atBottomCenterOf(hangarAnchor(helper).above()));
            scene.mole().discard();
            scene.expect(ObjectiveState.FOOT_NO_MOLE, "mole.get", "no Mole left");
        });
    }

    /** A tug's seat cannot work the cable, so the steps differ by seat and by what is at hand. */
    @GameTest(maxTicks = TICKS)
    public void aWreckIsTowedWithATugOneStepAtATime(GameTestHelper helper) {
        scene(helper, scene -> {
            PodEntity tug = buyTug(helper, scene);
            // High over the console: out of the hangar's reach, in chunks that are loaded.
            BlockPos wreck = hangarAnchor(helper).above(200);
            scene.mole().damageHull(scene.mole().maxHull());
            scene.mole().setPos(Vec3.atBottomCenterOf(wreck));
            tug.setPos(Vec3.atBottomCenterOf(wreck.east(3)));
            scene.player().startRiding(tug);
            scene.player().setPos(tug.position());
            scene.expect(ObjectiveState.TUG, "wreck.take_cable", "in the seat by the wreck");
            tug.cargo().takeOne(tug, HoldReason.GEAR, PodRegistry.TOW_CABLE);
            scene.expect(ObjectiveState.TUG, "wreck.no_cable", "in the seat, the tug's cable gone");
            tug.cargo().stow(tug, HoldReason.GEAR, new ItemStack(PodRegistry.TOW_CABLE));
            tug.setPos(Vec3.atBottomCenterOf(wreck.below(100)));
            scene.player().setPos(tug.position());
            expectTarget(
                    helper,
                    expect(helper, scene.server(), scene.player(), ObjectiveState.TUG, "wreck.fly", "far off"),
                    wreck,
                    "the way to the wreck");
            scene.player().stopRiding();
            scene.player().setPos(Vec3.atBottomCenterOf(wreck.south(2)));
            expectTarget(
                    helper,
                    expect(
                            helper,
                            scene.server(),
                            scene.player(),
                            ObjectiveState.FOOT_WRECK,
                            "wreck.board",
                            "the tug left behind"),
                    tug.blockPosition(),
                    "the way to the tug");
            tug.setPos(Vec3.atBottomCenterOf(wreck.east(3)));
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.take_from_hold", "both at hand, no cable taken");
            tug.cargo().takeOne(tug, HoldReason.GEAR, PodRegistry.TOW_CABLE);
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.no_cable", "the tug's cable gone, none in the pack");
            tug.cargo().stow(tug, HoldReason.GEAR, new ItemStack(PodRegistry.TOW_CABLE));
            scene.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.hook_tug", "both at hand, cable in the pack");
            scene.player().startRiding(tug);
            scene.player().setPos(tug.position());
            scene.expect(ObjectiveState.TUG, "wreck.land_get_out", "in the air by the wreck");
            tug.setOnGround(true);
            scene.expect(ObjectiveState.TUG, "wreck.get_out", "in the seat by the wreck with the cable");
            tug.setStranded(true);
            scene.expect(ObjectiveState.DRIVING_DRY, "out_of_fuel", "a dry tug with a wreck to fetch");
            tug.setStranded(false);
            scene.player().stopRiding();
            scene.player().setPos(Vec3.atBottomCenterOf(wreck.south(2)));
            // Out of the tug's far side: by the tug, though out of reach of the wreck.
            tug.setPos(Vec3.atBottomCenterOf(wreck.east(9)));
            scene.player().stopRiding();
            scene.player().setPos(Vec3.atBottomCenterOf(wreck.east(12)));
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.hook_tug", "on the far side of the tug");
            // Near, and past what a cable takes: the reach the hook itself is refused by.
            tug.setPos(Vec3.atBottomCenterOf(wreck.east(11)));
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.board_cable", "the tug parked out of reach");
            scene.player().startRiding(tug);
            scene.player().setPos(tug.position());
            scene.expect(ObjectiveState.TUG, "wreck.fly_ground", "in the seat out of reach");
            scene.player().stopRiding();
            scene.player().setPos(Vec3.atBottomCenterOf(wreck.south(2)));
            tug.setPos(Vec3.atBottomCenterOf(wreck.east(3)));
            scene.player().setPos(Vec3.atBottomCenterOf(wreck.below(100)));
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.board_cable", "walked away from the wreck");
            scene.player().setPos(Vec3.atBottomCenterOf(wreck.south(2)));
            PodTowing.attach(tug, scene.mole());
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.board", "hooked, and still on foot");
            scene.player().startRiding(tug);
            scene.expect(ObjectiveState.TUG, "wreck.towing_hatch", "hooked, in the seat");
            // A colony built before the hatch has no frame in its roof: its line says nothing of one (#2279).
            ServerLevel overworld = helper.getLevel().getServer().overworld();
            BlockPos frame = Colony.anchor(helper.getLevel().getServer(), ColonyAnchor.HANGAR)
                    .orElseThrow()
                    .offset(3, 8, 0);
            BlockState hatched = overworld.getBlockState(frame);
            try {
                overworld.setBlockAndUpdate(frame, Blocks.STONE.defaultBlockState());
                scene.expect(ObjectiveState.TUG, "wreck.towing", "hooked, with a solid roof at home");
            } finally {
                // The roof is the shared colony's: put back however this ends.
                overworld.setBlockAndUpdate(frame, hatched);
            }
            scene.player().stopRiding();
            PodTowing.detach(scene.mole());
            tug.discard();
        });
    }

    /** Each building's fuse in the pack, while it is shut, names it and its breaker, over the open step (#2303). */
    @GameTest(maxTicks = TICKS)
    public void everyBuildingsFuseIsNamedWithItsBreaker(GameTestHelper helper) {
        scene(
                helper,
                scene -> scene.shut(() -> {
                    ObjectiveMemory.change(
                            scene.player(), memory -> memory.withFlown().withDrilled());
                    for (Building building : Building.values()) {
                        scene.player().getInventory().add(new ItemStack(building.fuse()));
                        String when = building.id() + "'s fuse carried";
                        Optional<ObjectiveLine> line = expect(
                                helper, scene.server(), scene.player(), ObjectiveState.BUILDING_FUSE, "wake.put", when);
                        expectTarget(
                                helper,
                                line,
                                TownLights.breaker(scene.server(), building).orElseThrow(),
                                when);
                        Object named = ((TranslatableContents)
                                        line.orElseThrow().text().getContents())
                                .getArgs()[0];
                        if (!named.equals(building.title())) {
                            throw helper.assertionException("%s: the line should name it, names %s", when, named);
                        }
                        scene.sink(40);
                        ObjectiveLine.Verdict below = ObjectiveLine.decide(scene.server(), scene.player())
                                .orElseThrow();
                        if (below.state() == ObjectiveState.BUILDING_FUSE) {
                            throw helper.assertionException("%s: it waits until the player is up", when);
                        }
                        scene.sink(0);
                        BuildingPower.get(scene.server()).wake(building, 1);
                        ObjectiveLine.Verdict awake = ObjectiveLine.decide(scene.server(), scene.player())
                                .orElseThrow();
                        if (awake.state() == ObjectiveState.BUILDING_FUSE) {
                            throw helper.assertionException("%s: a powered building takes no fuse", when);
                        }
                        scene.player().getInventory().clearContent();
                    }
                }));
    }

    /** A wreck ranks over a carried fuse. */
    @GameTest(maxTicks = TICKS)
    public void aWreckRanksOverACarriedFuse(GameTestHelper helper) {
        scene(
                helper,
                scene -> scene.shut(() -> {
                    scene.player().getInventory().add(new ItemStack(Building.BRICKWORKS.fuse()));
                    scene.mole().damageHull(scene.mole().maxHull());
                    scene.expect(ObjectiveState.FOOT_WRECK, "wreck.restore", "a wreck and a fuse");
                }));
    }

    /** Ore worth the hopper's price in the pack with an empty account: sell it. */
    @GameTest(maxTicks = TICKS)
    public void oreThatPaysForTheHopperIsSold(GameTestHelper helper) {
        scene(
                helper,
                scene -> WorldData.with(scene.server(), BuildingPower.TYPE, Brickworks.awakeRecord(), () -> {
                    ObjectiveMemory.change(
                            scene.player(), memory -> memory.withFlown().withDrilled());
                    scene.doneAllBut("staying_safe/fit_hopper");
                    long price = UpgradeTuning.DEFAULT.price(ComponentTrack.SPOIL_HOPPER, 1);
                    ItemStack ore = OreRegistry.stack(OreType.IRONIUM);
                    ore.setCount((int) Math.ceilDiv(price, OutpostRates.colonyOrePrice(OreType.IRONIUM)));
                    scene.player().getInventory().add(ore);
                    scene.expect(ObjectiveState.OPEN_STEP, "every_sale_counts.sell_ore", "ore worth a hopper");
                }));
    }

    /** From a tug's seat it is the Mole that is checked for the hopper. */
    @GameTest(maxTicks = TICKS)
    public void aTugsPilotIsNotToldToBuyAHopperTheirMoleHas(GameTestHelper helper) {
        scene(
                helper,
                scene -> WorldData.with(scene.server(), BuildingPower.TYPE, Brickworks.awakeRecord(), () -> {
                    scene.doneAllBut("staying_safe/fuse_brick");
                    scene.install(scene.mole(), ComponentTrack.SPOIL_HOPPER);
                    TestMoney.deposit(scene.server(), scene.charter().id(), 5000);
                    PodEntity tug = buyTug(helper, scene);
                    ObjectiveLines.observe(scene.server(), scene.player());
                    scene.player().startRiding(tug);
                    scene.player().setPos(tug.position());
                    // Stone for a brick is drilling, which a tug cannot do, and a second hopper is not asked for.
                    tug.setOnGround(false);
                    scene.expect(ObjectiveState.OPEN_STEP, "tug.land", "a tug in flight is not got out of");
                    tug.setOnGround(true);
                    scene.expect(ObjectiveState.OPEN_STEP, "tug.get_out", "the Mole has a hopper");
                    scene.player().stopRiding();
                    tug.discard();
                }));
    }

    /** Lining waits for lava, and until then the line still says something. */
    @GameTest(maxTicks = TICKS)
    public void anOpenStepThatCannotBeDoneYetNeverLeavesTheLineBlank(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.doneAllBut("staying_safe/line_slab");
            scene.seat();
            scene.sink(40);
            scene.expect(ObjectiveState.OPEN_STEP, "fuel_is_life.drill_down", "no lava near");
        });
    }

    /** A second member's bare Mole gets the steps the first player had, until it has a scanner (#2284). */
    @GameTest(maxTicks = TICKS)
    public void aMemberWhoseMoleHasNoScannerIsWalkedThroughBuyingOne(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.doneAllBut("company_property/restore_prospector");
            ServerPlayer first = scene.player();
            MockPlayer crew = MockPlayers.join(helper, "Second Pilot");
            try {
                TestCharters.join(helper, scene.server(), scene.charter().id(), first, crew.player());
                stand(helper, crew, hangarAnchor(helper));
                ServerPlayer second = crew.player();
                ObjectiveMemory.change(
                        second, memory -> memory.withFlown().withDrilled().withWalked());
                expect(helper, scene.server(), second, ObjectiveState.FOOT_NO_MOLE, "mole.get", "a rider with none");
                // Riding with another, with no Mole of their own.
                PodEntity shared = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
                first.startRiding(shared);
                second.startRiding(shared);
                expect(helper, scene.server(), second, ObjectiveState.PASSENGER, null, "a passenger");
                first.stopRiding();
                second.stopRiding();
                shared.discard();
                stand(helper, crew, hangarAnchor(helper));
                stand(helper, scene.pilot(), hangarAnchor(helper));
                if (!MoleIssue.issue(scene.server(), second)) {
                    throw helper.assertionException("the second member should be issued a Mole");
                }
                second.getInventory().clearContent();
                PodEntity bare = Hangar.moleOf(scene.server(), second.getUUID()).orElseThrow();
                ObjectiveLines.observe(scene.server(), second);
                expect(helper, scene.server(), second, ObjectiveState.BARE_MOLE, "scanner.earn", "bare");
                second.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
                expect(helper, scene.server(), second, ObjectiveState.BARE_MOLE, "every_sale_counts.sell_ore", "ore");
                second.getInventory().clearContent();
                TestMoney.deposit(
                        scene.server(), scene.charter().id(), UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, 1));
                // The terminal sells only to a parked pod: on foot the way is to the Mole, seated to the terminal.
                Optional<ObjectiveLine> fetch =
                        expect(helper, scene.server(), second, ObjectiveState.BARE_MOLE, "scanner.fetch", "not parked");
                expectTarget(helper, fetch, bare.blockPosition(), "the way to the Mole");
                second.startRiding(bare);
                Optional<ObjectiveLine> drive =
                        expect(helper, scene.server(), second, ObjectiveState.BARE_MOLE, "scanner.drive", "seated");
                expectTarget(helper, drive, scene.anchor(ColonyAnchor.UPGRADE_TERMINAL), "the drive to the terminal");
                second.stopRiding();
                stand(helper, crew, hangarAnchor(helper));
                scene.park(bare);
                Optional<ObjectiveLine> buy =
                        expect(helper, scene.server(), second, ObjectiveState.BARE_MOLE, "scanner.buy", "parked");
                expectTarget(helper, buy, scene.anchor(ColonyAnchor.UPGRADE_TERMINAL), "the way to the terminal");
                second.startRiding(bare);
                second.setPos(
                        bare.getX(), Colony.placed(scene.server()).orElseThrow().groundY() - 40, bare.getZ());
                expect(helper, scene.server(), second, ObjectiveState.BARE_MOLE, "way_up_buy", "rich and below");
                second.stopRiding();
                stand(helper, crew, hangarAnchor(helper));
                // The first member's Mole has one, and riding along is no Mole of one's own.
                expect(
                        helper,
                        scene.server(),
                        first,
                        ObjectiveState.OPEN_STEP,
                        "company_property.restore_prospector",
                        "a fitted Mole");
                scene.install(bare, ComponentTrack.SCANNER);
                expect(
                        helper,
                        scene.server(),
                        second,
                        ObjectiveState.OPEN_STEP,
                        "company_property.restore_prospector",
                        "its own scanner fitted");
                bare.discard();
            } finally {
                crew.leave();
            }
        });
    }

    /** A pilot who took their scanner out is left alone; a Mole that never had one is not (#2284). */
    @GameTest(maxTicks = TICKS)
    public void onlyAMoleThatNeverHadAScannerIsToldToBuyOne(GameTestHelper helper) {
        scene(helper, scene -> {
            HandbookProgressData progress = HandbookProgressData.get(scene.server());
            HandbookChapters.all(scene.server()).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .forEach(entry -> progress.complete(scene.charter().id(), entry.id()));
            // Whatever the crew has done, the restored Prospector included.
            scene.expect(ObjectiveState.BARE_MOLE, "scanner.earn", "never had one");
            TestMoney.borrow(scene.server(), scene.charter().id(), 100_000);
            scene.expect(ObjectiveState.BARE_MOLE, "scanner.earn_debt", "never had one, in debt");
            clearDebt(scene);
            scene.install(scene.mole(), ComponentTrack.SCANNER);
            ObjectiveLines.observe(scene.server(), scene.player());
            PodEntity bigger = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            PodComponents.register(bigger, scene.charter().id());
            PodComponents.moveBetterParts(scene.mole(), bigger, scene.charter().id());
            ObjectiveLines.observe(scene.server(), scene.player());
            scene.expect(ObjectiveState.NOTHING, null, "moved to a bigger pod");
            bigger.discard();
        });
    }

    /** A Mole whose scanner went to a bigger pod before that was remembered is not told to buy one (#2339). */
    @GameTest(maxTicks = TICKS)
    public void aScannerOnABiggerPodCountsForABareMole(GameTestHelper helper) {
        scene(helper, scene -> {
            // Ticked without fitting anything on this Mole.
            HandbookProgressData progress = HandbookProgressData.get(scene.server());
            HandbookChapters.all(scene.server()).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .forEach(entry -> progress.complete(scene.charter().id(), entry.id()));
            PodEntity bigger = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            PodComponents.register(bigger, scene.charter().id());
            ObjectiveLines.observe(scene.server(), scene.player());
            scene.expect(ObjectiveState.BARE_MOLE, "scanner.earn", "a bigger pod without one");
            scene.install(bigger, ComponentTrack.SCANNER);
            ObjectiveLines.observe(scene.server(), scene.player());
            scene.expect(ObjectiveState.NOTHING, null, "the scanner is on the bigger pod");
            bigger.discard();
            scene.expect(ObjectiveState.NOTHING, null, "and stays known while that pod is not loaded");
        });
    }

    /** In debt, half of a sale is kept back, so the amount asked for is what pays once it is sold (#2339, #2330). */
    @GameTest(maxTicks = TICKS)
    public void inDebtTheAmountAskedForIsEnoughOnceSold(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.done("fuel_is_life/fly_mole", "fuel_is_life/drill_down", "fuel_is_life/return_to_colony");
            scene.done("every_sale_counts/sell_ore");
            TestMoney.borrow(scene.server(), scene.charter().id(), 2000);
            long price = UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, 1);
            long each = OutpostRates.colonyOrePrice(OreType.IRONIUM);
            scene.seat();
            scene.sink(40);
            int pieces = 0;
            long hold = 0;
            // A hold worth more than the price, and less than twice it.
            while (hold <= price) {
                scene.mole().cargo().tryAdd(scene.mole(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
                hold += each;
                pieces++;
            }
            if (hold >= 2 * price || scene.mole().cargoUsed() != pieces) {
                throw helper.assertionException("the price should be between half and all of the hold, %s", hold);
            }
            long more = 2 * price - hold;
            scene.expectArgument("earn_debt", 0, Money.format(more), "a hold that pays only without the debt");
            TestMoney.sell(scene.server(), scene.charter().id(), hold + more);
            long account = Charters.charterOfOrThrow(
                            scene.server(), scene.player().getUUID())
                    .orElseThrow()
                    .account();
            if (account < price) {
                throw helper.assertionException("selling %s should pay %s, gives %s", hold + more, price, account);
            }
            scene.expect(ObjectiveState.OPEN_STEP, "way_up_buy", "sold, and the account pays");
        });
    }

    /** A tug on its way to a dry pod is not told to dock, which would use it up (#2339). */
    @GameTest(maxTicks = TICKS)
    public void aTugWithADryPodToFetchIsNotSentHome(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.doneAllBut("staying_safe/line_slab");
            withCrewMole(helper, scene, dry -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                dry.setStranded(true);
                scene.expect(ObjectiveState.OPEN_STEP, "tug.land", "dry in the bay: it is filled by hand");
                BlockPos out = hangarAnchor(helper).above(200);
                dry.setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(out.east(30)));
                scene.player().setPos(tug.position());
                expectTarget(
                        helper,
                        expect(
                                helper,
                                scene.server(),
                                scene.player(),
                                ObjectiveState.TUG_RESCUE,
                                "tug.fetch_dry",
                                "a dry pod out"),
                        dry.blockPosition(),
                        "the way to the dry pod");
                tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
                PodTowing.attach(tug, dry);
                scene.expect(ObjectiveState.TOWING, "tow.pod_hatch", "the dry pod on the cable");
                PodTowing.detach(dry);
                scene.player().stopRiding();
                tug.discard();
            });
        });
    }

    /** The rescue of a crewmate's pod goes on to the hook, as for the pilot's own Mole, dry or wrecked. */
    @GameTest(maxTicks = TICKS)
    public void aCrewmatesPodIsHookedOneStepAtATime(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, mate -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                mate.setStranded(true);
                BlockPos out = hangarAnchor(helper).above(200);
                mate.setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(out.east(30)));
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_dry", "in the air, away from it");
                tug.setOnGround(true);
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_dry_ground", "landed, away from it");
                tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
                scene.expect(ObjectiveState.TUG_RESCUE, "wreck.take_cable", "landed beside it");
                scene.player().stopRiding();
                scene.player().setPos(Vec3.atBottomCenterOf(out.south(2)));
                scene.expect(ObjectiveState.FOOT_RESCUE, "wreck.take_from_hold", "on foot without the cable");
                scene.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
                scene.expect(ObjectiveState.FOOT_RESCUE, "wreck.hook_tug_pod", "on foot with the cable");
                scene.player().startRiding(tug);
                scene.expect(ObjectiveState.TUG_RESCUE, "wreck.get_out", "seated beside it with the cable");
                tug.setOnGround(false);
                scene.expect(ObjectiveState.TUG_RESCUE, "wreck.land_get_out", "in the air beside it");
                scene.player().stopRiding();
                scene.player().setPos(Vec3.atBottomCenterOf(out.south(2)));
                PodTowing.attach(tug, mate);
                scene.expect(ObjectiveState.FOOT_RESCUE, "wreck.board", "hooked, and still on foot");
                PodTowing.detach(mate);
                mate.damageHull(mate.maxHull());
                scene.expect(ObjectiveState.FOOT_RESCUE, "wreck.hook_tug", "a crewmate's wreck, on foot");
                scene.player().getInventory().clearContent();
                tug.discard();
            });
        });
    }

    /**
     * A tow that lags is named, with the way to it, before the way home and before another pod to fetch, after the low
     * tank, and on foot too (#2590). Freed on foot, the tug that waited for it in the bay is what is left to board.
     */
    @GameTest(maxTicks = TICKS)
    public void aTowThatLagsIsNamedWithTheWayToIt(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, mate -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                BlockPos bay = tug.blockPosition();
                BlockPos out = hangarAnchor(helper).above(200);
                mate.setStranded(true);
                mate.setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
                PodTowing.attach(tug, mate);
                tug.setPos(Vec3.atBottomCenterOf(out.east(34)));
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                // Their own dry Mole beside the tug, which the cable would refuse.
                scene.mole().setStranded(true);
                scene.mole().setPos(Vec3.atBottomCenterOf(out.east(37)));
                expectStuck(helper, scene, out, "driving, with another pod to fetch");
                scene.mole().damageHull(scene.mole().maxHull());
                expectStuck(helper, scene, out, "driving, with their own Mole a wreck");
                // Below and low on fuel, the tone comes first, and in its plain words.
                Vec3 high = tug.position();
                tug.setPos(high.x, bay.getY() - 40, high.z);
                scene.player().setPos(tug.position());
                tug.setFuel(PodTuning.DEFAULT.fuel().lowFuelPercent());
                scene.expect(ObjectiveState.DRIVING_LOW, "low_fuel", "low on fuel below, the tow stuck");
                tug.setFuel(PodTuning.DEFAULT.shell().fullFuel());
                expectStuck(helper, scene, out, "below with a full tank");
                expectStuckInABore(helper, scene, mate, out);
                tug.setPos(high);
                scene.player().stopRiding();
                scene.player().setPos(Vec3.atBottomCenterOf(out.south(2)));
                expectStuck(helper, scene, out, "on foot at the tow");
                scene.player().setPos(Vec3.atBottomCenterOf(out.offset(17, -150, 0)));
                expectStuck(helper, scene, out, "on foot far from both");
                // A dry tug fetches nothing: fuel, or another, is what helps.
                tug.setStranded(true);
                scene.expect(ObjectiveState.FOOT_WRECK, "wreck.tug_dry", "on foot, the tug dry");
                tug.setStranded(false);
                scene.player().setPos(Vec3.atBottomCenterOf(out.south(2)));
                PodTowing.detach(mate);
                scene.expect(ObjectiveState.FOOT_WRECK, "wreck.board", "the tow freed on foot");

                scene.mole().discard();
                mate.setStranded(false);
                mate.setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(bay));
                scene.player().setPos(tug.position().add(34, 0, 0));
                scene.expect(ObjectiveState.FOOT_NO_MOLE, "mole.get", "a tug that has not been out");
                PodTug.markLaunched(tug);
                scene.expect(ObjectiveState.FOOT_TUG_HOME, "wreck.board", "a tug back in the bay with nothing in tow");
                // The cable that freed the tow is still in hand: a click with it would pick the tug.
                scene.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                scene.expect(ObjectiveState.FOOT_TUG_HOME, "wreck.board_cable", "the same, the cable in hand");
                scene.player().getInventory().clearContent();
                tug.discard();
            });
        });
    }

    /** With their tug not loaded, the record says whether its tow lags or came along with it (#2590). */
    @GameTest(maxTicks = TICKS)
    public void aStuckTowIsNamedWhileItsTugIsNotLoaded(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            PodEntity tug = buyTug(helper, scene);
            // It hangs over the town, and would fall and lie there as a wreck for the tests after this one.
            TestCleanups.onFinish(helper, scene.mole()::discard);
            ObjectiveLines.observe(scene.server(), scene.player());
            BlockPos out = hangarAnchor(helper).above(200);
            scene.mole().setStranded(true);
            scene.mole().setPos(Vec3.atBottomCenterOf(out));
            tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
            PodTowing.attach(tug, scene.mole());
            tug.setPos(Vec3.atBottomCenterOf(out.east(34)));
            tug.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            expectStuck(helper, scene, out, "their own dry Mole behind a tug that is not loaded");
            scene.mole().setPos(Vec3.atBottomCenterOf(out.east(31)));
            ObjectiveState state = ObjectiveLine.decide(scene.server(), scene.player())
                    .orElseThrow()
                    .state();
            if (state == ObjectiveState.TOW_STUCK) {
                throw helper.assertionException("a Mole at her tug's heels is not stuck");
            }
            PodTowing.detach(scene.mole());
        });
    }

    private static void expectStuck(GameTestHelper helper, Scene scene, BlockPos tow, String when) {
        Optional<ObjectiveLine> line =
                expect(helper, scene.server(), scene.player(), ObjectiveState.TOW_STUCK, "tow.stuck", when);
        expectTarget(helper, line, tow, when);
    }

    /** In a level bore an arrow would point through rock: the words have the distance then. */
    private static void expectStuckInABore(GameTestHelper helper, Scene scene, PodEntity towed, BlockPos home) {
        BlockPos level = scene.player().blockPosition().west(30);
        towed.setPos(Vec3.atBottomCenterOf(level));
        String when = "below, the tow at the same height";
        Optional<ObjectiveLine> line =
                expect(helper, scene.server(), scene.player(), ObjectiveState.TOW_STUCK, "tow.stuck_away", when);
        expectTarget(helper, line, null, when);
        Object blocks = ((TranslatableContents) line.orElseThrow().text().getContents()).getArgs()[0];
        if (!blocks.equals(30L)) {
            throw helper.assertionException("%s: it is 30 m from the player, the line says %s", when, blocks);
        }
        towed.setPos(Vec3.atBottomCenterOf(level.above(7)));
        expectStuck(helper, scene, level.above(7), "below, the tow seven blocks higher");
        towed.setPos(Vec3.atBottomCenterOf(home));
    }

    /** The line uses the bay's own words for a stuck tow, but for the distance, which its arrow has (#2590). */
    @GameTest
    public void aTowThatLagsReadsAsItDoesInTheBay(GameTestHelper helper) {
        var lang = HandbookChaptersOneToFiveTest.lang();
        String line = lang.get("deepcharter.objective.tow.stuck").getAsString();
        String bay = lang.get("deepcharter.hangar.tug_tow_stuck").getAsString();
        // From the player, who may be on any side of it: "back" is true only of a tug that is home.
        String away = lang.get("deepcharter.objective.tow.stuck_away").getAsString();
        if (!line.equals(bay.replace(" %s m back", ""))
                || !away.equals("Tow stuck %s m away: fly to it or %s it with a cable")) {
            throw helper.assertionException("the objective says '%s', the bay '%s'", line, bay);
        }
        helper.succeed();
    }

    /** A dry pod on a cable whose tug is gone is one to fetch; one on the cable of a tug that is out is not (#2590). */
    @GameTest(maxTicks = TICKS)
    public void aDryPodOnACableToNothingIsNotPassedOver(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, mate -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                BlockPos out = hangarAnchor(helper).above(200);
                mate.setStranded(true);
                mate.setPos(Vec3.atBottomCenterOf(out));
                Versioned.modifyOrThrow(
                        mate, PodTowing.STATE, state -> new PodTowing.State(Optional.of(UUID.randomUUID())));
                tug.setPos(Vec3.atBottomCenterOf(out.east(30)));
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_dry", "on a cable to a tug that is gone");
                if (!PodEvents.ON_RECORD.invoker().isOnRecord(scene.server(), tug.getUUID())
                        || !PodEvents.ON_RECORD
                                .invoker()
                                .isOnRecord(scene.server(), scene.mole().getUUID())) {
                    throw helper.assertionException("the hangar has a tug that is out and an issued Mole on record");
                }
                scene.player().stopRiding();
                UUID id = tug.getUUID();
                tug.discard();
                if (PodEvents.ON_RECORD.invoker().isOnRecord(scene.server(), id)) {
                    throw helper.assertionException("a tug that is gone is still on record");
                }
            });
        });
    }

    /** Pays off the whole debt with sales, and leaves the account empty again. */
    private static void clearDebt(Scene scene) {
        TestMoney.sell(scene.server(), scene.charter().id(), 200_000);
        TestMoney.spend(
                scene.server(),
                scene.charter().id(),
                Charters.charterOfOrThrow(scene.server(), scene.player().getUUID())
                        .orElseThrow()
                        .account());
    }

    /**
     * The fetch line holds the whole way out, far past the 48 blocks in which the pilot's Mole counts as here, and
     * ranks over the way back to it. It names the pilot's own dry Mole that far off too.
     */
    @GameTest(maxTicks = TICKS)
    public void aRescueFarFromTheMoleIsNotLostOnTheWay(GameTestHelper helper) {
        BlockPos start = hangarAnchor(helper);
        BlockPos out = start.offset(120, 200, 0);
        boolean[] arrived = {false};
        FarChunks.awaitEntityTicking(helper, helper.getLevel().getServer().overworld(), out, () -> arrived[0] = true);
        sceneThen(helper, () -> arrived[0], scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, mate -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                mate.setStranded(true);
                mate.setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(start.offset(60, 200, 0)));
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_dry", "on the way");
                tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG_RESCUE, "wreck.take_cable", "beside it");
                mate.setStranded(false);
                mate.setPos(Vec3.atBottomCenterOf(start.above(200)));
                scene.mole().setStranded(true);
                scene.mole().setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(start.offset(60, 200, 0)));
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_mine", "their own dry Mole, far off");
                // And on the surface, at the town's height.
                scene.mole().setPos(Vec3.atBottomCenterOf(start.offset(120, 0, 0)));
                tug.setPos(Vec3.atBottomCenterOf(start.offset(60, 0, 0)));
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_mine", "their own dry Mole, far off on the ground");
                scene.player().stopRiding();
                tug.discard();
            });
            return () -> {};
        });
    }

    /** A tug under half a tank in town fills up before it flies to a stranded pod, where it would strand too. */
    @GameTest(maxTicks = TICKS)
    public void aLowTugInTownFillsUpBeforeARescue(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, mate -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                mate.setStranded(true);
                mate.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper).above(200)));
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                tug.setOnGround(true);
                TestMoney.deposit(scene.server(), scene.charter().id(), 500);
                float full = PodTuning.DEFAULT.shell().fullFuel();
                tug.setFuel(full * 0.4f);
                scene.expect(ObjectiveState.LOW_IN_TOWN, "fuel_is_life.refuel_mole", "a low tug, a pod to fetch");
                tug.setFuel(full * 0.6f);
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_dry_ground", "over half a tank");
                tug.setFuel(full * 0.4f);
                TestMoney.spend(scene.server(), scene.charter().id(), 500);
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_dry_ground", "nothing to pay the pump with");
                // The same before the way back to their own Mole.
                TestMoney.deposit(scene.server(), scene.charter().id(), 500);
                mate.setStranded(false);
                int groundY = Colony.placed(scene.server()).orElseThrow().groundY();
                scene.mole().setPos(helper.absoluteVec(new Vec3(5.5, 2, 200.5)));
                ObjectiveMemory.change(
                        scene.player(),
                        memory -> memory.withMoleAt(GlobalPos.of(
                                Level.OVERWORLD, hangarAnchor(helper).atY(groundY - 30))));
                tug.setFuel(full * 0.6f);
                scene.expect(ObjectiveState.TUG_TO_MOLE, "mole.down_tug", "their Mole below");
                tug.setFuel(full * 0.4f);
                scene.expect(ObjectiveState.LOW_IN_TOWN, "fuel_is_life.refuel_mole", "a low tug, the Mole below");
                scene.player().stopRiding();
                tug.discard();
            });
        });
    }

    /** A wreck keeps its cable, and no tug takes it so: unhook it, then hook it, for a crewmate's and their own. */
    @GameTest(maxTicks = TICKS)
    public void aWreckThatStillTowsIsUnhookedFirst(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, mate -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                for (PodEntity wreck : List.of(mate, scene.mole())) {
                    boolean own = wreck == scene.mole();
                    ObjectiveState seated = own ? ObjectiveState.TUG : ObjectiveState.TUG_RESCUE;
                    ObjectiveState onFoot = own ? ObjectiveState.FOOT_WRECK : ObjectiveState.FOOT_RESCUE;
                    PodEntity hung = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
                    PodComponents.register(hung, scene.charter().id());
                    BlockPos out = hangarAnchor(helper).above(200);
                    wreck.setPos(Vec3.atBottomCenterOf(out));
                    hung.setPos(Vec3.atBottomCenterOf(out.north(3)));
                    PodTowing.attach(wreck, hung);
                    wreck.damageHull(wreck.maxHull());
                    if (!PodTowing.isTowed(hung)) {
                        throw helper.assertionException("a wreck keeps its cable");
                    }
                    tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
                    scene.player().getInventory().clearContent();
                    scene.player().startRiding(tug);
                    scene.player().setPos(tug.position());
                    tug.setOnGround(true);
                    scene.expect(seated, "wreck.take_cable", "beside it, the cable in the hold");
                    scene.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
                    scene.expect(seated, "tug.unhook_out", "beside it, landed");
                    tug.setOnGround(false);
                    scene.expect(seated, "tug.unhook_land", "beside it, in the air");
                    scene.player().stopRiding();
                    scene.player().setPos(Vec3.atBottomCenterOf(out.south(2)));
                    scene.expect(onFoot, "tug.unhook", "on foot with the cable");
                    scene.player().getInventory().clearContent();
                    scene.expect(onFoot, "wreck.take_from_hold", "on foot without it");
                    PodTowing.detach(hung);
                    scene.player().getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
                    scene.expect(onFoot, "wreck.hook_tug", "unhooked: hook the wreck");
                    scene.player().getInventory().clearContent();
                    hung.discard();
                    wreck.discard();
                }
                tug.discard();
            });
        });
    }

    /** On the tug's cable, what is left of a dry Mole or of a pod already home is the next step, not the last one. */
    @GameTest(maxTicks = TICKS)
    public void aPodOnTheTugsCableIsNotToldOfTheStepBefore(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, mate -> {
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                BlockPos out = hangarAnchor(helper).above(200);
                scene.mole().setStranded(true);
                scene.mole().setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
                PodTowing.attach(tug, scene.mole());
                scene.player().setPos(Vec3.atBottomCenterOf(out.south(40)));
                scene.expect(ObjectiveState.FOOT_DRY, "wreck.board", "their dry Mole on their tug, far from both");
                PodTowing.detach(scene.mole());
                scene.mole().setStranded(false);
                // Their own wreck is out, and the tug holds a dry pod that is in the bay already.
                scene.mole().damageHull(scene.mole().maxHull());
                mate.setStranded(true);
                mate.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper)));
                tug.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper).above(2)));
                PodTowing.attach(tug, mate);
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG, "tug.land", "the pod on the cable is home");
                PodTowing.detach(mate);
                scene.player().stopRiding();
                tug.discard();
            });
        });
    }

    /** Of two dry pods in one level, a tug is sent to the nearer. */
    @GameTest(maxTicks = TICKS)
    public void aTugIsSentToTheNearerOfTwoDryPods(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            PodEntity tug = buyTug(helper, scene);
            BlockPos out = hangarAnchor(helper).above(200);
            PodEntity low = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            PodEntity high = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            low.setPos(Vec3.atBottomCenterOf(out));
            high.setPos(Vec3.atBottomCenterOf(out.above(100)));
            for (PodEntity pod : List.of(low, high)) {
                PodComponents.register(pod, scene.charter().id());
                pod.setStranded(true);
            }
            scene.player().startRiding(tug);
            for (PodEntity nearer : List.of(low, high)) {
                BlockPos at = nearer.blockPosition();
                tug.setPos(
                        Vec3.atBottomCenterOf(at.above(nearer == low ? 30 : -30).east(20)));
                scene.player().setPos(tug.position());
                expectTarget(
                        helper,
                        expect(
                                helper,
                                scene.server(),
                                scene.player(),
                                ObjectiveState.TUG_RESCUE,
                                "tug.fetch_dry",
                                "two dry pods"),
                        at,
                        "the nearer one");
            }
            scene.player().stopRiding();
            tug.discard();
            low.discard();
            high.discard();
        });
    }

    /**
     * A dry Mole away from the bay is offered only what works: a tug to buy, the free one, or the one out; fuel alone
     * in a dark town, or when no tug could take her.
     */
    @GameTest(maxTicks = TICKS)
    public void aDryMoleIsOfferedOnlyATugThatWouldTakeHer(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.mole().setPos(scene.mole().position().add(0, 30, 0));
            scene.mole().setStranded(true);
            scene.expect(ObjectiveState.FOOT_DRY, "dry.away", "no tug, and none owed");
            TowJobData job = new TowJobData();
            job.put(new TowJobData.Job(
                    scene.charter().id(),
                    Optional.empty(),
                    false,
                    false,
                    Optional.of(0),
                    false,
                    Optional.empty(),
                    true,
                    Optional.empty()));
            WorldData.with(
                    scene.server(),
                    TowJobData.TYPE,
                    job,
                    () -> scene.expect(ObjectiveState.FOOT_DRY, "dry.away_free", "the job owes a tug"));
            WorldData.with(
                    scene.server(),
                    TownPower.TYPE,
                    new TownPower(),
                    () -> scene.expect(ObjectiveState.FOOT_DRY, "dry.fuel", "a dark town"));
            PodEntity tug = buyTug(helper, scene);
            stand(helper, scene.pilot(), hangarAnchor(helper));
            scene.expect(ObjectiveState.FOOT_DRY, "dry.away_tug", "a tug out");
            float limit = PodLoad.of(scene.mole()).climbLimit();
            if (!HoldLoads.add(scene.mole(), OreRegistry.stack(OreType.IRONIUM), limit + 4)) {
                throw helper.assertionException("the hold should take the load");
            }
            scene.expect(ObjectiveState.FOOT_DRY, "dry.heavy", "too heavy for any tug");
            tug.discard();
        });
    }

    /** A tug is told of the player's own dry Mole as theirs, and of a pod no cable takes what else moves it. */
    @GameTest(maxTicks = TICKS)
    public void aPodNoTugCanTakeIsNotCalledOneToFetch(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            PodEntity tug = buyTug(helper, scene);
            ObjectiveLines.observe(scene.server(), scene.player());
            BlockPos out = hangarAnchor(helper).above(200);
            scene.mole().setStranded(true);
            scene.mole().setPos(Vec3.atBottomCenterOf(out));
            tug.setPos(Vec3.atBottomCenterOf(out.east(30)));
            scene.player().startRiding(tug);
            scene.player().setPos(tug.position());
            scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch_mine", "their own dry Mole");
            PodEntity wreck = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            PodComponents.register(wreck, scene.charter().id());
            wreck.damageHull(wreck.maxHull());
            wreck.setPos(Vec3.atBottomCenterOf(out.north(3)));
            PodTowing.attach(scene.mole(), wreck);
            scene.expect(ObjectiveState.TUG_RESCUE, "tug.towing_mine", "their dry Mole with a wreck on its cable");
            PodTowing.detach(wreck);
            scene.mole().setStranded(false);
            PodTowing.attach(wreck, scene.mole());
            scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch", "a wreck with a pod on its cable, out of reach");
            PodTowing.detach(scene.mole());
            wreck.discard();
            scene.mole().setStranded(true);
            float limit = PodLoad.of(scene.mole()).climbLimit();
            if (!HoldLoads.add(scene.mole(), OreRegistry.stack(OreType.IRONIUM), limit + 4)) {
                throw helper.assertionException("the hold should take the load");
            }
            scene.expect(ObjectiveState.TUG_RESCUE, "tug.heavy_mine", "their dry Mole too heavy for a tug");
            scene.player().stopRiding();
            tug.discard();
        });
    }

    /** A pod in the tug's own level is fetched before one that is only near by its coordinates. */
    @GameTest(maxTicks = TICKS)
    public void aTugFetchesFromItsOwnLevelFirst(GameTestHelper helper) {
        ServerLevel layer = TestLayers.level(helper, 1);
        BlockPos deep = hangarAnchor(helper).atY(TestLayers.worldY(1, 8));
        boolean[] arrived = {false};
        FarChunks.awaitEntityTicking(helper, layer, deep, () -> arrived[0] = true);
        sceneThen(helper, () -> arrived[0], scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            PodEntity tug = buyTug(helper, scene);
            BlockPos out = hangarAnchor(helper).above(200);
            PodEntity near = PodRegistry.PROSPECTOR.create(layer, EntitySpawnReason.COMMAND);
            PodEntity far = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            if (near == null) {
                throw helper.assertionException("no pod in the layer");
            }
            near.setPos(Vec3.atBottomCenterOf(deep));
            layer.addFreshEntity(near);
            for (PodEntity pod : List.of(near, far)) {
                PodComponents.register(pod, scene.charter().id());
                pod.setStranded(true);
            }
            // By its coordinates alone the pod in the layer is the nearer: the other is higher than it is deep.
            BlockPos high = out.above(out.getY() - deep.getY() + 100);
            far.setPos(Vec3.atBottomCenterOf(high));
            tug.setPos(Vec3.atBottomCenterOf(out));
            scene.player().startRiding(tug);
            scene.player().setPos(tug.position());
            expectTarget(
                    helper,
                    expect(
                            helper,
                            scene.server(),
                            scene.player(),
                            ObjectiveState.TUG_RESCUE,
                            "tug.fetch_dry",
                            "a pod in each level"),
                    far.blockPosition(),
                    "the one in the tug's level");
            scene.player().stopRiding();
            tug.discard();
            near.discard();
            far.discard();
            return () -> {};
        });
    }

    /** The tow job's wreck has that job's lines, so a tug that is not on the job is not sent after it. */
    @GameTest(maxTicks = TICKS)
    public void aTugIsNotSentAfterTheTowJobsWreck(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.doneAllBut("staying_safe/line_slab");
            withCrewMole(helper, scene, spare -> {
                PodEntity tug = buyTug(helper, scene);
                PodEntity wreck = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
                PodComponents.register(wreck, scene.charter().id());
                wreck.damageHull(wreck.maxHull());
                BlockPos out = hangarAnchor(helper).above(200);
                wreck.setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(out.east(30)));
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.TUG_RESCUE, "tug.fetch", "a wreck of the charter out");
                TowJobData job = new TowJobData();
                job.put(new TowJobData.Job(
                        scene.charter().id(),
                        Optional.of(wreck.getUUID()),
                        false,
                        false,
                        Optional.empty(),
                        false,
                        Optional.empty(),
                        false,
                        Optional.empty()));
                WorldData.with(
                        scene.server(),
                        TowJobData.TYPE,
                        job,
                        () -> scene.expect(ObjectiveState.OPEN_STEP, "tug.land", "the job's wreck"));
                scene.player().stopRiding();
                tug.discard();
                wreck.discard();
            });
        });
    }

    /** Whoever drives a pod with a wreck on its cable is told where it goes, a Mole's pilot too (#2339, #2325). */
    @GameTest(maxTicks = TICKS)
    public void aCrewmateWhoTowsWithAMoleIsToldOfTheHatch(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            withCrewMole(helper, scene, wreck -> {
                wreck.damageHull(wreck.maxHull());
                BlockPos out = hangarAnchor(helper).above(200);
                wreck.setPos(Vec3.atBottomCenterOf(out));
                scene.mole().setPos(Vec3.atBottomCenterOf(out.east(3)));
                scene.seat();
                scene.player().setPos(scene.mole().position());
                PodTowing.attach(scene.mole(), wreck);
                expectTarget(
                        helper,
                        expect(
                                helper,
                                scene.server(),
                                scene.player(),
                                ObjectiveState.TOWING,
                                "wreck.towing_hatch",
                                "a crewmate's wreck on a Mole's cable"),
                        hangarAnchor(helper),
                        "the way home");
                wreck.setPos(Vec3.atBottomCenterOf(hangarAnchor(helper)));
                if (ObjectiveLine.decide(scene.server(), scene.player())
                                .orElseThrow()
                                .state()
                        == ObjectiveState.TOWING) {
                    throw helper.assertionException("a wreck by the console is home");
                }
                PodTowing.detach(wreck);
                scene.player().stopRiding();
            });
        });
    }

    /** Runs {@code body} with the Mole of a second member of the pilot's charter. */
    private static void withCrewMole(GameTestHelper helper, Scene scene, Consumer<PodEntity> body) {
        MockPlayer crew = MockPlayers.join(helper, "Crew Mate");
        try {
            TestCharters.join(helper, scene.server(), scene.charter().id(), scene.player(), crew.player());
            stand(helper, crew, hangarAnchor(helper));
            if (!MoleIssue.issue(scene.server(), crew.player())) {
                throw helper.assertionException("the crewmate should be issued a Mole");
            }
            PodEntity mole =
                    Hangar.moleOf(scene.server(), crew.player().getUUID()).orElseThrow();
            body.accept(mole);
            mole.discard();
        } finally {
            crew.leave();
        }
    }

    /** A wrecked Mole is not driven anywhere. */
    @GameTest(maxTicks = TICKS)
    public void nobodyIsToldToDriveAWreckToTheTerminal(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.done("fuel_is_life/fly_mole", "fuel_is_life/drill_down", "fuel_is_life/return_to_colony");
            scene.done("every_sale_counts/sell_ore");
            TestMoney.deposit(scene.server(), scene.charter().id(), 500);
            scene.mole().damageHull(scene.mole().maxHull());
            PodEntity other = helper.spawn(PodRegistry.PROSPECTOR, 2, 1, 2);
            scene.player().startRiding(other);
            scene.expect(ObjectiveState.OPEN_STEP, "every_sale_counts.buy_component", "their own Mole a wreck");
            scene.player().stopRiding();
            other.discard();
        });
    }

    /** A building's fuse found below never sends the player out of their pod down there (#2303). */
    @GameTest(maxTicks = TICKS)
    public void aFuseFoundBelowNeverSendsThePlayerOutOfTheirPod(GameTestHelper helper) {
        scene(
                helper,
                scene -> scene.shut(() -> {
                    ObjectiveMemory.change(
                            scene.player(), memory -> memory.withFlown().withDrilled());
                    scene.doneAllBut("staying_safe/fit_hopper", "staying_safe/fuse_brick");
                    scene.player().getInventory().add(new ItemStack(Building.BRICKWORKS.fuse()));
                    scene.seat();
                    scene.sink(40);
                    scene.mole().setOnGround(true);
                    scene.expect(ObjectiveState.OPEN_STEP, "wake.put", "seated on the ground below");
                    scene.mole().setOnGround(false);
                    scene.expect(ObjectiveState.OPEN_STEP, "wake.put", "seated in flight below");
                }));
    }

    /** A tug with a crewmate's wreck to fetch is not sent home, where it would be used up. */
    @GameTest(maxTicks = TICKS)
    public void aTugWithACrewmatesWreckToFetchIsNotSentHome(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.doneAllBut("staying_safe/line_slab");
            MockPlayer crew = MockPlayers.join(helper, "Stranded Crew");
            try {
                TestCharters.join(helper, scene.server(), scene.charter().id(), scene.player(), crew.player());
                stand(helper, crew, hangarAnchor(helper));
                if (!MoleIssue.issue(scene.server(), crew.player())) {
                    throw helper.assertionException("the crewmate should be issued a Mole");
                }
                PodEntity wreck =
                        Hangar.moleOf(scene.server(), crew.player().getUUID()).orElseThrow();
                wreck.damageHull(wreck.maxHull());
                // In the bay it only has to be restored, so there is nothing to fetch.
                PodEntity tug = buyTug(helper, scene);
                ObjectiveLines.observe(scene.server(), scene.player());
                scene.player().startRiding(tug);
                scene.player().setPos(tug.position());
                scene.expect(ObjectiveState.OPEN_STEP, "tug.land", "the only wreck is at the console");
                BlockPos out = hangarAnchor(helper).above(200);
                wreck.setPos(Vec3.atBottomCenterOf(out));
                tug.setPos(Vec3.atBottomCenterOf(out.east(30)));
                scene.player().setPos(tug.position());
                expectTarget(
                        helper,
                        expect(
                                helper,
                                scene.server(),
                                scene.player(),
                                ObjectiveState.TUG_RESCUE,
                                "tug.fetch",
                                "a wreck to fetch"),
                        wreck.blockPosition(),
                        "the way to the wreck that is out");
                tug.setPos(Vec3.atBottomCenterOf(out.east(3)));
                PodTowing.attach(tug, wreck);
                scene.expect(ObjectiveState.TOWING, "wreck.towing_hatch", "the wreck on the cable");
                PodTowing.detach(wreck);
                scene.player().stopRiding();
                tug.discard();
                wreck.discard();
            } finally {
                crew.leave();
            }
        });
    }

    /** A Mole parked in town is not said to be out in the field to a player far below. */
    @GameTest(maxTicks = TICKS)
    public void aMoleParkedInTownIsSaidToBeThere(GameTestHelper helper) {
        scene(helper, scene -> {
            int groundY = Colony.placed(scene.server()).orElseThrow().groundY();
            scene.player()
                    .setPos(scene.mole().getX(), groundY - 80, scene.mole().getZ());
            scene.expect(ObjectiveState.FOOT_MOLE_AWAY, "mole.town", "far under the town");
        });
    }

    /** A player beside their crew's bigger pod is told about it, not about their Mole parked far above (#2736). */
    @GameTest(maxTicks = TICKS)
    public void aCrewPodBesideThePlayerHasTheLineBeforeAParkedMole(GameTestHelper helper) {
        scene(helper, scene -> {
            int groundY = Colony.placed(scene.server()).orElseThrow().groundY();
            Vec3 below =
                    new Vec3(scene.mole().getX(), groundY - 80, scene.mole().getZ());
            scene.player().setPos(below);
            PodEntity hauler = helper.spawn(PodRegistry.typeOf(Chassis.HAULER), 2, 1, 2);
            TestCleanups.onFinish(helper, hauler::discard);
            PodComponents.register(hauler, scene.charter().id());
            hauler.setPos(below.add(100, 0, 0));
            scene.expect(ObjectiveState.FOOT_MOLE_AWAY, "mole.town", "the Hauler out of sight");
            hauler.setPos(below.add(3, 0, 0));
            scene.expect(ObjectiveState.CREW_POD, "crew_pod.board", "beside the Hauler");
            scene.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            scene.expect(ObjectiveState.CREW_POD, "crew_pod.board_cable", "a cable in hand");
            hauler.setStranded(true);
            scene.expect(ObjectiveState.FOOT_MOLE_AWAY, "mole.town", "beside a stranded Hauler");
            hauler.setStranded(false);
            BlockPos town = Colony.placed(scene.server()).orElseThrow().center();
            Vec3 street = new Vec3(town.getX(), groundY, town.getZ());
            scene.mole().setPos(street.add(100, 0, 0));
            scene.player().setPos(street);
            hauler.setPos(street.add(3, 0, 0));
            if (ObjectiveLine.decide(scene.server(), scene.player())
                    .filter(verdict -> verdict.state() != ObjectiveState.CREW_POD)
                    .isEmpty()) {
                throw helper.assertionException("in town the line should stay with the town's own steps");
            }
        });
    }

    /** With no step done by the crew, a bare Mole is the ordinary first run. */
    @GameTest(maxTicks = TICKS)
    public void aBareMoleInACharterWithNothingDoneFollowsItsSteps(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.seat();
            scene.expect(ObjectiveState.DRIVING_NEVER_FLOWN, "fuel_is_life.fly_mole", "a first pilot");
        });
    }

    /** A full hold takes no more ore, so lining with no lava near sends the player to sell. */
    @GameTest(maxTicks = TICKS)
    public void aFullHoldIsSoldWhileNoOpenStepCanBeDone(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.doneAllBut("staying_safe/line_slab");
            for (int ore = 0; ore < PodStats.of(scene.mole()).cargoSlots(); ore++) {
                scene.mole().cargo().tryAdd(scene.mole(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            }
            scene.seat();
            scene.expect(ObjectiveState.OPEN_STEP, "every_sale_counts.sell_ore", "a full hold in town");
        });
    }

    /** A seat is not always within reach of a breaker, so a seated player is told to get out first. */
    @GameTest(maxTicks = TICKS)
    public void aSeatedPlayerGetsOutToFitABuildingsFuse(GameTestHelper helper) {
        scene(
                helper,
                scene -> scene.shut(() -> {
                    ObjectiveMemory.change(
                            scene.player(), memory -> memory.withFlown().withDrilled());
                    scene.player().getInventory().add(new ItemStack(Building.BRICKWORKS.fuse()));
                    scene.seat();
                    scene.mole().setOnGround(true);
                    scene.expect(ObjectiveState.BUILDING_FUSE, "wake.out_to_fit", "seated on the ground");
                    scene.mole().setOnGround(false);
                    scene.expect(ObjectiveState.BUILDING_FUSE, "wake.land_to_fit", "seated in flight");
                }));
    }

    /** A dead console sells nothing, so a wreck in a dark town waits for the power. */
    @GameTest(maxTicks = TICKS)
    public void aWreckInADarkTownSendsThePlayerToLightIt(GameTestHelper helper) {
        scene(helper, scene -> {
            scene.mole().damageHull(scene.mole().maxHull());
            WorldData.with(
                    scene.server(),
                    TownPower.TYPE,
                    new TownPower(),
                    () -> scene.expect(ObjectiveState.FOOT_WRECK, "road.wrecked", "a dark town"));
        });
    }

    /** A memory this build cannot read is left alone and counts as walked, so the walking line cannot stick. */
    @GameTest
    public void anUnreadableMemoryNamesNoWalkingKeys(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "Unread");
        try {
            CompoundTag raw = new CompoundTag();
            raw.putInt("version", 99);
            mock.player().setAttached(HandbookRegistry.OBJECTIVE_MEMORY, new Versioned.Unreadable<>(raw));
            expect(helper, server, mock.player(), ObjectiveState.NO_CHARTER, "welcome.join_charter", "unreadable");
        } finally {
            mock.leave();
        }
        helper.succeed();
    }

    /**
     * A respawn with a wrecked Mole away from the console sells the tug in chat once for each wreck (#2269), and not
     * at the console, in a dark town or with a tug out.
     */
    @GameTest(maxTicks = TICKS)
    public void aWreckedMolesPilotIsSoldTheTugOnceForEachWreck(GameTestHelper helper) {
        sceneThen(helper, scene -> {
            ServerPlayer player = scene.player();
            respawn(player);
            scene.mole().damageHull(scene.mole().maxHull());
            // In the bay the line says restore, so there is no tug to sell.
            respawn(player);
            expectTold(helper, player, false, "a wreck at the console");
            scene.mole().setPos(Vec3.atBottomCenterOf(hangarAnchor(helper).above(200)));
            WorldData.with(scene.server(), TownPower.TYPE, new TownPower(), () -> respawn(player));
            expectTold(helper, player, false, "a dark town");
            respawn(player);
            respawn(player);
            expectTold(helper, player, true, "respawned with a wreck away");
            WreckEvents.RESTORED.invoker().onRestored(scene.mole());
            ObjectiveLines.observe(scene.server(), player);
            expectTold(helper, player, false, "restored");
            WreckEvents.WRECKED.invoker().onWrecked(scene.mole());
            respawn(player);
            ObjectiveMemory.change(player, memory -> memory.withToldOfTug(false));
            TowJobData jobs = new TowJobData();
            jobs.put(new TowJobData.Job(
                    scene.charter().id(),
                    Optional.empty(),
                    false,
                    false,
                    Optional.of(0),
                    false,
                    Optional.empty(),
                    true,
                    Optional.of(UUID.randomUUID())));
            WorldData.with(scene.server(), TowJobData.TYPE, jobs, () -> {
                scene.expect(ObjectiveState.FOOT_WRECK, "wreck.tow_free", "a free tug is owed");
                respawn(player);
            });
            ObjectiveMemory.change(player, memory -> memory.withToldOfTug(false));
            PodEntity tug = buyTug(helper, scene);
            respawn(player);
            expectTold(helper, player, false, "a tug is out");
            tug.setStranded(true);
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.tug_dry", "the only tug dry");
            respawn(player);
            expectTold(helper, player, true, "the only tug is dry");
            ObjectiveMemory.change(player, memory -> memory.withToldOfTug(false));
            tug.setStranded(false);
            // Out of the loaded world, it is not known to be dry: nothing says so, and nothing sells another.
            tug.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            respawn(player);
            expectTold(helper, player, false, "the only tug is out of the loaded world");
            scene.expect(ObjectiveState.FOOT_WRECK, "wreck.board", "a wreck, the only tug not loaded");
            // One dry and one out of the loaded world: the line is not about the dry one, so it points nowhere.
            PodEntity newer = buyTug(helper, scene);
            newer.setStranded(true);
            expectTarget(
                    helper,
                    expect(
                            helper,
                            scene.server(),
                            player,
                            ObjectiveState.FOOT_WRECK,
                            "wreck.board_fuelled",
                            "the newer tug dry, the older not loaded"),
                    null,
                    "no arrow to the dry tug");
            newer.discard();
            return () -> {
                List<String> offers = scene.pilot().chatMessages().stream()
                        .map(Component::getContents)
                        .filter(TranslatableContents.class::isInstance)
                        .map(contents -> ((TranslatableContents) contents).getKey())
                        .filter(key -> key.startsWith("deepcharter.wreck.tug_offer"))
                        .toList();
                List<String> expected = List.of(
                        "deepcharter.wreck.tug_offer",
                        "deepcharter.wreck.tug_offer",
                        "deepcharter.wreck.tug_offer_free",
                        "deepcharter.wreck.tug_offer");
                if (!offers.equals(expected)) {
                    throw helper.assertionException("the player should receive %s, received %s", expected, offers);
                }
            };
        });
    }

    private static void respawn(ServerPlayer player) {
        ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
    }

    private static void expectTold(GameTestHelper helper, ServerPlayer player, boolean told, String when) {
        if (ObjectiveMemory.of(player).toldOfTug() != told) {
            throw helper.assertionException("%s: told of the tug should be %s", when, told);
        }
    }

    /** The first line names the walking keys until the player has walked a few blocks, once ever (#2296). */
    @GameTest
    public void theWalkingKeysAreNamedUntilThePlayerHasWalked(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "Walker");
        try {
            ServerPlayer walker = mock.player();
            BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
            walker.setPos(Vec3.atBottomCenterOf(start));
            ObjectiveLines.observe(server, walker);
            walker.setPos(Vec3.atBottomCenterOf(start.east(2)));
            ObjectiveLines.observe(server, walker);
            expect(helper, server, walker, ObjectiveState.WALK, "welcome.walk", "two blocks on");
            walker.setPos(Vec3.atBottomCenterOf(start.east(5)));
            ObjectiveLines.observe(server, walker);
            expect(helper, server, walker, ObjectiveState.NO_CHARTER, "welcome.join_charter", "walked");
            walker.setPos(Vec3.atBottomCenterOf(start));
            ObjectiveLines.observe(server, walker);
            expect(helper, server, walker, ObjectiveState.NO_CHARTER, "welcome.join_charter", "once ever");
        } finally {
            mock.leave();
        }
        helper.succeed();
    }

    /** What a save from before the walking line keeps: whoever saved it has walked. */
    @GameTest
    public void aVersionOneMemoryLoadsAsWalked(GameTestHelper helper) {
        CompoundTag old = new CompoundTag();
        old.putInt("version", 1);
        old.putBoolean("hidden", true);
        old.putBoolean("flown", true);
        old.putBoolean("drilled", false);
        if (!(ObjectiveMemory.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow()
                        instanceof Versioned.Readable<ObjectiveMemory> loaded)
                || !loaded.value()
                        .equals(new ObjectiveMemory(
                                true,
                                true,
                                false,
                                Optional.empty(),
                                true,
                                Optional.empty(),
                                false,
                                Optional.empty()))) {
            throw helper.assertionException("a version 1 memory should load, walked");
        }
        helper.succeed();
    }

    /** A step done at a terminal is not named to a player far under it, nor one they cannot pay for. */
    @GameTest(maxTicks = TICKS)
    public void stepsDoneInTownWaitUntilThePlayerIsUp(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.done(
                    "fuel_is_life/fly_mole",
                    "fuel_is_life/drill_down",
                    "fuel_is_life/return_to_colony",
                    "every_sale_counts/sell_ore",
                    "every_sale_counts/buy_component",
                    "seeing_below/install_scanner",
                    "seeing_below/find_ore");
            scene.mole().setFuel(PodTuning.DEFAULT.shell().fullFuel() * 0.4f);
            scene.mole().setHull(scene.mole().maxHull() * 0.6f);
            scene.seat();
            scene.sink(40);
            scene.expect(ObjectiveState.OPEN_STEP, "fuel_is_life.drill_down", "half a tank below: the pump waits");
            scene.done("fuel_is_life/refuel_mole");
            scene.expect(ObjectiveState.OPEN_STEP, "staying_safe.reach_deep_claim", "damaged and below");
            TestMoney.deposit(scene.server(), scene.charter().id(), 500);
            scene.expect(ObjectiveState.OPEN_STEP, "staying_safe.reach_deep_claim", "below with money");
            scene.done("staying_safe/repair_hull");
            scene.mole().setHull(scene.mole().maxHull());
            scene.mole().setFuel(PodTuning.DEFAULT.shell().fullFuel());
            scene.sink(0);
            WorldData.with(
                    scene.server(),
                    BuildingPower.TYPE,
                    new BuildingPower(),
                    () -> scene.expect(
                            ObjectiveState.OPEN_STEP,
                            "staying_safe.reach_deep_claim",
                            "up, with money for a hopper and the Brickworks shut"));
            WorldData.with(
                    scene.server(),
                    BuildingPower.TYPE,
                    Brickworks.awakeRecord(),
                    () -> scene.expect(
                            ObjectiveState.OPEN_STEP, "staying_safe.fit_hopper", "up, with money for a hopper"));
            TestMoney.spend(scene.server(), scene.charter().id(), 500);
            scene.expect(ObjectiveState.OPEN_STEP, "staying_safe.reach_deep_claim", "up, with no money or spoil");
            int brick = PodLiningTuning.DEFAULT.spoilPerBrick();
            PodLining.modify(scene.mole(), lining -> LiningStocks.withSpoil(lining, brick));
            WorldData.with(
                    scene.server(),
                    BuildingPower.TYPE,
                    new BuildingPower(),
                    () -> scene.expect(
                            ObjectiveState.OPEN_STEP,
                            "staying_safe.reach_deep_claim",
                            "up, with spoil for a brick and the Brickworks shut"));
            WorldData.with(
                    scene.server(),
                    BuildingPower.TYPE,
                    Brickworks.awakeRecord(),
                    () -> scene.expect(
                            ObjectiveState.OPEN_STEP, "staying_safe.fuse_brick", "up, with spoil for a brick"));
            HandbookChapters.all(scene.server()).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .map(HandbookChapter.Entry::id)
                    .filter(id -> !id.equals(step("company_property/restore_prospector"))
                            && !id.equals(step("company_property/reach_workings_floor")))
                    .forEach(id -> HandbookProgressData.get(scene.server())
                            .complete(scene.charter().id(), id));
            scene.sink(40);
            scene.expect(ObjectiveState.OPEN_STEP, "company_property.reach_workings_floor", "the restore waits");
            scene.sink(0);
            scene.expect(ObjectiveState.OPEN_STEP, "company_property.restore_prospector", "up again");
        });
    }

    /** The line key answers only "no power" at lava with no brick while the Brickworks is shut, so it is not named. */
    @GameTest(maxTicks = TICKS)
    public void liningIsNamedOnlyWithABrickOrAPoweredBrickworks(GameTestHelper helper) {
        scene(
                helper,
                scene -> scene.shut(() -> {
                    ObjectiveMemory.change(
                            scene.player(), memory -> memory.withFlown().withDrilled());
                    scene.doneAllBut("staying_safe/line_slab", "staying_safe/reach_deep_claim");
                    PodComponents.install(
                            scene.mole(),
                            ComponentItems.mint(
                                    scene.server(),
                                    ComponentTrack.SCANNER,
                                    ScannerTuning.DEFAULT.lavaTier(),
                                    scene.charter().id()));
                    scene.seat();
                    ServerLevel level = helper.getLevel();
                    BlockPos under = scene.mole().blockPosition().below();
                    BlockState ground = level.getBlockState(under);
                    level.setBlock(under, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
                    try {
                        scene.expect(ObjectiveState.OPEN_STEP, "staying_safe.reach_deep_claim", "lava, no brick, shut");
                        PodLining.modify(scene.mole(), lining -> LiningStocks.state(0, 1, 0, false, false));
                        scene.expect(
                                ObjectiveState.OPEN_STEP, "staying_safe.line_slab", "lava and a brick in the rack");
                        PodLining.modify(scene.mole(), lining -> LiningStocks.state(0, 0, 0, false, false));
                        WorldData.with(
                                scene.server(),
                                BuildingPower.TYPE,
                                Brickworks.awakeRecord(),
                                () -> scene.expect(
                                        ObjectiveState.OPEN_STEP,
                                        "staying_safe.line_slab",
                                        "lava, the Brickworks awake"));
                    } finally {
                        level.setBlock(under, ground, Block.UPDATE_CLIENTS);
                    }
                }));
    }

    /** A shut Brickworks holds up its two steps, never the line: it says how to wake it, and the fuse's state. */
    @GameTest(maxTicks = TICKS)
    public void stepsBehindAShutBuildingSayHowToWakeIt(GameTestHelper helper) {
        scene(
                helper,
                scene -> scene.shut(() -> {
                    scene.doneAllBut("staying_safe/fit_hopper", "staying_safe/fuse_brick");
                    scene.expectArgument(
                            "wake.find", 1, Component.translatable("biome.deepcharter.deep_claim"), "not turned up");
                    scene.sink(40);
                    scene.expect(ObjectiveState.OPEN_STEP, "wake.find", "not turned up, below");
                    scene.sink(0);

                    ItemStack fuse = new ItemStack(Building.BRICKWORKS.fuse());
                    scene.player().getInventory().add(fuse);
                    expectTarget(
                            helper,
                            expect(
                                    helper,
                                    scene.server(),
                                    scene.player(),
                                    ObjectiveState.BUILDING_FUSE,
                                    "wake.put",
                                    "carried"),
                            TownLights.breaker(scene.server(), Building.BRICKWORKS)
                                    .orElseThrow(),
                            "carried");
                    scene.sink(40);
                    scene.expect(ObjectiveState.OPEN_STEP, "wake.put", "carried below, with nothing else to do");
                    scene.sink(0);
                    scene.player().getInventory().clearContent();

                    FuseFinds.crateOpened(scene.player(), 1, building -> Optional.of(new FuseFinds.Where.Crate(1)));
                    scene.player().getInventory().clearContent();
                    long price = Building.BRICKWORKS.fusePrice();
                    scene.expectArgument("wake.earn", 0, Money.format(price), "on sale, with nothing in the account");
                    TestMoney.borrow(scene.server(), scene.charter().id(), 100_000);
                    scene.expectArgument("wake.earn_debt", 0, Money.format(2 * price), "on sale, in debt");
                    clearDebt(scene);
                    TestMoney.deposit(scene.server(), scene.charter().id(), price);
                    scene.expectArgument("wake.buy", 1, Money.format(price), "on sale and paid for");
                    expectTarget(
                            helper,
                            expect(
                                    helper,
                                    scene.server(),
                                    scene.player(),
                                    ObjectiveState.OPEN_STEP,
                                    "wake.buy",
                                    "on sale"),
                            Colony.anchor(scene.server(), ColonyAnchor.UPGRADE_TERMINAL)
                                    .orElseThrow(),
                            "turned up and not carried");
                    TestMoney.spend(scene.server(), scene.charter().id(), price);
                }));
    }

    /** With every later building shut, a player who takes each step in turn always has a line. */
    @GameTest(maxTicks = TICKS)
    public void noShutBuildingEverEmptiesTheLine(GameTestHelper helper) {
        scene(helper, scene -> scene.shut(() -> walk(helper, scene)));
    }

    /** The same with the Brickworks awake and nobody with the money or the stone for its two steps. */
    @GameTest(maxTicks = TICKS)
    public void noStepShortOfMoneyOrStoneEverEmptiesTheLine(GameTestHelper helper) {
        scene(
                helper,
                scene -> WorldData.with(
                        scene.server(), BuildingPower.TYPE, Brickworks.awakeRecord(), () -> walk(helper, scene)));
    }

    /** Takes every step in turn but the Brickworks' two, and fails on an empty line. */
    private static void walk(GameTestHelper helper, Scene scene) {
        for (HandbookChapter.Entry entry : HandbookChapters.all(scene.server()).stream()
                .flatMap(chapter -> chapter.value().directives().stream())
                .toList()) {
            if (HandbookProgress.completedFor(scene.server(), scene.player().getUUID())
                    .contains(entry.id())) {
                continue;
            }
            if (ObjectiveLine.of(scene.server(), scene.player()).isEmpty()) {
                throw helper.assertionException("no line with %s open", entry.id());
            }
            // Nobody does these two here, so the walk goes past them.
            if (entry.id().equals(step("staying_safe/fit_hopper"))
                    || entry.id().equals(step("staying_safe/fuse_brick"))) {
                continue;
            }
            HandbookProgressData.get(scene.server()).complete(scene.charter().id(), entry.id());
        }
    }

    /** A step of an awake Brickworks that waits for money or stone says how to get it. */
    @GameTest(maxTicks = TICKS)
    public void stepsShortOfMoneyOrStoneSayHowToGetIt(GameTestHelper helper) {
        scene(
                helper,
                scene -> WorldData.with(scene.server(), BuildingPower.TYPE, Brickworks.awakeRecord(), () -> {
                    scene.doneAllBut("staying_safe/fit_hopper", "staying_safe/fuse_brick");
                    long price = UpgradeTuning.DEFAULT.price(ComponentTrack.SPOIL_HOPPER, 1);
                    scene.expectArgument("hopper.earn", 0, Money.format(price), "money short for the hopper");
                    TestMoney.borrow(scene.server(), scene.charter().id(), 100_000);
                    scene.expectArgument("hopper.earn_debt", 0, Money.format(2 * price), "short, in debt");
                    clearDebt(scene);
                    scene.done("staying_safe/fit_hopper");
                    scene.install(scene.mole(), ComponentTrack.SPOIL_HOPPER);
                    scene.expect(ObjectiveState.OPEN_STEP, "hopper.stone", "a hopper with too little spoil");
                }));
    }

    /** A tug has no drill, so its pilot is never told to drill: with the Mole below it is the Mole that is named. */
    @GameTest(maxTicks = TICKS)
    public void aTugsPilotIsNeverToldToDrill(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.done("fuel_is_life/fly_mole");
            PodEntity tug = buyTug(helper, scene);
            ObjectiveLines.observe(scene.server(), scene.player());
            scene.player().startRiding(tug);
            scene.expect(ObjectiveState.OPEN_STEP, "fuel_is_life.return_to_colony", "the drill step is passed over");
            int groundY = Colony.placed(scene.server()).orElseThrow().groundY();
            scene.mole().setPos(helper.absoluteVec(new Vec3(5.5, 2, 200.5)));
            ObjectiveMemory.change(
                    scene.player(),
                    memory -> memory.withMoleAt(
                            GlobalPos.of(Level.OVERWORLD, hangarAnchor(helper).atY(groundY - 30))));
            scene.expect(ObjectiveState.TUG_TO_MOLE, "mole.down_tug", "the Mole left below");
            int deep = groundY - 30;
            scene.mole().setPos(tug.getX() + 3, deep, tug.getZ());
            tug.setPos(tug.getX(), deep, tug.getZ());
            scene.player().setPos(tug.position());
            tug.setOnGround(true);
            scene.expect(ObjectiveState.TUG_TO_MOLE, "wreck.get_out", "beside the Mole below");
            scene.player().stopRiding();
            tug.discard();
        });
    }

    /** The breach is drilled, so a tug's pilot is sent past it to the next step. */
    @GameTest(maxTicks = TICKS)
    public void aTugsPilotIsNotToldToBreach(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            HandbookChapters.all(scene.server()).stream()
                    .filter(chapter -> chapter.value().order() < 6)
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .forEach(entry -> HandbookProgressData.get(scene.server())
                            .complete(scene.charter().id(), entry.id()));
            PodEntity tug = buyTug(helper, scene);
            scene.player().startRiding(tug);
            scene.expect(ObjectiveState.OPEN_STEP, "company_property.find_prospector", "past the breach");
            scene.player().stopRiding();
            tug.discard();
        });
    }

    private static PodEntity buyTug(GameTestHelper helper, Scene scene) {
        stand(helper, scene.pilot(), hangarAnchor(helper));
        expectDone(helper, act(scene.player(), console(helper, scene.pilot()), HangarTerminal.BUY_TUG), "a tug");
        UUID tug = HangarData.readable(scene.server())
                .orElseThrow()
                .tugOf(scene.player().getUUID())
                .orElseThrow()
                .pod();
        PodEntity bought = Hangar.podOf(scene.server(), tug).orElseThrow();
        TestCleanups.onFinish(helper, bought::discard);
        return bought;
    }

    @GameTest(maxTicks = TICKS)
    public void aMoleThatIsNotHereIsNamedWithAnArrowOrADepth(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveLines.observe(scene.server(), scene.player());
            scene.expect(ObjectiveState.OPEN_STEP, "meet_the_mole.board_mole", "the Mole in its bay");
            BlockPos far = hangarAnchor(helper).offset(300, 0, 0);
            ObjectiveMemory.change(scene.player(), memory -> memory.withMoleAt(GlobalPos.of(Level.OVERWORLD, far)));
            // Out of the loaded world: what was last seen is all there is.
            scene.mole().setPos(helper.absoluteVec(new Vec3(5.5, 2, 200.5)));
            expectTarget(
                    helper,
                    expect(
                            helper,
                            scene.server(),
                            scene.player(),
                            ObjectiveState.FOOT_MOLE_AWAY,
                            "mole.field",
                            "far away on the surface"),
                    far,
                    "the way to a Mole on the surface");
            int groundY = Colony.placed(scene.server()).orElseThrow().groundY();
            BlockPos deep = hangarAnchor(helper).atY(groundY - 30);
            ObjectiveMemory.change(scene.player(), memory -> memory.withMoleAt(GlobalPos.of(Level.OVERWORLD, deep)));
            expectTarget(
                    helper,
                    expect(
                            helper,
                            scene.server(),
                            scene.player(),
                            ObjectiveState.FOOT_MOLE_AWAY,
                            "mole.down",
                            "far below"),
                    null,
                    "no arrow through rock");
            PodEntity tug = buyTug(helper, scene);
            scene.expect(ObjectiveState.FOOT_MOLE_AWAY, "mole.down_tug", "far below, with a tug out");
            tug.setStranded(true);
            scene.expect(ObjectiveState.FOOT_MOLE_AWAY, "mole.tug_dry", "far below, the one tug dry");
            tug.discard();
        });
    }

    @GameTest(maxTicks = TICKS)
    public void belowThePlayerIsSentUpOnlyWhenItPays(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.done("fuel_is_life/fly_mole", "fuel_is_life/drill_down", "fuel_is_life/return_to_colony");
            scene.seat();
            scene.sink(40);
            scene.expect(ObjectiveState.OPEN_STEP, "fuel_is_life.drill_down", "below with nothing to sell");
            scene.mole().cargo().tryAdd(scene.mole(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            scene.expect(ObjectiveState.OPEN_STEP, "way_up", "the first sale ever");
            scene.done("every_sale_counts/sell_ore");
            scene.expect(ObjectiveState.OPEN_STEP, "earn", "not enough for the scanner");
            for (int more = 0; more < 3; more++) {
                scene.mole().cargo().tryAdd(scene.mole(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            }
            scene.expect(ObjectiveState.OPEN_STEP, "way_up", "the hold pays for the scanner");
        });
    }

    @GameTest(maxTicks = TICKS)
    public void onTheSurfaceTheLineWalksThroughSellingAndTheDigGround(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.done("fuel_is_life/fly_mole");
            scene.seat();
            scene.expect(ObjectiveState.OPEN_STEP, "dig_ground", "away from the dig ground");
            scene.done("fuel_is_life/drill_down", "fuel_is_life/return_to_colony");
            scene.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            expectTarget(
                    helper,
                    expect(
                            helper,
                            scene.server(),
                            scene.player(),
                            ObjectiveState.OPEN_STEP,
                            "every_sale_counts.sell_ore",
                            "ore in the pack"),
                    scene.anchor(ColonyAnchor.ORE_PROCESSOR),
                    "the way to the processor");
            scene.done("every_sale_counts/sell_ore");
            scene.expect(ObjectiveState.OPEN_STEP, "every_sale_counts.sell_ore", "short of a scanner, ore aboard");
            TestMoney.deposit(scene.server(), scene.charter().id(), 500);
            scene.expect(ObjectiveState.OPEN_STEP, "scanner.drive", "money, and the Mole not at the terminal");
            scene.park(scene.mole());
            scene.expect(ObjectiveState.OPEN_STEP, "every_sale_counts.buy_component", "money for a scanner");
        });
    }

    /** A step left open behind a later one is named, and nothing from a chapter not yet open is. */
    @GameTest(maxTicks = TICKS)
    public void theStepNamedIsTheFirstOpenOneAndNeverFromAClosedChapter(GameTestHelper helper) {
        scene(helper, scene -> {
            ObjectiveMemory.change(scene.player(), memory -> memory.withFlown().withDrilled());
            scene.seat();
            scene.done("fuel_is_life/fly_mole", "fuel_is_life/return_to_colony", "first_breach/breach_workings");
            scene.expect(ObjectiveState.OPEN_STEP, "dig_ground", "back to one left open");
            scene.player().stopRiding();
            // All that is left in reach is filling a full tank, which holds the later chapters closed: nothing from
            // them is named.
            scene.done(
                    "fuel_is_life/drill_down",
                    "every_sale_counts/sell_ore",
                    "every_sale_counts/buy_component",
                    "seeing_below/install_scanner",
                    "seeing_below/find_ore");
            scene.expect(ObjectiveState.OPEN_STEP, "meet_the_mole.board_mole", "a step is open, so never blank");
            scene.doneAll();
            scene.expect(ObjectiveState.NOTHING, null, "every step done");
        });
    }

    /** Each thing a player meets is recorded once it happens, which binds its pages. */
    @GameTest
    public void whatAPlayerMeetsIsRecorded(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer player = MockPlayers.join(helper, "Meeter");
        try {
            HandbookChaptersOneToFiveTest.foundCharter(helper, server, player);
            ServerPlayer meeter = player.player();
            HandbookTriggers.pollMet(server, meeter);
            expectMet(helper, server, meeter, "met/hard_rock", false);
            meeter.getInventory().add(new ItemStack(BuiltInRegistries.ITEM.getValue(HandDrill.HAND_DRILL.itemId())));
            meeter.getInventory().add(new ItemStack(OutpostRegistry.KIT));
            meeter.getInventory().add(OreRegistry.stack(OreType.COBALTIUM));
            meeter.getInventory().add(new ItemStack(PodRegistry.TOW_CABLE));
            HandbookTriggers.pollMet(server, meeter);
            for (String met : List.of("met/hard_rock", "met/outpost", "met/light_tower", "met/recovery")) {
                expectMet(helper, server, meeter, met, true);
            }
            expectMet(helper, server, meeter, "met/static", false);
        } finally {
            player.leave();
        }
        helper.succeed();
    }

    private static void expectMet(
            GameTestHelper helper, MinecraftServer server, ServerPlayer player, String met, boolean expected) {
        if (HandbookProgress.completedFor(server, player.getUUID()).contains(step(met)) != expected) {
            throw helper.assertionException("%s should be %s", met, expected ? "recorded" : "not recorded yet");
        }
    }

    /**
     * The dismiss key hides the line across what it would say next; a second press shows it. It is kept in what is
     * saved with the player.
     */
    @GameTest
    public void aHiddenLineStaysHiddenOverASaveAndALaterStep(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer player = MockPlayers.join(helper, "Hider");
        ServerPlayer hider = player.player();
        try {
            ObjectiveLines.toggle(server, hider);
            requireShown(helper, server, hider, false, "hidden by the key");
            Tag tag = ObjectiveMemory.CODEC
                    .encodeStart(NbtOps.INSTANCE, Versioned.of(ObjectiveMemory.of(hider)))
                    .getOrThrow();
            if (!(ObjectiveMemory.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow()
                            instanceof Versioned.Readable<ObjectiveMemory> loaded)
                    || !loaded.value().hidden()) {
                throw helper.assertionException("a save and load should keep the line hidden");
            }
            HandbookChaptersOneToFiveTest.foundCharter(helper, server, player);
            requireShown(helper, server, hider, false, "still hidden after a later step");
            ObjectiveLines.toggle(server, hider);
            requireShown(helper, server, hider, true, "shown again by the key");
        } finally {
            player.leave();
        }
        helper.succeed();
    }

    private static void requireShown(
            GameTestHelper helper, MinecraftServer server, ServerPlayer player, boolean shown, String when) {
        if (ObjectiveLines.shownTo(server, player).isPresent() != shown) {
            throw helper.assertionException("%s: the line should be %s", when, shown ? "shown" : "hidden");
        }
    }

    /** Every step a chapter lists has a line with as many {@code %s} as it has keys, and the words are few. */
    @GameTest
    public void everyStepHasALineAndTheTextBeforeTheDigIsShort(GameTestHelper helper) {
        JsonObject lang = HandbookChaptersOneToFiveTest.lang();
        for (HandbookChapter chapter : HandbookChaptersOneToFiveTest.shipped(
                        helper.getLevel().getServer())
                .values()) {
            for (HandbookChapter.Entry entry : chapter.directives()) {
                String key = lineKey(entry.id());
                if (!lang.has(key)) {
                    throw helper.assertionException("%s has no objective line %s", entry.id(), key);
                }
                // The drill's line also takes how far there is to go.
                int fillers = entry.keys().size() + (entry.id().equals(step("fuel_is_life/drill_down")) ? 1 : 0);
                int slots = lang.get(key).getAsString().split("%s", -1).length - 1;
                if (slots != fillers) {
                    throw helper.assertionException(
                            "%s: %s has %s %%s and its step names %s keys", entry.id(), key, slots, fillers);
                }
            }
        }
        List<String> before = new ArrayList<>(ALSO_BEFORE_THE_DIG);
        // The line of every step up to the dig, as the chapter files order them.
        HandbookChaptersOneToFiveTest.shipped(helper.getLevel().getServer()).values().stream()
                .filter(chapter -> chapter.order() > 0)
                .sorted(Comparator.comparingInt(HandbookChapter::order))
                .flatMap(chapter -> chapter.directives().stream())
                .map(HandbookChapter.Entry::id)
                .takeWhile(id -> !id.equals(step("fuel_is_life/return_to_colony")))
                .forEach(id -> before.add(lineKey(id)));
        if (!before.contains("deepcharter.objective.fuel_is_life.drill_down")) {
            throw helper.assertionException("the steps up to the dig should reach it, got %s", before);
        }
        int words = 0;
        for (String key : before) {
            if (!lang.has(key)) {
                throw helper.assertionException("the text before the dig lists %s, which is not in the lang file", key);
            }
            words += lang.get(key).getAsString().trim().split("\\s+").length;
        }
        if (words > MOST_WORDS_BEFORE_THE_DIG) {
            throw helper.assertionException(
                    "a player must read %s words before the first dig, the most is %s",
                    words, MOST_WORDS_BEFORE_THE_DIG);
        }
        helper.succeed();
    }
}
