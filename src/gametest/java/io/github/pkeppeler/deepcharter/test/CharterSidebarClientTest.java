package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterSidebar;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarKeys;
import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import java.awt.image.BufferedImage;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;

/**
 * Client GameTest for the charter accounts sidebar (#1940). Three charters, two of them with nobody online, show on
 * vanilla's sidebar, richest first; a deposit reorders the rows on the client. On foot, on the smallest window at GUI
 * scale 2, the sidebar draws: the money's green is on the screen inside the box {@link CharterSidebarHud} keeps clear
 * and not just left of it, the box is the one {@link HudKeepClear} lists, and on the two smallest GUIs it stays inside
 * the GUI and off vanilla's rows. The key, pressed through the real input path, hides it (no green in the box, nothing
 * kept clear) and shows it again. In the pilot's seat: on the narrowest GUI its box meets the cockpit, so it draws no
 * green and keeps nothing, and B says it shows again when the pilot leaves; on a 640 x 360 GUI it fits under the
 * scanner's bezel and draws there; out of the seat it is back. With more charters than vanilla shows and a name of the
 * most characters, all W, at $9,999,999, it shows 15 rows, cuts the name with an ellipsis, and on the narrowest GUI
 * stays inside the GUI and off the crosshair and vanilla's rows.
 */
