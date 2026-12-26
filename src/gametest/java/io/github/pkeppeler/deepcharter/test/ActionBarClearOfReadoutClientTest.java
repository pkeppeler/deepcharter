package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.handbook.VanillaToasts;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * #2557: the pod's readout and the line above the item bar never cover each other, on the two smallest GUIs, in the
 * cockpit and with the plain readout. The readout is as long as a real dive makes it: a Badger under water with limpets
 * on, a low hull and tank, more ore than it can lift and ore loose in the pack. The line is the widest the mod sends to
 * the bar. Both are read from what the HUD draws.
 */
public class ActionBarClearOfReadoutClientTest implements FabricClientGameTest {
    /** The window that gives each GUI at GUI scale 2: the smallest, and the default window. */
    private static final int[][] WINDOWS = {{640, 480}, {854, 480}};

    private static final String COCKPIT_OFF = "cockpit_off";
    /** Where vanilla draws the line's text, up from the bottom of the GUI. */
    private static final int VANILLA_TEXT_ABOVE = 72;

    private static final int SMALLEST_WIDTH = 320;
    /** More lines than any page of chat holds. */
    private static final int FULL_CHAT = 40;
    /** The crosshair's sprite, from its middle. */
    private static final int CROSSHAIR = 8;
    /** The limpets' line that says what to do, the air left, the leak and the tank: never dropped here. */
    private static final List<String> MUST_SHOW = List.of(
            "hud.deepcharter.pod.limpets_fix_hot",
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
                pod.setHull(pod.maxHull() * 0.15f);
                pod.setFuel(5f);
                pod.setAttached(EngineSoot.STATE, Versioned.of(new EngineSoot.State(40f, 0f, 0f, Optional.empty())));
                for (int i = 0; i < PodStats.of(pod).cargoSlots(); i++) {
                    pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
                }
                player.getInventory().add(new ItemStack(Items.COAL, 8));
                player.getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 16));
                PodLimpets.settle(pod, HullSpot.LEFT);
                PodLimpets.settle(pod, HullSpot.RIGHT);
            });
            ClientWait.until(
                    context,
                    "the worst readout",
                    client -> keys(client).containsAll(MUST_SHOW),
                    client -> "readout " + keys(client));
            ClientWait.until(context, "the scanner's map beside the plate", client -> ScannerHud.hasMap());
            List<String> problems = new ArrayList<>();
            try {
                problems.addAll(context.computeOnClient(ActionBarClearOfReadoutClientTest::urgencyProblems));
                problems.addAll(atEachSize(context, "cockpit"));
                ClientPacks.enable(context, COCKPIT_OFF);
                try {
                    problems.addAll(atEachSize(context, "plain"));
                } finally {
                    ClientPacks.disable(context, COCKPIT_OFF);
                }
                singleplayer
                        .getServer()
                        .runOnServer(server ->
                                server.getPlayerList().getPlayers().getFirst().stopRiding());
                ClientWait.until(
                        context,
                        "the pilot on foot",
                        client -> ClientSession.player(client).getVehicle() == null);
                problems.addAll(context.computeOnClient(ActionBarClearOfReadoutClientTest::onFootProblems));
            } finally {
                context.getInput().resizeWindow(854, 480);
            }
            require(
                    problems.isEmpty(),
                    "the readout and the line above the item bar: " + String.join("\n  ", problems));
        }
    }

    private static List<String> atEachSize(ClientGameTestContext context, String readout) {
        List<String> problems = new ArrayList<>();
        for (int[] window : WINDOWS) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
            context.runOnClient(client -> client.gui.hud.setOverlayMessage(widest(client), false));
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
            context.runOnClient(client -> {
                client.options.chatHeightUnfocused().set(height);
                client.gui.hud.getChat().clearMessages(false);
            });
        }
        return problems;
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
        for (DrawnText.Drawn row : bar) {
            HudKeepClear.Rect box = rect(row);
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
     * Every warning has a place in the order, so a new one is ranked or fails here; and where there are more warnings
     * than rows, the most urgent stay.
     */
    private static List<String> urgencyProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        List<String> alerts = PodStatusHud.KINDS.entrySet().stream()
                .filter(entry -> entry.getValue() == PodStatusHud.Kind.ALERT)
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        if (!alerts.equals(PodStatusHud.URGENCY.stream().sorted().toList())) {
            problems.add("PodStatusHud.URGENCY names each warning once: " + PodStatusHud.URGENCY + " is not " + alerts);
        }
        // Every warning at once, the least urgent first, as no pod has them.
        List<CockpitHud.Row> all = PodStatusHud.URGENCY.reversed().stream()
                .map(key -> CockpitHud.Row.of(new PodStatusHud.Line(Component.translatable(key), 0)))
                .toList();
        for (int room = 1; room <= all.size(); room++) {
            List<String> kept = CockpitHud.fitting(all, room).stream()
                    .map(row -> key(row.first().text()))
                    .toList();
            List<String> want = PodStatusHud.URGENCY.subList(0, room).reversed();
            if (!kept.equals(want)) {
                problems.add("in " + room + " rows: " + kept + ", not " + want);
                break;
            }
        }
        return problems;
    }

    /**
     * Over a full page of chat the line's rows lie on an opaque fill that runs from the left edge as far as chat does.
     */
    private static List<String> fullChatProblems(Minecraft client, String mode) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        Component line = widest(client);
        DrawnText.Frame frame = DrawnText.frame(graphics -> {
            client.gui.hud.extractRenderState(graphics, client.getDeltaTracker());
            PodStatusHud.extract(graphics, client.getDeltaTracker());
        });
        List<DrawnText.Drawn> bar = frame.text().stream()
                .filter(text ->
                        line.getString().contains(text.text()) && text.text().contains(" "))
                .toList();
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
        return over.stream()
                .filter(row -> frame.fills().stream()
                        .noneMatch(fill -> fill.color() >>> 24 == 0xFF
                                && fill.box().x() <= 0
                                && fill.box().right() >= Math.min(chat.right(), width)
                                && fill.box().y() <= row.box().y()
                                && fill.box().bottom() >= row.box().bottom()))
                .map(row -> where + "chat shows beside " + rect(row))
                .toList();
    }

    /** With no readout the line is where vanilla draws it: in one row, its text 72 up from the bottom. */
    private static List<String> onFootProblems(Minecraft client) {
        Component line = widest(client);
        client.gui.hud.setOverlayMessage(line, false);
        int top = client.getWindow().getGuiScaledHeight() - VANILLA_TEXT_ABOVE;
        return drawn(client).stream()
                        .anyMatch(text -> text.text().equals(line.getString())
                                && text.box().y() == top)
                ? List.of()
                : List.of("on foot the line is not in vanilla's row, " + top);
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
        return DrawnText.of(graphics -> {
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
