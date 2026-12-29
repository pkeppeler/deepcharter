package io.github.pkeppeler.deepcharter.creature;

import net.minecraft.world.entity.player.Player;

/**
 * Tells a player's own client that something has hold of them ({@link PlayerHolds#any}), for what waits on the client
 * meanwhile (#2752), so a new creature needs no code there.
 */
public final class HeldFlag {
    private static final SyncedFlag HELD = new SyncedFlag("held", PlayerHolds::any);

    private HeldFlag() {}

    /** Whether the server has said that something holds {@code player}. Both sides. */
    public static boolean on(Player player) {
        return HELD.on(player);
    }

    static void init() {
        HELD.init();
    }
}