public class CharterSidebarClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    private static final int ROOM_RADIUS = 4;
    private static final int[] SMALLEST = {854, 480};
    /** The narrowest GUI, 320 x 240, where the seated sidebar meets the scanner's bezel. */
    private static final int[] NARROW = {640, 480};
    /** A 640 x 360 GUI, tall enough that the seated sidebar fits under the scanner's bezel. */
    private static final int[] WIDE = {1280, 720};

    private static final int GUI_SCALE = 2;
    /** The narrowest GUI vanilla makes and the default window's at GUI scale 2. */
    private static final int[][] GUIS = {{320, 240}, {427, 240}};

    private static final String NIGHT_SHIFT = "Night Shift";
    private static final String BRONZE_HANDS = "Bronze Hands";
    private static final String BOX = "charter accounts";
    /** A name of the most characters a charter's may have, of the widest letter. */
    private static final String LONG_NAME = "W".repeat(CharterTuning.DEFAULT.maxNameLength());
    /** Vanilla's sidebar shows at most this many rows. */
    private static final int MAX_ROWS = 15;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        UUID[] pod = new UUID[1];
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            window(context, SMALLEST);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL);
                RoomCarver.carve(
                        one, -ROOM_RADIUS, ROOM_RADIUS, FEET_Y - 1, FEET_Y + 8, -ROOM_RADIUS, ROOM_RADIUS, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROOM_RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(TestLayers.level(server, 1), 0.5, FEET_Y, 2.5, Set.of(), 0f, 25f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity made = TestEntities.create(PodRegistry.POD, one);
                made.setPos(0.5, FEET_Y, -1.5);
                one.addFreshEntity(made);
                // Founds the player's charter, "Scanner Player0", at $0.
                ScannerPods.fit(server, player, made, 1);
                pod[0] = made.getUUID();
                // Two charters whose founders are not online.
                foundOffline(server, NIGHT_SHIFT, 4_200);
                foundOffline(server, BRONZE_HANDS, 750);
            });
            ClientWait.until(
                    context,
                    "the three charters on the client's sidebar",
                    client -> names(client).size() >= 3);
            try {
                CharterSidebarHud.setHidden(false);
                require(
                        context.computeOnClient(CharterSidebarClientTest::names)
                                .subList(0, 2)
                                .equals(List.of(NIGHT_SHIFT, BRONZE_HANDS)),
                        "the richest charters lead the sidebar, read "
                                + context.computeOnClient(CharterSidebarClientTest::names));

                expectDrawnOnFoot(context, "on foot");

                context.getInput().pressKey(CharterSidebarKeys.TOGGLE);
                ClientWait.until(context, "the sidebar hidden", client -> CharterSidebarHud.hidden());
                expectNotDrawn(context, "hidden");
                context.getInput().pressKey(CharterSidebarKeys.TOGGLE);
                ClientWait.until(context, "the sidebar shown again", client -> !CharterSidebarHud.hidden());
                expectDrawnOnFoot(context, "shown again");

                singleplayer.getServer().runOnServer(server -> {
                    Charter bronze = Charters.findByName(server, BRONZE_HANDS).orElseThrow();
                    if (TestMoney.deposit(server, bronze.id(), 10_000).isPresent()) {
                        throw new AssertionError("the deposit should succeed");
                    }
                });
                ClientWait.until(
                        context,
                        "the deposit moving Bronze Hands to the top",
                        client -> names(client).getFirst().equals(BRONZE_HANDS));

                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    if (!(TestLayers.level(server, 1).getEntity(pod[0]) instanceof PodEntity seat)
                            || !player.startRiding(seat)) {
                        throw new AssertionError("the player could not mount the pod");
                    }
                });
                ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
                expectClearOrGoneSeated(context);
                window(context, NARROW);
                expectSteppedAsideSeatedOnTheNarrowestGui(context);
                window(context, WIDE);
                expectDrawnSeatedWhereItFits(context);
                window(context, SMALLEST);

                singleplayer
                        .getServer()
                        .runOnServer(server ->
                                server.getPlayerList().getPlayers().getFirst().stopRiding());
                ClientWait.until(
                        context,
                        "the pilot out of the seat",
                        client -> ClientSession.player(client).getVehicle() == null);
                expectDrawnOnFoot(context, "out of the seat");

                singleplayer.getServer().runOnServer(server -> {
                    foundOffline(server, LONG_NAME, 9_999_999);
                    // Its debt takes a row of its own, so a long name and a big balance still fit.
                    if (TestMoney.borrow(
                                    server,
                                    Charters.findByName(server, LONG_NAME)
                                            .orElseThrow()
                                            .id(),
                                    10_000)
                            .isPresent()) {
                        throw new AssertionError("borrowing should succeed");
                    }
                    for (int crew = 1; crew <= MAX_ROWS - 2; crew++) {
                        foundOffline(server, "Crew " + crew, crew);
                    }
                });
                ClientWait.until(
                        context,
                        "more charters than the sidebar shows",
                        client -> names(client).size() > MAX_ROWS);
                expectALongNameAndManyRowsFit(context);
            } finally {
                CharterSidebarHud.setHidden(false);
            }
        }
    }

    private static void foundOffline(MinecraftServer server, String name, long balance) {
        if (Charters.found(server, UUID.randomUUID(), name).isPresent()) {
            throw new AssertionError("founding " + name + " should succeed");
        }
        Charter charter = Charters.findByName(server, name).orElseThrow();
        if (TestMoney.deposit(server, charter.id(), balance).isPresent()) {
            throw new AssertionError("funding " + name + " should succeed");
        }
    }

    /** The window {@code size} at GUI scale 2, once the GUI has its size. */
    private static void window(ClientGameTestContext context, int[] size) {
        context.getInput().resizeWindow(size[0], size[1]);
        context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
        ClientWait.until(
                context,
                "the GUI at scale 2 on " + size[0] + "x" + size[1],
                client -> client.getWindow().getGuiScale() == GUI_SCALE
                        && client.getWindow().getGuiScaledWidth() == size[0] / GUI_SCALE
                        && client.getWindow().getGuiScaledHeight() == size[1] / GUI_SCALE);
    }

    /** The rows' names on the client's sidebar, as vanilla orders them: highest score first. */
    private static List<String> names(Minecraft client) {
        Optional<Objective> objective = CharterSidebarHud.objective(client);
        if (objective.isEmpty()) {
            return List.of();
        }
        return objective.get().getScoreboard().listPlayerScores(objective.get()).stream()
                // Vanilla's order: highest score first, ties by holder, so a debt's row follows its charter's.
                .sorted(Comparator.comparingInt(PlayerScoreEntry::value)
                        .reversed()
                        .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER))
                .map(entry -> entry.ownerName().getString())
                .toList();
    }

    /** Clears what founding and boarding put on screen that the sidebar would step aside from. */
    private static void clearPopups(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            client.gui.hud.setOverlayMessage(Component.empty(), false);
        });
    }

    private static void expectDrawnOnFoot(ClientGameTestContext context, String when) {
        clearPopups(context);
        BufferedImage shot = ScreenInk.shot(context, "charter-sidebar-" + when.replace(' ', '-'));
        context.runOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            int scale = client.getWindow().getGuiScale();
            require(CharterSidebarHud.drawn(client, width, height), when + ": the sidebar draws");
            HudKeepClear.Rect box = CharterSidebarHud.box(client, width, height).orElseThrow();
            List<HudKeepClear.Rect> kept = HudKeepClear.rects(client, width, height).stream()
                    .filter(rect -> rect.what().equals(BOX))
                    .toList();
            require(
                    kept.equals(List.of(box)),
                    when + ": the box kept clear is the drawn box " + box + ", kept " + kept);
            int green = TextColor.GREEN.getValue();
            int inside = ScreenInk.count(shot, scale, green, box.x(), box.y(), box.width(), box.height());
            int left = ScreenInk.count(shot, scale, green, box.x() - 4, box.y(), 4, box.height());
            require(
                    inside > 0 && left == 0,
                    when + ": the money's green is inside the box " + box + " (" + inside + " pixels) and none of it"
                            + " left of it (" + left + ")");
            for (int[] gui : GUIS) {
                HudKeepClear.Rect at =
                        CharterSidebarHud.box(client, gui[0], gui[1]).orElseThrow();
                require(
                        at.x() >= 0 && at.y() >= 0 && at.right() <= gui[0] && at.bottom() <= gui[1],
                        when + ": the sidebar " + at + " stays inside the GUI " + gui[0] + " x " + gui[1]);
                List<String> clashes = VanillaHudRows.clashes(at, gui[0], gui[1]);
                require(
                        clashes.isEmpty(),
                        when + ": the sidebar " + at + " is clear of vanilla's rows on " + gui[0] + " x " + gui[1]
                                + ", runs into " + clashes);
            }
        });
    }

    private static void expectNotDrawn(ClientGameTestContext context, String when) {
        clearPopups(context);
        BufferedImage shot = ScreenInk.shot(context, "charter-sidebar-" + when.replace(' ', '-'));
        context.runOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            HudKeepClear.Rect box = CharterSidebarHud.box(client, width, height).orElseThrow();
            int green = TextColor.GREEN.getValue();
            int inside = ScreenInk.count(
                    shot, client.getWindow().getGuiScale(), green, box.x(), box.y(), box.width(), box.height());
            require(
                    !CharterSidebarHud.drawn(client, width, height) && inside == 0,
                    when + ": the sidebar draws nothing, found " + inside + " green pixels in " + box);
            require(
                    HudKeepClear.rects(client, width, height).stream()
                            .noneMatch(rect -> rect.what().equals(BOX)),
                    when + ": the sidebar keeps nothing clear");
        });
    }

    /**
     * Seated, on each GUI and the window's own: drawn and clear of everything else kept clear, or not drawn and keeping
     * nothing.
     */
    private static void expectClearOrGoneSeated(ClientGameTestContext context) {
        clearPopups(context);
        BufferedImage shot = ScreenInk.shot(context, "charter-sidebar-seated");
        context.runOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            if (!CharterSidebarHud.drawn(client, width, height)) {
                HudKeepClear.Rect box =
                        CharterSidebarHud.box(client, width, height).orElseThrow();
                int inside = ScreenInk.count(
                        shot,
                        client.getWindow().getGuiScale(),
                        TextColor.GREEN.getValue(),
                        box.x(),
                        box.y(),
                        box.width(),
                        box.height());
                require(inside == 0, "seated: a sidebar that steps aside leaves no green in " + box + ", " + inside);
            }
            int[][] sizes = {
                GUIS[0],
                GUIS[1],
                {client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()}
            };
            for (int[] gui : sizes) {
                List<HudKeepClear.Rect> rects = HudKeepClear.rects(client, gui[0], gui[1]);
                List<HudKeepClear.Rect> mine =
                        rects.stream().filter(rect -> rect.what().equals(BOX)).toList();
                if (CharterSidebarHud.drawn(client, gui[0], gui[1])) {
                    HudKeepClear.Rect box =
                            CharterSidebarHud.box(client, gui[0], gui[1]).orElseThrow();
                    require(mine.equals(List.of(box)), "seated: the drawn box " + box + " is kept clear, kept " + mine);
                    for (HudKeepClear.Rect other : rects) {
                        require(
                                other.what().equals(BOX) || !other.overlaps(box),
                                "seated: the sidebar " + box + " covers the " + other.what() + " " + other + " on "
                                        + gui[0] + " x " + gui[1]);
                    }
                } else {
                    require(mine.isEmpty(), "seated: a sidebar that steps aside keeps nothing clear, kept " + mine);
                }
            }
            require(
                    !CockpitHud.covers(client, GUIS[0][0], GUIS[0][1]).isEmpty(),
                    "seated: the cockpit is on screen, so the check above had something to clear");
        });
    }

    /**
     * Seated on the narrowest GUI, the sidebar's box meets the cockpit's (the scanner's bezel and plate), so it draws
     * nothing: no money green in its box, and nothing kept clear. This fails if {@code drawn()} stops asking what
     * else the HUD keeps clear. Then B twice (hide, show) says the accounts show again when the pilot leaves the pod.
     */
    private static void expectSteppedAsideSeatedOnTheNarrowestGui(ClientGameTestContext context) {
        clearPopups(context);
        BufferedImage shot = ScreenInk.shot(context, "charter-sidebar-seated-narrow");
        context.runOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            HudKeepClear.Rect box = CharterSidebarHud.box(client, width, height).orElseThrow();
            List<HudKeepClear.Rect> met = HudKeepClear.rects(client, width, height).stream()
                    .filter(rect -> rect.overlaps(box))
                    .toList();
            require(
                    !met.isEmpty(),
                    "seated on " + width + " x " + height + ": the sidebar " + box + " meets the cockpit");
            require(
                    !CharterSidebarHud.drawn(client, width, height),
                    "seated on " + width + " x " + height + ": the sidebar " + box + " steps aside from " + met);
            int inside = ScreenInk.count(
                    shot,
                    client.getWindow().getGuiScale(),
                    TextColor.GREEN.getValue(),
                    box.x(),
                    box.y(),
                    box.width(),
                    box.height());
            require(inside == 0, "seated on the narrowest GUI: no money green in " + box + ", found " + inside);
        });
        context.getInput().pressKey(CharterSidebarKeys.TOGGLE);
        ClientWait.until(context, "the sidebar hidden in the seat", client -> CharterSidebarHud.hidden());
        context.getInput().pressKey(CharterSidebarKeys.TOGGLE);
        ClientWait.until(context, "the sidebar shown in the seat", client -> !CharterSidebarHud.hidden());
        String line = context.computeOnClient(client -> overlayKey(client));
        require(
                line.equals("message.deepcharter.charter.sidebar_shown_seated"),
                "B in the seat, where the sidebar steps aside, says it shows when the pilot leaves; said " + line);
        ScreenInk.shot(context, "charter-sidebar-seated-stepped-aside");
    }

    /** Seated on a 640 x 360 GUI the sidebar fits under the scanner's bezel, and draws there, clear of the cockpit. */
    private static void expectDrawnSeatedWhereItFits(ClientGameTestContext context) {
        clearPopups(context);
        BufferedImage shot = ScreenInk.shot(context, "charter-sidebar-seated-fits");
        context.runOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            require(
                    CharterSidebarHud.drawn(client, width, height),
                    "seated on " + width + " x " + height + ": the sidebar draws, box "
                            + CharterSidebarHud.box(client, width, height));
            HudKeepClear.Rect box = CharterSidebarHud.box(client, width, height).orElseThrow();
            for (HudKeepClear.Rect other : HudKeepClear.rects(client, width, height)) {
                require(
                        other.what().equals(BOX) || !other.overlaps(box),
                        "seated: the sidebar " + box + " covers the " + other.what() + " " + other);
            }
            int inside = ScreenInk.count(
                    shot,
                    client.getWindow().getGuiScale(),
                    TextColor.GREEN.getValue(),
                    box.x(),
                    box.y(),
                    box.width(),
                    box.height());
            require(inside > 0, "seated where it fits: the money's green is in " + box);
        });
    }

    /**
     * With more charters than vanilla shows and the richest named with the most characters a name may have, of the
     * widest letter, at $9,999,999: the sidebar shows 15 rows, the name cut with an ellipsis, and on the narrowest GUI
     * its box stays inside the GUI and clear of the crosshair and vanilla's rows.
     */
    private static void expectALongNameAndManyRowsFit(ClientGameTestContext context) {
        clearPopups(context);
        ScreenInk.shot(context, "charter-sidebar-long-name-many-rows");
        context.runOnClient(client -> {
            String first = names(client).getFirst();
            require(
                    first.equals(CharterSidebar.shownName(LONG_NAME)) && first.endsWith("\u2026"),
                    "the longest name leads, cut with an ellipsis, read " + first);
            int[] gui = GUIS[0];
            HudKeepClear.Rect box =
                    CharterSidebarHud.box(client, gui[0], gui[1]).orElseThrow();
            HudKeepClear.Rect crosshair = AccountHud.crosshair(gui[0], gui[1]);
            require(
                    box.height() == (MAX_ROWS + 1) * 9 + 1,
                    "the sidebar is " + MAX_ROWS + " rows and the title high, box " + box);
            require(
                    !box.overlaps(crosshair)
                            && box.x() >= 0
                            && box.y() >= 0
                            && box.right() <= gui[0]
                            && box.bottom() <= gui[1],
                    "on " + gui[0] + " x " + gui[1] + " the sidebar " + box
                            + " stays inside the GUI and off the crosshair " + crosshair);
            List<String> clashes = VanillaHudRows.clashes(box, gui[0], gui[1]);
            require(clashes.isEmpty(), "the sidebar " + box + " runs into vanilla's " + clashes);
        });
    }

    /** The translation key of the line on the action bar now, or "" with none. */
    private static String overlayKey(Minecraft client) {
        Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
        return line != null && line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }
}
