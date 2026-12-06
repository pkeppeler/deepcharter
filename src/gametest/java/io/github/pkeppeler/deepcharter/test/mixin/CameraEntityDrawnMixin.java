package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.CameraEntityDrawn;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While {@link CameraEntityDrawn} is armed, notes at the end of each frame's entity extraction whether the camera's
 * own entity is among the entities the level draws. Inert otherwise. Test code only.
 */
@Mixin(value = LevelExtractor.class, remap = false)
public abstract class CameraEntityDrawnMixin {
    @Inject(method = "extractVisibleEntities", at = @At("TAIL"))
    private void deepcharter$noteCameraEntity(
            Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState state, CallbackInfo ci) {
        Entity viewer = camera.entity();
        if (!CameraEntityDrawn.armed() || viewer == null) {
            return;
        }
        int id = viewer.getId();
        CameraEntityDrawn.note(state.entityRenderStates.stream()
                .anyMatch(drawn -> drawn instanceof AvatarRenderState avatar && avatar.id == id));
    }
}
