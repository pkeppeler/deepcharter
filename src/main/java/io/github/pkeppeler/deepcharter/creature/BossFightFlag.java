package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.creature.boss.BossFights;
import net.minecraft.world.entity.player.Player;

/**
 * Tells a player's own client that a woken boss's fight is with them ({@link BossFights#any}), so that a story message
 * does not lie over its warning (#2804). It says nothing of a hold, which is {@link HeldFlag}'s.
 */
public final class BossFightFlag {
    private static final SyncedFlag IN_FIGHT = new SyncedFlag("boss_fight", BossFights::any);

    private BossFightFlag() {}

    /** Whether the server has said that a boss's fight is with {@code player}. Both sides. */
    public static boolean on(Player player) {
        return IN_FIGHT.on(player);
    }

    static void init() {
        IN_FIGHT.init();
    }
}
