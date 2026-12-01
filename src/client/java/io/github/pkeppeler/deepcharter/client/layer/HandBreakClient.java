package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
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
 * all is refused here, so no crack starts, and since the server never hears of it the client says why itself, each
 * line once a session. A swing the rule only slows goes on to the server, which says that line. It also gives a drill
 * its tooltip: the layer it cuts down to.
 */
final class HandBreakClient {
    /** The lines this session has said. Client thread only; a disconnect starts the session again. */
    private static final Set<String> TOLD = new HashSet<>();

    private HandBreakClient() {}

    static void init() {
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            // The event is shared with an integrated server, which runs its own swings through it.
            if (!level.isClientSide()) {
                return InteractionResult.PASS;
            }
            Optional<String> refusal = HandBreak.refusalKey(player, level, pos, level.getBlockState(pos));
            if (refusal.isEmpty()) {
                return InteractionResult.PASS;
            }
            if (TOLD.add(refusal.get())) {
                player.sendSystemMessage(Component.translatable(refusal.get()));
            }
            return InteractionResult.FAIL;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> TOLD.clear());
        // A drill says how deep it cuts, so the buyer knows before the rock refuses it.
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> HandDrill.of(stack)
                .ifPresent(drill -> {
                    lines.add(Component.translatable(
                            "tooltip.deepcharter.hand_drill.reach", drill.tier().reach()));
                    lines.add(Component.translatable("tooltip.deepcharter.hand_drill.not_crust"));
                }));
    }
}
