package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import java.util.List;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Whether the Hoist House's desk sells a plate: never one that could not be set down. */
public final class PadDesk {
    private PadDesk() {}

    /**
     * The end of the {@code message.deepcharter.pad.desk} key that says why {@code player} of {@code charter} is
     *    sold no
     * plate, or empty when they are. Never throws.
     */
    public static Optional<String> refusal(MinecraftServer server, ServerPlayer player, Charter charter) {
        OutpostData outposts = OutpostData.get(server);
        PadData data = PadData.get(server);
        if (!outposts.isReadable() || !data.isReadable()) {
            return Optional.of("unreadable");
        }
        List<OutpostData.Outpost> halls = outposts.all().stream()
                .filter(hall -> hall.charter().equals(charter.id()))
                .toList();
        if (halls.isEmpty()) {
            return Optional.of("no_outpost");
        }
        if (halls.stream().allMatch(hall -> data.of(charter.id(), hall.layer()).isPresent())) {
            return Optional.of("all_plated");
        }
        if (player.getInventory().contains(stack -> stack.is(PadRegistry.PLATE_ITEM))) {
            return Optional.of("carried");
        }
        if (charter.account() < PadTuning.DEFAULT.platePrice()) {
            return Optional.of("short");
        }
        return player.getInventory().getFreeSlot() < 0 ? Optional.of("pack_full") : Optional.empty();
    }
}
