package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.hangar.WreckMarkerPayload;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/**
 * The marker toward the player's own wrecked Mole (#2262), on foot and in any seat: it shows what the server last
 * said ({@link WreckMarkerPayload}) until it says otherwise, so it survives a death and a change of level.
 */
public final class WreckMarkerHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_marker");

    /** Vanilla's hotbar and status rows, which the marker steps round as it does the mod's own parts. */
    private static final int HOTBAR_HALF = 91;

    private static final int STATUS_HEIGHT = 49;

    /** Kept clear round the crosshair, on top of its own size. */
    private static final int CROSSHAIR_ROOM = 2;

    private static final HudKeepClear.Source SOURCE = WreckMarkerHud::keepClear;

    private static Optional<WreckMarkerPayload.Spot> spot = Optional.empty();

    private WreckMarkerHud() {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(
                WreckMarkerPayload.TYPE, (payload, context) -> spot = payload.spot());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> spot = Optional.empty());
        HudElementRegistry.addLast(ID, WreckMarkerHud::extract);
        HudKeepClear.register(SOURCE);
        // Nothing moves aside for it: it is the part that steps round the others.
        HudKeepClear.yields(SOURCE);
    }

    /** The wreck as the local player stands to it now; empty with none, or in a level outside the layer chain. */
    // test-seam: the client test reads the distances, which reach the screen only as glyphs
    public static Optional<PlaceMarker.Target> target(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null
                || level == null
                || !(LayerChain.isCampaign(level)
                        || LayerChain.bandAt(level, player.getBlockY()).isPresent())) {
            return Optional.empty();
        }
        return spot.map(wreck -> {
            int rise = Depth.of(level, player.getBlockY()) - wreck.depth();
            double dx = wreck.x() + 0.5 - player.getX();
            double dz = wreck.z() + 0.5 - player.getZ();
            return new PlaceMarker.Target(
                    Component.translatable("deepcharter.hangar.wreck_marker"),
                    MarkerLook.current().wreckColor(),
                    new Vec3(wreck.x() + 0.5, player.getBlockY() + rise + 0.5, wreck.z() + 0.5),
                    (int) Math.round(Math.hypot(dx, dz)),
                    rise);
        });
    }

    /** The marker on a GUI {@code guiWidth} x {@code guiHeight} as it draws now. */
    public static Optional<PlaceMarker.Placed> placed(Minecraft client, int guiWidth, int guiHeight) {
        return target(client)
                .flatMap(target -> PlaceMarker.place(
                        client.font,
                        client.gameRenderer.mainCamera(),
                        target,
                        guiWidth,
                        guiHeight,
                        avoid(client, guiWidth, guiHeight)));
    }

    /** Everything the marker steps round: the crosshair, the mod's HUD and, on foot, vanilla's hotbar and rows. */
    // test-seam: the client test checks the marker against everything it must not cover
    public static List<HudKeepClear.Rect> avoid(Minecraft client, int guiWidth, int guiHeight) {
        // Not rects(): the parts that step aside for a placing part are asked here by name, so none asks back.
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(SOURCE, client, guiWidth, guiHeight);
        ObjectiveHud.place(client, guiWidth, guiHeight).ifPresent(line -> avoid.add(line.box()));
        CharterSidebarHud.box(client, guiWidth, guiHeight).ifPresent(avoid::add);
        avoid.add(AccountHud.crosshair(guiWidth, guiHeight).grow(CROSSHAIR_ROOM));
        // Seated, the cockpit hides vanilla's status rows and registers the hotbar itself.
        if (CockpitHud.seated(client, guiWidth, guiHeight).isEmpty()) {
            avoid.add(new HudKeepClear.Rect(
                    "hotbar", guiWidth / 2 - HOTBAR_HALF, guiHeight - STATUS_HEIGHT, 2 * HOTBAR_HALF, STATUS_HEIGHT));
        }
        return avoid;
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        placed(client, guiWidth, guiHeight).ifPresent(marker -> {
            into.add(marker.icon());
            marker.label().ifPresent(into::add);
        });
    }

    private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        placed(client, graphics.guiWidth(), graphics.guiHeight())
                .ifPresent(marker -> PlaceMarker.draw(graphics, client.font, marker));
    }
}
