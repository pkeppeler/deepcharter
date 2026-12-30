package io.github.pkeppeler.deepcharter.test.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** For {@code UnreadEntities}: how far the entities of each chunk have been loaded. The type of a status is private. */
@Mixin(value = PersistentEntitySectionManager.class, remap = false)
public interface EntityLoadStatusAccess {
    @Accessor("chunkLoadStatuses")
    Long2ObjectMap<Object> deepcharter$chunkLoadStatuses();
}
