package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.OperatorHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #923, a player alone in a Badger and only real keys and clicks: the pod screen's button takes the
 * operator's seat; the panel says no charge is loaded, then what is and how many; the use button fires, one leaves the
 * pack and it lands where the panel's mark stood; aimed at the pod's own feet the panel says why not and nothing is
 * fired; the view stays on its mark while the pod turns under it; and the button gives the controls back.
 */
public class OperatorLauncherClientTest implements FabricClientGameTest {
    private static final int CHARGES = 3;
    private static final float TURN = 60f;
    /** Ticks a round's flight under water is watched: longer than it takes to land. */
    private static final int FLIGHT_TICKS = 70;

    private static final int SETTLE_TICKS = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(server -> {
                LauncherScene.build(server.overworld());
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                LauncherScene.prepare(player);
                Vec3 at = LauncherScene.beside();
                player.teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), 0f, 0f, true);
            });
            ClientWait.lightSettled(
                    context,
                    singleplayer.getServer(),
                    TestLayers.SURFACE,
                    LauncherScene.X,
                    LauncherScene.Z,
                    LauncherScene.HALF);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer
                    .getServer()
                    .runOnServer(server -> LauncherScene.badger(
                            server.overworld(),
                            server.getPlayerList().getPlayers().getFirst()));
            awaitSeat(context, PodSeat.PILOT);
            theButtonSaysWhyItIsGreyInFlight(context, singleplayer);
            pressSeatButton(context, "TAKE LAUNCHER");
            awaitSeat(context, PodSeat.OPERATOR);
            require(says(context, "NOTHING LOADED"), "the panel says nothing is loaded: " + panel(context));
            aloneTheyHaveTheGaugesClearOfThePanel(context);
            theOffHandFiresNothingPastAFullMainHand(context, singleplayer);
            hold(context, singleplayer, Consumable.THROWN_CHARGE);
            require(says(context, "THROWN BY HAND ONLY"), "the panel says why not: " + panel(context));
            aRoundSaysWhatItDoesAndLandsAtTheMark(
                    context,
                    singleplayer,
                    Consumable.THROWN_FLARE,
                    "1 FLARE: NO GRABS IN 10 M",
                    "90 s burn",
                    "operator-launcher-flare");
            aRoundSaysWhatItDoesAndLandsAtTheMark(
                    context,
                    singleplayer,
                    Consumable.THROWN_DECOY,
                    "1 DECOY: LURES 40 M",
                    "45 s ring",
                    "operator-launcher-decoy");
            underWaterTheClientFliesAsTheServerDoes(context, singleplayer);
            aDryShotIntoWaterNamesNoDistance(context, singleplayer);

            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .setItem(0, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE), CHARGES)));
            ClientWait.until(
                    context,
                    "the dynamite in the client's hand",
                    client -> OperatorHud.reading(client)
                            .filter(reading -> reading.left() == CHARGES)
                            .isPresent());
            Vec3 marked = fires(context);
            Vec3 landed = singleplayer.getServer().computeOnServer(server -> {
                List<? extends ThrownKitEntity> kits =
                        server.overworld().getEntities(RepairRegistry.THROWN_KIT, ThrownKitEntity::landed);
                return kits.isEmpty() ? null : kits.getFirst().position();
            });
            require(
                    landed != null && landed.distanceTo(marked) < 0.5,
                    "the charge should land at the mark " + marked + ", it landed at " + landed);

            refusesItsOwnFeet(context);
            theViewStaysOnItsMarkWhileThePodTurns(context, singleplayer);

            theTargetShowsUnder(context, singleplayer, 5, "operator-launcher-low-roof-5");
            theTargetShowsUnder(context, singleplayer, 4, "operator-launcher-low-roof-4");
            theTargetShowsUnder(context, singleplayer, 0, "operator-launcher-in-a-bore");

            pressSeatButton(context, "TAKE CONTROLS");
            awaitSeat(context, PodSeat.PILOT);
        }
    }

    /**
     * A flare or a decoy loaded: the panel names it, what it does and for how long, on the narrowest GUI too, and the
     * use button sends it to the mark.
     */
    private static void aRoundSaysWhatItDoesAndLandsAtTheMark(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            Consumable round,
            String loaded,
            String lasts,
            String still) {
        hold(context, singleplayer, round);
        ClientWait.until(
                context,
                "the reload over",
                client -> OperatorHud.reading(client)
                        .filter(reading -> !reading.reloading())
                        .isPresent());
        aimAt(context, LauncherScene.floor(3, 16));
        require(says(context, loaded), "the panel says what is loaded and what it does: " + panel(context));
        require(
                says(context, round == Consumable.THROWN_FLARE ? "M: POD OUTSIDE" : "READY: LANDS AT"),
                "the panel says where, and whether a flare there lights the pod: " + panel(context));
        require(says(context, lasts), "the panel says how long it lasts: " + panel(context));
        if (round == Consumable.THROWN_FLARE) {
            theFlaresLineIsInItsColour(context);
        }
        context.takeScreenshot(still);
        context.getInput().resizeWindow(640, 480);
        try {
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
            require(says(context, lasts), "the panel holds at 320 x 240: " + panel(context));
            context.runOnClient(client -> {
                Window window = client.getWindow();
                var box = OperatorHud.Layout.of(client.font, SonarLook.current(), window.getGuiScaledHeight())
                        .box(client.font);
                require(
                        box.x() + box.width() <= window.getGuiScaledWidth() / 2,
                        "the panel should keep left of the middle, its box is " + box + " of "
                                + window.getGuiScaledWidth());
            });
            context.takeScreenshot(still + "-320x240");
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
        Vec3 marked = context.computeOnClient(client ->
                OperatorHud.reading(client).orElseThrow().aim().orElseThrow().at());
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.until(
                context,
                "the " + round + " gone from the hand",
                client -> ClientSession.player(client).getMainHandItem().isEmpty());
        ClientWait.until(context, "the " + round + " at the mark", client -> landedAt(client, round, marked));
        context.takeScreenshot(still + "-landed");
    }

    /**
     * In the flooded hall the panel names the water's reach, and the client's own flight of a fired round, tick for
     * tick of the round's age, stays with the server's until it lands.
     */
    private static void underWaterTheClientFliesAsTheServerDoes(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> LauncherScene.flood(server.overworld()));
        hold(context, singleplayer, Consumable.THROWN_DECOY);
        ClientWait.until(
                context,
                "the water round the pod on the client, and the reload over",
                client -> podOf(client).isInWater()
                        && OperatorHud.reading(client)
                                .filter(reading -> !reading.reloading())
                                .isPresent());
        aimAtWhatIsRefused(context);
        require(says(context, "NO FLOOR WITHIN 30 M"), "the panel names the water's reach: " + panel(context));
        require(says(context, "Water slows it: aim nearer"), "the panel says why it is short: " + panel(context));
        context.takeScreenshot("operator-launcher-under-water-out-of-reach");

        context.runOnClient(client -> {
            ClientSession.player(client).setYRot(0f);
            ClientSession.player(client).setXRot(-6f);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the look reaches the server with the player's next moves
        Vec3 marked = context.computeOnClient(client ->
                OperatorHud.reading(client).orElseThrow().aim().orElseThrow().at());
        context.getInput().pressKey(options -> options.keyUse);
        Map<Integer, Vec3> served = new HashMap<>();
        Map<Integer, Vec3> seen = new HashMap<>();
        for (int tick = 0; tick < FLIGHT_TICKS; tick++) {
            context.waitTick();
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.overworld()
                            .getEntities(RepairRegistry.THROWN_KIT, kit -> !kit.landed())
                            .forEach(kit -> served.put(kit.tickCount, kit.position())));
            context.runOnClient(client -> ClientSession.player(client)
                    .level()
                    .getEntitiesOfClass(
                            ThrownKitEntity.class,
                            ClientSession.player(client).getBoundingBox().inflate(48))
                    .stream()
                    .filter(kit -> kit.position().distanceTo(marked) > 1)
                    .forEach(kit -> seen.put(kit.tickCount, kit.position())));
        }
        int compared = 0;
        for (Map.Entry<Integer, Vec3> at : seen.entrySet()) {
            Vec3 server = served.get(at.getKey());
            if (server != null) {
                compared++;
                require(
                        server.distanceTo(at.getValue()) < 1,
                        "at age " + at.getKey() + " the client's round is at " + at.getValue() + ", the server's at "
                                + server);
            }
        }
        require(compared >= 10, "the flight should be compared over its length, it was over " + compared + " ticks");
        ClientWait.until(
                context, "the client's round at the mark", client -> landedAt(client, Consumable.THROWN_DECOY, marked));
        singleplayer.getServer().runOnServer(server -> {
            server.overworld()
                    .getEntities(RepairRegistry.THROWN_KIT, kit -> true)
                    .forEach(ThrownKitEntity::discard);
            LauncherScene.drain(server.overworld());
        });
        ClientWait.until(
                context, "the hall dry on the client", client -> !podOf(client).isInWater());
    }

    /**
     * A round fired dry into a pit of water deeper than dry air's reach is slowed short of it, so the panel names no
     * distance (#2630). The pit is filled in again.
     */
    private static void aDryShotIntoWaterNamesNoDistance(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos mouth = LauncherScene.pitMouth();
        BlockState floor = singleplayer
                .getServer()
                .computeOnServer(server -> server.overworld().getBlockState(mouth));
        singleplayer.getServer().runOnServer(server -> LauncherScene.sinkPit(server.overworld()));
        hold(context, singleplayer, Consumable.THROWN_DECOY);
        ClientWait.until(
                context,
                "the water in the pit on the client, and the reload over",
                client -> ClientSession.player(client)
                                .level()
                                .getFluidState(mouth)
                                .is(FluidTags.WATER)
                        && OperatorHud.reading(client)
                                .filter(reading -> !reading.reloading())
                                .isPresent());
        aimAt(context, LauncherScene.floor(0, 7));
        require(says(context, "NO FLOOR HIT"), "the panel names no distance: " + panel(context));
        require(says(context, "Water slows it: aim nearer"), "the panel says why it is short: " + panel(context));
        singleplayer.getServer().runOnServer(server -> LauncherScene.fillPit(server.overworld(), floor));
        ClientWait.until(
                context,
                "the pit filled in on the client",
                client -> ClientSession.player(client)
                        .level()
                        .getBlockState(mouth)
                        .equals(floor));
    }

    /** Turns the view to the first pitch straight down the hall that the launcher refuses for want of a floor. */
    private static void aimAtWhatIsRefused(ClientGameTestContext context) {
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            player.setYRot(0f);
            for (int down = -5; down >= -60; down--) {
                player.setXRot(down);
                Optional<ChargeLauncher.Refusal> refusal = ChargeLauncher.aim(
                                podOf(client), player, Consumable.THROWN_DECOY)
                        .refusal();
                if (refusal.equals(Optional.of(ChargeLauncher.Refusal.NO_FLOOR))) {
                    return;
                }
            }
            require(false, "no pitch down the flooded hall outruns the water's reach");
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the panel reads the look once a tick
    }

    /**
     * The flare's status line: amber while its landing leaves the pod in the dark, and in the panel's usual colour
     * once it covers the pod. The view is left as it was found.
     */
    private static void theFlaresLineIsInItsColour(ClientGameTestContext context) {
        int warning = context.computeOnClient(client -> CrtTuning.current().refusalColor());
        int usual = context.computeOnClient(client -> SonarLook.current().titleColor());
        int outside = colourOf(context, "POD OUTSIDE");
        require(outside == warning, "outside should be amber, %08x, not %08x".formatted(warning, outside));
        aimAt(context, LauncherScene.floor(2, 6));
        int covers = colourOf(context, "COVERS POD");
        require(covers == usual, "covering should read as ready, %08x, not %08x".formatted(usual, covers));
        aimAt(context, LauncherScene.floor(3, 16));
    }

    private static int colourOf(ClientGameTestContext context, String ending) {
        return context.computeOnClient(client ->
                DrawnText.of(graphics -> OperatorHud.extract(graphics, client.getDeltaTracker())).stream()
                        .filter(line -> line.text().endsWith(ending))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no panel line ends " + ending))
                        .color());
    }

    /** Whether the client sees the {@code round} lying at {@code marked}: a flare stands there, a decoy lies there. */
    private static boolean landedAt(Minecraft client, Consumable round, Vec3 marked) {
        LocalPlayer player = ClientSession.player(client);
        if (round == Consumable.THROWN_FLARE) {
            return player.level().getBlockState(BlockPos.containing(marked)).is(RepairRegistry.FLARE_LIGHT);
        }
        return !player.level()
                .getEntitiesOfClass(
                        ThrownKitEntity.class,
                        player.getBoundingBox().inflate(48),
                        kit -> kit.position().distanceTo(marked) < 0.5)
                .isEmpty();
    }

    /** With a stick in the main hand the panel says nothing is loaded, and the off hand's dynamite is not fired. */
    private static void theOffHandFiresNothingPastAFullMainHand(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            player.setItemInHand(
                    InteractionHand.OFF_HAND, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE), CHARGES));
        });
        ClientWait.until(
                context,
                "a stick and the off hand's dynamite on the client",
                client -> ClientSession.player(client).getMainHandItem().is(Items.STICK)
                        && ClientSession.player(client).getOffhandItem().getCount() == CHARGES);
        aimAt(context, LauncherScene.floor(3, 16));
        require(says(context, "NOTHING LOADED"), "the stick is no charge: " + panel(context));
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(SETTLE_TICKS); // tick-wait: a press that fires nothing changes nothing to wait on
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            int left = player.getOffhandItem().getCount();
            require(left == CHARGES, "nothing loaded, nothing fired: " + left + " of " + CHARGES + " are left");
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        });
    }

    /** With the pod held off the ground, the button is grey and its tooltip tells the lone pilot to land first. */
    private static void theButtonSaysWhyItIsGreyInFlight(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        hold(singleplayer, 3);
        ClientWait.until(
                context,
                "the pod off the ground on the client",
                client -> atHeight(client, 3) && !podOf(client).onGround());
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        Box box = context.computeOnClient(client -> {
            var button = ClientChecks.button(ClientSession.screen(client, PodScreen.class), "TAKE LAUNCHER");
            require(!button.active, "the seat button should be grey in flight");
            return Box.of(button);
        });
        ClientCursor.moveTo(context, box.x() + box.width() / 2.0, box.y() + box.height() / 2.0);
        String why = Component.translatable("deepcharter.pod.seat.not_at_rest").getString();
        context.waitTicks(SETTLE_TICKS); // tick-wait: the tooltip shows on the frames after the cursor rests
        context.takeScreenshot("operator-seat-button-in-flight");
        List<String> drawn = context.computeOnClient(
                client -> DrawnText.atCursor(ClientSession.screen(client, PodScreen.class)).stream()
                        .map(DrawnText.Drawn::text)
                        .toList());
        require(
                String.join(" ", drawn).contains(why),
                "the grey button's tooltip should say '" + why + "', the screen drew " + drawn);
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
        hold(singleplayer, 0);
        ClientWait.until(
                context,
                "the pod at rest on the client",
                client -> atHeight(client, 0) && podOf(client).onGround());
    }

    private static PodEntity podOf(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    /** Whether the client's pod has glided to {@code rows} over the floor, where the server put it. */
    private static boolean atHeight(Minecraft client, int rows) {
        return Math.abs(podOf(client).getY() - LauncherScene.FLOOR_Y - rows) < 0.1;
    }

    /** Holds the pod {@code rows} over the floor, or sets it down on it. */
    private static void hold(TestSingleplayerContext singleplayer, int rows) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setNoGravity(rows > 0);
            pod.setPos(LauncherScene.floor(0, 0).add(0, rows, 0));
        });
    }

    private static void hold(ClientGameTestContext context, TestSingleplayerContext singleplayer, Consumable item) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .setItem(0, new ItemStack(RepairRegistry.item(item))));
        ClientWait.until(
                context,
                item + " in the client's hand",
                client -> ClientSession.player(client).getMainHandItem().is(RepairRegistry.item(item)));
        context.waitTicks(1); // tick-wait: the panel reads the hand once a tick
    }

    /** A lone operator reads the pod's own gauges, and at both sizes nothing of the cockpit lies on the panel. */
    private static void aloneTheyHaveTheGaugesClearOfThePanel(ClientGameTestContext context) {
        try {
            for (int[] window : new int[][] {{854, 480}, {640, 480}}) {
                context.getInput().resizeWindow(window[0], window[1]);
                context.waitTicks(2); // tick-wait: the GUI takes the new window size on the next frame
                context.runOnClient(client -> {
                    require(CockpitHud.showsReadout(client), "a lone operator should see the pod's gauges");
                    int width = client.getWindow().getGuiScaledWidth();
                    int height = client.getWindow().getGuiScaledHeight();
                    HudKeepClear.Rect panel = OperatorHud.Layout.of(client.font, SonarLook.current(), height)
                            .box(client.font);
                    for (HudKeepClear.Rect other : HudKeepClear.rects(client, width, height)) {
                        require(
                                other.what().equals(panel.what()) || !panel.overlaps(other),
                                "the panel " + panel + " lies on the " + other + " at " + width + " x " + height);
                    }
                });
                context.takeScreenshot("operator-alone-gauges-" + window[0]);
            }
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
    }

    /**
     * Under a roof {@code rows} over the floor, or with 0 in a bore of the pod's own size, the landing place still
     * shows in the shipped view: the pod is not in front of it and neither is rock.
     */
    private static void theTargetShowsUnder(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, int rows, String still) {
        singleplayer.getServer().runOnServer(server -> LauncherScene.lowerRoof(server.overworld(), rows));
        hold(context, singleplayer, Consumable.DYNAMITE);
        aimAt(context, LauncherScene.floor(0, 18).add(0, 1.5, 0));
        PodChase.setAutomatic(true);
        try {
            context.waitTicks(4 * SETTLE_TICKS); // tick-wait: the camera takes the seat and the new rock is drawn
            theTargetShowsOverThePod(context, still);
        } finally {
            PodChase.setAutomatic(false);
        }
    }

    /** Fires at the floor down the hall with the use button, and gives where the mark stood. */
    private static Vec3 fires(ClientGameTestContext context) {
        // The last round's reload is the charge's too.
        ClientWait.until(
                context,
                "the reload over",
                client -> OperatorHud.reading(client)
                        .filter(reading -> !reading.reloading())
                        .isPresent());
        aimAt(context, LauncherScene.floor(3, 16));
        require(says(context, CHARGES + " DYNAMITE"), "the panel names the charge and how many: " + panel(context));
        require(says(context, "READY: LANDS AT"), "the panel says it is ready and where: " + panel(context));
        context.takeScreenshot("operator-launcher-ready");
        Vec3 marked = context.computeOnClient(client ->
                OperatorHud.reading(client).orElseThrow().aim().orElseThrow().at());
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.until(
                context,
                "one charge gone and the launcher reloading",
                client -> OperatorHud.reading(client)
                        .filter(reading -> reading.left() == CHARGES - 1 && reading.reloading())
                        .isPresent(),
                client -> OperatorHud.reading(client) + ", aimed at " + client.hitResult);
        ClientWait.until(
                context,
                "the charge landed",
                client -> ClientSession.player(client)
                                .level()
                                .getEntitiesOfClass(
                                        ThrownKitEntity.class,
                                        ClientSession.player(client)
                                                .getBoundingBox()
                                                .inflate(40),
                                        kit -> kit.position().distanceTo(marked) < 1)
                                .size()
                        == 1);
        return marked;
    }

    private static void refusesItsOwnFeet(ClientGameTestContext context) {
        ClientWait.until(
                context,
                "the reload over",
                client -> OperatorHud.reading(client)
                        .filter(reading -> !reading.reloading())
                        .isPresent());
        aimAt(context, LauncherScene.floor(0, 1));
        Optional<ChargeLauncher.Refusal> refusal = context.computeOnClient(client ->
                OperatorHud.reading(client).orElseThrow().aim().orElseThrow().refusal());
        require(
                refusal.equals(Optional.of(ChargeLauncher.Refusal.TOO_CLOSE)),
                "a shot at the pod's own feet is too close, it is " + refusal);
        require(says(context, "TOO CLOSE TO THE POD"), "the panel says why: " + panel(context));
        require(says(context, "Aim farther off"), "the panel says what to do: " + panel(context));
        context.takeScreenshot("operator-launcher-too-close");
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(SETTLE_TICKS); // tick-wait: a refusal changes nothing to wait on
        require(
                context.computeOnClient(client ->
                                OperatorHud.reading(client).orElseThrow().left())
                        == CHARGES - 1,
                "a refused shot keeps the charge");
    }

    /** The shipped camera on, the pod is turned by the server: the operator's view does not turn with it. */
    private static void theViewStaysOnItsMarkWhileThePodTurns(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        aimAt(context, LauncherScene.floor(-3, 18));
        PodChase.setAutomatic(true);
        try {
            context.waitTicks(SETTLE_TICKS); // tick-wait: the camera takes the seat
            theTargetShowsOverThePod(context, "operator-launcher-over-the-pod");
            float before = context.computeOnClient(
                    client -> ClientSession.player(client).getYRot());
            for (int step = 0; step < 10; step++) {
                singleplayer.getServer().runOnServer(server -> {
                    PodEntity pod = TestEntities.vehicle(
                            server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
                    pod.setYRot(pod.getYRot() + TURN / 10);
                });
                context.waitTicks(1); // tick-wait: one step of the turn a tick
            }
            ClientWait.until(
                    context,
                    "the turned pod on the client",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && Math.abs(pod.getYRot() - TURN) < 2f);
            float after = context.computeOnClient(
                    client -> ClientSession.player(client).getYRot());
            require(
                    Math.abs(after - before) < 0.5f,
                    "the view should hold its yaw while the pod turns " + TURN + " degrees, it went from " + before
                            + " to " + after);
        } finally {
            PodChase.setAutomatic(false);
        }
    }

    /** In the shipped chase view the pod is not between the camera and where the charge would land. */
    private static void theTargetShowsOverThePod(ClientGameTestContext context, String still) {
        String hidden = context.computeOnClient(client -> {
            Vec3 camera = client.gameRenderer.mainCamera().position();
            Vec3 at = OperatorHud.reading(client)
                    .orElseThrow()
                    .aim()
                    .orElseThrow()
                    .at();
            PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            return pod.getBoundingBox().clip(camera, at).isPresent()
                    ? "from " + camera + " the pod hides the landing place " + at
                    : pod.level()
                                            .clip(new ClipContext(
                                                    camera, at, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, pod))
                                            .getLocation()
                                            .distanceTo(at)
                                    > 0.5
                            ? "from " + camera + " rock hides the landing place " + at
                            : "";
        });
        require(hidden.isEmpty(), hidden);
        context.takeScreenshot(still);
    }

    /** Opens the pod screen with the inventory key and clicks the button labelled {@code label} with the mouse. */
    private static void pressSeatButton(ClientGameTestContext context, String label) {
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        context.takeScreenshot(
                "operator-seat-button-" + label.toLowerCase(Locale.ROOT).replace(' ', '-'));
        Box box = context.computeOnClient(
                client -> Box.of(ClientChecks.button(ClientSession.screen(client, PodScreen.class), label)));
        ClientCursor.moveTo(context, box.x() + box.width() / 2.0, box.y() + box.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
    }

    private static void awaitSeat(ClientGameTestContext context, PodSeat seat) {
        ClientWait.until(
                context,
                "the client in the seat " + seat,
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodSeat.find(pod, client.player).equals(Optional.of(seat)));
    }

    /** Turns the player's view to {@code target}, as the mouse does. */
    private static void aimAt(ClientGameTestContext context, Vec3 target) {
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            float[] look = LauncherScene.look(player.getEyePosition(), target);
            player.setYRot(look[0]);
            player.setXRot(look[1]);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the look reaches the server with the player's next moves
    }

    private static List<String> panel(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                DrawnText.of(graphics -> OperatorHud.extract(graphics, client.getDeltaTracker())).stream()
                        .map(DrawnText.Drawn::shortText)
                        .toList());
    }

    private static boolean says(ClientGameTestContext context, String words) {
        return panel(context).stream().anyMatch(line -> line.contains(words));
    }
}
