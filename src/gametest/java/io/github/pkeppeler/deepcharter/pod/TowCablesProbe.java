package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;

/** Gives the tests in other packages the world's {@link TowCables}. */
public final class TowCablesProbe {
    private TowCablesProbe() {}

    /** Writes a line, whether or not there is such a cable. */
    public static void put(MinecraftServer server, UUID towed, UUID tower, GlobalPos at, GlobalPos from) {
        TowCables.readable(server).orElseThrow().put(new TowCables.Cable(towed, tower, at, from, false));
    }

    /** Where the pod on a cable was last seen. */
    public static Optional<GlobalPos> at(MinecraftServer server, UUID towed) {
        return TowCables.readable(server).orElseThrow().of(towed).map(TowCables.Cable::at);
    }

    /** Where the tower of the pod on a cable was last seen. */
    public static Optional<GlobalPos> from(MinecraftServer server, UUID towed) {
        return TowCables.readable(server).orElseThrow().of(towed).map(TowCables.Cable::from);
    }

    /** What the server's stop does. */
    public static void stop(MinecraftServer server) {
        PodTowing.noteLoaded(server);
    }

    public static boolean holds(MinecraftServer server, UUID towed) {
        return TowCables.readable(server).orElseThrow().of(towed).isPresent();
    }

    /** Runs {@code body} on the cables as a restart leaves them: saved, and read again. */
    public static void afterRestart(MinecraftServer server, Runnable body) {
        Tag saved = TowCables.CODEC
                .encodeStart(NbtOps.INSTANCE, TowCables.readable(server).orElseThrow())
                .getOrThrow();
        WorldData.with(
                server,
                TowCables.TYPE,
                TowCables.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow(),
                body);
    }

    /** Runs {@code paths} with cables this build cannot read, which none of them may throw on or change. */
    public static void unreadable(GameTestHelper helper, Map<String, Runnable> paths) {
        UnreadableChecks.assertSavedDataNoThrow(
                helper, "tow cables", helper.getLevel().getServer(), TowCables.TYPE, paths);
    }
}
