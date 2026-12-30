package io.github.pkeppeler.deepcharter.test.support;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.wreck.CrawlerData;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;

/** What the server tests of Roz's Crawler (#713) stage: a player, a record of her wreck and who has it at home. */
public final class CrawlerStaging {
    /** The wrecks that stand at the hangar for a test, which keeps its own out of the town's bay. */
    private static final Set<UUID> HOME = ConcurrentHashMap.newKeySet();

    static {
        WreckEvents.AT_HOME.register((server, pod, level, pos) -> HOME.contains(pod));
    }

    private CrawlerStaging() {}

    public static MockPlayer player(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.CREATIVE);
        return mock;
    }

    public static void atHangar(PodEntity wreck) {
        HOME.add(wreck.getUUID());
    }

    public static void notAtHangar(PodEntity wreck) {
        HOME.remove(wreck.getUUID());
    }

    /**
     * The world's record with {@code wreck} set at Checkpoint in {@code level}, away from it since {@code taken}, and
     * last on the cable of {@code broughtBy}.
     */
    public static CrawlerData away(ServerLevel level, PodEntity wreck, long taken, Optional<CharterId> broughtBy) {
        JsonObject find = new JsonObject();
        find.addProperty("wreck", wreck.getStringUUID());
        find.addProperty("taken", taken);
        JsonObject set = new JsonObject();
        set.add(level.dimension().identifier().toString(), find);
        JsonObject saved = CrawlerData.CODEC
                .encodeStart(JsonOps.INSTANCE, new CrawlerData())
                .getOrThrow()
                .getAsJsonObject();
        saved.add("set", set);
        broughtBy.ifPresent(charter -> {
            JsonObject by = new JsonObject();
            by.addProperty(charter.value().toString(), wreck.getStringUUID());
            saved.add("brought", by);
        });
        return CrawlerData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
    }
}
