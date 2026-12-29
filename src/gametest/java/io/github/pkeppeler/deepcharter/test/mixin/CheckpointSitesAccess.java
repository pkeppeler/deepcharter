package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.layer.CheckpointSites;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets {@code DrownedDeepOrderTest} draw Checkpoint's hall where no other test has made the ground. */
@Mixin(CheckpointSites.class)
public interface CheckpointSitesAccess {
    @SuppressWarnings("DoNotCallSuggester") // the body is replaced by Mixin
    @Accessor("MIDDLES")
    static Map<ResourceKey<Level>, BlockPos> deepcharter$middles() {
        throw new AssertionError("CheckpointSitesAccess is not applied");
    }
}
