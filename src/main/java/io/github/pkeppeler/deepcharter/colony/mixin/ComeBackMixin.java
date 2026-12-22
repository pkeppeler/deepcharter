package io.github.pkeppeler.deepcharter.colony.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/**
 * A player sent to the world spawn, as after a death with no bed, stands where {@link ColonySpawns#comeBack} says (ADR
 * 0205). The hook is on the position and not on {@code adjustSpawnLocation}, whose answer is a block: a player on a
 * carpet would be put inside it.
 */
@Mixin(TeleportTransition.class)
public abstract class ComeBackMixin {
    @SuppressWarnings("UnusedMethod") // Mixin calls it; vanilla's method is static, so this one is private and static
    @WrapMethod(method = "findAdjustedSharedSpawnPos")
    private static Vec3 deepcharter$comeBackInTheColony(ServerLevel level, Entity entity, Operation<Vec3> vanilla) {
        if (!(entity instanceof ServerPlayer)) {
            return vanilla.call(level, entity);
        }
        CompletableFuture<Vec3> at = ColonySpawns.comeBack(
                level,
                level.getRespawnData().pos(),
                () -> CompletableFuture.completedFuture(vanilla.call(level, entity)));
        // Runs the server's tasks while the chunk loads, as vanilla's own search does here.
        level.getServer().managedBlock(at::isDone);
        return at.join();
    }
}
