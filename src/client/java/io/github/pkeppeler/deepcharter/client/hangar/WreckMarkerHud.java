package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.WreckMarkerLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.Waypoint;
import io.github.pkeppeler.deepcharter.hangar.WreckMarkerPayload;
import io.github.pkeppeler.deepcharter.hangar.WreckMarkerTogglePayload;
import io.github.pkeppeler.deepcharter.layer.Depth;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The marker toward the player's own wrecked Mole (#2262), on foot and in any seat. While the wreck is in view it is a
 * cross on the spot ({@link PlaceMarker}); otherwise it is a line under the objective line, in its words and arrow.
 * It shows what the server last said ({@link WreckMarkerPayload}) until
 * it says otherwise, so it survives a death and a change of level.
 */
public final class WreckMarkerHud {
    private static final Identifier LINE_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_line");
    private static final Identifier MARKER_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_marker");

    private static final Component NAME = Component.translatable("deepcharter.hangar.wreck_marker");

    /** Nearer than this across, in blocks, there is no way to turn: the wreck is under or over the player. */
    private static final int THERE = 3;

    /** A cross: the two diagonals, three pixels thick. */
    private static final PlaceMarker.Shape CROSS = (dx, dy, half) ->
            Math.abs(dx) <= half && Math.abs(dy) <= half && Math.abs(Math.abs(dx) - Math.abs(dy)) <= 1;

    private static final HudKeepClear.Source LINE_SOURCE = WreckMarkerHud::keepClear;

    private static Optional<WreckMarkerPayload.Spot> spot = Optional.empty();
    private static boolean switchedOn = true;

    private WreckMarkerHud() {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(WreckMarkerPayload.TYPE, (payload, context) -> {
            spot = payload.spot();
            switchedOn = payload.shown();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            spot = Optional.empty();
            switchedOn = true;
        });
        // hud-top-ok: the line and the cross place themselves by the keep-clear rects, the margin's strip among them
        HudElementRegistry.addLast(LINE_ID, WreckMarkerHud::extractLine);
        HudKeepClear.register(LINE_SOURCE);
        // Like the objective line, it places itself by the transmission panel and the sidebar, which do not ask it.
        HudKeepClear.yields(LINE_SOURCE);
        // keep-clear-ok: the cross moves with the view, so a popup that stepped round it would jump; the cross steps
        // round the HUD
        HudElementRegistry.addLast(MARKER_ID, WreckMarkerHud::extractMarker);
    }

    /** The wreck as the local player stands to it now; empty with none. */
    // test-seam: the client test reads the distances, which reach the screen only as glyphs
    public static Optional<PlaceMarker.Target> target(Minecraft client) {
        return spot.flatMap(wreck -> PlaceMarker.toward(
                client, NAME, WreckMarkerLook.current().color(), CROSS, wreck.x(), wreck.depth(), wreck.z()));
    }

    /**
     * The wreck while anything of the marker is to be shown: the one check over both the line and the cross. Nothing
     * is, and nothing has a place, while the player has switched it off, a screen is open or the HUD is hidden.
     */
    private static Optional<PlaceMarker.Target> shown(Minecraft client) {
        return switchedOn && client.gui.screen() == null && !client.gui.hud.isHidden()
                ? target(client)
                : Optional.empty();
    }

    /** The waypoint list: the player's wreck while there is one. */
    public static List<Waypoint> waypoints() {
        Minecraft client = Minecraft.getInstance();
        if (spot.isEmpty()) {
            return List.of();
        }
        return List.of(new Waypoint(
                NAME,
                WreckMarkerLook.current().color(),
                CROSS,
                target(client),
                // const-param: the game made this entry, so it is the player's neither to rename nor to remove
                false,
                false,
                switchedOn,
                // const-param: the only entry, so it is the followed one until #2289 adds the player's own
                true,
                () -> ClientPlayNetworking.send(new WreckMarkerTogglePayload())));
    }

    /** The cross on a GUI {@code guiWidth} x {@code guiHeight} as it draws now; empty while the line shows instead. */
    public static Optional<PlaceMarker.Placed> marker(Minecraft client, int guiWidth, int guiHeight) {
        return shown(client).flatMap(target -> cross(client, target, guiWidth, guiHeight));
    }

