package io.github.pkeppeler.deepcharter.test.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** For {@code UnreadEntities}: what keeps a level's entities. */
@Mixin(value = ServerLevel.class, remap = false)
public interface ServerLevelEntitiesAccess {
    @Accessor("entityManager")
    PersistentEntitySectionManager<Entity> deepcharter$entityManager();
}
