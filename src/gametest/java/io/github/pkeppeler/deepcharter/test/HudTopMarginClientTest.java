package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.theme.SuitLook;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.client.ui.HudTopFile;
import io.github.pkeppeler.deepcharter.client.ui.mixin.OptionsSubScreenAccess;
import io.github.pkeppeler.deepcharter.client.wreck.WreckLocatorHud;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarMark;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.suit.SuitTracks;
import io.github.pkeppeler.deepcharter.test.support.ChatLines;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #2251: with a top margin the size of a MacBook's notch, everything anchored to the top of the HUD
 * and of the scanner's full view starts under it, at GUI scales 2, 3 and 4 on the narrowest GUI and on the default
 * window's, seated and on foot, and nothing comes to overlap. With the margin off, and in a window, nothing moves.
 */
public class HudTopMarginClientTest implements FabricClientGameTest {
    /** A GUI too small for the cockpit, where the plain HUD is drawn. */
    private static final int[] PLAIN_GUI = {300, 200};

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
                expectAFileItCannotReadIsNeverWrittenOver();
                expectOnlyANotchedShapeLooksNotched();
                expectTheHintShowsOnce(context);
                expectTheSettingIsFirstInAccessibilityAndKept(context);
                ScannerHudTest.rideWithGoldAhead(context, singleplayer.getServer(), 1);
                for (int[] size : WINDOWS) {
                    resize(context, size);
                    expectEverythingUnderTheMargin(context, "seated at " + size[0] + "x" + size[1], true);
                    expectTheScannerViewUnderTheMargin(context);
                }
                expectThePlainPodHudUnderTheMargin(context);
                leaveThePod(context, singleplayer);
                for (int[] size : WINDOWS) {
                    resize(context, size);
                    expectEverythingUnderTheMargin(context, "on foot at " + size[0] + "x" + size[1], false);
                }
                expectTheElementsThatNeedStagingUnderTheMargin(context, singleplayer);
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

    /** Takes the pilot out of the pod, and returns once the client has seen it. */
    public static void leaveThePod(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
        ClientWait.until(
                context,
                "the pilot out of the pod",
                client -> client.player != null && client.player.getVehicle() == null);
    }

    /** Focuses the margin's slider on the Accessibility Settings screen that is open, and returns it. Client thread. */
    public static AbstractWidget focusSlider(Minecraft client) {
        OptionsList list = Objects.requireNonNull(
                ((OptionsSubScreenAccess) Objects.requireNonNull(client.gui.screen())).deepcharter$list());
        AbstractWidget slider = Objects.requireNonNull(list.findOption(HudTop.option()), "the slider");
        slider.setFocused(true);
        return slider;
    }

