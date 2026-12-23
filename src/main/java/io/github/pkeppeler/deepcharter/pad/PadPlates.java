package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import java.util.Optional;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * Where a pad plate may lie and who may lift it: one to a hall, in the hall of the setter's own charter, and only that
 * charter picks it up again.
 */
public final class PadPlates {
    private PadPlates() {}

    static void init() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            if (!state.is(PadRegistry.PLATE)
                    || !(level instanceof ServerLevel server)
                    || !(player instanceof ServerPlayer breaker)) {
                return true;
            }
            PadData data = PadData.get(server.getServer());
            if (!data.isReadable()) {
                return false;
            }
            boolean theirs = data.at(server.dimension(), pos)
                    .map(plate -> Charters.readableCharterOf(server.getServer(), breaker.getUUID())
                            .map(Charter::id)
                            .filter(plate.charter()::equals)
                            .isPresent())
                    // A plate on no record is anybody's to clear.
                    .orElse(true);
            if (!theirs) {
                breaker.sendOverlayMessage(Component.translatable("message.deepcharter.pad.plate.not_yours"));
            }
            return theirs;
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (state.is(PadRegistry.PLATE) && level instanceof ServerLevel server) {
                PadData data = PadData.get(server.getServer());
                if (data.isReadable()) {
                    data.at(server.dimension(), pos).ifPresent(plate -> data.forget(plate.charter(), plate.layer()));
                }
            }
        });
    }

    /** Why {@code player} cannot set a plate at {@code pos}, or empty. */
    static Optional<Component> refusal(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Optional<CharterId> charter =
                Charters.readableCharterOf(level.getServer(), player.getUUID()).map(Charter::id);
        if (charter.isEmpty()) {
            return line("no_charter");
        }
        PadData data = PadData.get(level.getServer());
        OutpostData outposts = OutpostData.get(level.getServer());
        if (!data.isReadable() || !outposts.isReadable()) {
            return line("unreadable");
        }
        Optional<OutpostData.Outpost> hall = outposts.enclosing(level.dimension(), pos)
                .filter(outpost -> outpost.charter().equals(charter.get()));
        if (hall.isEmpty()) {
            return line("not_your_hall");
        }
        // The hall's floor is left open in the middle for the next dive, and a plate there would go down with it.
        BlockPos middle = hall.get().centre();
        if (Math.abs(pos.getX() - middle.getX()) <= 1 && Math.abs(pos.getZ() - middle.getZ()) <= 1) {
            return line("pit");
        }
        // The kit stands the pump here (OutpostBuilder): a plate out of its reach could not be pressed from.
        BlockPos pump = hall.get().centre().offset(-2, 1, -4);
        double dx = pos.getX() - pump.getX();
        double dz = pos.getZ() - pump.getZ();
        if (Math.sqrt(dx * dx + dz * dz) > PadTuning.DEFAULT.plateFromPump()) {
            return line("too_far");
        }
        boolean standing = data.of(charter.get(), hall.get().layer())
                .filter(plate -> isThere(level.getServer().getLevel(plate.dimension()), plate.pos()))
                .isPresent();
        return standing ? line("has_one") : Optional.empty();
    }

    /** Records the plate {@code player} has just set down at {@code pos}, which {@link #refusal} allowed. */
    static void record(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        OutpostData.Outpost hall = OutpostData.get(level.getServer())
                .enclosing(level.dimension(), pos)
                .orElseThrow(() -> new IllegalStateException("a plate went down outside every hall at " + pos));
        PadData.get(level.getServer())
                .put(new PadData.Plate(hall.charter(), hall.layer(), level.dimension(), pos.immutable()));
    }

    /** True when the plate still lies at {@code pos}. Loads the chunk. */
    static boolean isThere(@Nullable ServerLevel level, BlockPos pos) {
        return level != null && level.getBlockState(pos).is(PadRegistry.PLATE);
    }

    private static Optional<Component> line(String key) {
        return Optional.of(Component.translatable("message.deepcharter.pad.plate." + key));
    }
}
