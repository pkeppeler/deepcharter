package io.github.pkeppeler.deepcharter.test.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The client level's entity store, for the test that leaves a pod object behind under an id the level now gives to
 * another (#1941): {@code ClientLevel.addEntity} would mark the old one removed first.
 */
@Mixin(ClientLevel.class)
public interface ClientLevelEntityStorageAccess {
    @Accessor("entityStorage")
    TransientEntitySectionManager<Entity> deepcharter$entityStorage();
}
