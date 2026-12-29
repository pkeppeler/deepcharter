package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.warden.Warden;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import java.util.Comparator;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The name of a Company machine of act 3 (#930) under the crosshair, in place of the block behind it. */
final class MachineReadout {
    /** Blocks by which what was hit may lie before a machine's box and still be the machine. */
    private static final double SLACK = 0.1;

    private MachineReadout() {}

    static void init() {
        BlockReadouts.SHARED.addBefore(MachineReadout::name);
    }

    private static Optional<Component> name(Level level, HitResult hit, Player viewer) {
        Vec3 eye = viewer.getEyePosition();
        Vec3 to = hit.getLocation();
        double most = eye.distanceTo(to) + SLACK;
        // entity-query: along the sight of somebody who looks; where none is found the block is named
        return level
                .getEntities(
                        viewer,
                        new AABB(eye, to).inflate(1),
                        entity -> entity instanceof RecoveryUnit || entity instanceof Warden)
                .stream()
                .filter(entity -> isMet(entity.getBoundingBox(), eye, to, most))
                .min(Comparator.comparingDouble(viewer::distanceToSqr))
                .map(Entity::getName);
    }

    private static boolean isMet(AABB box, Vec3 eye, Vec3 to, double most) {
        Vec3 past = to.add(to.subtract(eye).normalize().scale(SLACK));
        return box.contains(eye)
                || box.clip(eye, past).filter(at -> at.distanceTo(eye) <= most).isPresent();
    }
}
