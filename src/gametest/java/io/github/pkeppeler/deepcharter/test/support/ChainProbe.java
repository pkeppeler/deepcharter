package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Where the links of a bursting chain let out their puffs, in order (#1206). Render thread only. Test code only. */
public final class ChainProbe {
    private static final List<Vec3> POPS = new ArrayList<>();

    private ChainProbe() {}

    public static void popped(Vec3 at) {
        POPS.add(at);
    }

    public static List<Vec3> pops() {
        return List.copyOf(POPS);
    }
}
