package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.Drifters;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A noise at a place, as loud as a drill, for a client test or a scene in which nobody walks or drills. It is a drill's
 * for a person in a seat and one of steps for a person on foot, so each is told the line the game has for them. What
 * {@link Drifters#listen} takes cannot be taken back, so this is registered once and silent until told. Test code only.
 */
public final class DrifterNoise {
    private record Place(ResourceKey<Level> dimension, Vec3 at) {}

    private static volatile @Nullable Place place;

    static {
        Drifters.listen(level -> {
            Place now = place;
            return now == null || !now.dimension().equals(level.dimension())
                    ? List.of()
                    : level.players().stream()
                            .limit(1)
                            .map(player -> new Drifters.Noise(
                                    now.at(),
                                    DrifterTuning.DEFAULT.noise().drill(),
                                    player.getUUID(),
                                    player.isPassenger() ? Drifters.Kind.DRILL : Drifters.Kind.STEPS))
                            .toList();
        });
    }

    private DrifterNoise() {}

    /** Makes the noise at {@code at} in {@code level}, until {@link #stop}. */
    public static void make(ServerLevel level, Vec3 at) {
        place = new Place(level.dimension(), at);
    }

    public static void stop() {
        place = null;
    }
}
