package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.ColonyRations;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.fuel.ReserveTank;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #69: the pump sells fuel at a dollar a litre into a parked pod, an empty account refuses,
 * biofuel crafts from three stalk mash and refuels, and a reserve tank adds 25 litres of capacity and clears Stranded.
 */
public class FuelPumpTest {
    private static final float EPSILON = 0.001f;
    private static final float FULL = PodTuning.DEFAULT.shell().fullFuel();
    private static final float TANK = PodTuning.DEFAULT.fuel().tankLitres();
    private static final FuelTuning TUNING = FuelTuning.DEFAULT;
    private static final String ATTACHMENTS_KEY = "fabric:attachments";
    private static final AtomicInteger CHARTERS = new AtomicInteger();

    /** A pump, a floor, a player and a pod, on a charter with {@code balance} dollars. */
    private record Scene(MockPlayer mock, BlockPos pump, PodEntity pod, CharterId charter) {
        ServerPlayer player() {
            return mock.player();
        }
    }

    /** Runs {@code body} with the pump powered and puts the world's own power back after. */
    private static void withRepairedPump(MinecraftServer server, Runnable body) {
        WorldData.with(server, TownPower.TYPE, TownPowers.on(), body);
    }

    private static Scene scene(GameTestHelper helper, long balance) {
        MinecraftServer server = helper.getLevel().getServer();
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        BlockPos pump = helper.absolutePos(new BlockPos(1, 2, 1));
        helper.getLevel().setBlock(pump, TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        MockPlayer mock = MockPlayers.join(helper, "pump-buyer-" + CHARTERS.incrementAndGet());
        mock.player().setGameMode(GameType.SURVIVAL);
        if (Charters.found(server, mock.player().getUUID(), "Pump Test " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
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
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(4.5, 2, 1.5));
        PodComponents.register(pod, charter);
        return new Scene(mock, pump, pod, charter);
    }

    private static long balance(GameTestHelper helper, CharterId charter) {
        return Charters.findOrThrow(helper.getLevel().getServer(), charter)
                .orElseThrow()
                .account();
    }

    private static float litres(PodEntity pod) {
        return pod.fuel() / FULL * PodStats.of(pod).tankLitres();
    }

    private static Optional<TerminalRefusal> buy(Scene scene, int litres) {
        CompoundTag args = new CompoundTag();
        args.putInt(FuelPump.LITRES_KEY, litres);
        return Terminals.act(scene.player(), scene.pump(), FuelPump.BUY, args);
    }

    private static Optional<TerminalRefusal> fill(Scene scene) {
        return Terminals.act(scene.player(), scene.pump(), FuelPump.FILL, new CompoundTag());
    }

    private static void run(GameTestHelper helper, Scene scene, Consumer<Scene> body) {
        try {
            withRepairedPump(helper.getLevel().getServer(), () -> body.accept(scene));
            helper.succeed();
        } finally {
            scene.pod().discard();
        }
    }

    @GameTest
    public void buyingLitresDebitsExactlyThatManyDollarsAndAddsThatManyLitres(GameTestHelper helper) {
        Scene scene = scene(helper, 100);
        run(helper, scene, s -> {
            s.pod().setFuel(0f);
            s.pod().setStranded(true);
            expectDone(helper, buy(s, 4), "buying 4 litres");
            expectEqual(helper, "dollars after buying 4", 96, balance(helper, s.charter()));
            expectEqual(helper, "litres after buying 4", 4f, litres(s.pod()));
            if (s.pod().stranded()) {
                throw failure(helper, "fuel in the tank should clear Stranded");
            }
            expectDone(helper, buy(s, 3), "buying 3 more");
            expectEqual(helper, "dollars after buying 7 in all", 93, balance(helper, s.charter()));
            expectEqual(helper, "litres after buying 7 in all", 7f, litres(s.pod()));
            if (TUNING.pricePerLitre() != 1) {
                throw failure(helper, "the pump sells at a dollar a litre, not %s", TUNING.pricePerLitre());
            }
        });
    }

    @GameTest
    public void fillBuysUpToAFullTank(GameTestHelper helper) {
        Scene scene = scene(helper, 100);
        run(helper, scene, s -> {
            s.pod().setFuel(30f);
            expectDone(helper, fill(s), "filling a 30 percent tank");
            expectEqual(helper, "litres after a fill", TANK, litres(s.pod()));
            expectEqual(helper, "dollars after a fill", 93, balance(helper, s.charter()));
            expectRefused(helper, TerminalRefusal.ACTION_REFUSED, fill(s), "filling a full tank");
            expectRefused(helper, TerminalRefusal.ACTION_REFUSED, buy(s, 1), "buying into a full tank");
            expectEqual(helper, "dollars after the refused purchases", 93, balance(helper, s.charter()));
        });
    }

    @GameTest
    public void anEmptyAccountRefusesAndChangesNothing(GameTestHelper helper) {
        Scene scene = scene(helper, 0);
        run(helper, scene, s -> {
            s.pod().setFuel(0f);
            s.pod().setStranded(true);
            expectRefused(helper, TerminalRefusal.ACTION_REFUSED, buy(s, 1), "buying with an empty account");
            expectRefused(helper, TerminalRefusal.ACTION_REFUSED, fill(s), "filling with an empty account");
            expectEqual(helper, "litres after the refusals", 0f, litres(s.pod()));
            expectEqual(helper, "dollars after the refusals", 0, balance(helper, s.charter()));
            if (!s.pod().stranded()) {
                throw failure(helper, "a refused purchase must not clear Stranded");
            }
        });
    }

    @GameTest
    public void aPartialAccountRefusesAnExactPurchaseAndFillsOnlyWhatItCanPayFor(GameTestHelper helper) {
        Scene scene = scene(helper, 3);
        run(helper, scene, s -> {
            s.pod().setFuel(0f);
            expectRefused(helper, TerminalRefusal.ACTION_REFUSED, buy(s, 5), "buying 5 litres with $3");
            expectEqual(helper, "dollars after the refused purchase", 3, balance(helper, s.charter()));
            expectEqual(helper, "litres after the refused purchase", 0f, litres(s.pod()));
            expectDone(helper, fill(s), "filling with $3");
            expectEqual(helper, "dollars after a partial fill", 0, balance(helper, s.charter()));
            expectEqual(helper, "litres after a partial fill", 3f, litres(s.pod()));
        });
    }

    @GameTest
    public void theArgumentIsUntrusted(GameTestHelper helper) {
        Scene scene = scene(helper, 50);
        run(helper, scene, s -> {
            s.pod().setFuel(0f);
            for (int litres : new int[] {0, -5, Integer.MAX_VALUE}) {
                expectRefused(helper, TerminalRefusal.ACTION_REFUSED, buy(s, litres), "buying " + litres + " litres");
            }
            expectRefused(
                    helper,
                    TerminalRefusal.ACTION_REFUSED,
                    Terminals.act(s.player(), s.pump(), FuelPump.BUY, new CompoundTag()),
                    "buying with no amount");
            expectEqual(helper, "dollars after the bad requests", 50, balance(helper, s.charter()));
            expectEqual(helper, "litres after the bad requests", 0f, litres(s.pod()));
        });
    }

    @GameTest
    public void theFuelGoesIntoAParkedPodOfTheCharterOrNobody(GameTestHelper helper) {
        Scene scene = scene(helper, 50);
        run(helper, scene, s -> {
            s.pod().setFuel(0f);
            // Out of range: the pod is not at the pump.
            Vec3 parked = s.pod().position();
            s.pod().setPos(parked.add(TerminalTuning.DEFAULT.parkedRadius() + 3, 0, 0));
            expectRefused(helper, TerminalRefusal.ACTION_REFUSED, buy(s, 1), "buying with the pod out of range");
            s.pod().setPos(parked);

            // Another charter's pod is not served, and the other pod in range is not touched.
            CharterId other = otherCharter(helper);
            PodEntity foreign = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 1.5));
            try {
                PodComponents.register(foreign, other);
                foreign.setFuel(0f);
                s.pod().setPos(parked.add(TerminalTuning.DEFAULT.parkedRadius() + 3, 0, 0));
                expectRefused(
                        helper,
                        TerminalRefusal.ACTION_REFUSED,
                        buy(s, 1),
                        "buying with only another charter's pod in range");
                expectEqual(helper, "litres in the other charter's pod", 0f, litres(foreign));
                s.pod().setPos(parked);

                // A pod in flight is not parked.
                s.pod().setFlying(true);
                expectRefused(helper, TerminalRefusal.ACTION_REFUSED, buy(s, 1), "buying into a flying pod");
                s.pod().setFlying(false);

                expectDone(helper, buy(s, 2), "buying with the own pod and another charter's pod in range");
                expectEqual(helper, "litres in the own pod", 2f, litres(s.pod()));
                expectEqual(helper, "litres in the other charter's pod, still", 0f, litres(foreign));
            } finally {
                foreign.discard();
            }

            // A pod nobody owns is anyone's.
            PodEntity unowned = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 1.5));
            try {
                s.pod().setPos(parked.add(TerminalTuning.DEFAULT.parkedRadius() + 3, 0, 0));
                unowned.setFuel(0f);
                expectDone(helper, buy(s, 2), "buying into an unowned pod");
                expectEqual(helper, "litres in the unowned pod", 2f, litres(unowned));
            } finally {
                unowned.discard();
            }
        });
    }

    @GameTest
    public void theOwnPodIsFilledBeforeANearerUnownedOne(GameTestHelper helper) {
        Scene scene = scene(helper, 50);
        run(helper, scene, s -> {
            s.pod().setFuel(0f);
            PodEntity unowned = helper.spawn(PodRegistry.POD, new Vec3(2.5, 2, 1.5));
            try {
                unowned.setFuel(0f);
                expectDone(helper, buy(s, 2), "buying with an unowned pod parked nearer");
                expectEqual(helper, "litres in the own pod", 2f, litres(s.pod()));
                expectEqual(helper, "litres in the unowned pod", 0f, litres(unowned));
            } finally {
                unowned.discard();
            }
        });
    }

    @GameTest
    public void aPodWithUnreadableComponentsIsNotServed(GameTestHelper helper) {
        Scene scene = scene(helper, 50);
        CompoundTag future = new CompoundTag();
        future.putInt("version", 99);
        CompoundTag attachments = new CompoundTag();
        attachments.put(PodComponents.STATE.identifier().toString(), future);
        Vec3 spot = scene.pod().position();
        Entity loaded = reload(helper, scene.pod(), attachments);
        try {
            loaded.setPos(spot);
            helper.getLevel().addFreshEntity(loaded);
            PodEntity copy = (PodEntity) loaded;
            copy.setFuel(0f);
            withRepairedPump(
                    helper.getLevel().getServer(),
                    () -> expectRefused(
                            helper,
                            TerminalRefusal.ACTION_REFUSED,
                            buy(scene, 1),
                            "buying into a pod whose owner cannot be read"));
            expectEqual(helper, "litres", 0f, litres(copy));
            expectEqual(helper, "dollars", 50, balance(helper, scene.charter()));
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    @GameTest
    public void aDormantOwnersPodIsServedToAnyCharter(GameTestHelper helper) {
        Scene scene = scene(helper, 50);
        run(helper, scene, s -> {
            MinecraftServer server = helper.getLevel().getServer();
            UUID founder = UUID.randomUUID();
            if (Charters.found(server, founder, "Dormant Pump Test " + CHARTERS.incrementAndGet())
                    .isPresent()) {
                throw failure(helper, "founding the dormant charter should succeed");
            }
            CharterId dormant =
                    Charters.charterOfOrThrow(server, founder).orElseThrow().id();
            if (Charters.leave(server, founder).isPresent()
                    || !Charters.findOrThrow(server, dormant).orElseThrow().dormant()) {
                throw failure(helper, "the only director leaving should make the charter dormant");
            }
            PodEntity orphan = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 1.5));
            PodComponents.register(orphan, dormant);
            s.pod().setPos(s.pod().position().add(TerminalTuning.DEFAULT.parkedRadius() + 3, 0, 0));
            try {
                orphan.setFuel(0f);
                expectDone(helper, buy(s, 2), "buying into a pod whose owner charter is dormant");
                expectEqual(helper, "litres in the dormant charter's pod", 2f, litres(orphan));
                expectEqual(helper, "dollars", 48, balance(helper, s.charter()));
            } finally {
                orphan.discard();
            }
        });
    }

    @GameTest
    public void anExactPurchaseBeyondTheRoomIsRefused(GameTestHelper helper) {
        // 4.2 litres of room: 5.8 of 10 litres is in the tank. BUY n is exact, so it takes whole litres of the
        // room only.
        Scene scene = scene(helper, 50);
        run(helper, scene, s -> {
            s.pod().setFuel(58f);
            expectRefused(helper, TerminalRefusal.ACTION_REFUSED, buy(s, 5), "buying 5 litres into 4.2 litres of room");
            expectEqual(helper, "dollars after the refusal", 50, balance(helper, s.charter()));
            expectEqual(helper, "litres after the refusal", 5.8f, litres(s.pod()));
            expectDone(helper, buy(s, 4), "buying 4 litres into 4.2 litres of room");
            expectEqual(helper, "dollars after buying 4", 46, balance(helper, s.charter()));
            expectEqual(helper, "litres after buying 4", 9.8f, litres(s.pod()));
        });
    }

    @GameTest
    public void fillRoundsFractionalRoomUpToAWholeLitre(GameTestHelper helper) {
        Scene scene = scene(helper, 50);
        run(helper, scene, s -> {
            s.pod().setFuel(58f);
            expectDone(helper, fill(s), "filling 4.2 litres of room");
            expectEqual(helper, "dollars after the fill", 45, balance(helper, s.charter()));
            expectEqual(helper, "litres after the fill", TANK, litres(s.pod()));
        });
    }

    @GameTest
    public void anUnpoweredPumpSellsNothing(GameTestHelper helper) {
        Scene scene = scene(helper, 50);
        try {
            scene.pod().setFuel(0f);
            WorldData.with(
                    helper.getLevel().getServer(),
                    TownPower.TYPE,
                    new TownPower(),
                    () -> expectRefused(
                            helper, TerminalRefusal.NO_POWER, buy(scene, 1), "buying from an unpowered pump"));
            expectEqual(helper, "dollars", 50, balance(helper, scene.charter()));
            helper.succeed();
        } finally {
            scene.pod().discard();
        }
    }

    /**
     * The lang keys of what the pump's screen shows under its header now (#1438), as the view sent after each press
     * carries.
     */
    private static List<String> notices(Scene scene, BlockPos at) {
        MinecraftServer server = scene.player().level().getServer();
        return TerminalNotices.collect(
                        server,
                        scene.player(),
                        Charters.charterOfOrThrow(server, scene.player().getUUID()),
                        at)
                .stream()
                .map(line -> line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .toList();
    }

    @GameTest
    public void thePumpSaysWhenSolidFuelInTheTankBurnsFirstOrTheEngineNeedsAService(GameTestHelper helper) {
        Scene scene = scene(helper, 100);
        run(helper, scene, s -> {
            String first = "notice.deepcharter.fuel.solid_first";
            String sooted = "notice.deepcharter.fuel.sooted";
            s.pod().setFuel(30f);
            expectDone(helper, fill(s), "filling a pod of pump fuel");
            expectNotices(helper, List.of(), notices(s, s.pump()), "a clean pod of pump fuel");
            s.pod().setFuel(0f);
            s.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CHARCOAL, 3));
            for (int item = 0; item < 3; item++) {
                UseEntity.on(s.player(), s.pod().level(), InteractionHand.MAIN_HAND, s.pod());
            }
            expectDone(helper, fill(s), "filling a pod with charcoal in its tank");
            expectNotices(helper, List.of(first), notices(s, s.pump()), "3 L of charcoal still in the tank");
            // Soot inside the grace costs nothing yet, so the pump says nothing of it; past the grace it does.
            float grace = FuelTuning.DEFAULT.soot().graceLitres();
            EngineSoot.State state = Versioned.orThrow(s.pod(), EngineSoot.STATE);
            s.pod()
                    .setAttached(
                            EngineSoot.STATE,
                            Versioned.of(
                                    new EngineSoot.State(grace, state.tankLitres(), state.tankSoot(), state.solid())));
            expectNotices(helper, List.of(first), notices(s, s.pump()), "charcoal and soot at the grace");
            s.pod()
                    .setAttached(
                            EngineSoot.STATE,
                            Versioned.of(new EngineSoot.State(
                                    grace + 0.5f, state.tankLitres(), state.tankSoot(), state.solid())));
            expectNotices(helper, List.of(first, sooted), notices(s, s.pump()), "charcoal and soot past the grace");
            EngineSoot.burned(s.pod(), 3f);
            EngineSoot.flush(s.pod());
            expectNotices(helper, List.of(sooted), notices(s, s.pump()), "soot, and the charcoal burned");
            EngineSoot.service(s.pod());
            expectNotices(helper, List.of(), notices(s, s.pump()), "a serviced engine on pump fuel");
            // Only the pump speaks of the tank: any other terminal's view is not the pump's.
            EngineSoot.refuelled(s.pod(), 1f, 1f, BuiltInRegistries.ITEM.getKey(Items.COAL));
            expectNotices(helper, List.of(first), notices(s, s.pump()), "a litre of coal");
            expectNotices(helper, List.of(), notices(s, s.pump().east()), "beside the pump");
        });
    }

    @GameTest
    public void aPumpSaysNothingToAPlayerWithNoCharter(GameTestHelper helper) {
        Scene scene = scene(helper, 100);
        PodEntity unowned = helper.spawn(PodRegistry.POD, new Vec3(4.5, 2, 3.5));
        run(helper, scene, s -> {
            unowned.setFuel(0f);
            s.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CHARCOAL, 3));
            for (int item = 0; item < 3; item++) {
                UseEntity.on(s.player(), unowned.level(), InteractionHand.MAIN_HAND, unowned);
            }
            List<String> keys =
                    TerminalNotices.collect(helper.getLevel().getServer(), s.player(), Optional.empty(), s.pump())
                            .stream()
                            .map(line -> line.getContents() instanceof TranslatableContents contents
                                    ? contents.getKey()
                                    : "")
                            .toList();
            expectNotices(helper, List.of(), keys, "an unowned pod of charcoal and no charter");
            unowned.discard();
        });
    }

    private static void expectNotices(GameTestHelper helper, List<String> expected, List<String> actual, String what) {
        if (!expected.equals(actual)) {
            throw helper.assertionException("the pump's notices for %s should be %s, got %s", what, expected, actual);
        }
    }

    @GameTest
    public void biofuelIsCraftedFromThreeStalkMashAndRefuels(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Item mash = ColonyRations.STALK_MEAL;
        ItemStack made = craft(helper, List.of(new ItemStack(mash), new ItemStack(mash), new ItemStack(mash)));
        if (!made.is(FuelRegistry.BIOFUEL) || made.getCount() != 1) {
            throw failure(helper, "three stalk mash should craft one biofuel, got %s", made);
        }
        ItemStack two = craft(helper, List.of(new ItemStack(mash), new ItemStack(mash)));
        if (!two.isEmpty()) {
            throw failure(helper, "two stalk mash should craft nothing, got %s", two);
        }
        ItemStack wheat = craft(
                helper, List.of(new ItemStack(Items.WHEAT), new ItemStack(Items.WHEAT), new ItemStack(Items.WHEAT)));
        if (!wheat.isEmpty()) {
            throw failure(helper, "the campaign world has no crops: wheat should craft nothing, got %s", wheat);
        }

        var litres = PodFuelItems.litresOf(new ItemStack(FuelRegistry.BIOFUEL));
        if (litres.isEmpty()) {
            throw failure(helper, "biofuel should be a pod fuel with a litres entry");
        }
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "biofuel-user");
        try {
            pod.setFuel(0f);
            pod.setStranded(true);
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(FuelRegistry.BIOFUEL, 2));
            InteractionResult result = UseEntity.on(player.player(), level, InteractionHand.MAIN_HAND, pod);
            if (!result.consumesAction()) {
                throw failure(helper, "using biofuel on a pod should refuel it, got %s", result);
            }
            expectEqual(helper, "litres after one biofuel", (float) litres.getAsDouble(), litres(pod));
            if (pod.stranded()) {
                throw failure(helper, "biofuel should clear Stranded");
            }
            helper.succeed();
        } finally {
            player.leave();
            pod.discard();
        }
    }

    @GameTest
    public void aReserveTankAddsTwentyFiveLitresOfCapacityAndKeepsTheLitres(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            pod.setFuel(60f);
            expectEqual(helper, "stock litres", 6f, litres(pod));
            ReserveTank.install(pod);
            if (!ReserveTank.isInstalled(pod)) {
                throw failure(helper, "a reserve tank should install into a pod without one");
            }
            expectEqual(
                    helper,
                    "tank litres with the reserve",
                    TANK + 25f,
                    PodStats.of(pod).tankLitres());
            expectEqual(helper, "litres are constant", 6f, litres(pod));
            expectEqual(helper, "the stored percent was rescaled", 6f / (TANK + 25f) * FULL, pod.fuel());
            if (TUNING.reserveLitres() != 25f) {
                throw failure(helper, "the reserve adds 25 litres, not %s", TUNING.reserveLitres());
            }
            ReserveTank.install(pod);
            expectEqual(helper, "a pod takes one reserve tank: litres after a second install", 6f, litres(pod));
            expectEqual(
                    helper,
                    "tank litres after a second install",
                    TANK + 25f,
                    PodStats.of(pod).tankLitres());
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    @GameTest
    public void theReserveAddsExactlyTwentyFiveOnTopOfABiggerTank(GameTestHelper helper) {
        CharterId charter = otherCharter(helper);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            PodComponents.register(pod, charter);
            PodComponents.install(
                    pod, ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.FUEL_TANK, 1, charter));
            float tank = PodStats.of(pod).tankLitres();
            pod.setFuel(50f);
            float before = litres(pod);
            ReserveTank.install(pod);
            expectEqual(
                    helper,
                    "tank with a part and the reserve",
                    tank + 25f,
                    PodStats.of(pod).tankLitres());
            expectEqual(helper, "litres are constant", before, litres(pod));
            // A part installed after the reserve keeps the litres too, and the reserve stays 25 on top.
            PodComponents.install(
                    pod, ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.FUEL_TANK, 2, charter));
            expectEqual(
                    helper,
                    "tank after a better part",
                    UpgradeTuning.DEFAULT.value(ComponentTrack.FUEL_TANK, 2) + 25f,
                    PodStats.of(pod).tankLitres());
            expectEqual(helper, "litres after a better part", before, litres(pod));
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    /** #2372: the pump sells nothing into a wreck, so it takes no money and the wreck stays stranded. */
    @GameTest
    public void thePumpSellsNothingIntoAWreck(GameTestHelper helper) {
        Scene scene = scene(helper, 100);
        run(helper, scene, ready -> {
            PodEntity pod = ready.pod();
            pod.setFuel(5f);
            pod.setStranded(true);
            pod.damageHull(pod.maxHull());
            float before = pod.fuel();
            for (Optional<TerminalRefusal> refusal : List.of(buy(ready, 1), fill(ready))) {
                if (refusal.isEmpty()) {
                    throw failure(helper, "the pump should refuse a wreck");
                }
            }
            expectEqual(helper, "the account", 100, balance(helper, ready.charter()));
            expectEqual(helper, "the wreck's fuel", before, pod.fuel());
            if (!pod.stranded()) {
                throw failure(helper, "the wreck is no longer stranded");
            }
        });
    }

    @GameTest
    public void aReserveTankClearsStranded(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            pod.setFuel(0f);
            pod.setStranded(true);
            ReserveTank.install(pod);
            if (pod.stranded()) {
                throw failure(helper, "the reserve tank should clear Stranded");
            }
            expectEqual(helper, "litres in the reserve", TUNING.reserveLitres(), litres(pod));
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    @GameTest
    public void theReserveTankItemInstallsOnAPodAndIsUsedUp(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "reserve-user");
        player.player().setGameMode(GameType.SURVIVAL);
        try {
            pod.setFuel(0f);
            pod.setStranded(true);
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(FuelRegistry.RESERVE_TANK, 2));
            InteractionResult result = use(player.player(), pod);
            if (!result.consumesAction() || !ReserveTank.isInstalled(pod) || pod.stranded()) {
                throw failure(helper, "using the reserve tank should install it and clear Stranded, got %s", result);
            }
            int left = player.player().getItemInHand(InteractionHand.MAIN_HAND).getCount();
            if (left != 1) {
                throw failure(helper, "one reserve tank should be used up, %s are left", left);
            }
            use(player.player(), pod);
            left = player.player().getItemInHand(InteractionHand.MAIN_HAND).getCount();
            if (left != 1) {
                throw failure(helper, "a pod that has a reserve must not use up another, %s are left", left);
            }
            helper.succeed();
        } finally {
            player.leave();
            pod.discard();
        }
    }

    /** A tug takes no reserve tank (#1627), a stranded one included. */
    @GameTest
    public void aStrandedTugRefusesAReserveTankAndItStaysInTheHand(GameTestHelper helper) {
        PodEntity tug = helper.spawn(PodRegistry.TUG, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "reserve-tug");
        player.player().setGameMode(GameType.SURVIVAL);
        try {
            tug.setFuel(0f);
            tug.setStranded(true);
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(FuelRegistry.RESERVE_TANK));
            InteractionResult result = use(player.player(), tug);
            if (result != InteractionResult.FAIL || ReserveTank.isInstalled(tug) || !tug.stranded()) {
                throw failure(helper, "a stranded tug must refuse the reserve tank, got %s", result);
            }
            if (player.player().getItemInHand(InteractionHand.MAIN_HAND).getCount() != 1) {
                throw failure(helper, "the refused reserve tank must stay in the hand");
            }
            helper.succeed();
        } finally {
            player.leave();
            tug.discard();
        }
    }

    @GameTest
    public void anotherCharterCannotFitAReserveTank(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "reserve-outsider");
        player.player().setGameMode(GameType.SURVIVAL);
        try {
            PodComponents.register(pod, otherCharter(helper));
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(FuelRegistry.RESERVE_TANK));
            use(player.player(), pod);
            if (ReserveTank.isInstalled(pod)
                    || player.player().getItemInHand(InteractionHand.MAIN_HAND).getCount() != 1) {
                throw failure(helper, "a player of another charter must not fit a reserve tank");
            }
            helper.succeed();
        } finally {
            player.leave();
            pod.discard();
        }
    }

    @GameTest
    public void theReserveTankSurvivesSaveAndLoad(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        pod.setFuel(40f);
        ReserveTank.install(pod);
        float before = PodStats.of(pod).tankLitres();
        Entity loaded = reload(helper, pod, null);
        try {
            PodEntity copy = (PodEntity) loaded;
            if (!ReserveTank.isInstalled(copy) || PodStats.of(copy).tankLitres() != before) {
                throw failure(helper, "the reserve tank did not survive a reload");
            }
            // Version 1 is the first format of this attachment, so there is no earlier format to load. A new version
            // must add that test here, next to the unknown-version test below.
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    @GameTest
    public void anUnreadableReserveStateIsKeptAndTheStatsPathSkipsIt(GameTestHelper helper) {
        String key = ReserveTank.STATE.identifier().toString();
        CompoundTag future = new CompoundTag();
        future.putInt("version", 99);
        future.putString("added-in-v99", "kept");
        CompoundTag attachments = new CompoundTag();
        attachments.put(key, future);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        LogCapture log = LogCapture.start(key);
        Entity loaded = reload(helper, pod, attachments);
        try {
            PodEntity copy = (PodEntity) loaded;
            if (!(copy.getAttached(ReserveTank.STATE) instanceof Versioned.Unreadable<ReserveTank.State>)) {
                throw failure(
                        helper,
                        "version 99 should load as Unreadable, got %s",
                        String.valueOf(copy.getAttached(ReserveTank.STATE)));
            }
            // None of these may throw: they run every tick and on the client.
            if (!PodStats.of(copy).equals(PodStats.base()) || ReserveTank.isInstalled(copy)) {
                throw failure(helper, "a pod with an unreadable reserve should run on stock stats");
            }
            PodStats.of(copy);
            try {
                ReserveTank.install(copy);
                throw failure(helper, "installing into an unreadable state must fail");
            } catch (IllegalStateException expected) {
                if (!String.valueOf(expected.getMessage()).contains(key)) {
                    throw failure(
                            helper,
                            "the failure should name the attachment, got: %s",
                            String.valueOf(expected.getMessage()));
                }
            }
            TagValueOutput output = TagValueOutput.createWithContext(
                    ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
            copy.saveWithoutId(output);
            CompoundTag saved =
                    output.buildResult().getCompound(ATTACHMENTS_KEY).orElseThrow();
            if (!Objects.equals(future, saved.get(key))) {
                throw failure(
                        helper,
                        "the unreadable data was not written back unchanged: %s",
                        String.valueOf(saved.get(key)));
            }
            long logged = log.errors().size();
            if (logged != 1) {
                throw failure(helper, "the unreadable reserve should be logged once, was logged %s times", logged);
            }
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    private static InteractionResult use(Player player, PodEntity pod) {
        return UseEntity.on(player, pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    private static CharterId otherCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID founder = UUID.randomUUID();
        if (Charters.found(server, founder, "Other Pump Test " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding the other charter should succeed");
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow().id();
    }

    /** The result of putting {@code ingredients} into a crafting grid, or empty when no recipe matches. */
    private static ItemStack craft(GameTestHelper helper, List<ItemStack> ingredients) {
        List<ItemStack> grid = new ArrayList<>(ingredients);
        while (grid.size() < 4) {
            grid.add(ItemStack.EMPTY);
        }
        CraftingInput input = CraftingInput.of(2, 2, grid);
        ServerLevel level = helper.getLevel();
        return level.recipeAccess()
                .getRecipeFor(RecipeType.CRAFTING, input, level)
                .map(holder -> holder.value().assemble(input))
                .orElse(ItemStack.EMPTY);
    }

    private static Entity reload(GameTestHelper helper, PodEntity pod, @Nullable CompoundTag attachments) {
        ServerLevel level = helper.getLevel();
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();
        CompoundTag tag = output.buildResult();
        if (attachments != null) {
            tag.put(ATTACHMENTS_KEY, attachments);
        }
        return EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved pod did not load"));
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

    private static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    private static void expectRefused(
            GameTestHelper helper, TerminalRefusal expected, Optional<TerminalRefusal> actual, String what) {
        if (!actual.equals(Optional.of(expected))) {
            throw failure(helper, "%s should be refused with %s, got %s", what, expected, actual);
        }
    }
}
