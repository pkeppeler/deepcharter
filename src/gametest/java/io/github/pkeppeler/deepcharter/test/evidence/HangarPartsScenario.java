package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.terminal.RepairScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.HangarParts;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.RepairMenu;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-hangar-parts" for #1944 and #1941: the hangar console's Mole row with no Mole and no parts
 * held, then with a rotor hub in the pack, a part's tip, its recipe on the recipe console and the way back; the
 * founding Mole's repair screen with the same part held, also at the smallest GUI; and a rescue tug sinking back into
 * the hangar bay, with the action bar's line the tick it comes in, then docked. The first stills of each part use
 * only what main has, so the scenario's first version recorded the before stills on main.
 */
public class HangarPartsScenario extends EvidenceScenario {
    /** Blocks over the bay's floor the tug hovers at before it sinks: out of the bay, so it counts as launched. */
    private static final int OVER_THE_BAY = 6;
    /** Ticks the scenario waits for the tug to come into the bay and say so; on main it docks with no line first. */
    private static final int SINK_TICKS = 200;

    private static final int SMALLEST_WIDTH = 320;
    private static final int SMALLEST_HEIGHT = 240;
    /** Far off the window, so nothing is pointed at. */
    private static final double OFF_SCREEN = -10_000;

    private static final String OVER_BAY = "deepcharter.hangar.tug_over_bay";

    @Override
    protected String name() {
        return "m2-hangar-parts";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TerminalView none = new TerminalView(
                    BlockPos.ZERO,
                    HangarTerminal.TYPE.id(),
                    Optional.<TerminalFeature>of(
                            new HangarView(HangarView.MoleState.NONE, 0, 0, HangarView.PaintOffer.NO_POD)),
                    List.of(),
                    PodChoice.NONE);
            showConsole(context, none);
            screenshot(context, "console-mole-row-no-parts");

            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .add(new ItemStack(HangarParts.ROTOR_HUB)));
            ClientWait.until(
                    context,
                    "the rotor hub in the client's pack",
                    client -> ClientSession.player(client).getInventory().countItem(HangarParts.ROTOR_HUB) > 0);
            showConsole(context, none);
            screenshot(context, "console-mole-row-rotor-hub-held");
            // The pointer on a part's name: its tip says what the player has of it and what a click does.
            pointAt(context, "[ ] TREAD ASSEMBLY");
            context.waitTicks(2); // tick-wait: the tip draws on the next frames
            screenshot(context, "console-link-tip");
            // A click shows its recipe on the recipe console; Escape comes back to the console.
            context.clickScreenButton("[ ] TREAD ASSEMBLY");
            ClientWait.until(
                    context, "the recipe console", client -> client.gui.screen() instanceof RecipeConsoleScreen);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.waitTicks(5); // tick-wait: the console draws its recipe
            screenshot(context, "recipe-console-over-the-console");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ClientWait.until(context, "the console back", client -> client.gui.screen() instanceof HangarScreen);
            context.waitTicks(2); // tick-wait: the console draws again
            screenshot(context, "back-at-the-console");

            context.setScreen(() -> {
                LocalPlayer player = ClientSession.player(Minecraft.getInstance());
                return new RepairScreen(
                        new RepairMenu(
                                1,
                                player.getInventory(),
                                new RepairMenu.Opening(BlockPos.ZERO, HangarTerminal.TYPE.id(), true)),
                        player.getInventory(),
                        Component.translatable(HangarTerminal.TYPE.block().getDescriptionId()));
            });
            RepairScreen repair = context.computeOnClient(client -> ClientSession.screen(client, RepairScreen.class));
            ClientWait.until(
                    context,
                    "the repair screen typed",
                    client -> repair.typewriter().done());
            context.waitTicks(5); // tick-wait: the part names follow the pack on the screen's tick
            screenshot(context, "founding-repair-parts");
            context.runOnClient(client -> repair.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            context.waitTicks(2); // tick-wait: the screen draws at the smallest GUI
            screenshot(context, "founding-repair-parts-at-320");
            context.setScreen(() -> null);

            tugComesHome(context, singleplayer);
        }
    }

    /** Puts the pointer on the middle of the button labelled {@code label} on the open screen. */
    private static void pointAt(ClientGameTestContext context, String label) {
        double[] at = context.computeOnClient(client -> {
            Screen screen = Objects.requireNonNull(client.gui.screen(), "a screen is open");
            Button button = ClientChecks.buttons(screen).stream()
                    .filter(each -> each.getMessage().getString().equals(label))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no button reads " + label));
            double scale = client.getWindow().getGuiScale();
            return new double[] {
                (button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale
            };
        });
        context.getInput().setCursorPos(at[0], at[1]);
    }

    private static void showConsole(ClientGameTestContext context, TerminalView view) {
        context.setScreen(() -> new HangarScreen(view));
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        ClientWait.until(
                context,
                "the hangar console typed",
                client -> screen.typewriter().done());
    }

    /** A launched tug sinks into the bay with its pilot; the still is taken as it comes in, before it can dock. */
    private void tugComesHome(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Vec3 over = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(Colony.anchor(server, ColonyAnchor.HANGAR)
                                .orElseThrow(() -> new AssertionError("the colony has no hangar")))
                        .add(0, OVER_THE_BAY, 0));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.teleportTo(server.overworld(), over.x, over.y, over.z, Set.of(), 0f, 30f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        int tugId = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
            tug.setPos(over);
            tug.setNoGravity(true);
            tug.setFuel(100f);
            level.addFreshEntity(tug);
            if (!player.startRiding(tug, true, false)) {
                throw new AssertionError("the player could not board the tug");
            }
            return tug.getId();
        });
        ClientWait.until(
                context,
                "the pilot in the tug",
                client -> ClientSession.player(client).getVehicle() != null);
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        context.waitTicks(20); // tick-wait: the hangar marks the hovering tug launched as it ticks out of the bay
        singleplayer.getServer().runOnServer(server -> {
            PodEntity tug = TestEntities.require(server.overworld(), tugId, PodEntity.class);
            tug.setNoGravity(false);
        });
        double floor = over.y - OVER_THE_BAY;
        for (int i = 0; i < SINK_TICKS; i++) {
            tickFrames(context, 1);
            // Main says nothing as the tug comes in: there the still is taken as it reaches the floor instead.
            boolean in = context.computeOnClient(client -> {
                LocalPlayer player = ClientSession.player(client);
                Component bar = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
                return (bar != null
                                && bar.getContents() instanceof TranslatableContents line
                                && line.getKey().equals(OVER_BAY))
                        || player.getVehicle() == null
                        || player.getVehicle().getY() - floor <= 0.5;
            });
            if (in) {
                break;
            }
        }
        screenshot(context, "tug-over-the-bay");
        // On to the dock: the tug is used up two seconds after the line, and the bar says so.
        for (int i = 0; i < SINK_TICKS; i++) {
            tickFrames(context, 1);
            boolean docked = context.computeOnClient(
                    client -> ClientSession.player(client).getVehicle() == null);
            if (docked) {
                break;
            }
        }
        tickFrames(context, 2);
        screenshot(context, "tug-docked");
        tickFrames(context, 20);
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
    }
}
