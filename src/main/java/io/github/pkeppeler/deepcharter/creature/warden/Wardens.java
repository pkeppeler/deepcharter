package io.github.pkeppeler.deepcharter.creature.warden;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.layer.CheckpointSites;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Puts Checkpoint's wardens at their posts (#930). */
public final class Wardens {
    /**
     * Where one stands.
     *
     * @param gateYaw  the way to the gate from there, by which it waves
     * @param leftArm  whether its arm is on its left, as the gate is on that side of it
     */
    public record Post(Vec3 at, float gateYaw, boolean leftArm) {}

    /** Ticks between two looks at the hall's posts. */
    private static final int LOOK_TICKS = 20;
    /** Blocks from a post within which somebody has one put there: farther than it is seen from. */
    private static final double NEAR = 96;

    /** The posts of the hall, in blocks from its middle: how far toward the gate, and how far to each side of it. */
    private static final double BY_THE_GATE = 2;

    private static final double BESIDE_THE_GATE = 5.9;
    /** Outside the booth, on the side a crew comes from: its barred windows would hide a palm and a wave. */
    private static final double BEFORE_THE_BOOTHS = -2.5;

    private static final double BESIDE_A_BOOTH = 9;
    /** Degrees from straight through the gate to its opening, as one beside it waves. */
    private static final float INWARD = 60;
    /** The way through the gate: east. */
    private static final float THROUGH = -90;

    private Wardens() {}

    public static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getGameTime() % LOOK_TICKS == 0) {
                CheckpointSites.middle(level).ifPresent(middle -> man(level, middle));
            }
        });
    }

    /** The posts of the hall round {@code middle}: one before each booth and one to each side of the gate. */
    // test-seam: a test stands somebody by each
    public static List<Post> posts(BlockPos middle) {
        Vec3 floor = Vec3.atBottomCenterOf(middle);
        return Stream.of(-1, 1)
                .flatMap(side -> Stream.of(
                                floor.add(BEFORE_THE_BOOTHS, 0, side * BESIDE_A_BOOTH),
                                floor.add(BY_THE_GATE, 0, side * BESIDE_THE_GATE))
                        .map(at -> new Post(at, THROUGH - side * INWARD, side < 0)))
                .toList();
    }

    /** Puts one at each post in ticking ground with somebody near it. */
    private static void man(ServerLevel level, BlockPos middle) {
        place(
                level,
                posts(middle).stream()
                        .filter(post -> level.isPositionEntityTicking(BlockPos.containing(post.at()))
                                && level.players().stream()
                                        .anyMatch(person -> person.position().closerThan(post.at(), NEAR)))
                        .toList());
    }

    /**
     * Puts one at each of {@code posts} that has none. They are not saved, so a hall that loads again has none, and one
     * that is there still is left.
     */
    public static void place(ServerLevel level, List<Post> posts) {
        for (Post post : posts) {
            // entity-query: at a post in ticking ground, so one that stands there is loaded with it
            if (!level.getEntities(CreatureRegistry.WARDEN, AABB.ofSize(post.at(), 0.5, 0.5, 0.5), Warden::isAlive)
                    .isEmpty()) {
                continue;
            }
            Warden warden = CreatureRegistry.WARDEN.create(level, EntitySpawnReason.STRUCTURE);
            if (warden == null) {
                throw new IllegalStateException("The warden could not be created in "
                        + level.dimension().identifier());
            }
            warden.post(post.at(), post.gateYaw(), post.leftArm());
            level.addFreshEntity(warden);
        }
    }
}
