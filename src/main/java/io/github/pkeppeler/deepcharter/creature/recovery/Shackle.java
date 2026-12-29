package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * What a Recovery unit's shackle does to a person's body (#930): no step and no jump. It is a modifier that is never
 * saved, and that the client is told of as of any other.
 */
public final class Shackle {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "recovery_shackle");
    private static final List<Holder<Attribute>> STILL = List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH);

    private Shackle() {}

    static void putOn(LivingEntity body) {
        for (Holder<Attribute> kind : STILL) {
            AttributeInstance attribute = body.getAttribute(kind);
            if (attribute != null) {
                attribute.addOrUpdateTransientModifier(
                        new AttributeModifier(ID, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        }
    }

    static void takeOff(LivingEntity body) {
        for (Holder<Attribute> kind : STILL) {
            AttributeInstance attribute = body.getAttribute(kind);
            if (attribute != null) {
                attribute.removeModifier(ID);
            }
        }
    }

    static boolean isOn(LivingEntity body) {
        return STILL.stream().anyMatch(kind -> {
            AttributeInstance attribute = body.getAttribute(kind);
            return attribute != null && attribute.hasModifier(ID);
        });
    }

    /**
     * The speed that {@code body}'s view is widened or narrowed by: {@code speed}, but in a shackle what it would be
     * without. The game takes a slow body for one that is to see less, and a shackle would halve the view.
     */
    public static double speedForTheView(LivingEntity body, double speed) {
        AttributeInstance held = body.getAttribute(Attributes.MOVEMENT_SPEED);
        if (held == null || !held.hasModifier(ID)) {
            return speed;
        }
        AttributeInstance free = new AttributeInstance(Attributes.MOVEMENT_SPEED, changed -> {});
        free.replaceFrom(held);
        free.removeModifier(ID);
        return free.getValue();
    }
}
