package io.github.pkeppeler.deepcharter.test.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Puts the camera where a frame at a given partial tick has it, {@code ChaseRoomMixin} included, so a test can walk the
 * frames of a tick without rendering them ({@code BoreFrames}). Test code only.
 */
@Mixin(value = Camera.class, remap = false)
public interface CameraAlignAccess {
    @Invoker("alignWithEntity")
    void deepcharter$alignWithEntity(float partialTick);
}