    private static void expectTheSettingIsFirstInAccessibilityAndKept(ClientGameTestContext context) {
        context.runOnClient(client -> {
            HudTop.option().set(NOTCH);
            Path file = client.gameDirectory.toPath().resolve("config").resolve("deepcharter-hud.json");
            try {
                String kept = Files.readString(file);
                require(kept.contains("\"topMargin\":" + NOTCH), "the margin is kept in " + file + ": " + kept);
            } catch (IOException e) {
                throw new AssertionError("the margin was not written to " + file, e);
            }
            client.gui.setScreen(new OptionsScreen(new PauseScreen(true), client.options));
        });
        // The player's own way there: the button on the Options screen.
        context.clickScreenButton("options.accessibility");
        context.waitTicks(2);
        context.runOnClient(client -> {
            OptionsList list = Objects.requireNonNull(
                    ((OptionsSubScreenAccess) Objects.requireNonNull(client.gui.screen())).deepcharter$list());
            AbstractWidget slider = Objects.requireNonNull(list.findOption(HudTop.option()), "the slider");
            require(
                    ((ContainerEventHandler) (Object) list.children().getFirst())
                            .children()
                            .contains(slider),
                    "the slider is the first row, not "
                            + ((ContainerEventHandler) (Object) list.children().getFirst()).children());
        });
        context.runOnClient(client -> {
            HudTop.pretendFullscreen(true);
            focusSlider(client);
        });
        context.waitTicks(2);
        Path shot = context.takeScreenshot("hud-top-margin-settings");
        int[] edge = context.computeOnClient(client -> new int[] {
            (HudTop.margin(client) - 1) * client.getWindow().getGuiScale(),
            HudLook.current().topMarginEdgeColor()
        });
        try {
            int drawn = ImageIO.read(shot.toFile()).getRGB(4, edge[0]);
            require(drawn == edge[1], "the focused slider draws where the margin ends: " + Integer.toHexString(drawn));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> HudTop.pretendFullscreen(null));
        context.runOnClient(client -> {
            List<String> widgets = new ArrayList<>();
            labels(Objects.requireNonNull(client.gui.screen()), widgets);
            require(
                    widgets.contains("HUD top margin: 74 px (full screen only)"),
                    "Accessibility Settings shows the HUD top margin and its value: " + widgets);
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
            return new Hud(rects, hudText(client));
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
            expectAtTheVeryTop(when + " in a window", windowed, seated);
            expectAtTheVeryTop(when + " with the margin off", off, seated);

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
                if (rect.y() < margin && !what.equals(HudTop.STRIP)) {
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

    /** With no margin, each element is where the theme puts it: fixed positions, not another run of the same code. */
    private static void expectAtTheVeryTop(String when, Hud hud, boolean seated) {
        // The shipped theme's places, written out: the altimeter's box starts 3 over its digits' top.
        if (seated) {
            expectY(hud, "cockpit ribbon", 0, when);
            expectY(hud, "cockpit scanner window", 27, when);
            expectY(hud, "altimeter", 0, when);
        } else {
            expectY(hud, "altimeter", 1, when);
        }
        require(!hud.rects().containsKey(HudTop.STRIP), when + " keeps no strip clear");
    }

    private static void expectY(Hud hud, String what, int y, String when) {
        HudKeepClear.Rect rect = hud.rects().get(what);
        require(rect != null && rect.y() == y, when + ": " + what + " is at y " + y + ", it is " + rect);
    }

    private static void expectAFileItCannotReadIsNeverWrittenOver() {
        try {
            Path directory = Files.createTempDirectory("hud-top");
            for (String stored : List.of("{\"version\":2,\"topMargin\":40}", "not json")) {
                Path file = directory.resolve("hud.json");
                Files.writeString(file, stored);
                HudTopFile kept = HudTopFile.in(file);
                require(kept.margin() == 0, "a file this build cannot read is read as off: " + stored);
                require(kept.hinted(), "no hint comes back on every launch for a file that cannot keep it: " + stored);
                kept.save(20, true);
                require(Files.readString(file).equals(stored), "it is not written over: " + Files.readString(file));
                require(kept.margin() == 20 && kept.hinted(), "the choice lives in memory");
                Files.delete(file);
            }
            Path fresh = directory.resolve("fresh.json");
            HudTopFile.in(fresh).save(74, true);
            HudTopFile again = HudTopFile.in(fresh);
            require(again.margin() == 74 && again.hinted(), "what was saved is read back");
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void expectOnlyANotchedShapeLooksNotched() {
        for (int[] notched : new int[][] {{3024, 1964}, {3456, 2234}, {2560, 1664}, {2880, 1864}}) {
            require(HudTop.looksNotched(notched[0], notched[1]), "a notched panel: " + notched[0] + "x" + notched[1]);
        }
        for (int[] plain :
                new int[][] {{2560, 1600}, {2880, 1800}, {1920, 1080}, {3440, 1440}, {1080, 1920}, {1280, 960}}) {
            require(!HudTop.looksNotched(plain[0], plain[1]), "no notch: " + plain[0] + "x" + plain[1]);
        }
    }

    private static void expectTheHintShowsOnce(ClientGameTestContext context) {
        String hint = Component.translatable("message.deepcharter.hud.top_margin_hint")
                .getString();
        context.getInput().resizeWindow(1512, 982);
        context.waitTicks(3);
        context.runOnClient(client -> {
            require(client.font.width(hint) <= 320, "the hint fits one chat line: " + client.font.width(hint));
            require(
                    Objects.requireNonNull(client.player).tickCount < HudTop.HINT_DELAY_TICKS,
                    "the player has only just joined");
            HudTop.pretendFullscreen(true);
            HudTop.option().set(0);
            HudTop.pretendMac(true);
        });
        context.waitTicks(5);
        require(hints(context, hint) == 0, "no hint among the join's own lines");
        ClientWait.until(context, "the hint once the join is past", client -> hints(client, hint) == 1);
        require(
                context.computeOnClient(
                        client -> Objects.requireNonNull(client.player).tickCount >= HudTop.HINT_DELAY_TICKS),
                "the hint waited");
        context.runOnClient(client -> {
            HudTop.pretendFullscreen(true);
            HudTop.option().set(0);
            client.gui.hud.getChat().clearMessages(false);
            HudTop.pretendMac(false);
        });
        context.waitTicks(5);
        require(hints(context, hint) == 0, "no hint on a computer that is not a Mac");
        context.runOnClient(client -> HudTop.pretendMac(true));
        ClientWait.until(
                context,
                "the hint in chat",
                client -> ChatLines.received(client).contains(hint));
        context.waitTicks(20); // tick-wait: long enough for a second hint to arrive if one were sent
        require(hints(context, hint) == 1, "the hint shows once: " + hints(context, hint));
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            HudTop.pretendMac(true);
            HudTop.option().set(NOTCH);
        });
        context.waitTicks(5);
        require(hints(context, hint) == 0, "no hint to a player who has set the margin");
        context.runOnClient(client -> {
            HudTop.option().set(0);
            HudTop.pretendMac(null);
            HudTop.pretendFullscreen(null);
        });
    }

    private static long hints(Minecraft client, String hint) {
        return ChatLines.received(client).stream().filter(hint::equals).count();
    }

    private static long hints(ClientGameTestContext context, String hint) {
        return context.computeOnClient(client -> hints(client, hint));
    }

    /** The elements the plain walk above never has on screen: each put there, and its y read. */
    private static void expectTheElementsThatNeedStagingUnderTheMargin(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        resize(context, new int[] {854, 480, 2});
        context.runOnClient(client -> {
            HudTop.option().set(NOTCH);
            HudTop.pretendFullscreen(true);
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
        });
        String name = singleplayer
                .getServer()
                .computeOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().getScoreboardName());
        for (String command : List.of(
                "bossbar add deepcharter:test \"Test Boss\"",
                "bossbar set deepcharter:test players " + name,
                "scoreboard objectives add toplist dummy",
                "scoreboard objectives setdisplay list toplist")) {
            singleplayer.getServer().runCommand(command);
        }
        context.getInput().holdKey(options -> options.keyPlayerList);
        ClientWait.until(
                context,
                "the boss bar and the player list on screen",
                client -> draws(client, "Test Boss") && draws(client, name));
        context.runOnClient(client -> {
            int margin = HudTop.margin(client);
            for (DrawnText.Drawn text : hudText(client)) {
                if (text.text().equals("Test Boss") || text.text().equals(name)) {
                    require(text.box().y() >= margin, "vanilla's top element is under the margin: " + text);
                }
            }
        });
        context.getInput().releaseKey(options -> options.keyPlayerList);
        singleplayer.getServer().runCommand("bossbar remove deepcharter:test");

        // A radio line wants to sit near the top: on foot nothing but the margin holds it down.
        try (var _ = QuietTransmissions.shown()) {
            context.runOnClient(client -> TransmissionOverlay.radio(RadioLine.values()[0]));
            ClientWait.until(context, "the radio line on screen", client -> TransmissionOverlay.active());
            context.runOnClient(client -> {
                int margin = HudTop.margin(client);
                HudKeepClear.Rect panel =
                        TransmissionHud.panel(client, 427, 240).orElseThrow();
                require(
                        panel.y() >= margin + TransmissionLook.current().screenMargin(),
                        "the radio line keeps its screen margin under the top margin: " + panel);
                TransmissionOverlay.reset();
            });
        }
        context.runOnClient(client -> {
            int margin = HudTop.margin(client);

            SuitGaugeHud.Gauge gauge = SuitGaugeHud.gauge(
                            new SuitState(100f, true, SuitState.Mode.EXPOSED, 5f, 0), SuitTracks.STOCK)
                    .orElseThrow();
            require(
                    SuitGaugeHud.box(client.font, gauge).y()
                            == margin + SuitLook.current().topMargin(),
                    "the suit gauge is its own margin under the top margin");
        });

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(player.position());
            pod.setNoGravity(true);
            player.level().addFreshEntity(pod);
            ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 1);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the locator's pod");
            }
        });
        ClientWait.until(
                context,
                "the locator's panel",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity
                        && WreckLocatorHud.box(client, PLAIN_GUI[0], PLAIN_GUI[1])
                                .isPresent(),
                client -> "the panel reads " + WreckLocatorHud.lines(client));
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            // A mark high over the pod, which the view holds at its top edge.
            SonarMark mark = new SonarMark(
                    SonarKind.ORE,
                    pod.blockPosition().offset(0, 60, 3),
                    pod.level().getGameTime());
            pod.setAttached(PodSonar.STATE, Versioned.of(new PodSonar.State(0L, 0L, List.of(), List.of(mark), 0L)));
        });
        ClientWait.until(
                context,
                "the sonar mark's label",
                client -> hudText(client).stream().anyMatch(text -> text.text().startsWith("ORE")),
                client -> "the HUD draws "
                        + hudText(client).stream().map(DrawnText.Drawn::text).toList() + ", marks "
                        + PodSonar.reading(
                                TestEntities.vehicle(Objects.requireNonNull(client.player), PodEntity.class)));
        context.runOnClient(client -> {
            int margin = HudTop.margin(client);
            HudKeepClear.Rect locator =
                    WreckLocatorHud.box(client, PLAIN_GUI[0], PLAIN_GUI[1]).orElseThrow();
            require(
                    locator.y() == margin + ScannerLook.current().margin(),
                    "the locator without a scanner is under the top margin: " + locator);
            for (DrawnText.Drawn text : hudText(client)) {
                require(text.box().y() >= margin, "a sonar mark's label is under the margin: " + text);
            }
        });

        ClientPacks.enable(context, TestPacks.COCKPIT_CAMERA);
        try {
            ClientWait.until(
                    context,
                    "the camera's badge",
                    client -> Hud.now(client).rects().containsKey("camera badge"));
            context.runOnClient(client -> {
                int margin = HudTop.margin(client);
                int on = badgeTop(client);
                HudTop.pretendFullscreen(false);
                int off = badgeTop(client);
                HudTop.pretendFullscreen(true);
                require(on == off + margin, "the camera badge moves down by the margin: " + off + " to " + on);
            });
        } finally {
            ClientPacks.disable(context, TestPacks.COCKPIT_CAMERA);
        }
    }

    private static int badgeTop(Minecraft client) {
        return Objects.requireNonNull(Hud.now(client).rects().get("camera badge"))
                .y();
    }

    private static boolean draws(Minecraft client, String line) {
        return hudText(client).stream().anyMatch(text -> text.text().equals(line));
    }

    private static List<DrawnText.Drawn> hudText(Minecraft client) {
        return DrawnText.of(graphics -> {
            client.gui.hud.extractRenderState(graphics, client.getDeltaTracker());
            // The elements added after the last vanilla one are drawn with the deferred subtitles.
            client.gui.hud.extractDeferredSubtitles();
        });
    }

    /** With a pack that turns the cockpit off, a seated pilot has the plain readout and scanner panel. */
    private static void expectThePlainPodHudUnderTheMargin(ClientGameTestContext context) {
        ClientPacks.enable(context, TestPacks.COCKPIT_OFF);
        try {
            context.runOnClient(client -> {
                client.gui.toastManager().clear();
                TransmissionOverlay.reset();
                HudTop.option().set(NOTCH);
                HudTop.pretendFullscreen(true);
                int margin = HudTop.margin(client);
                Hud on = Hud.now(client);
                expectY(on, "pod readout", margin + HudLook.current().podStatusMargin(), "the plain HUD");
                expectY(on, "scanner panel", margin + ScannerLook.current().margin(), "the plain HUD");
                for (DrawnText.Drawn text : on.text()) {
                    require(text.box().y() >= margin, "the plain HUD draws under the margin: " + text);
                }
                HudTop.pretendFullscreen(false);
            });
        } finally {
            ClientPacks.disable(context, TestPacks.COCKPIT_OFF);
        }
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
