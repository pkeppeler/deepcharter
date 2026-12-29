package io.github.pkeppeler.deepcharter.creature.boss;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;

/**
 * Counts the blows of one fight. A blow is a share of the whole for each charter there, on its own count, so that who
 * joins or leaves changes what is left fairly, and a fight is over when every charter there is done with it.
 */
public final class BossBlows {
    /** A share this near the whole counts as the whole: it is a sum of shares. */
    private static final float WHOLE = 0.999f;

    private final Function<MinecraftServer, ? extends BossData> data;
    /** How far people of no charter have driven it off, for as long as this fight lasts: it is kept nowhere. */
    private float strangers;

    public BossBlows(Function<MinecraftServer, ? extends BossData> data) {
        this.data = data;
    }

    /** What a blow came to. */
    public static final class Struck {
        private final boolean over;
        private final boolean overForCharters;
        private final Map<CharterId, Integer> left;
        private final int most;

        private Struck(boolean over, boolean overForCharters, Map<CharterId, Integer> left, int most) {
            this.over = over;
            this.overForCharters = overForCharters;
            this.left = Map.copyOf(left);
            this.most = most;
        }

        /** Whether everyone there is done with it. */
        public boolean over() {
            return over;
        }

        /** Whether every charter there is done with it, and there is one: whoever has none may not be. */
        public boolean overForCharters() {
            return overForCharters;
        }

        /** The blows left as {@code player} is told them: a crew that is done with it fights on for the others. */
        public int leftFor(MinecraftServer server, ServerPlayer player) {
            int theirs = charterOf(server, player)
                    .map(charter -> left.getOrDefault(charter, 0))
                    .orElse(0);
            return theirs > 0 ? theirs : most;
        }
    }

    /** One blow of {@code whole} for every charter of {@code crew}, which is never empty. */
    public Struck strike(MinecraftServer server, List<ServerPlayer> crew, int whole) {
        return strike(server, crew, Optional.empty(), whole);
    }

    /**
     * One blow of {@code whole} for every charter of {@code crew}, and for {@code setter}, whose blow it is, wherever
     * its people are by now. With neither it is the blow of one of no charter who has gone.
     */
    public Struck strike(MinecraftServer server, List<ServerPlayer> crew, Optional<CharterId> setter, int whole) {
        float share = 1f / whole;
        boolean over = true;
        // A blow with nobody there and nobody's charter behind it is some stranger's who has gone: paid for, it counts.
        boolean strangersHere = crew.isEmpty() && setter.isEmpty();
        Set<CharterId> charters = new LinkedHashSet<>();
        setter.ifPresent(charters::add);
        for (ServerPlayer player : crew) {
            Optional<CharterId> charter = charterOf(server, player);
            strangersHere |= charter.isEmpty();
            charter.ifPresent(charters::add);
        }
        Map<CharterId, Integer> left = new HashMap<>();
        BossData records = data.apply(server);
        for (CharterId id : charters) {
            records.change(id, record -> new BossData.Record(add(record.driven(), share), record.heard()));
            float driven = records.recordOf(id).driven();
            left.put(id, left(driven, whole));
            over &= driven >= 1;
        }
        boolean overForCharters = over && !charters.isEmpty();
        if (strangersHere) {
            strangers = add(strangers, share);
            over &= strangers >= 1;
        }
        int most = Math.max(
                left.values().stream().mapToInt(Integer::intValue).max().orElse(0),
                strangersHere ? left(strangers, whole) : 0);
        return new Struck(over, overForCharters, left, most);
    }

    /** How far {@code player}'s charter has driven it off, or those of no charter have in this fight. */
    public float driven(MinecraftServer server, ServerPlayer player) {
        return charterOf(server, player)
                .map(charter -> data.apply(server).recordOf(charter).driven())
                .orElse(strangers);
    }

    /** The blows left of {@code whole} for one that is {@code driven} off so far. */
    public static int left(float driven, int whole) {
        return Mth.ceil((1 - driven) * whole - 0.01f);
    }

    private static float add(float driven, float share) {
        float sum = driven + share;
        return sum >= WHOLE ? 1f : sum;
    }

    private static Optional<CharterId> charterOf(MinecraftServer server, ServerPlayer player) {
        return Charters.readableCharterOf(server, player.getUUID()).map(Charter::id);
    }
}
