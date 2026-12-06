package io.github.pkeppeler.deepcharter.creature;

import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.phys.Vec3;

/**
 * Moloch's things keep out of a burning light tower's light (#1614, user decision of 2026-11-28): the Retained and the
 * Tallies read this each tick. One that finds itself inside lets go of whatever it held and heads straight out, away
 * from the lamp; one walking the dark turns at the edge. Nothing in the light draws them ({@link LamplessFigure#draws},
 * {@link FootGrips#draws}, {@link Tally#draws}), and none appears in it.
 */
public final class TowerLight {
    /** Blocks past the edge a creature heads for, so that it stops clear of the light and not on its rim. */
    private static final double CLEAR_BLOCKS = 3;
    /** Ticks between two paths out, so that a creature held by a wall does not ask for a path every tick. */
    private static final int REPATH_TICKS = 10;

    private TowerLight() {}

    /**
     * If {@code mob} stands in a burning tower's light, it heads out of it, away from the lamp, and true is returned:
     * the caller lets go of whatever it held and does nothing else this tick. False in the dark.
     */
    public static boolean walkOut(PathfinderMob mob, ServerLevel level) {
        Optional<DrawSources.Light> light = DrawSources.towerLighting(level, mob.position());
        if (light.isEmpty()) {
            return false;
        }
        Vec3 out = wayOut(light.get(), mob.position());
        if (mob.getNavigation().isDone() || mob.tickCount % REPATH_TICKS == 0) {
            if (!mob.getNavigation().moveTo(out.x, out.y, out.z, 1.0)) {
                mob.getMoveControl().setWantedPosition(out.x, out.y, out.z, 1.0);
            }
        }
        return true;
    }

    /**
     * Where a creature at {@code at} heads to leave {@code light}: straight away from the lamp, level, to
     * {@link #CLEAR_BLOCKS} past the edge.
     */
    static Vec3 wayOut(DrawSources.Light light, Vec3 at) {
        Vec3 centre = light.centre();
        Vec3 away = new Vec3(at.x - centre.x, 0, at.z - centre.z);
        // Right under or over the lamp, any way out will do.
        Vec3 heading = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize();
        Vec3 out = centre.add(heading.scale(light.radius() + CLEAR_BLOCKS));
        return new Vec3(out.x, at.y, out.z);
    }

    /** Whether {@code ahead} is in a burning tower's light: a creature that walks the dark turns before it. */
    public static boolean lit(ServerLevel level, Vec3 ahead) {
        return DrawSources.inTowerLight(level, ahead);
    }
}
