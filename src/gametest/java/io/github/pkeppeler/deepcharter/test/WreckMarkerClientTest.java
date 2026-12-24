package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene.player;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointHud;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for #2262: the marker toward the player's wrecked Mole is a line under the objective line while the
 * wreck is out of view, on foot and in a pod, and a cross on the spot while it is in view; it says up for one above,
 * stays off the crosshair, the cockpit and the rest of the HUD at the narrowest GUI, stays after a respawn, comes back
 * after the world is reopened and goes when the Mole is restored.
 */
public class WreckMarkerClientTest implements FabricClientGameTest {
    private static final int NARROW_WIDTH = 320;
    private static final int NARROW_HEIGHT = 240;

    /** Blocks from the player south to the wreck, and down to it. */
    private static final int ACROSS = 20;

    private static final int DOWN = 40;

    /** The most GUI pixels between the icon and its label, so the two read as one thing. */
    private static final int LABEL_REACH = 30;

    private static final float SOUTH = 0f;
    private static final float NORTH = 180f;
    private static final float WEST = 90f;
    private static final float EAST = -90f;

    /** A heading that puts a wreck to the south beside the middle, clear of the block readout under the crosshair. */
    private static final float BESIDE_SOUTH = 24f;

    /** Degrees above the wreck to look so it lies in view, under the crosshair and above the bottom lines. */
    private static final float IN_VIEW_ABOVE = 8f;

    /** A MacBook's notch, in screen pixels. */
    private static final int NOTCH = 74;

    /** Degrees to look below the wreck so that it lies near the top of the view. */
    private static final float ABOVE_THE_WRECK = 26f;

    /** Degrees down to the wreck from the eye: atan of its drop over its distance, the eye counted in. */
    private static final float AT_WRECK = 63.5f;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        TestWorldSave save;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the world", client -> client.player != null && client.level != null);
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            context.runOnClient(
                    client -> require(WreckMarkerHud.target(client).isEmpty(), "a Mole that works is not marked"));
            context.runOnClient(client -> require(ClientWaypoints.rows(client).isEmpty(), "nothing to list yet"));
            theKeyOpensTheListWithNoScan(context); // on foot with nothing to list
            WreckMarkerScene.wreck(singleplayer, ground, ACROSS, DOWN);
            ClientWait.until(
                    context,
                    "the wreck's marker",
                    client -> WreckMarkerHud.target(client).isPresent());

            dieAndRespawn(context, singleplayer);

            look(context, singleplayer, ground, NORTH, 0f);
            context.runOnClient(client -> {
                PlaceMarker.Target target = WreckMarkerHud.target(client).orElseThrow();
                require(target.across() == ACROSS, "across is " + ACROSS + ", got " + target.across());
                require(Math.abs(target.rise() + DOWN) <= 1, "the wreck is " + DOWN + " down, got " + target.rise());
                requireLine(client, "↓ " + ACROSS + " m", "behind");
            });
            context.takeScreenshot("wreck-marker-behind");

            // A quarter turn either way off a deep wreck: the arrow says so, however far down it is.
            look(context, singleplayer, ground, WEST, 0f);
            context.runOnClient(client -> requireLine(client, "← " + ACROSS + " m", "facing west"));
            context.takeScreenshot("wreck-marker-sideways");
            look(context, singleplayer, ground, EAST, 0f);
            context.runOnClient(client -> requireLine(client, "→ " + ACROSS + " m", "facing east"));

            look(context, singleplayer, ground, BESIDE_SOUTH, AT_WRECK - IN_VIEW_ABOVE);
            context.runOnClient(client -> {
                require(
                        !cross(client).pointer(),
                        "a wreck in view is marked where it is: "
                                + cross(client).icon() + " avoid "
                                + HudKeepClear.rects(
                                        client,
                                        client.getWindow().getGuiScaledWidth(),
                                        client.getWindow().getGuiScaledHeight()));
                checkCross(client, "in view");
                require(
                        HudKeepClear.rects(client, NARROW_WIDTH, NARROW_HEIGHT).stream()
                                .noneMatch(rect -> rect.what().startsWith("marker")),
                        "popups do not step round the cross, which moves with the view");
            });
            context.takeScreenshot("wreck-marker-in-view");

            context.runOnClient(client -> client.gui.setScreen(new ChatScreen("", false)));
            context.runOnClient(client -> require(
                    WaypointHud.followedMarker(client, NARROW_WIDTH, NARROW_HEIGHT)
                                    .isEmpty()
                            && WaypointHud.line(client, NARROW_WIDTH, NARROW_HEIGHT)
                                    .isEmpty(),
                    "a screen open takes both away"));
            context.runOnClient(client -> client.gui.setScreen(null));

