package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.creature.Tally;
import net.minecraft.network.syncher.EntityDataAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets a client test say that a {@link Tally} holds someone, without staging the hunt that ends there. */
@Mixin(Tally.class)
public interface TallyDataAccess {
    @SuppressWarnings("DoNotCallSuggester") // the body is replaced by the accessor, which returns the field
    @Accessor("CLAMPED")
    static EntityDataAccessor<Boolean> clamped() {
        throw new AssertionError("the mixin fills this in");
    }
}
