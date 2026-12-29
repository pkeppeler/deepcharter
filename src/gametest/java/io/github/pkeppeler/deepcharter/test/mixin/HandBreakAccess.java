package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.layer.HandBreak;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets {@code ServerLeaveClientTest} read what the server has told and shown each player, across a server stop. */
@Mixin(HandBreak.class)
public interface HandBreakAccess {
    @SuppressWarnings("DoNotCallSuggester") // the body is replaced by Mixin
    @Accessor("TOLD")
    static Set<String> deepcharter$told() {
        throw new AssertionError("HandBreakAccess is not applied");
    }

    @SuppressWarnings("DoNotCallSuggester") // the body is replaced by Mixin
    @Accessor("LAST_SLOWED")
    static Map<UUID, String> deepcharter$lastSlowed() {
        throw new AssertionError("HandBreakAccess is not applied");
    }
}
