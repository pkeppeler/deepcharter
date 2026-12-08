package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability.Status;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The outpost kit: used on the top of a block at the floor of a layer that takes it (layer 1, or layer 3 and below),
 * it unfolds the charter's outpost there ({@link OutpostBuilder}). A refused use tells the player why and keeps the
 * kit. A hall that leaks as built (the crust and rock the kit leaves in its floor's middle and ceiling hatch fall
 * short of layer 3's pressure) says so in the bar, and in chat with what leaks, where, and the fix.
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
            // action-bar: deepcharter.charter.refusal.not_on_a_charter message.deepcharter.outpost.served_from_above
            player.sendOverlayMessage(refusal.get());
            return InteractionResult.FAIL;
        }
        context.getItemInHand().consume(1, player);
        Optional<Component> leaks = leakLine(level, context.getClickedPos());
        // A leaking hall says so in the bar too: the bar fades, and a player who reads only it would see success.
        // action-bar: message.deepcharter.outpost.built message.deepcharter.outpost.built_leaking
        player.sendOverlayMessage(Component.translatable(
                leaks.isPresent() ? "message.deepcharter.outpost.built_leaking" : "message.deepcharter.outpost.built"));
        leaks.ifPresent(player::sendSystemMessage);
        return InteractionResult.SUCCESS;
    }

    /**
     * What the hall just built on {@code floor} leaks, where, and its fix, or empty when its shell holds for its depth.
     * The kit's plates hold every built layer, so the parts named are those it leaves as they were.
     */
    public static Optional<Component> leakLine(ServerLevel level, BlockPos floor) {
        Outpost hall = OutpostData.get(level.getServer())
                .enclosing(level.dimension(), floor.above())
                .orElseThrow(() -> new IllegalStateException("no hall recorded over " + floor + " after its build"));
        // The kit builds only in a layer, and a test pins a row to every built layer.
        Ratings required = OutpostHabitability.requiredAt(level, hall)
                .orElseThrow(() -> new IllegalStateException("no rating row at the hall " + hall));
        Status status = OutpostHabitability.of(level, hall, Optional.of(required));
        if (status.habitable()) {
            return Optional.empty();
        }
        Set<OutpostBuilder.ShellPart> parts = EnumSet.noneOf(OutpostBuilder.ShellPart.class);
        for (BlockPos pos : OutpostHabitability.shortBlocks(level, hall, required)) {
            parts.add(OutpostBuilder.partOf(hall.centre(), pos));
        }
        return Optional.of(Component.translatable(
                "message.deepcharter.outpost.built_leaks",
                RatingAxis.list(status.shortOn().stream().sorted().toList()),
                joined(parts.stream().map(OutpostBuilder.ShellPart::label).toList()),
                SlagBrick.BLOCK.getName()));
    }

    /** {@code parts} as words: "a", "a and b", "a, b and c". */
    private static Component joined(List<Component> parts) {
        MutableComponent line = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                line.append(i == parts.size() - 1 ? " and " : ", ");
            }
            line.append(parts.get(i));
        }
        return line;
    }
}
