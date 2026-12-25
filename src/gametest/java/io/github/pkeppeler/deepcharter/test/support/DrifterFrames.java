package io.github.pkeppeler.deepcharter.test.support;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * What a frame costs with a crowd of drifters in view, on the CPU: the extraction and the drawing, up to handing the
 * work over. On a software renderer only two readings of one machine compare. Test code only.
 */
public final class DrifterFrames {
    private static final int FRAMES = 200;
    private static final int WARM_UP = 60;
    private static final int SETTLE_TICKS = 20;
    private static final double AHEAD_BLOCKS = 9;
    private static final double APART_BLOCKS = 3.5;

    private DrifterFrames() {}

    /** Puts {@code count} drifters, the forms in turn, still, in rows of three before the first player, who faces south. */
    public static List<UUID> crowd(ServerLevel level, int count) {
        Vec3 from = level.players().getFirst().position();
        List<UUID> made = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, level);
            drifter.setNoAi(true);
            drifter.setVariant(DrifterVariant.byOrdinal(i % DrifterVariant.values().length));
            int row = i / 3;
            drifter.setPos(from.add((i % 3 - 1) * APART_BLOCKS, 1.0 + row, AHEAD_BLOCKS + row * APART_BLOCKS));
            level.addFreshEntity(drifter);
            made.add(drifter.getUUID());
        }
        return made;
    }

    /** The median of {@value #FRAMES} frames drawn in one client task, in milliseconds. */
    public static double medianMillis(ClientGameTestContext context) {
        context.waitTicks(
                SETTLE_TICKS); // tick-wait: what was just added is ticked and in view, and the frame is steady
        return context.computeOnClient(client -> {
            DeltaTracker time = client.getDeltaTracker();
            List<Long> taken = new ArrayList<>();
            for (int i = 0; i < WARM_UP + FRAMES; i++) {
                long start = System.nanoTime();
                client.gameRenderer.update(time);
                client.gameRenderer.extract(time, true);
                client.gameRenderer.render();
                RenderSystem.getDevice().createCommandEncoder().submit();
                if (i >= WARM_UP) {
                    taken.add(System.nanoTime() - start);
                }
            }
            return taken.stream().sorted().skip(FRAMES / 2).findFirst().orElseThrow() / 1.0e6;
        });
    }
}
