package io.github.pkeppeler.deepcharter.creature.warden;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Puts Checkpoint's wardens at their posts (#930). */
public final class Wardens {
    /**
     * Where one stands.
     *
     * @param gateYaw the way to the gate from there, by which it waves
     */
    public record Post(Vec3 at, float gateYaw) {}

    private Wardens() {}

    /**
     * Puts one at each of {@code posts} that has none. For ground that has just loaded: they are not saved, so a hall
     * that loads again has none, and one that is there still is left.
     */
    // test-seam: the hall that has the posts comes with layer 6 (#2717), and calls this as its chunks load
    public static void place(ServerLevel level, List<Post> posts) {
        for (Post post : posts) {
            // entity-query: at a post in ground that has just loaded, so one that stands there is loaded with it
            if (!level.getEntities(CreatureRegistry.WARDEN, AABB.ofSize(post.at(), 1, 1, 1), Warden::isAlive)
                    .isEmpty()) {
                continue;
            }
            Warden warden = CreatureRegistry.WARDEN.create(level, EntitySpawnReason.STRUCTURE);
            if (warden == null) {
                throw new IllegalStateException("The warden could not be created in "
                        + level.dimension().identifier());
            }
            warden.post(post.at(), post.gateYaw());
            level.addFreshEntity(warden);
        }
    }
}