            look(context, singleplayer, ground, SOUTH, AT_WRECK);
            context.runOnClient(client -> {
                require(cross(client).pointer(), "a wreck under the crosshair is pointed at from beside it");
                checkCross(client, "under the crosshair");
            });
            context.takeScreenshot("wreck-marker-crosshair");

            theListHidesAndShowsIt(context, singleplayer, ground);
            oneArrowToTheWreck(context, singleplayer, ground);
            theTopMarginPushesAllOfItDown(context, singleplayer, ground);

            WreckMarkerScene.seat(context, singleplayer);
            theKeyOpensTheListWithNoScan(context); // in a pod without a scan
            context.runOnClient(client -> require(CockpitHud.seated(client).isPresent(), "the cockpit is up"));
            context.runOnClient(client -> require(
                    wreckWords(client).endsWith("[M]"), "the line names the key of the list: " + wreckWords(client)));
            for (float yaw : new float[] {SOUTH, WEST, NORTH, EAST}) {
                for (float pitch : new float[] {-60f, 0f, 30f, AT_WRECK, 89f}) {
                    singleplayer.getServer().runOnServer(server -> {
                        ServerPlayer player = player(server);
                        player.setYRot(yaw);
                        player.setXRot(pitch);
                        player.connection.teleport(player.getX(), player.getY(), player.getZ(), yaw, pitch);
                    });
                    context.runOnClient(client -> {
                        ClientSession.player(client).setYRot(yaw);
                        ClientSession.player(client).setXRot(pitch);
                    });
                    context.waitTicks(3);
                    context.runOnClient(client -> checkEither(client, "seated, yaw " + yaw + " pitch " + pitch));
                }
            }
            context.runOnClient(client -> {
                ClientSession.player(client).setYRot(WEST);
                ClientSession.player(client).setXRot(0f);
            });
            context.waitTicks(3);
            context.takeScreenshot("wreck-marker-seated");

            withMapMemoryTheKeyOpensTheMap(context, singleplayer);
            withAScanTheKeyOpensTheMap(context, singleplayer);

