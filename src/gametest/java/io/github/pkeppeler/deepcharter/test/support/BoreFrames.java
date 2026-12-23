package io.github.pkeppeler.deepcharter.test.support;

import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderState;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderer;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.mixin.CameraAlignAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * What the frames of a client tick draw of the pod the player rides, at a chosen frame rate and with no frame rendered
 * (#2257): where the hull stands from the camera, where the camera stands in the world, and whether the camera is back
 * from the rider's eyes. The camera is placed by the game's own code and the hull by its renderer's, so the drill's
 * shake is in it. Client thread only.
 */
public final class BoreFrames {
    private static final int TICKS_PER_SECOND = 20;

    /**
     * One frame: the hull's drawn place less the camera's and the camera's own place in the world, in blocks, and what
     * the camera and the drill were doing. The first hides what the pod and the camera do together; the second shows
     * it.
     */
    public record Frame(Vec3 hullFromCamera, Vec3 camera, boolean detached, boolean drilling) {}

    private BoreFrames() {}

    /** The frames of the tick just run, at {@code framesPerSecond}, a whole number of them to a tick. */
    public static List<Frame> ofTick(Minecraft client, int framesPerSecond) {
        if (framesPerSecond <= 0 || framesPerSecond % TICKS_PER_SECOND != 0) {
            throw new IllegalArgumentException(
                    framesPerSecond + " frames a second is not a whole number of frames to a tick");
        }
        int perTick = framesPerSecond / TICKS_PER_SECOND;
        List<Frame> frames = new ArrayList<>();
        for (int frame = 1; frame <= perTick; frame++) {
            frames.add(at(client, frame / (float) perTick));
        }
        return frames;
    }

    /** The frame at {@code partialTick}. The camera moves first and the pod is read after it, as the game draws one. */
    private static Frame at(Minecraft client, float partialTick) {
        PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
        Camera camera = client.gameRenderer.mainCamera();
        ((CameraAlignAccess) camera).deepcharter$alignWithEntity(partialTick);
        EntityRenderer<? super PodEntity, ?> found =
                client.getEntityRenderDispatcher().getRenderer(pod);
        PodGeoRenderer renderer = (PodGeoRenderer) found;
        PodGeoRenderState state = renderer.createRenderState(pod, partialTick);
        PoseStack pose = new PoseStack();
        renderer.adjustRenderPose(RenderPassInfo.create(renderer, state, pose, new CameraRenderState(), true));
        Vector3f shaken = pose.last().pose().transformPosition(new Vector3f());
        Vec3 hull = new Vec3(state.x + shaken.x, state.y + shaken.y, state.z + shaken.z);
        return new Frame(hull.subtract(camera.position()), camera.position(), camera.isDetached(), state.drilling);
    }
}
