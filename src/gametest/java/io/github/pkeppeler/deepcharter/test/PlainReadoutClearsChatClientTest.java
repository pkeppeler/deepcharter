package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.BreachLook;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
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
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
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
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * #2588: with the cockpit off, the plain readout and vanilla chat never lie over each other. A Badger under water with
 * limpets on, a low tank, more ore than it can lift and ore loose in the pack has more warnings than the smallest GUIs
 * have rows beside a full page of chat, so the readout gives way in the order of {@link PodStatusHud#URGENCY} and
 * counts what it leaves out. With no chat, and after chat is gone, it shows every line, one to a row.
 */
public class PlainReadoutClearsChatClientTest implements FabricClientGameTest {
    /** The windows that give 320 x 240 and 427 x 240 at GUI scale 2. */
    private static final int[][] WINDOWS = {{640, 480}, {854, 480}};

    private static final int SMALLEST_WIDTH = 320;
    /** A top margin past the open chat's top, 20 GUI pixels down a GUI 240 high. */
    private static final int TALL_MARGIN = 40;

    private static final String MORE = "hud.deepcharter.pod.more";
    private static final int PACK_ORE = 16;
    /** The share of its hull the pod has left: a pilot must be able to read it. */
    private static final float HURT = 0.3f;
    /** More lines than any page of chat holds. */
    private static final int FULL_CHAT = 40;

    private static final List<String> MUST_HAVE = List.of(
            "hud.deepcharter.pod.limpets_fix_hot",
            "hud.deepcharter.pod.soot_limp",
            "hud.deepcharter.pod.loose",
            "hud.deepcharter.pod.air_left",
            "hud.deepcharter.pod.low_fuel_carried",
            "hud.deepcharter.pod.leak_depth");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = new ArrayList<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            stage(context, singleplayer);
            problems.addAll(context.computeOnClient(PlainReadoutClearsChatClientTest::orderProblems));
            problems.addAll(context.computeOnClient(PlainReadoutClearsChatClientTest::countProblems));
            ClientPacks.enable(context, TestPacks.COCKPIT_OFF);
            try {
                for (int[] window : WINDOWS) {
                    context.getInput().resizeWindow(window[0], window[1]);
                    context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
                    mend(singleplayer);
                    clearChat(context);
                    problems.addAll(context.computeOnClient(client -> wholeProblems(client, "with no chat")));

                    fillChat(context);
                    ScreenInk.shot(context, "plain-readout-full-chat-" + window[0] / 2);
                    problems.addAll(context.computeOnClient(client -> overChatProblems(client, "beside a full chat")));
                    problems.addAll(context.computeOnClient(PlainReadoutClearsChatClientTest::reboundProblems));

                    context.setScreen(() -> new ChatScreen("", false));
                    context.waitTicks(3); // tick-wait: the open chat draws its taller page
                    ScreenInk.shot(context, "plain-readout-open-chat-" + window[0] / 2);
                    problems.addAll(context.computeOnClient(client -> overChatProblems(client, "beside an open chat")));
                    problems.addAll(underATopMargin(context));
                    context.setScreen(() -> null);

                    clearChat(context);
                    problems.addAll(context.computeOnClient(client -> wholeProblems(client, "once chat is gone")));
                }
            } finally {
                ClientPacks.disable(context, TestPacks.COCKPIT_OFF);
                context.getInput().resizeWindow(854, 480);
            }
        }
        require(problems.isEmpty(), "the plain readout and chat:\n  " + String.join("\n  ", problems));
    }

    /** A top margin that leaves no row above the open chat: no readout is drawn over it. */
    private static List<String> underATopMargin(ClientGameTestContext context) {
        List<String> drawn;
        try {
            context.runOnClient(client -> {
                HudTop.pretendFullscreen(true);
                HudTop.option().set(TALL_MARGIN);
            });
            drawn = context.computeOnClient(
                    client -> drawn(client).stream().map(DrawnText.Drawn::text).toList());
        } finally {
            context.runOnClient(client -> {
                HudTop.option().set(0);
                HudTop.pretendFullscreen(null);
            });
        }
        return drawn.isEmpty() ? List.of() : List.of("under a tall top margin, over an open chat, drawn: " + drawn);
    }

    /**
     * A key rebound to one as wide, beside a full chat: the line that names it names the new one, though no line of the
     * readout and no width has changed.
     */
    private static List<String> reboundProblems(Minecraft client) {
        KeyMapping forward = client.options.keyUp;
        String before = hotLine(client);
        String drawnBefore = joined(client);
        require(drawnBefore.contains(before), "the line with its key is drawn: " + drawnBefore);
        try {
            forward.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_E));
            KeyMapping.resetMapping();
            String after = hotLine(client);
            require(
                    !after.equals(before) && client.font.width(after) == client.font.width(before),
                    "the rebind changes the line and keeps its width: " + before + " to " + after);
            String drawn = joined(client);
            return drawn.contains(after)
                    ? List.of()
                    : List.of("on " + size(client) + " after a rebind, \"" + after + "\" is not drawn: " + drawn);
        } finally {
            forward.setKey(forward.getDefaultKey());
            KeyMapping.resetMapping();
        }
    }

    /** The limpets' line that names the sprint and forward keys, as it reads now. */
    private static String hotLine(Minecraft client) {
        return readout(client).stream()
                .filter(line -> key(line).equals("hud.deepcharter.pod.limpets_fix_hot"))
                .map(line -> line.text().getString())
                .findFirst()
                .orElseThrow();
    }

    private static String joined(Minecraft client) {
        return String.join(
                " | ", drawn(client).stream().map(DrawnText.Drawn::text).toList());
    }

    private static void stage(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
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
                context, singleplayer.getServer(), LimpetScene.LAYER, LimpetScene.X, LimpetScene.Z, LimpetScene.HALF);
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = LimpetScene.pod(
                    LimpetScene.level(server),
                    PodRegistry.BADGER,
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
                            ComponentTrack.SCANNER,
                            1),
                    player);
            pod.setHull(pod.maxHull() * HURT);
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
        ClientWait.until(context, "the worst readout", client -> keys(client).containsAll(MUST_HAVE));
    }

    /** The limpets eat the hull while the test runs: it is set back between stages, so the pod is not lost. */
    private static void mend(TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setHull(pod.maxHull() * HURT);
        });
    }

    private static void clearChat(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    private static void fillChat(ClientGameTestContext context) {
        context.runOnClient(client -> {
            for (int i = 0; i < FULL_CHAT; i++) {
                client.gui.hud.getChat().addClientSystemMessage(Component.literal("M".repeat(60)));
            }
        });
    }

    /** Every line of the readout is drawn, one under another, and nothing is counted as left out. */
    private static List<String> wholeProblems(Minecraft client, String when) {
        String where = when + " on " + size(client) + ": ";
        List<String> drawn = drawn(client).stream().map(DrawnText.Drawn::text).toList();
        List<String> lines =
                readout(client).stream().map(line -> line.text().getString()).toList();
        return drawn.equals(lines) ? List.of() : List.of(where + "the readout " + lines + " is drawn as " + drawn);
    }

    /**
     * No string of the readout lies over chat or over another part of the HUD at the top; the warnings shown are the
     * most urgent ones; and the lines left out are counted.
     */
    private static List<String> overChatProblems(Minecraft client, String when) {
        String where = when + " on " + size(client) + ": ";
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        HudKeepClear.Rect chat = ChatKeepsClear.showing(client, height).orElseThrow();
        List<HudKeepClear.Rect> parts = HudKeepClear.rects(client, width, height).stream()
                .filter(part -> part.what().equals("altimeter") || part.what().equals("scanner panel"))
                // The altimeter's rect holds the breach's shake too; here it stands still.
                .map(part -> part.what().equals("altimeter")
                        ? part.grow(-BreachLook.current().jitterPixels())
                        : part)
                .toList();
        List<String> problems = new ArrayList<>();
        List<DrawnText.Drawn> drawn = drawn(client);
        for (DrawnText.Drawn text : drawn) {
            HudKeepClear.Rect box = rect(text);
            if (box.overlaps(chat)) {
                problems.add(where + "\"" + text.text() + "\" at " + box + " is over " + chat);
            }
            if (box.right() > width || box.bottom() > height) {
                problems.add(where + "\"" + text.text() + "\" at " + box + " leaves the screen");
            }
            parts.stream()
                    .filter(box::overlaps)
                    .forEach(part -> problems.add(where + "\"" + text.text() + "\" is over " + part));
        }
        List<String> texts = drawn.stream().map(DrawnText.Drawn::text).toList();
        List<PodStatusHud.Line> ranked = readout(client).stream()
                .filter(line -> line.kind() == PodStatusHud.Kind.ALERT)
                .sorted(Comparator.comparingInt(PodStatusHud.Line::urgencyRank))
                .toList();
        boolean left = false;
        for (PodStatusHud.Line warning : ranked) {
            boolean shown = texts.contains(warning.text().getString());
            if (shown && left) {
                problems.add(
                        where + "\"" + warning.text().getString() + "\" shows while a more urgent one is left out");
            }
            left |= !shown;
        }
        if (ranked.isEmpty() || !texts.contains(ranked.getFirst().text().getString())) {
            problems.add(where + "the most urgent warning is not drawn: " + texts);
        }
        problems.addAll(hullProblems(client, where, texts));
        long gone = readout(client).stream()
                .filter(line -> line.kind() != PodStatusHud.Kind.INFO)
                .filter(line -> !texts.contains(line.text().getString()))
                .count();
        String counted = Component.translatable(MORE, gone).getString();
        if (gone > 0 && !texts.contains(counted)) {
            problems.add(where + gone + " lines are left out and \"" + counted + "\" is not drawn: " + texts);
        }
        return problems;
    }

    /**
     * The hull's line leaves only after every warning that merely slows the pod, and after fuel, cargo and depth.
     * Beside a full chat, which leaves several rows, it shows.
     */
    private static List<String> hullProblems(Minecraft client, String where, List<String> texts) {
        int slows = PodStatusHud.URGENCY.indexOf("hud.deepcharter.pod.overloaded_falls");
        List<PodStatusHud.Line> lines = readout(client);
        PodStatusHud.Line hull = lines.getFirst();
        if (texts.contains(hull.text().getString())) {
            return List.of();
        }
        List<String> problems = new ArrayList<>();
        if (!(client.gui.screen() instanceof ChatScreen)) {
            problems.add(where + "the hurt hull \"" + hull.text().getString() + "\" is not drawn: " + texts);
        }
        lines.stream()
                .skip(1)
                .filter(line -> line.kind() == PodStatusHud.Kind.BASE
                        || (line.kind() == PodStatusHud.Kind.ALERT && line.urgencyRank() >= slows))
                .map(line -> line.text().getString())
                .filter(texts::contains)
                .forEach(text -> problems.add(where + "\"" + text + "\" is drawn and the hull is not"));
        return problems;
    }

    /** Of the standing values, alike in rank, the last goes first. The hull outlasts the loose ore. */
    private static List<String> orderProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        List<CockpitHud.Row> values =
                List.of(row("hull", 180, 180), row("fuel", 61), row("cargo", 7), row("depth", "-937 m"));
        List<String> two = keysOf(CockpitHud.fitting(values, 2, client.font, CockpitLook.current()));
        if (!two.equals(List.of("hud.deepcharter.pod.hull", "hud.deepcharter.pod.fuel", MORE))) {
            problems.add("of the standing values, two rows keep " + two);
        }
        List<String> one = keysOf(CockpitHud.fitting(
                List.of(row("hull", 180, 180), row("loose"), row("fuel", 61)), 1, client.font, CockpitLook.current()));
        if (!one.equals(List.of("hud.deepcharter.pod.hull", MORE))) {
            problems.add("of the hull, the loose ore and the fuel, one row keeps " + one);
        }
        // Two warnings share the row, which has room for them and none for the count beside them: one more goes.
        CockpitLook look = CockpitLook.current();
        int pair = row("burning").width(client.font, look)
                + look.warningGap()
                + row("loose").width(client.font, look);
        List<String> counted = keysOf(CockpitHud.fitting(
                List.of(row("burning"), row("loose"), row("coolant_low", "0.5", 3)),
                1,
                client.font,
                look,
                row -> pair));
        if (!counted.equals(List.of("hud.deepcharter.pod.burning", MORE))) {
            problems.add("a row with room for two warnings and no count keeps " + counted);
        }
        return problems;
    }

    /**
     * Every warning, alone above two lesser ones on the one row of the smallest GUI: the row with its count stays on
     * the screen, the longest key names in it.
     */
    private static List<String> countProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        int across = SMALLEST_WIDTH - 2 * HudLook.current().podStatusMargin();
        for (List<CockpitHud.Row> plate : CockpitHudClientTest.plateCases()) {
            PodStatusHud.Line line = plate.getLast().first();
            if (plate.size() != 2 || line.kind() != PodStatusHud.Kind.ALERT) {
                continue;
            }
            List<CockpitHud.Row> rows = List.of(plate.getLast(), row("lining_dry"), row("coolant_low", "0.5", 3));
            CockpitHud.Row kept = CockpitHud.fitting(rows, 1, client.font, CockpitLook.current(), row -> across)
                    .getFirst();
            int width = kept.width(client.font, CockpitLook.current());
            if (width > across) {
                problems.add("\"" + line.text().getString() + "\" and its count are " + width + " wide of " + across);
            }
        }
        return problems;
    }

    private static CockpitHud.Row row(String name, Object... args) {
        return CockpitHud.Row.of(new PodStatusHud.Line(Component.translatable("hud.deepcharter.pod." + name, args), 0));
    }

    private static List<String> keysOf(List<CockpitHud.Row> rows) {
        return rows.stream()
                .flatMap(row -> row.cells().stream())
                .map(cell -> key(cell.line()))
                .toList();
    }

    private static String size(Minecraft client) {
        return client.getWindow().getGuiScaledWidth() + " x "
                + client.getWindow().getGuiScaledHeight();
    }

    private static List<DrawnText.Drawn> drawn(Minecraft client) {
        return DrawnText.frame(graphics -> PodStatusHud.extract(graphics, client.getDeltaTracker()))
                .text();
    }

    private static HudKeepClear.Rect rect(DrawnText.Drawn drawn) {
        return new HudKeepClear.Rect(
                drawn.text(),
                drawn.box().x(),
                drawn.box().y(),
                drawn.box().width(),
                drawn.box().height());
    }

    private static List<PodStatusHud.Line> readout(Minecraft client) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                ? PodStatusHud.readout(ClientSession.player(client), pod)
                : List.of();
    }

    private static List<String> keys(Minecraft client) {
        return readout(client).stream()
                .map(PlainReadoutClearsChatClientTest::key)
                .toList();
    }

    private static String key(PodStatusHud.Line line) {
        return line.text().getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }
}
