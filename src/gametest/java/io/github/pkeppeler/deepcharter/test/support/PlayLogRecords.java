package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.playlog.PlayLogData;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** What the play log still holds about a player, read from its saved form (#2317). */
public final class PlayLogRecords {
    private PlayLogRecords() {}

    /** The entries of {@code list}, {@code dives} or {@code losses}, whose pilot is {@code pilot}. */
    public static List<CompoundTag> of(MinecraftServer server, String list, ServerPlayer pilot) {
        CompoundTag saved = (CompoundTag) PlayLogData.CODEC
                .encodeStart(NbtOps.INSTANCE, PlayLogData.get(server))
                .getOrThrow();
        String id = pilot.getUUID().toString();
        return saved.getCompoundOrEmpty("log").getListOrEmpty(list).stream()
                .map(entry -> (CompoundTag) entry)
                .filter(entry -> entry.getStringOr("pilot", "").equals(id))
                .toList();
    }
}
