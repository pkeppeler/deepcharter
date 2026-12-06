package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.layer.HandRefusal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.InteractionResult;

/**
 * The client's half of the swing rule ({@link HandBreak}, ADR 0131): a swing at a block the held item cannot break at
 * all is refused here, so no crack starts, and since the server never hears of it the client says why itself: the chat
 * line once a session, and the short reason on the action bar at most every few seconds while the player swings, and
 * only when neither the crosshair readout already says it nor another line is still on the bar. A
 * swing the rule only slows goes on to the server, which says that line. It also gives a drill its tooltip: the layer
 * it cuts down to.
 */
final class HandBreakClient {
    /** The lines this session has said. Client thread only; a disconnect starts the session again. */
    private static final Set<String> TOLD = new HashSet<>();

    /** The game time the action bar last echoed a refusal, or -1; client thread only. */
    private static long lastEcho = -1;

    private HandBreakClient() {}

    /** True when the crosshair readout already shows {@code refusal}'s reason, so the bar need not say it too. */
    private static boolean readoutSays(HandRefusal refusal) {
        return BlockReadoutHud.shown()
                .flatMap(readout -> readout.hint())
                .filter(hint -> hint.getContents() instanceof TranslatableContents translatable
                        && translatable.getKey().equals(refusal.hint()))
                .isPresent();
    }

    /** The lang key of the line on the action bar while it still shows, or the line itself for a literal one. */
    private static Optional<String> liveLine() {
        HudOverlayAccess hud = (HudOverlayAccess) Minecraft.getInstance().gui.hud;
        Component line = hud.deepcharter$overlayMessage();
        if (line == null || hud.deepcharter$overlayMessageTime() <= 0) {
            return Optional.empty();
        }
        return Optional.of(
                line.getContents() instanceof TranslatableContents translatable
                        ? translatable.getKey()
                        : line.getString());
    }

    static void init() {
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            // The event is shared with an integrated server, which runs its own swings through it.
            if (!level.isClientSide()) {
                return InteractionResult.PASS;
            }
            Optional<HandRefusal> refusal = HandBreak.refusal(player, level, pos, level.getBlockState(pos));
            if (refusal.isEmpty()) {
                return InteractionResult.PASS;
            }
            if (TOLD.add(refusal.get().chat())) {
                player.sendSystemMessage(Component.translatable(refusal.get().chat()));
            }
            long now = level.getGameTime();
            if (HandBreak.echoDue(refusal.get(), lastEcho, now, readoutSays(refusal.get()), liveLine())) {
                lastEcho = now;
                // action-bar: hint.deepcharter.pod_drill_only hint.deepcharter.too_hard_by_hand
                // action-bar: hint.deepcharter.buried_scrap_pod_drill
                // action-bar: hint.deepcharter.beyond_drill hint.deepcharter.beyond_every_drill
                player.sendOverlayMessage(Component.translatable(refusal.get().hint()));
            }
            return InteractionResult.FAIL;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            TOLD.clear();
            lastEcho = -1;
        });
        // A drill says how deep it cuts, so the buyer knows before the rock refuses it.
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> HandDrill.of(stack)
                .ifPresent(drill -> {
                    lines.add(Component.translatable(
                            "tooltip.deepcharter.hand_drill.reach", drill.tier().reach()));
                    lines.add(Component.translatable("tooltip.deepcharter.hand_drill.not_crust"));
                }));
    }
}
