package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.world.level.Level;

/**
 * Where the Company lets a crew work (#930): down to the floor of layer {@value #LAST_LAYER}, in every act and for
 * every charter. It never moves, so what a crew has dug above it stays its own. Below it the altimeter says how far
 * past it they are, and in act 3 the Chairman's machines come. Either side: it is worked out from the level alone.
 */
public final class AuthorisedArea {
    private static final int LAST_LAYER = 5;

    private AuthorisedArea() {}

    /** How many metres {@code y} is below the area; 0 inside it and in a level that is no part of the chain. */
    public static int metresPast(Level level, int y) {
        if (!LayerChain.isCampaign(level) && LayerChain.layerAt(level, y).isEmpty()) {
            return 0;
        }
        // The next layer starts where this one ends, also where none is built yet.
        return Math.max(0, Depth.of(level, y) - LayerChain.topDepth(level, LAST_LAYER + 1));
    }
}
