package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.creature.boss.BossCrew;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose.Node;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose.Phase;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Which of the Great Listener's nodes (#929) somebody looks at: for a charge in the hand, and for the readout's name.
 */
final class GreatListenerNodes {
    private static final Component NAME = Component.translatable("readout.deepcharter.listener_node");
    /** Blocks from a foot within which its body is looked for. */
    private static final double NEAR = 32;

    private GreatListenerNodes() {}

    static void init() {
        BlockReadouts.SHARED.addBefore(
                (level, hit, viewer) -> isBefore(level, hit, viewer) ? Optional.of(NAME) : Optional.empty());
    }

    /** Where the node is of a leg whose foot stands at {@code foot}. */
    static Vec3 over(Vec3 foot) {
        return foot.add(0, GreatListenerTuning.DEFAULT.legs().nodeUp(), 0);
    }

    /**
     * The place in {@code nodes} of the one {@code player} looks at within reach, with no block before it; -1 for none.
     */
    static int aimed(Player player, List<Vec3> nodes) {
        double half = GreatListenerTuning.DEFAULT.legs().nodeSize() / 2;
        Vec3 eye = player.getEyePosition();
        double reach = player.blockInteractionRange();
        Vec3 to = eye.add(player.getLookAngle().scale(reach));
        double wall = player.pick(reach, 1f, false).getLocation().distanceToSqr(eye);
        int found = -1;
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < nodes.size(); i++) {
            AABB node = AABB.ofSize(nodes.get(i), 2 * half, 2 * half, 2 * half);
            boolean isMet = node.contains(eye)
                    || node.clip(eye, to)
                            .filter(hit -> hit.distanceToSqr(eye) <= wall + 0.01)
                            .isPresent();
            double off = nodes.get(i).distanceToSqr(eye);
            if (isMet && off < nearest) {
                found = i;
                nearest = off;
            }
        }
        return found;
    }

    /**
     * Whether a charge in the hand of {@code player} would go to a node now: one whose foot stands there, open or shut.
     * A click on a pod sits them down in it, whatever is before that; one on a person goes on to what is in the hand.
     */
    private static boolean isBefore(Level level, HitResult hit, Player player) {
        boolean isPods = hit instanceof EntityHitResult entity && entity.getEntity() instanceof PodEntity;
        if (isPods || player.isPassenger() || !BossCrew.fights(player)) {
            return false;
        }
        // entity-query: the body only shows what the fight does, and where none is found the block behind is named
        for (GreatListenerBody body : level.getEntitiesOfClass(
                GreatListenerBody.class, player.getBoundingBox().inflate(NEAR))) {
            GreatListenerPose pose = body.pose();
            int aimed = aimed(player, places(pose));
            if (pose.phase() == Phase.LISTENS
                    && aimed >= 0
                    && pose.legs().get(aimed).node() != Node.AWAY) {
                return true;
            }
        }
        return false;
    }

    private static List<Vec3> places(GreatListenerPose pose) {
        return pose.legs().stream().map(leg -> over(leg.stand())).toList();
    }
}
