package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.handbook.VanillaToasts;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.handbook.SpecSheets;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeStat;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/**
 * #2557: the pod's readout and the line above the item bar never cover each other, on the two smallest GUIs, in the
 * cockpit and with the plain readout. The readout is as long as a real dive makes it: a Badger under water with limpets
 * on, a low tank, more ore than it can lift and ore loose in the pack. The line is the widest the mod sends to
 * the bar. Both are read from what the HUD draws.
 */
public class ActionBarClearOfReadoutClientTest implements FabricClientGameTest {
    /** The window that gives each GUI at GUI scale 2: the smallest, and the default window. */
    private static final int[][] WINDOWS = {{640, 480}, {854, 480}};

    private static final String HUD = "hud.deepcharter.pod.";
    /** Each first stands before its second. */
    private static final String[][] RANKED = {
        {"burning", "drowning"},
        {"burning", "lining_weeps"},
        {"lining_weeps", "drowning"},
        {"lining_cracks", "limpets_press"},
        {"undertow_crushes", "undertow_dry"},
        {"undertow_dry", "undertow_coils"},
        {"undertow_coils", "drowning"},
        {"hard_landing", "undertow_gathers"},
        {"undertow_pulls", "void_below"},
        {"drowning", "limpets_fix_hot"},
        {"limpets_fix_hot", "air_left"},
        {"limpets_fix_hand", "limpets_crack"},
        {"air_left", "leak_depth"},
        {"air_left", "glaze_holding"},
        {"air_left", "coolant_priming"},
        {"hard_landing", "void_below"},
        {"crust_ahead", "limpets_hold"},
        {"limpets_hold", "seepage"},
        {"soot_limp", "coolant_low"},
        {"overloaded", "loose"},
    };

    private static final String COCKPIT_OFF = "cockpit_off";
    /** Where vanilla draws the line's text, up from the bottom of the GUI. */
    private static final int VANILLA_TEXT_ABOVE = 72;

    private static final int SMALLEST_WIDTH = 320;
    /** The least room between a row of the line and the readout's panel. */
    private static final int PANEL_ROOM = 4;
    /** What the moved line's box reaches past its text. */
    private static final int BACKDROP = 2;
    /** The loose ore in the pilot's pack. */
    private static final int PACK_ORE = 16;
    /** Ticks left of vanilla's line at which it is half faded. */
    private static final int FADING_TICKS = 10;
    /** Past the edge of a popup as it slides out, and well into chat's text, which starts 4 in. */
    private static final int CHAT_TEXT_LEFT = 9;

