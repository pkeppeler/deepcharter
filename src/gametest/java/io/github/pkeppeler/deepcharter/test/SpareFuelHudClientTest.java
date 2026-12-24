package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

/**
 * Client GameTest for the readout's refuel line (#2254): shown while the tank is low or the pod stranded and the rider
 * carries pod fuel or a filled can (#2275), or the pod is stranded with neither aboard, and it fits the narrowest GUI.
 * It also holds what the issue line rests on: the pod screen releases the rotor key, so a pod in flight stops flying
 * when it opens.
 */
public class SpareFuelHudClientTest implements FabricClientGameTest {
    private static final String LOW = "hud.deepcharter.pod.low_fuel_carried";
    private static final String STRANDED = "hud.deepcharter.pod.no_fuel_carried";
    private static final String LOW_CAN = "hud.deepcharter.pod.low_fuel_can";
    private static final String STRANDED_CAN = "hud.deepcharter.pod.no_fuel_can";
    private static final String STRANDED_BRING = "hud.deepcharter.pod.no_fuel_bring";
    private static final int NARROW_WIDTH = 320;
    private static final int NARROW_HEIGHT = 240;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
                pod.setPos(player.position());
                player.level().addFreshEntity(pod);
                if (!player.startRiding(pod, true, false)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);

            server(singleplayer, player -> player.getInventory().add(new ItemStack(FuelRegistry.BIOFUEL, 4)));
            expectLines(context, "a full tank says nothing", List.of());
            tank(singleplayer, 10f);
            expectLines(context, "a low tank with fuel in the pack", List.of(LOW));
            context.takeScreenshot("refuel-line-low");
            List<String> problems = new ArrayList<>(context.computeOnClient(SpareFuelHudClientTest::fitProblems));
            // The widest name a player is likely to rebind the inventory to.
            context.runOnClient(client -> bindInventory(client, InputConstants.KEY_RSHIFT));
            problems.addAll(context.computeOnClient(SpareFuelHudClientTest::fitProblems));
            context.takeScreenshot("refuel-line-low-right-shift");
            context.runOnClient(client -> bindInventory(client, InputConstants.KEY_E));
            server(singleplayer, player -> player.getInventory().clearContent());
            expectLines(context, "no fuel in the pack, no line", List.of());
            // The fuel can (#2275): poured from outside, so the line says to get out.
            server(singleplayer, player -> player.getInventory().add(FuelCan.full()));
            expectLines(context, "a low tank with a full can in the pack", List.of(LOW_CAN));
            problems.addAll(context.computeOnClient(SpareFuelHudClientTest::fitProblems));
            tank(singleplayer, 0f);
            expectLines(context, "a stranded pod with a full can in the pack", List.of(STRANDED_CAN));
            // Solid fuel goes in from the seat, so it comes first: the same rule as the objective line's.
            server(singleplayer, player -> player.getInventory().add(new ItemStack(FuelRegistry.BIOFUEL, 4)));
            expectLines(context, "a stranded pod with a full can and biofuel", List.of(STRANDED));
            problems.addAll(context.computeOnClient(SpareFuelHudClientTest::fitProblems));
            server(singleplayer, player -> player.getInventory().clearContent());
            expectLines(context, "a stranded pod with nothing in the pack", List.of(STRANDED_BRING));
            context.takeScreenshot("refuel-line-bring");
            problems.addAll(context.computeOnClient(SpareFuelHudClientTest::fitProblems));
            server(singleplayer, player -> player.getInventory().add(new ItemStack(FuelRegistry.BIOFUEL, 4)));
            tank(singleplayer, 0f);
            expectLines(context, "a stranded pod with fuel in the pack", List.of(STRANDED));
            context.takeScreenshot("refuel-line-stranded");
            problems.addAll(context.computeOnClient(SpareFuelHudClientTest::fitProblems));
            // Refuelled as a player does it, through the fuel slot, which also wakes a stranded pod.
            server(
                    singleplayer,
                    player -> PodFuelSlot.container(TestEntities.vehicle(player, PodEntity.class))
                            .setItem(0, new ItemStack(FuelRegistry.BIOFUEL, 1)));
            expectLines(context, "refuelled, the line goes", List.of());
            tank(singleplayer, 100f);

            context.getInput().holdKey(options -> options.keyJump);
            ClientWait.until(context, "the pod flying", client -> pod(client).flying());
            context.getInput().pressKey(options -> options.keyInventory);
            ClientWait.until(
                    context, "the pod screen", client -> client.gui.screen() instanceof AbstractContainerScreen<?>);
            ClientWait.until(
                    context,
                    "the rotor stopped under the open screen",
                    client -> !pod(client).flying());
            context.getInput().releaseKey(options -> options.keyJump);
            if (!problems.isEmpty()) {
                throw new AssertionError("The refuel line: " + problems);
            }
        }
    }

    private static void bindInventory(Minecraft client, int key) {
        client.options.keyInventory.setKey(InputConstants.Type.KEYBOARD.getOrCreate(key));
        KeyMapping.resetMapping();
    }

    private static PodEntity pod(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    private static void server(TestSingleplayerContext singleplayer, Consumer<ServerPlayer> action) {
        singleplayer
                .getServer()
                .runOnServer(server ->
                        action.accept(server.getPlayerList().getPlayers().getFirst()));
    }

    private static void tank(TestSingleplayerContext singleplayer, float fuel) {
        server(
                singleplayer,
                player -> TestEntities.vehicle(player, PodEntity.class).setFuel(fuel));
    }

    private static void expectLines(ClientGameTestContext context, String what, List<String> keys) {
        ClientWait.until(context, what, client -> refuelKeys(client).equals(keys));
    }

    private static List<String> refuelKeys(Minecraft client) {
        return PodStatusHud.readout(ClientSession.player(client), pod(client)).stream()
                .map(line -> CueLines.keyOf(line.text()))
                .filter(List.of(LOW, STRANDED, LOW_CAN, STRANDED_CAN, STRANDED_BRING)::contains)
                .toList();
    }

    /** The cockpit's plate, with the line on it, stays on the narrowest GUI. */
    private static List<String> fitProblems(Minecraft client) {
        HudKeepClear.Rect plate = CockpitHud.plate(client, NARROW_WIDTH, NARROW_HEIGHT)
                .orElseThrow(() -> new AssertionError("no readout plate on the narrowest GUI"));
        return plate.x() >= 0 && plate.right() <= NARROW_WIDTH && plate.bottom() <= NARROW_HEIGHT
                ? List.of()
                : List.of("the plate " + plate + " leaves the GUI " + NARROW_WIDTH + " x " + NARROW_HEIGHT);
    }
}
