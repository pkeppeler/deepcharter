package io.github.pkeppeler.deepcharter.client.pod.mixin;

import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The chase view of a pod's rider with no room behind it shows the bore ahead from the rider's eyes (#1972, ADR 0169).
 * Target: {@code Camera.alignWithEntity(float)}, which puts the camera at the viewer's eyes and then, in a third-person
 * view, moves it back by {@code getMaxZoom}, stopped short of any block. The eyes are kept just before that call; at
 * the end, when {@link PodChase#cameraAtEyes} says so, the camera goes back to them and is no longer detached, so the
 * level does not draw the rider (the renderer skips the camera's own entity unless the camera is detached).
 *
 * <p>An operator's chase view moves back from over the pod instead ({@link PodChase#pivot}, #923), so the pod does not
 * stand in front of what the launcher aims at; with no room there it goes to the launcher's sight, at the hull.
 */
@Mixin(Camera.class)
abstract class ChaseRoomMixin {
    @Shadow
    private boolean detached;

    @Shadow
    private Entity entity;

    @Shadow
    private Vec3 position;

    @Shadow
    @Final
    private Minecraft minecraft;

    @Unique
    private Vec3 deepcharter$eyes = Vec3.ZERO;

    /** Where the chase view is moved back from: the eyes, or for an operator a place over the pod. */
    @Unique
    private Vec3 deepcharter$pivot = Vec3.ZERO;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Inject(
            method = "alignWithEntity(F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private void deepcharter$keepEyes(float partialTick, CallbackInfo ci) {
        deepcharter$eyes = position;
        deepcharter$pivot = PodChase.pivot(entity, minecraft.options.getCameraType(), position);
        setPosition(deepcharter$pivot);
    }

    @Inject(method = "alignWithEntity(F)V", at = @At("TAIL"))
    private void deepcharter$eyesWithNoRoom(float partialTick, CallbackInfo ci) {
        double room = detached ? position.distanceTo(deepcharter$pivot) : 0;
        CameraType view = minecraft.options.getCameraType();
        if (PodChase.cameraAtEyes(entity, view, room) || PodChase.atTheSight(entity, view)) {
            setPosition(PodChase.noRoomPlace(entity, deepcharter$eyes));
            detached = false;
        }
    }
}