    private static final int SHOTS = 3;
    /** More lines than any page of chat holds. */
    private static final int FULL_CHAT = 40;
    /** The crosshair's sprite, from its middle. */
    private static final int CROSSHAIR = 8;
    /** The limpets' line that says what to do, the air left, the leak and the tank: never dropped here. */
    private static final List<String> MUST_SHOW = List.of(
            "hud.deepcharter.pod.limpets_fix_hot",
            "hud.deepcharter.pod.soot_limp",
            "hud.deepcharter.pod.loose",
            "hud.deepcharter.pod.air_left",
            "hud.deepcharter.pod.low_fuel_carried",
            "hud.deepcharter.pod.leak_depth");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(server -> {
                LimpetScene.build(LimpetScene.level(server));
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.teleportTo(
                        LimpetScene.level(server),
                        LimpetScene.X + 5.5,
                        LimpetScene.FLOOR_Y,
                        LimpetScene.Z + 4.5,
                        Set.of(),
                        0f,
                        0f,
                        true);
            });
            ClientWait.lightSettled(
                    context,
                    singleplayer.getServer(),
                    LimpetScene.LAYER,
                    LimpetScene.X,
                    LimpetScene.Z,
                    LimpetScene.HALF);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = LimpetScene.pod(
                        LimpetScene.level(server),
                        PodRegistry.BADGER,
                        // The parts that each add a line, so the readout is as long as parts can make it.
                        Map.of(
                                ComponentTrack.HULL,
                                1,
                                ComponentTrack.RADIATOR,
                                1,
                                ComponentTrack.SPOIL_HOPPER,
                                1,
                                ComponentTrack.LINER,
                                1,
                                ComponentTrack.COOLANT,
                                1,
                                // The scanner's bezel takes the room beside the line's way up.
                                ComponentTrack.SCANNER,
                                1),
                        player);
                pod.setHull(pod.maxHull());
                pod.setFuel(5f);
                pod.setAttached(EngineSoot.STATE, Versioned.of(new EngineSoot.State(40f, 0f, 0f, Optional.empty())));
                for (int i = 0; i < PodStats.of(pod).cargoSlots(); i++) {
                    pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
                }
                player.getInventory().add(new ItemStack(Items.COAL, 8));
                player.getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), PACK_ORE));
                PodLimpets.settle(pod, HullSpot.LEFT);
                PodLimpets.settle(pod, HullSpot.RIGHT);
            });
            ClientWait.until(
                    context,
                    "the worst readout",
                    client -> keys(client).containsAll(MUST_SHOW),
                    client -> "readout " + keys(client));
            ClientWait.until(context, "the scanner's map beside the plate", client -> ScannerHud.hasMap());
            List<String> problems =
                    new ArrayList<>(context.computeOnClient(ActionBarClearOfReadoutClientTest::coolantNounProblems));
            try {
                problems.addAll(context.computeOnClient(ActionBarClearOfReadoutClientTest::urgencyProblems));
                problems.addAll(atEachSize(context, "cockpit"));
                mend(singleplayer);
                problems.addAll(holdsItsPlace(context, singleplayer));
                mend(singleplayer);
                try (var _ = QuietTransmissions.shown()) {
                    problems.addAll(crowded(context));
                }
                mend(singleplayer);
                ClientPacks.enable(context, COCKPIT_OFF);
                try {
                    problems.addAll(atEachSize(context, "plain"));
                    mend(singleplayer);
                } finally {
                    ClientPacks.disable(context, COCKPIT_OFF);
                }
                problems.addAll(operatorsSeat(context, singleplayer));
                singleplayer
                        .getServer()
                        .runOnServer(server ->
                                server.getPlayerList().getPlayers().getFirst().stopRiding());
                ClientWait.until(
                        context,
                        "the pilot on foot",
                        client -> ClientSession.player(client).getVehicle() == null);
                problems.addAll(context.computeOnClient(ActionBarClearOfReadoutClientTest::onFootProblems));
                problems.addAll(onFootUnderChat(context, singleplayer));
            } finally {
                context.getInput().resizeWindow(854, 480);
            }
            require(
                    problems.isEmpty(),
                    "the readout and the line above the item bar: " + String.join("\n  ", problems));
        }
    }

    /**
     * A line that is up stays where it was put while the plate under it changes: a warning goes and comes back, and the
     * plate's rows and width change with the ore in the pack.
     */
    private static List<String> holdsItsPlace(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        resize(context, 640, 480);
        sendWidest(context);
        List<String> problems = new ArrayList<>();
        HudKeepClear.Rect first = context.computeOnClient(ActionBarClearOfReadoutClientTest::lineBox);
        for (int ore : new int[] {0, PACK_ORE}) {
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory().clearContent();
                player.getInventory().add(new ItemStack(Items.COAL, 8));
                if (ore > 0) {
                    player.getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), ore));
                }
            });
            ClientWait.until(
                    context,
                    "the loose ore's warning " + (ore > 0 ? "back" : "gone"),
                    client -> keys(client).contains("hud.deepcharter.pod.loose") == (ore > 0));
            // The same line sent again, as a repeated cue is, keeps it up without choosing anew.
            sendWidest(context);
            HudKeepClear.Rect now = context.computeOnClient(ActionBarClearOfReadoutClientTest::lineBox);
            if (!now.equals(first)) {
                problems.add("the line moved from " + first + " to " + now + " with " + ore + " ore in the pack");
            }
        }
        // A popup that comes up elsewhere and goes again leaves the line where it is.
        StepToast popup = context.computeOnClient(client -> {
            StepToast step = StepToast.of(Component.literal("Buy a spoil hopper."));
            client.gui.toastManager().addToast(step);
            client.gui.hud.setOverlayMessage(widest(client), false);
            return step;
        });
        context.waitTicks(10); // tick-wait: the popup slides in
        sendWidest(context);
        boolean apart =
                context.computeOnClient(client -> popup.placement().stream().noneMatch(first::overlaps));
        HudKeepClear.Rect beside = context.computeOnClient(ActionBarClearOfReadoutClientTest::lineBox);
        context.runOnClient(client -> client.gui.toastManager().clear());
        HudKeepClear.Rect after = context.computeOnClient(ActionBarClearOfReadoutClientTest::lineBox);
        if (apart && !(beside.equals(first) && after.equals(first))) {
            problems.add("a popup clear of the line moved it from " + first + " to " + beside + ", then " + after);
        }
        problems.addAll(fades(context));
        return problems;
    }

    /** A moved line fades out as vanilla's does: its text and its backing together. */
    private static List<String> fades(ClientGameTestContext context) {
        sendWidest(context);
        ClientWait.until(context, "the line near its end", client -> {
            int time = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessageTime();
            return time > 0 && time <= FADING_TICKS;
        });
        return context.computeOnClient(client -> {
            String line = widest(client).getString();
            DrawnText.Frame drawn = frame(client);
            int back = HudLook.current().movedLineBackColor() & 0xFFFFFF;
            boolean text = rowsOf(line, drawn.text()).stream().allMatch(row -> row.color() >>> 24 < 0xFF);
            boolean backing = drawn.fills().stream()
                    .filter(fill -> (fill.color() & 0xFFFFFF) == back)
                    .allMatch(fill -> fill.color() >>> 24 < 0xFF);
            return text && backing
                    ? List.of()
                    : List.of("the moved line does not fade: text " + text + ", backing " + backing);
        });
    }

    /** The smallest GUI with a transmission and a step popup up: the line still finds a place off the readout. */
    private static List<String> crowded(ClientGameTestContext context) {
        resize(context, 640, 480);
        context.runOnClient(client -> {
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            // Replayed, as from the comms log: a new one would wait while the readout warns (#2752).
            TransmissionOverlay.replay(Payloads.transmission(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t01"), "Clear Crew", "Director"));
            client.gui.toastManager().addToast(StepToast.of(Component.literal("Buy a spoil hopper.")));
        });
        ClientWait.until(context, "a transmission on screen", client -> TransmissionOverlay.drawn());
        context.waitTicks(20); // tick-wait: the popup slides in
        sendWidest(context);
        context.takeScreenshot("action-bar-transmission-and-popup-320");
        List<String> problems =
                context.computeOnClient(client -> overHud(client, "with a transmission and a popup up,"));
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        return problems;
    }

    /** An ordinary short line, then the pilot's seat left for the operator's, who reads the same plate. */
    private static List<String> operatorsSeat(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        resize(context, 854, 480);
        context.runOnClient(client -> client.gui.hud.setOverlayMessage(shortLine(), false));
        context.takeScreenshot("action-bar-short-line-427");
        ClientWait.until(context, "the pod at rest", client -> pod(client).onGround());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodSeats.swap(TestEntities.vehicle(player, PodEntity.class), player, PodSeat.OPERATOR);
        });
        ClientWait.until(
                context,
                "the operator's seat",
                client -> PodSeat.find(pod(client), ClientSession.player(client))
                        .filter(seat -> seat == PodSeat.OPERATOR)
                        .isPresent());
        sendWidest(context);
        context.takeScreenshot("action-bar-operator-427");
        return context.computeOnClient(client -> overHud(client, "in the operator's seat"));
    }

    /** The parts of the HUD the drawn line is over, popups among them. */
    private static List<String> overHud(Minecraft client, String when) {
        HudKeepClear.Rect line = lineBox(client);
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        List<HudKeepClear.Rect> parts = new ArrayList<>(HudKeepClear.rects(client, width, height));
        parts.addAll(VanillaToasts.stepPopups(client));
        return parts.stream()
                .filter(line::overlaps)
                .map(part -> when + " the line " + line + " is over " + part)
                .toList();
    }

    private static Component shortLine() {
        return Component.translatable("creature.deepcharter.limpet_pried");
    }

    /** The strings of {@code drawn} that are rows of {@code line}: a part of it of more than one word. */
    private static List<DrawnText.Drawn> rowsOf(String line, List<DrawnText.Drawn> drawn) {
        return drawn.stream()
                .filter(text -> line.contains(text.text()) && text.text().contains(" "))
                .toList();
    }

    /** The box round what the HUD draws of the widest line. */
    private static HudKeepClear.Rect lineBox(Minecraft client) {
        String line = widest(client).getString();
        List<HudKeepClear.Rect> rows = rowsOf(line, drawn(client)).stream()
                .map(ActionBarClearOfReadoutClientTest::rect)
                .toList();
        require(!rows.isEmpty(), "the line is drawn");
        int left = rows.stream().mapToInt(HudKeepClear.Rect::x).min().orElseThrow();
        int top = rows.stream().mapToInt(HudKeepClear.Rect::y).min().orElseThrow();
        int right = rows.stream().mapToInt(HudKeepClear.Rect::right).max().orElseThrow();
        int bottom = rows.stream().mapToInt(HudKeepClear.Rect::bottom).max().orElseThrow();
        return new HudKeepClear.Rect("line", left, top, right - left, bottom - top);
    }

    /** The limpets eat the hull while the test runs: it is made whole between stages, so the pod is not lost. */
    private static void mend(TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setHull(pod.maxHull());
        });
    }

    private static List<String> atEachSize(ClientGameTestContext context, String readout) {
        List<String> problems = new ArrayList<>();
        for (int[] window : WINDOWS) {
            resize(context, window[0], window[1]);
            sendWidest(context);
            context.takeScreenshot("action-bar-" + readout + "-" + window[0] / 2);
            problems.addAll(context.computeOnClient(client -> problems(client, readout)));
            // A full page of the tallest chat leaves the line no place clear of it: its backing then hides the
            // rows it cuts.
            double height = context.computeOnClient(
                    client -> client.options.chatHeightUnfocused().get());
            context.runOnClient(client -> {
                client.options.chatHeightUnfocused().set(1.0);
                for (int i = 0; i < FULL_CHAT; i++) {
                    client.gui.hud.getChat().addClientSystemMessage(Component.literal("M".repeat(60)));
                }
                client.gui.hud.setOverlayMessage(widest(client), false);
            });
            context.takeScreenshot("action-bar-" + readout + "-" + window[0] / 2 + "-full-chat");
            problems.addAll(context.computeOnClient(client -> fullChatProblems(client, readout)));
            if (readout.equals("cockpit") && window[0] / 2 == SMALLEST_WIDTH) {
                problems.addAll(underChat(context));
            }
            // Last: it moves every line about.
            problems.addAll(context.computeOnClient(client -> backingProblems(client, readout)));
            context.runOnClient(client -> {
                client.options.chatHeightUnfocused().set(height);
                client.gui.hud.getChat().clearMessages(false);
            });
        }
        return problems;
    }

    /** Sizes the window, and waits for the GUI to take it. */
    private static void resize(ClientGameTestContext context, int width, int height) {
        context.getInput().resizeWindow(width, height);
        context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
    }

    /** Puts the widest line on the action bar now. */
    private static void sendWidest(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.hud.setOverlayMessage(widest(client), false));
    }

    /** The widest line the mod sends to the action bar, built as the game builds it. */
    private static Component widest(Minecraft client) {
        List<String> missing = new ArrayList<>();
        Component widest = ActionBarFitClientTest.lines(client, missing).stream()
                .map(ActionBarFitClientTest.Listed::text)
                .max(Comparator.comparingInt(client.font::width))
                .orElseThrow();
        require(missing.isEmpty(), "every line of the action bar's list builds: " + missing);
        return widest;
    }

    private static List<String> problems(Minecraft client, String mode) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        Component line = widest(client);
        String where = mode + " readout on " + width + " x " + height + ": ";
        // The difference between a frame with no line and one with it is the line, wherever and however it is drawn.
        client.gui.hud.setOverlayMessage(Component.empty(), false);
        List<DrawnText.Drawn> without = drawn(client);
        client.gui.hud.setOverlayMessage(line, false);
        List<DrawnText.Drawn> bar = new ArrayList<>(drawn(client));
        without.forEach(bar::remove);

        List<String> problems = new ArrayList<>();
        String shown = String.join(" ", bar.stream().map(DrawnText.Drawn::text).toList());
        if (!shown.equals(line.getString())) {
            problems.add(where + "the line \"" + line.getString() + "\" is drawn as \"" + shown + "\"");
        }
        String plate = mode.equals("plain") ? "pod readout" : "cockpit readout plate";
        List<HudKeepClear.Rect> rects = new ArrayList<>(HudKeepClear.rects(client, width, height));
        if (rects.stream().noneMatch(rect -> rect.what().equals(plate))) {
            problems.add(where + "no " + plate + " in " + rects);
        }
        ChatKeepsClear.showing(client, height).ifPresent(rects::add);
        rects.addAll(VanillaToasts.stepPopups(client));
        rects.add(new HudKeepClear.Rect(
                "crosshair", width / 2 - CROSSHAIR, height / 2 - CROSSHAIR, 2 * CROSSHAIR, 2 * CROSSHAIR));
        Optional<HudKeepClear.Rect> readoutBox =
                rects.stream().filter(rect -> rect.what().equals(plate)).findFirst();
        for (DrawnText.Drawn row : bar) {
            HudKeepClear.Rect box = rect(row);
            // A line that only misses the panel reads as lying on its edge (#2630).
            readoutBox
                    .filter(box.grow(PANEL_ROOM)::overlaps)
                    .ifPresent(readout -> problems.add(where + "the line's " + box + " is on the edge of " + readout));
            if (box.x() < 0 || box.right() > width || box.y() < 0 || box.bottom() > height) {
                problems.add(where + "the line's " + box + " leaves the screen");
            }
            rects.stream()
                    .filter(box::overlaps)
                    .forEach(rect -> problems.add(where + "the line's " + box + " is over " + rect));
        }
        for (PodStatusHud.Line readout : PodStatusHud.readout(ClientSession.player(client), pod(client))) {
            if (!MUST_SHOW.contains(key(readout.text()))) {
                continue;
            }
            Optional<HudKeepClear.Rect> box = without.stream()
                    .filter(text -> text.text().equals(readout.text().getString()))
                    .map(ActionBarClearOfReadoutClientTest::rect)
                    .findFirst();
            if (box.isEmpty()) {
                problems.add(where + "\"" + readout.text().getString() + "\" is not drawn");
                continue;
            }
            if (box.get().right() > width || box.get().bottom() > height) {
                problems.add(where + box.get() + " leaves the screen");
            }
            VanillaHudRows.rects(width, height).stream()
                    .filter(row -> row.what().equals("hotbar") && box.get().overlaps(row))
                    .forEach(row -> problems.add(where + box.get() + " is over the hotbar"));
        }
        return problems;
    }

    /**
     * The order of the warnings that matter, and where there are more warnings than rows, the most urgent stay.
     */
    private static List<String> urgencyProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        // The pairs that decide what a pilot is told when there is room for one.
        for (String[] pair : RANKED) {
            if (PodStatusHud.URGENCY.indexOf(HUD + pair[0]) < 0
                    || PodStatusHud.URGENCY.indexOf(HUD + pair[0]) > PodStatusHud.URGENCY.indexOf(HUD + pair[1])) {
                problems.add(pair[0] + " must stand before " + pair[1]);
            }
        }
        // Every warning at once, the least urgent first, as no pod has them, under the ore tally.
        int warnings = PodStatusHud.URGENCY.size();
        List<CockpitHud.Row> all = new ArrayList<>(PodStatusHud.URGENCY.reversed().stream()
                .map(key -> CockpitHud.Row.of(new PodStatusHud.Line(Component.translatable(key), 0)))
                .toList());
        all.addFirst(CockpitHud.Row.of(new PodStatusHud.Line(Component.translatable(HUD + "tally_cargo", 1, 2), 0)));
        for (int room = 1; room <= warnings; room++) {
            List<CockpitHud.Row> kept = CockpitHud.fitting(all, room, client.font, CockpitLook.current());
            List<Component> texts = kept.stream()
                    .flatMap(row -> row.cells().stream())
                    .map(cell -> cell.line().text())
                    .toList();
            List<String> shown = texts.stream()
                    .map(ActionBarClearOfReadoutClientTest::key)
                    .filter(key -> !key.equals(HUD + "more"))
                    .toList();
            int gone = warnings - shown.size();
            List<String> counters = texts.stream()
                    .filter(text -> key(text).equals(HUD + "more"))
                    .map(Component::getString)
                    .toList();
            boolean counted = counters.equals(gone > 0 ? List.of("+" + gone + " MORE") : List.of());
            // No tally among them: it gives way before any warning.
            if (kept.size() > room
                    || shown.size() < room
                    || !Set.copyOf(shown).equals(Set.copyOf(PodStatusHud.URGENCY.subList(0, shown.size())))
                    || !counted) {
                problems.add("in " + room + " rows, " + kept.size() + " rows with " + shown + " and " + gone
                        + " gone, counted as " + counters);
                break;
            }
        }
        return problems;
    }

    /**
     * Over a full page of chat the line's rows lie on an opaque fill that runs from the left edge, or the readout
     * beside the line, as far as chat does.
     */
    private static List<String> fullChatProblems(Minecraft client, String mode) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        Component line = widest(client);
        // In the same call as the frame: the game sends lines of its own to the bar.
        client.gui.hud.setOverlayMessage(line, false);
        DrawnText.Frame frame = frame(client);
        List<DrawnText.Drawn> bar = rowsOf(line.getString(), frame.text());
        String where = mode + " readout over full chat on " + width + " x " + height + ": ";
        if (bar.isEmpty()) {
            return List.of(where + "the line is not drawn");
        }
        HudKeepClear.Rect chat = ChatKeepsClear.showing(client, height).orElseThrow();
        List<DrawnText.Drawn> over =
                bar.stream().filter(row -> rect(row).overlaps(chat)).toList();
        // A wider GUI has room beside the chat the plate has narrowed; the smallest has none, so the backing is tried.
        if (over.isEmpty() && width == SMALLEST_WIDTH) {
            return List.of(where + "the line found a place clear of " + chat + ", so its backing is not tried");
        }
        // The backing is one box behind every row, so it starts past any part level with any of them. The crosshair is
        // left of the line once the plain readout has given way to chat (#2588) and the line holds its place.
        List<HudKeepClear.Rect> rects = PlaceMarker.gauges(client, width, height, (c, w, h, into) -> {});
        int top = bar.stream().mapToInt(row -> rect(row).y()).min().orElseThrow();
        int bottom = bar.stream().mapToInt(row -> rect(row).bottom()).max().orElseThrow();
        return over.stream()
                .filter(row -> frame.fills().stream()
                        .noneMatch(fill -> fill.color() >>> 24 == 0xFF
                                && fill.box().x()
                                        <= beside(
                                                rects,
                                                new HudKeepClear.Rect(
                                                        "rows",
                                                        rect(row).x(),
                                                        top,
                                                        rect(row).width(),
                                                        bottom - top),
                                                0)
                                && fill.box().right() >= Math.min(chat.right(), before(rects, rect(row), width))
                                && fill.box().y() <= row.box().y()
                                && fill.box().bottom() >= row.box().bottom()))
                .map(row -> where + "chat shows beside " + rect(row))
                .toList();
    }

    /**
     * A full page of chat at single line spacing comes up under a line already in its place: the backing of no line the
     * mod sends then lies over a part of the HUD, and each still covers its own text.
     */
    private static List<String> backingProblems(Minecraft client, String mode) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        double spacing = client.options.chatLineSpacing().get();
        double scale = client.options.chatScale().get();
        client.options.chatLineSpacing().set(1.0);
        int back = HudLook.current().movedLineBackColor() & 0xFFFFFF;
        List<String> missing = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (ActionBarFitClientTest.Listed listed : ActionBarFitClientTest.lines(client, missing)) {
            client.gui.toastManager().clear();
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            client.gui.hud.setOverlayMessage(listed.text(), false);
            // Chat at scale 0 is not drawn: the line takes its place, and keeps it as chat comes back under it.
            client.options.chatScale().set(0.0);
            frame(client);
            client.options.chatScale().set(scale);
            DrawnText.Frame frame = frame(client);
            List<HudKeepClear.Rect> parts = HudKeepClear.rects(client, width, height);
            List<DrawnText.Fill> fills = frame.fills().stream()
                    .filter(fill -> (fill.color() & 0xFFFFFF) == back)
                    .toList();
            String where = mode + " readout on " + width + " x " + height + ", " + listed.name() + ": ";
            for (DrawnText.Fill fill : fills) {
                HudKeepClear.Rect box = new HudKeepClear.Rect(
                        "backing",
                        fill.box().x(),
                        fill.box().y(),
                        fill.box().width(),
                        fill.box().height());
                parts.stream()
                        .filter(box::overlaps)
                        .forEach(part -> problems.add(where + "the " + box + " is over " + part));
            }
            if (!fills.isEmpty()) {
                rowsOf(listed.text().getString(), frame.text()).stream()
                        .filter(row -> fills.stream()
                                .noneMatch(fill -> fill.box().y() <= row.box().y()
                                        && fill.box().bottom() >= row.box().bottom()
                                        && fill.box().x() <= row.box().x()
                                        && fill.box().right()
                                                >= row.box().x() + row.box().width()))
                        .forEach(row -> problems.add(where + "the backing does not cover " + rect(row)));
            }
        }
        client.options.chatLineSpacing().set(spacing);
        require(missing.isEmpty(), "every line of the action bar's list builds: " + missing);
        // One part is enough to show the fault: the rest of the lines would say it again.
        return problems.stream().limit(5).toList();
    }

    /** The right edge of the HUD left of {@code row} on its height, or {@code edge} where there is none. */
    private static int beside(List<HudKeepClear.Rect> rects, HudKeepClear.Rect row, int edge) {
        return rects.stream()
                .filter(part -> part.y() < row.bottom() && row.y() < part.bottom() && part.right() <= row.x())
                .mapToInt(HudKeepClear.Rect::right)
                .max()
                .orElse(edge);
    }

    /** The left edge of the HUD right of {@code row} on its height, or {@code edge} where there is none. */
    private static int before(List<HudKeepClear.Rect> rects, HudKeepClear.Rect row, int edge) {
        return rects.stream()
                .filter(part -> part.y() < row.bottom() && row.y() < part.bottom() && part.x() >= row.right())
                .mapToInt(HudKeepClear.Rect::x)
                .min()
                .orElse(edge);
    }

    /**
     * Over a full page of chat on the smallest GUI no letter of chat shows on the backing left of the line's text:
     * the moved line is drawn after chat.
     */
    private static List<String> underChat(ClientGameTestContext context) {
        // The game has popups and lines of its own, which move the line between a frame and its picture: take the
        // picture again until the line is in one place on both sides of it.
        for (int attempt = 0; attempt < SHOTS; attempt++) {
            context.runOnClient(client -> {
                client.gui.toastManager().clear();
                client.gui.hud.setOverlayMessage(widest(client), false);
            });
            context.waitTicks(1); // tick-wait: a frame places the line
            HudKeepClear.Rect before = context.computeOnClient(ActionBarClearOfReadoutClientTest::lineBox);
            BufferedImage shot = ScreenInk.shot(context, "action-bar-over-chat");
            HudKeepClear.Rect after = context.computeOnClient(ActionBarClearOfReadoutClientTest::lineBox);
            if (!before.equals(after)) {
                continue;
            }
            int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
            // Chat's text is white and starts 4 in from the edge.
            int white = ScreenInk.count(
                    shot,
                    scale,
                    0xFFFFFF,
                    CHAT_TEXT_LEFT,
                    before.y(),
                    before.x() - CHAT_TEXT_LEFT - 2,
                    before.height());
            return white == 0
                    ? List.of()
                    : List.of(
                            "chat shows through the moved line's backing: " + white + " white pixels beside " + before);
        }
        return List.of("the line never stayed in one place for a picture of it over chat");
    }

    /** With no readout and no chat the line is where vanilla draws it: in one row, its text 72 up from the bottom. */
    private static List<String> onFootProblems(Minecraft client) {
        Component line = widest(client);
        // No chat: with rows of it in vanilla's row the line steps aside on foot too.
        client.gui.hud.getChat().clearMessages(false);
        client.gui.hud.setOverlayMessage(line, false);
        int top = client.getWindow().getGuiScaledHeight() - VANILLA_TEXT_ABOVE;
        return drawn(client).stream()
                        .anyMatch(text -> text.text().equals(line.getString())
                                && text.box().y() == top)
                ? List.of()
                : List.of("on foot the line is not in vanilla's row, " + top);
    }

    /**
     * On foot the line says which creature holds you and how to get free (#2785). With rows of chat in vanilla's place
     * it steps aside from them, clear of the HUD; with two rows or none it stays where vanilla draws it, to the pixel.
     */
    private static List<String> onFootUnderChat(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            player.setGameMode(GameType.SURVIVAL);
        });
        ClientWait.until(
                context, "the armour on", client -> ClientSession.player(client).getArmorValue() > 0);
        List<String> problems = new ArrayList<>();
        for (int[] window : WINDOWS) {
            resize(context, window[0], window[1]);
            for (int rows : new int[] {0, 2, 3, 10}) {
                context.runOnClient(client -> {
                    client.gui.toastManager().clear();
                    // No line between cases: one sent anew with the same words keeps the place it was moved to.
                    client.gui.hud.setOverlayMessage(Component.empty(), false);
                    client.gui.hud.getChat().clearMessages(false);
                    for (int row = 0; row < rows; row++) {
                        client.gui.hud.getChat().addClientSystemMessage(Component.literal("row " + row + " of chat"));
                    }
                    client.gui.toastManager().addToast(StepToast.of(Component.literal("Buy a spoil hopper.")));
                });
                context.waitTicks(10); // tick-wait: the popup slides in
                context.runOnClient(client -> client.gui.hud.setOverlayMessage(hold(), false));
                context.waitTicks(2); // tick-wait: chat takes its place on the client tick
                String name = "on-foot-hold-" + window[0] / 2 + "-" + rows + "-rows";
                context.takeScreenshot(name);
                problems.addAll(context.computeOnClient(client -> holdProblems(client, rows, name)));
            }
        }
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.hud.setOverlayMessage(Component.empty(), false);
        });
        return problems;
    }

    private static Component hold() {
        return Component.translatable("creature.deepcharter.hush_holds");
    }

    private static List<String> holdProblems(Minecraft client, int rows, String when) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        client.gui.hud.setOverlayMessage(hold(), false);
        List<DrawnText.Drawn> line = rowsOf(hold().getString(), drawn(client));
        if (line.isEmpty()) {
            return List.of(when + ": the line is not drawn");
        }
        if (rows < 3) {
            int top = height - VANILLA_TEXT_ABOVE;
            int left = width / 2 - client.font.width(hold()) / 2;
            return line.size() == 1
                            && line.getFirst().box().y() == top
                            && line.getFirst().box().x() == left
                    ? List.of()
                    : List.of(when + ": the line is not in vanilla's place, " + left + ", " + top + ": " + line);
        }
        HudKeepClear.Rect chat = ChatKeepsClear.showing(client, height).orElseThrow();
        List<HudKeepClear.Rect> parts = PlaceMarker.gauges(client, width, height, (c, w, h, into) -> {});
        parts.addAll(VanillaToasts.stepPopups(client));
        parts.add(chat);
        // A box flush against a popup reads as one panel with it.
        VanillaToasts.stepPopups(client).forEach(popup -> parts.add(popup.grow(PANEL_ROOM + BACKDROP)));
        // Vanilla's hearts and armour: the two rows over the hotbar.
        parts.add(new HudKeepClear.Rect("hearts and armour", width / 2 - 91, height - 49, 182, 19));
        return line.stream()
                .map(ActionBarClearOfReadoutClientTest::rect)
                .flatMap(
                        row -> parts.stream().filter(row::overlaps).map(part -> when + ": " + row + " is over " + part))
                .toList();
    }

    /** A rack of one canister is a CANISTER (#2785): the pod here has a coolant system of tier 1. */
    private static List<String> coolantNounProblems(Minecraft client) {
        PodEntity pod = pod(client);
        String onPlate = PodStatusHud.coolantLine(pod).orElseThrow().getString();
        String atPump = FuelPumpScreen.coolantLine(Optional.of(pod));
        List<String> problems = new ArrayList<>();
        for (String line : List.of(onPlate, atPump)) {
            if (!line.contains("/ 1 CANISTER") || line.contains("CANISTERS")) {
                problems.add("a rack of one reads \"" + line + "\"");
            }
        }
        // The same rack at the upgrade terminal's first fit and on the part's spec sheet.
        String atTerminal =
                UpgradeStat.COOLANT_CANISTERS.written(1, 1f).getString().replace('\u00a0', ' ');
        List<String> sheet = SpecSheets.of(ComponentItems.item(ComponentTrack.COOLANT)).ratings().stream()
                .map(rating -> rating.value().getString())
                .toList();
        if (!atTerminal.equals("1 CAN")) {
            problems.add("the upgrade terminal writes a rack of one \"" + atTerminal + "\"");
        }
        if (!sheet.contains("1 CANISTER") || sheet.contains("1 CANISTERS")) {
            problems.add("the spec sheet writes the racks " + sheet);
        }
        return problems;
    }

    private static HudKeepClear.Rect rect(DrawnText.Drawn drawn) {
        return new HudKeepClear.Rect(
                "\"" + drawn.shortText() + "\"",
                drawn.box().x(),
                drawn.box().y(),
                drawn.box().width(),
                drawn.box().height());
    }

    private static List<DrawnText.Drawn> drawn(Minecraft client) {
        return frame(client).text();
    }

    private static DrawnText.Frame frame(Minecraft client) {
        return DrawnText.frame(graphics -> {
            client.gui.hud.extractRenderState(graphics, client.getDeltaTracker());
            // The plain readout is attached last, which this call of the HUD does not reach.
            PodStatusHud.extract(graphics, client.getDeltaTracker());
        });
    }

    private static PodEntity pod(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    private static List<String> keys(Minecraft client) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                ? PodStatusHud.readout(ClientSession.player(client), pod).stream()
                        .map(line -> key(line.text()))
                        .toList()
                : List.of();
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }
}
