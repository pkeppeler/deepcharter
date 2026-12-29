package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import net.minecraft.network.syncher.EntityDataAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets a client test say that a {@link LamplessFigure} holds someone, without staging the hunt that ends there. */
@Mixin(LamplessFigure.class)
public interface LamplessFigureDataAccess {
    @SuppressWarnings("DoNotCallSuggester") // the body is replaced by the accessor, which returns the field
    @Accessor("HOLDING")
    static EntityDataAccessor<Integer> holding() {
        throw new AssertionError("the mixin fills this in");
    }
}
