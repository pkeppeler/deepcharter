package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #2251: with a top margin the size of a MacBook's notch, everything anchored to the top of the HUD
 * and of the scanner's full view starts under it, at GUI scales 2, 3 and 4 on the narrowest GUI and on the default
 * window's, seated and on foot, and nothing comes to overlap. With the margin off, and in a window, nothing moves.
 */
public class HudTopMarginClientTest implements FabricClientGameTest {
    /** A 14 or 16 inch MacBook's notch, in screen pixels. */
    private static final int NOTCH = 74;

    /** Window sizes in screen pixels with their GUI scale: the narrowest GUI at each, and the default window. */
    private static final int[][] WINDOWS = {{640, 480, 2}, {960, 720, 3}, {1280, 960, 4}, {854, 480, 2}};

    /** The HUD parts anchored to the top, which move down by exactly the margin where they are drawn. */
    private static final Set<String> ANCHORED = Set.of(
            "cockpit ribbon",
            "cockpit scanner window",
            "cockpit scanner bezel",
            "altimeter",
            "pod readout",
            "scanner panel");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        int[] window = context.computeOnClient(client -> new int[] {
            client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight()
        });
        int guiScale =
                context.computeOnClient(client -> client.options.guiScale().get());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the world settles before the pod is built
            EvidencePins.lightFlickerOff = true;
            EvidencePins.handsHidden = true;
            try {
                expectTheSettingIsInVideoSettingsAndKept(context);
                ScannerHudTest.rideWithGoldAhead(context, singleplayer.getServer(), 1);
                for (int[] size : WINDOWS) {
                    resize(context, size);
                    expectEverythingUnderTheMargin(context, "seated at " + size[0] + "x" + size[1], true);
                    expectTheScannerViewUnderTheMargin(context);
                }
                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    player.stopRiding();
                });
                ClientWait.until(
                        context,
                        "the pilot out of the pod",
                        client -> client.player != null && client.player.getVehicle() == null);
                for (int[] size : WINDOWS) {
                    resize(context, size);
                    expectEverythingUnderTheMargin(context, "on foot at " + size[0] + "x" + size[1], false);
                }
            } finally {
                EvidencePins.reset();
                HudTop.pretendFullscreen(null);
                context.getInput().resizeWindow(window[0], window[1]);
                context.runOnClient(client -> {
                    HudTop.option().set(0);
                    client.options.guiScale().set(guiScale);
                    client.gui.setScreen(null);
                });
            }
        }
    }

    private static void resize(ClientGameTestContext context, int[] size) {
        context.getInput().resizeWindow(size[0], size[1]);
        context.runOnClient(client -> client.options.guiScale().set(size[2]));
        context.waitTicks(3);
        ClientWait.until(
                context,
                "the GUI at scale " + size[2],
                client -> client.getWindow().getGuiScale() == size[2]);
    }

    private static void expectTheSettingIsInVideoSettingsAndKept(ClientGameTestContext context) {
        context.runOnClient(client -> {
            HudTop.option().set(NOTCH);
            Path file = client.gameDirectory.toPath().resolve("config").resolve("deepcharter-hud.json");
            try {
                String kept = Files.readString(file);
                require(kept.contains("\"topMargin\":" + NOTCH), "the margin is kept in " + file + ": " + kept);
            } catch (IOException e) {
                throw new AssertionError("the margin was not written to " + file, e);
            }
            client.gui.setScreen(new VideoSettingsScreen(new PauseScreen(true), client, client.options));
        });
        context.waitTicks(2);
        context.takeScreenshot("hud-top-margin-video-settings");
        context.runOnClient(client -> {
            List<String> widgets = new ArrayList<>();
            labels(Objects.requireNonNull(client.gui.screen()), widgets);
            require(
                    widgets.contains("HUD top margin: 74 px"),
                    "Video Settings shows the HUD top margin and its value: " + widgets);
            client.gui.setScreen(null);
        });
    }

    /** The message of every widget under {@code parent}, a list's rows included. */
    private static void labels(ContainerEventHandler parent, List<String> into) {
        for (GuiEventListener child : parent.children()) {
            if (child instanceof AbstractWidget widget) {
                into.add(widget.getMessage().getString());
            }
            if (child instanceof ContainerEventHandler container) {
                labels(container, into);
            }
        }
    }

    /** What the HUD draws now: its keep-clear rects by name, and its text. */
    private record Hud(Map<String, HudKeepClear.Rect> rects, List<DrawnText.Drawn> text) {
        static Hud now(Minecraft client) {
            Map<String, HudKeepClear.Rect> rects = new LinkedHashMap<>();
            HudKeepClear.rects(
                            client,
                            client.getWindow().getGuiScaledWidth(),
                            client.getWindow().getGuiScaledHeight())
                    .forEach(rect -> rects.put(rect.what(), rect));
            return new Hud(
                    rects,
                    DrawnText.of(graphics -> client.gui.hud.extractRenderState(graphics, client.getDeltaTracker())));
        }
    }

    private static void expectEverythingUnderTheMargin(ClientGameTestContext context, String when, boolean seated) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            require(CockpitHud.seated(client).isPresent() == seated, when + " on a " + width + "x" + height + " GUI");

            HudTop.pretendFullscreen(true);
            HudTop.option().set(0);
            require(HudTop.margin(client) == 0, "the margin off is 0");
            Hud off = Hud.now(client);
            HudTop.option().set(NOTCH);
            HudTop.pretendFullscreen(false);
            require(HudTop.margin(client) == 0, "a window has no margin");
            Hud windowed = Hud.now(client);
            require(
                    windowed.rects().equals(off.rects()),
                    when + ": in a window nothing moves, but " + windowed.rects() + " is not " + off.rects());

            HudTop.pretendFullscreen(true);
            int margin = HudTop.margin(client);
            require(
                    margin == Math.ceilDiv(NOTCH, client.getWindow().getGuiScale()),
                    "the margin in GUI pixels covers the notch: " + margin);
            Hud on = Hud.now(client);
            require(on.rects().containsKey("altimeter"), when + ": the altimeter is up: " + on.rects());
            require(!on.text().isEmpty(), when + ": the HUD draws text");

            List<String> problems = new ArrayList<>();
            on.rects().forEach((what, rect) -> {
                if (rect.y() < margin && !what.equals("top margin")) {
                    problems.add(what + " starts in the margin of " + margin + ": " + rect);
                }
                HudKeepClear.Rect before = off.rects().get(what);
                if (before != null && ANCHORED.contains(what) && rect.y() != before.y() + margin) {
                    problems.add(what + " moved from " + before.y() + " to " + rect.y() + ", not by " + margin);
                }
            });
            on.text().forEach(text -> {
                if (text.box().y() < margin) {
                    problems.add("the text '" + text.shortText() + "' is in the margin: " + text.box());
                }
            });
            on.rects()
                    .forEach((first, a) -> on.rects().forEach((second, b) -> {
                        HudKeepClear.Rect beforeA = off.rects().get(first);
                        HudKeepClear.Rect beforeB = off.rects().get(second);
                        if (first.compareTo(second) < 0
                                && a.overlaps(b)
                                && !(beforeA != null && beforeB != null && beforeA.overlaps(beforeB))) {
                            problems.add(first + " " + a + " comes to overlap " + second + " " + b);
                        }
                    }));
            StepToast.place(width, height, 160, 32, List.copyOf(on.rects().values()))
                    .ifPresent(placed -> {
                        if (placed.slip().y() < margin) {
                            problems.add("a step popup is placed in the margin: " + placed.slip());
                        }
                    });
            require(problems.isEmpty(), when + ": " + problems);
        });
        context.runOnClient(client -> HudTop.pretendFullscreen(true));
        context.waitTicks(2);
        context.takeScreenshot("hud-top-margin-" + (seated ? "cockpit" : "foot"));
        context.runOnClient(client -> HudTop.pretendFullscreen(false));
    }

    private static void expectTheScannerViewUnderTheMargin(ClientGameTestContext context) {
        context.runOnClient(client -> {
            HudTop.option().set(NOTCH);
            HudTop.pretendFullscreen(true);
        });
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the full view open", client -> client.gui.screen() instanceof ScannerViewScreen);
        context.waitTicks(2);
        context.runOnClient(client -> {
            int margin = HudTop.margin(client);
            List<DrawnText.Drawn> text = DrawnText.of(Objects.requireNonNull(client.gui.screen()));
            require(!text.isEmpty(), "the view writes its heading");
            require(
                    text.stream().allMatch(line -> line.box().y() >= margin),
                    "the view writes under the margin of " + margin + ": " + text);
            client.gui.setScreen(null);
            HudTop.pretendFullscreen(false);
        });
    }
}
