package io.github.pkeppeler.deepcharter.creature.boss;

import com.google.common.collect.MapMaker;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Says why what a boss guards is not to be had yet: in the chat, since the fight that asking wakes writes its warning on
 * the action bar a tick later. Not the same again within {@link #AGAIN_TICKS}: a held button asks often. Server thread
 * only.
 */
public final class BossRefusals {
    /** Ticks between two refusals in the same words. */
    private static final int AGAIN_TICKS = 60;

    private record Refusal(Component why, long at) {}

    /** What each person was last told. */
    private final Map<ServerPlayer, Refusal> told = new MapMaker().weakKeys().makeMap();

    public void tell(ServerPlayer taker, Component why) {
        long now = taker.level().getGameTime();
        Refusal last = told.get(taker);
        if (last == null || !last.why().equals(why) || now - last.at() >= AGAIN_TICKS) {
            told.put(taker, new Refusal(why, now));
            taker.sendSystemMessage(why);
        }
    }
}