    private static Optional<PlaceMarker.Placed> cross(
            Minecraft client, PlaceMarker.Target target, int guiWidth, int guiHeight) {
        return PlaceMarker.place(
                client.font,
                client.gameRenderer.mainCamera(),
                target,
                guiWidth,
                guiHeight,
                PlaceMarker.avoid(client, guiWidth, guiHeight, LINE_SOURCE));
    }

    /**
     * The line's words for {@code target}, ending with the list's key: "← 30 m Your wrecked Mole, 80 m down [M]". Where
     * the key opens a map, which has no switch for the wreck until #2289, so it is left off.
     */
    // test-seam: the client test reads the arrow, which reaches the screen only as a glyph
    public static Component words(LocalPlayer player, PlaceMarker.Target target) {
        Component words = whereabouts(player, target);
        return ScannerViewKeys.OPEN.isUnbound() || ScannerViewScreen.opens(Minecraft.getInstance())
                ? words
                : Component.translatable(
                        "hud.deepcharter.marker.line.key", words, ScannerViewKeys.OPEN.getTranslatedKeyMessage());
    }

    private static Component whereabouts(LocalPlayer player, PlaceMarker.Target target) {
        Component name = target.level()
                ? target.name()
                : Component.translatable(
                        target.rise() > 0 ? "hud.deepcharter.marker.line.up" : "hud.deepcharter.marker.line.down",
                        target.name(),
                        Math.abs(target.rise()));
        if (target.across() < THERE) {
            if (target.level()) {
                return name;
            }
            return Component.translatable(
                    "hud.deepcharter.marker.line",
                    Component.translatable(
                            target.rise() > 0 ? "hud.deepcharter.marker.above" : "hud.deepcharter.marker.below"),
                    name);
        }
        return Component.translatable(
                "hud.deepcharter.marker.line",
                ObjectiveHud.arrow(
                        player, target.at().x() - player.getX(), target.at().z() - player.getZ(), target.across()),
                name);
    }

    /**
     * The line on a GUI {@code guiWidth} x {@code guiHeight}, directly under the objective line while there is one;
     * empty while the cross shows, while the objective line itself draws an arrow to this wreck, or when nothing has
     * room.
     */
    public static Optional<ObjectiveHud.Placed> line(Minecraft client, int guiWidth, int guiHeight) {
        LocalPlayer player = client.player;
        Optional<PlaceMarker.Target> target = shown(client)
                .filter(found -> cross(client, found, guiWidth, guiHeight).isEmpty());
        if (player == null || target.isEmpty()) {
            return Optional.empty();
        }
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(LINE_SOURCE, client, guiWidth, guiHeight);
        Optional<ObjectiveHud.Placed> objective = ObjectiveHud.place(client, guiWidth, guiHeight);
        // One arrow to one place: the objective line's words say what to do there, so they stand.
        if (objective.isPresent()
                && ObjectiveHud.arrowTarget(player)
                        .filter(to -> isTheWreck(client, to))
                        .isPresent()) {
            return Optional.empty();
        }
        objective.ifPresent(found -> avoid.add(found.box()));
        int under = objective
                .map(found -> found.box().bottom() + 1)
                .orElse(HudLook.current().objectiveMargin());
        Component words = words(player, target.get());
        return ObjectiveHud.layOut(client.font, "wreck line", words, avoid, under, under, guiWidth, guiHeight);
    }

    /** Whether {@code pos}, in the player's own level, is the wreck's block. */
    private static boolean isTheWreck(Minecraft client, BlockPos pos) {
        ClientLevel level = client.level;
        return level != null
                && spot.filter(wreck -> wreck.x() == pos.getX()
                                && wreck.z() == pos.getZ()
                                && wreck.depth() == Depth.of(level, pos.getY()))
                        .isPresent();
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        line(client, guiWidth, guiHeight).ifPresent(line -> into.add(line.box()));
    }

    private static void extractMarker(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        marker(client, graphics.guiWidth(), graphics.guiHeight())
                .ifPresent(marker -> PlaceMarker.draw(graphics, client.font, marker));
    }

    private static void extractLine(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        line(client, graphics.guiWidth(), graphics.guiHeight())
                .ifPresent(line -> ObjectiveHud.draw(graphics, client.font, line));
    }
}
