package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability.Status;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The outpost kit: used on the top of a block at the floor of a layer that takes it ({@link OutpostBuilder#takesKit}),
 * it unfolds the charter's outpost there ({@link OutpostBuilder}). A refused use tells the player why and keeps the
 * kit. A hall that leaks as built (the crust and rock the kit leaves in its pit and hatch fall short of layer 3's
 * pressure) says so in chat, with what leaks and the fix.
 */
public final class OutpostKit extends Item {
    OutpostKit(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)
                || !(context.getPlayer() instanceof ServerPlayer player)) {
            // The server decides; the client only shows the swing.
            return InteractionResult.SUCCESS;
        }
        Optional<Component> refusal =
                OutpostBuilder.build(player, level, context.getClickedPos(), context.getClickedFace());
        if (refusal.isPresent()) {
            // action-bar: message.deepcharter.outpost.not_here message.deepcharter.outpost.not_on_top
            // action-bar: message.deepcharter.outpost.unreadable message.deepcharter.outpost.has_one
            // action-bar: message.deepcharter.outpost.overlaps message.deepcharter.outpost.no_room_above
            // action-bar: message.deepcharter.outpost.blocked message.deepcharter.outpost.not_floor
            // action-bar: message.deepcharter.outpost.occupied message.deepcharter.outpost.occupied_items
            // action-bar: deepcharter.charter.refusal.not_on_a_charter
            player.sendOverlayMessage(refusal.get());
            return InteractionResult.FAIL;
        }
        context.getItemInHand().consume(1, player);
        player.sendOverlayMessage(Component.translatable("message.deepcharter.outpost.built"));
        leakLine(level, context.getClickedPos().above()).ifPresent(player::sendSystemMessage);
        return InteractionResult.SUCCESS;
    }

    /**
     * What the hall just built round {@code inside} leaks, and its fix, or empty when its shell holds for its depth.
     */
    private static Optional<Component> leakLine(ServerLevel level, BlockPos inside) {
        Optional<Outpost> hall = OutpostData.get(level.getServer()).enclosing(level.dimension(), inside);
        if (hall.isEmpty()) {
            return Optional.empty();
        }
        Optional<Ratings> required = OutpostHabitability.requiredAt(level, hall.get());
        Status status = OutpostHabitability.of(level, hall.get(), required);
        if (status.habitable()) {
            return Optional.empty();
        }
        if (required.isEmpty()) {
            return Optional.of(Component.translatable("message.deepcharter.outpost.built_unrated"));
        }
        return Optional.of(Component.translatable(
                "message.deepcharter.outpost.built_leaks",
                RatingAxis.list(status.shortOn().stream().sorted().toList()),
                status.unrated()));
    }
}
