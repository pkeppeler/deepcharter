package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.beam.BeamDraw;
import java.util.Objects;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/** Per-frame copy of what a pod model's bones need ({@link PodMotion} fills it). Angles are degrees, distances model pixels. */
public class PodGeoRenderState extends EntityRenderState {
    /** Where the pod faces, as a vanilla yaw. */
    public float heading;
    /** The drill mount's x rotation, replacing the file's: 0 is level, 90 points the drill down. */
    public float mountPitch;

    public float drillSpin;
    public float rotorSpin;
    /** 0 with the rotor's blades folded away, 1 with them out to fly. */
    public float rotorOut;

    public float fanSpin;
    /** 0 with the thrusters stowed, 1 with them swung down to lift. */
    public float thrust;
    /** How far the pod has driven, for wheels, treads and legs. */
    public float travel;
    /** 0 standing, 1 in full stride. */
    public float walk;

    public boolean flying;
    public boolean drilling;
    /**
     * How hard the drill shakes the hull, 0 to 1: it fades in as the drill bites and out as it stops, and is 0 while
     * the camera is at the eyes of a rider in this pod (#2257).
     */
    public float shake;
    /** How far a jar of the beat throws the hull now, in blocks ({@link BeatFeel}). */
    public float jolt;
    /** The lamps are on: the pod has a pilot and power. */
    public boolean lit;
    /** Lava is burning the pod's hull ({@code PodEntity.hullBurning()}), so the hot-hull glow is drawn (#634). */
    public boolean hot;
    /** The local pilot looks out through a live front camera in first person, so none of the pod is drawn (#448). */
    public boolean cabHidden;
    /** What the pod shows this frame, from its drill tier and whether it is a wreck ({@link PodGeoRenderer#appearanceOf}). */
    private PodGeoRenderer.@Nullable Appearance appearance;
    /**
     * The texture the pod is drawn with this frame: its variant's, or that painted in the colour of the paint it wears.
     */
    private @Nullable Identifier texture;

    public void show(PodGeoRenderer.Appearance appearance, Identifier texture) {
        this.appearance = appearance;
        this.texture = texture;
    }

    public PodGeoRenderer.Appearance appearance() {
        return Objects.requireNonNull(appearance, "PodGeoRenderer.addRenderData sets the appearance each frame");
    }

    public Identifier texture() {
        return Objects.requireNonNull(texture, "PodGeoRenderer.addRenderData sets the texture each frame");
    }

    /** The fake headlamp beam to draw with the pod this frame, or null for none: the pod is dark, or its beam is cut to nothing (#248). */
    public @Nullable BeamDraw beam;
}
