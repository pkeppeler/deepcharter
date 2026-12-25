package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.pod.PodSeals;
import java.util.Map;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets {@code ClientDisconnectClientTest} read the cab-leak cue's server-side stamps across a server stop. */
@Mixin(PodSeals.class)
public interface PodSealsAccess {
    @SuppressWarnings("DoNotCallSuggester") // the body is replaced by Mixin
    @Accessor("AIR_RED_AT")
    static Map<UUID, Long> deepcharter$airRedAt() {
        throw new AssertionError("PodSealsAccess is not applied");
    }
}
