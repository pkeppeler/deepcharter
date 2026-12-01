package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.layer.HandRefusal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;

/**
 * The client's half of the swing rule ({@link HandBreak}, ADR 0131): a swing at a block the held item cannot break at
 * all is refused here, so no crack starts, and since the server never hears of it the client says why itself: the chat
 * line once a session, and the short reason on the action bar at most every few seconds while the player swings. A
 * swing the rule only slows goes on to the server, which says that line. It also gives a drill its tooltip: the layer
 * it cuts down to.
 */
final class HandBreakClient {
    /** The lines this session has said. Client thread only; a disconnect starts the session again. */
    private static final Set<String> TOLD = new HashSet<>();

    /** The game time the action bar last echoed a refusal, or -1; client thread only. */
    private static long lastEcho = -1;

    private HandBreakClient() {}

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
            if (HandBreak.echoDue(lastEcho, now)) {
                lastEcho = now;
                // action-bar: hint.deepcharter.pod_drill_only hint.deepcharter.too_hard_by_hand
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