            BlockPos below = ground.below(DOWN * 2);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                player.stopRiding();
                room(player.level(), below);
                player.teleportTo(below.getX() + 0.5, below.getY(), below.getZ() + 0.5);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(10);
            context.runOnClient(client -> {
                PlaceMarker.Target target = WreckMarkerHud.target(client).orElseThrow();
                require(target.rise() > 0, "the wreck is above, got " + target.rise());
                require(
                        target.distance().getString().contains(target.rise() + " m up"),
                        "it says up: " + target.distance().getString());
                checkEither(client, "below the wreck");
            });
            context.takeScreenshot("wreck-marker-up");
            theLineSaysBelowOverTheWreck(context, singleplayer, ground);
            save = singleplayer.getWorldSave();
        }

        try (TestSingleplayerContext reopened = save.open()) {
            ClientWait.until(
                    context,
                    "the marker after a restart",
                    client -> WreckMarkerHud.target(client).isPresent());
            reopened.getServer().runOnServer(server -> {
                PodEntity mole = WreckMarkerScene.mole(server);
                Wrecks.restore(mole, mole.maxHull());
            });
            ClientWait.until(
                    context,
                    "the marker to go with the restore",
                    client -> WreckMarkerHud.target(client).isEmpty());
        }
    }

    /** The marker is still there after a death and a respawn; leaves the player in creative. */
    private static void dieAndRespawn(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            player.kill(player.level());
            require(player.isDeadOrDying(), "the player should be dead");
            player.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        });
        ClientWait.until(
                context,
                "the player back, with the marker",
                client -> client.player != null
                        && client.player.isAlive()
                        && WreckMarkerHud.target(client).isPresent());
        context.runOnClient(client -> client.gui.setScreen(null));
        singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.CREATIVE));
    }

    private static void look(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos at, float yaw, float pitch) {
        WreckMarkerScene.face(context, singleplayer, at, yaw, pitch);
        context.waitTicks(5);
    }

    private static void room(ServerLevel level, BlockPos floor) {
        for (BlockPos at : BlockPos.betweenClosed(floor.offset(-1, 0, -1), floor.offset(1, 2, 1))) {
            level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(floor.below(), Blocks.STONE.defaultBlockState());
    }

    /**
     * With a top margin set, the line stays under it with and without the objective line above, and a cross whose place
     * is near the top edge steps down under it, label and all.
     */
    private static void theTopMarginPushesAllOfItDown(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        context.runOnClient(client -> HudTop.pretendFullscreen(true));
        try {
            // With the objective line gone, nothing but the margin holds the other parts off the top edge.
            context.runOnClient(client -> ObjectiveHud.toggle());
            ClientWait.until(
                    context,
                    "the objective line hidden",
                    client -> ObjectiveHud.shown(client).isEmpty());
            // Looking well below the wreck puts its place high on the screen.
            look(context, singleplayer, ground, SOUTH, AT_WRECK + ABOVE_THE_WRECK);
            context.runOnClient(client -> {
                HudTop.option().set(0);
                int reach = Math.ceilDiv(NOTCH, client.getWindow().getGuiScale());
                require(cross(client).icon().y() < reach, "with no margin the cross sits near the top");
                HudTop.option().set(NOTCH);
                require(HudTop.margin(client) == reach, "the margin is " + reach + ", got " + HudTop.margin(client));
                require(
                        cross(client).icon().y() >= reach,
                        "the cross is under the margin " + cross(client).icon());
                require(
                        cross(client).label().orElseThrow().y() >= reach,
                        "so is its label " + cross(client).label());
            });
            look(context, singleplayer, ground, NORTH, 0f);
            context.runOnClient(client -> {
                HudTop.option().set(NOTCH);
                requireLineUnderTheMargin(client, "alone");
            });
            context.runOnClient(client -> ObjectiveHud.toggle());
            ClientWait.until(
                    context,
                    "the objective line back",
                    client -> ObjectiveHud.shown(client).isPresent());
            context.runOnClient(client -> {
                requireLineUnderTheMargin(client, "under the objective line");
                checkLine(client, "with a top margin");
            });
        } finally {
            context.runOnClient(client -> {
                HudTop.option().set(0);
                HudTop.pretendFullscreen(null);
            });
        }
    }

    private static void requireLineUnderTheMargin(Minecraft client, String when) {
        for (int[] size : sizes(client)) {
            HudKeepClear.Rect line = WaypointHud.line(client, size[0], size[1])
                    .orElseThrow(() -> new AssertionError("no line " + when))
                    .box();
            require(line.y() >= HudTop.margin(client), when + ": " + line + " is under the margin");
        }
    }

    /**
     * While the objective line draws an arrow to the wreck, the wreck's own line is left out and the cross stays; when
     * the objective line gives only the way down to it, or points elsewhere, the wreck's line is there. A hidden HUD
     * takes both away.
     */
    private static void oneArrowToTheWreck(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        look(context, singleplayer, ground, NORTH, 0f);
        BlockPos deep = WreckMarkerScene.molePos(singleplayer);
        WreckMarkerScene.objectiveAt(context, singleplayer, "Hook her to your tug", deep);
        context.runOnClient(client -> requireLine(client, "↓ " + ACROSS + " m", "the objective line says only down"));

        BlockPos level = ground.south(ACROSS);
        WreckMarkerScene.move(context, singleplayer, level);
        WreckMarkerScene.objectiveAt(context, singleplayer, "Hook her up", level);
        context.runOnClient(client -> {
            for (int[] size : sizes(client)) {
                require(
                        WaypointHud.line(client, size[0], size[1]).isEmpty(),
                        "the objective line's arrow is the only one to the wreck");
            }
        });
        context.takeScreenshot("wreck-marker-one-arrow");
        look(context, singleplayer, ground, BESIDE_SOUTH, 0f);
        context.runOnClient(client -> checkCross(client, "in view while the objective line points at it"));
        look(context, singleplayer, ground, NORTH, 0f);
        WreckMarkerScene.move(context, singleplayer, deep);
        WreckMarkerScene.objectiveAt(context, singleplayer, "Buy a tug", ground.north(ACROSS));
        look(context, singleplayer, ground, NORTH, 0f);
        context.runOnClient(client -> requireLine(client, "↓ " + ACROSS + " m", "objective elsewhere"));
        ClientChecks.withHudHidden(
                context,
                () -> context.runOnClient(client -> {
                    for (int[] size : sizes(client)) {
                        require(
                                WaypointHud.line(client, size[0], size[1]).isEmpty()
                                        && WaypointHud.followedMarker(client, size[0], size[1])
                                                .isEmpty(),
                                "a hidden HUD has no line and no cross");
                    }
                }));
    }

    private static String wreckWords(Minecraft client) {
        return WaypointHud.words(
                        ClientSession.player(client),
                        WreckMarkerHud.target(client).orElseThrow())
                .getString();
    }

    /** Map memory opens the explored map with no scanner fitted, whose button opens the list. */
    private static void withMapMemoryTheKeyOpensTheMap(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Versioned<PodComponents.State> before = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            Versioned<PodComponents.State> parts = pod.getAttachedOrCreate(PodComponents.STATE);
            ScannerPods.fit(server, player, pod, ComponentTrack.MAP_MEMORY, 1);
            return parts;
        });
        ClientWait.until(context, "Map memory's map to open", ScannerViewScreen::opens);
        context.runOnClient(client -> {
            require(!ScannerHud.hasMap(), "the pod should have no scan");
            require(
                    wreckWords(client).endsWith("[M]"),
                    "the line names the key of the map with the list's button: " + wreckWords(client));
        });
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the explored map closed", client -> client.gui.screen() == null);
        singleplayer
                .getServer()
                .runOnServer(server ->
                        TestEntities.vehicle(player(server), PodEntity.class).setAttached(PodComponents.STATE, before));
        ClientWait.until(context, "no map to open, the part taken out", client -> !ScannerViewScreen.opens(client));
        theKeyOpensTheListWithNoScan(context);
    }

    /** Aboard a pod with a scan, M opens the scan, whose button opens the list, and the list closes to it. */
    private static void withAScanTheKeyOpensTheMap(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            if (!(player.getVehicle() instanceof PodEntity pod)) {
                throw new AssertionError("the player should be seated");
            }
            ScannerPods.fit(server, player, pod, ComponentTrack.SCANNER, 1);
        });
        ClientWait.until(context, "a map to show", client -> ScannerHud.hasMap());
        context.runOnClient(client -> require(
                wreckWords(client).endsWith("[M]"),
                "the line names the key of the map with the list's button: " + wreckWords(client)));
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ScannerViewScreen.class);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** M on foot opens the list; its switch hides the line and the cross, and shows them again. */
    private static void theListHidesAndShowsIt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        look(context, singleplayer, ground, NORTH, 0f);
        WreckMarkerScene.openList(context);
        context.waitTicks(5);
        context.runOnClient(client -> {
            WaypointsScreen screen = ClientSession.screen(client, WaypointsScreen.class);
            WaypointRow entry = ClientWaypoints.rows(client).getFirst();
            require(entry.shown() && entry.followed() && entry.edit().isEmpty(), "the wreck's row");
            // The widest the row is ever asked to hold.
            Component widest = Component.translatable("hud.deepcharter.marker.down", 2000, 2000);
            require(
                    WaypointsScreen.rowFit(client.font, entry.name(), widest, screen.contentWidthOn(NARROW_WIDTH))
                                    .over()
                            <= 0,
                    "the row fits a " + NARROW_WIDTH + " wide GUI");
        });
        context.takeScreenshot("waypoints-shown");
        WreckMarkerScene.clickSwitch(context, false);
        context.waitTicks(3);
        context.takeScreenshot("waypoints-hidden");
        WreckMarkerScene.closeList(context);
        context.runOnClient(client -> {
            for (int[] size : sizes(client)) {
                require(
                        WaypointHud.line(client, size[0], size[1]).isEmpty()
                                && WaypointHud.followedMarker(client, size[0], size[1])
                                        .isEmpty(),
                        "a hidden wreck has no line and no cross");
            }
        });
        WreckMarkerScene.openList(context);
        WreckMarkerScene.clickSwitch(context, true);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ClientWait.until(context, "Esc to close the list", client -> client.gui.screen() == null);
    }

    private static void theKeyOpensTheListWithNoScan(ClientGameTestContext context) {
        WreckMarkerScene.openList(context);
        WreckMarkerScene.closeList(context);
    }

    private static void theLineSaysBelowOverTheWreck(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        look(context, singleplayer, ground.south(ACROSS), SOUTH, 0f);
        context.runOnClient(client -> requireLine(client, "Below you:", "over the wreck"));
    }

    private static List<int[]> sizes(Minecraft client) {
        return List.of(
                new int[] {
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()
                },
                new int[] {NARROW_WIDTH, NARROW_HEIGHT});
    }

    private static PlaceMarker.Placed cross(Minecraft client) {
        return WaypointHud.followedMarker(
                        client,
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight())
                .orElseThrow(() -> new AssertionError("no cross is drawn"));
    }

    /** The line, not the cross, shows and begins its words with {@code start}. */
    private static void requireLine(Minecraft client, String start, String when) {
        for (int[] size : sizes(client)) {
            require(WaypointHud.followedMarker(client, size[0], size[1]).isEmpty(), when + ": no cross out of view");
        }
        String words = WaypointHud.words(
                        ClientSession.player(client),
                        WreckMarkerHud.target(client).orElseThrow())
                .getString();
        require(words.startsWith(start), when + ": the line begins " + start + ", got " + words);
        checkLine(client, when);
    }

    /** Whichever of the two shows at this size is laid out as it must be; one of them always does. */
    private static void checkEither(Minecraft client, String when) {
        if (WaypointHud.followedMarker(
                        client,
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight())
                .isPresent()) {
            checkCross(client, when);
        } else {
            checkLine(client, when);
        }
    }

    /** At the window's own GUI and the narrowest, the line stands under the objective line, clear of the HUD. */
    private static void checkLine(Minecraft client, String when) {
        for (int[] size : sizes(client)) {
            if (WaypointHud.followedMarker(client, size[0], size[1]).isPresent()) {
                continue;
            }
            String at = when + " at " + size[0] + "x" + size[1];
            HudKeepClear.Rect line = WaypointHud.line(client, size[0], size[1])
                    .orElseThrow(() -> new AssertionError("no line " + at))
                    .box();
            ObjectiveHud.place(client, size[0], size[1])
                    .ifPresent(objective -> require(
                            line.y() >= objective.box().bottom()
                                    && line.y() <= objective.box().bottom() + 4,
                            at + ": " + line + " is not directly under " + objective.box()));
            requireClear(line, byName(client, size[0], size[1]), at);
            require(
                    HudKeepClear.rects(client, size[0], size[1]).contains(line),
                    at + ": popups keep clear of the line");
        }
    }

    /** At the window's own GUI and the narrowest, the cross and its label cover nothing they must not. */
    private static void checkCross(Minecraft client, String when) {
        for (int[] size : sizes(client)) {
            String at = when + " at " + size[0] + "x" + size[1];
            PlaceMarker.Placed placed = WaypointHud.followedMarker(client, size[0], size[1])
                    .orElseThrow(() -> new AssertionError("no cross " + at));
            require(WaypointHud.line(client, size[0], size[1]).isEmpty(), at + ": the line goes while the cross shows");
            HudKeepClear.Rect label = placed.label().orElseThrow(() -> new AssertionError("no label " + at));
            require(
                    gap(placed.icon(), label) <= LABEL_REACH,
                    at + ": the label " + label + " strays from its icon " + placed.icon());
            List<HudKeepClear.Rect> parts = byName(client, size[0], size[1]);
            ObjectiveHud.place(client, size[0], size[1]).ifPresent(objective -> parts.add(objective.box()));
            requireClear(placed.icon(), parts, at);
            requireClear(label, parts, at);
        }
    }

    /** The parts neither may cover, each found where it is drawn and not through the marker's own list. */
    private static List<HudKeepClear.Rect> byName(Minecraft client, int width, int height) {
        List<HudKeepClear.Rect> parts = new ArrayList<>();
        parts.add(AccountHud.crosshair(width, height));
        parts.addAll(CockpitHud.covers(client, width, height));
        AccountHud.placed(client, width, height).ifPresent(line -> parts.add(line.box()));
        // Vanilla's bottom lines, centred: the held item's name, which sits 14 lower for a player who cannot
        // be hurt, and the action bar.
        parts.add(new HudKeepClear.Rect("held item name", width / 2 - 91, height - 61, 182, 25));
        parts.add(new HudKeepClear.Rect("action bar", width / 2 - 160, height - 74, 320, 13));
        return parts;
    }

    private static void requireClear(HudKeepClear.Rect part, List<HudKeepClear.Rect> others, String at) {
        int width = at.endsWith(NARROW_WIDTH + "x" + NARROW_HEIGHT) ? NARROW_WIDTH : Integer.MAX_VALUE;
        require(part.x() >= 0 && part.y() >= 0 && part.right() <= width, at + ": " + part + " runs off the screen");
        for (HudKeepClear.Rect other : others) {
            require(!part.overlaps(other), at + ": " + part + " covers " + other);
        }
    }

    /** The pixels between two rects, on the worse axis; 0 when they touch or cross. */
    private static int gap(HudKeepClear.Rect a, HudKeepClear.Rect b) {
        int across = Math.max(a.x() - b.right(), b.x() - a.right());
        int down = Math.max(a.y() - b.bottom(), b.y() - a.bottom());
        return Math.max(0, Math.max(across, down));
    }
}
