package io.github.pkeppeler.deepcharter.client.pod;

import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.beam.BeamDraw;
import io.github.pkeppeler.deepcharter.client.beam.PodBeams;
import io.github.pkeppeler.deepcharter.client.theme.PodPaintLook;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodHolder;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.WeakHashMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Draws a pod of one chassis with GeckoLib (ADR 0030, #243): the model, textures and tier map of its {@link PodLook}, its bones
 * posed by role ({@link PodPose}) from what the pod does ({@link PodMotion}), its glowmask at full bright while the lamps are on, and its hot mask
 * at full bright while lava burns the hull ({@link PodHotLayer}).
 * The cutter on show is the one the pod's drill tier picks, and it changes the moment the drill does.
 *
 * <p>It is a replaced-entity renderer: {@link PodEntity} knows nothing of GeckoLib, so a server never loads it.
 */
public final class PodGeoRenderer extends GeoReplacedEntityRenderer<PodGeoAnimatable, PodEntity, PodGeoRenderState> {
    /** How far the hull shakes while the drill bites, in blocks on each of two axes. */
    public static final float SHAKE = 0.02f;

    /** In radians a tick. Slow enough that a shake is drawn several times a swing (#2257). */
    private static final float SHAKE_SIDEWAYS_RATE = 1.3f;

    private static final float SHAKE_UP_RATE = 1.7f;

    /** The light, of 15, that the lamp on Roz's Crawler gives its hull. */
    private static final int ROZ_LAMP = 12;

    /**
     * What a pod shows: the cutter its drill tier picks (null for a model with one plain cutter), its variant, intact
     * or wreck, and the paint colour of the paint it wears (ARGB, {@link PodCoat}) when its hull is painted: an intact
     * registered pod, on a look that has a paint mask.
     */
    public record Appearance(@Nullable String cutter, PodLook.Variant variant, boolean wrecked, OptionalInt paint) {
        /** Whether the glowmask is drawn, given whether the pod's lamps are on. */
        public boolean glows(boolean lit) {
            return switch (variant.glow()) {
                case LIT -> lit;
                case ALWAYS -> true;
                case NEVER -> false;
            };
        }
    }

    private final PodLook look;
    private final GeoModel geo;
    /** Whether the look has a hot mask to draw while the hull burns. */
    private final boolean hasHotMask;

    private final PodPose pose;
    /** The model's own extent round the pod's feet, every cutter and the swing included: a cone leads the hitbox by a block, which the default culling box misses. */
    private final AABB modelExtent;
    /** How fast each cutter's drill spins, as a share of the full rate. */
    private final Map<String, Float> spinScales = new HashMap<>();
    /** The root bones of each cutter: {@code drill_head_<cutter>} and {@code drill_ring_<cutter>}. */
    private final Map<String, List<String>> cutterRoots = new HashMap<>();

    private final Map<Appearance, List<String>> hidden = new HashMap<>();
    // Weak, so a pod that leaves the level takes its animation with it.
    private final Map<PodEntity, PodMotion> motions = new WeakHashMap<>();

    /** A pod look and the geometry it names, which fit each other and their textures, and whether the look has a hot mask (#634). */
    public record Loaded(PodLook look, GeoModel geo, boolean hot) {}

    public PodGeoRenderer(EntityRendererProvider.Context context, Chassis chassis) {
        this(context, chassis, load(context.getResourceManager(), chassis));
    }

    private PodGeoRenderer(EntityRendererProvider.Context context, Chassis chassis, Loaded loaded) {
        super(context, new PodGeckoModel(loaded.look()), new PodGeoAnimatable());
        look = loaded.look();
        geo = loaded.geo();
        hasHotMask = loaded.hot();
        shadowRadius = chassis.width() / 2;
        pose = new PodPose(geo);
        // The shake moves the whole model by up to SHAKE on each horizontal axis and on y while the pod drills.
        modelExtent = geo.cullingBox().inflate(SHAKE);
        for (String cutter : geo.cutters()) {
            spinScales.put(cutter, (float) geo.drillSpinScale(cutter));
            cutterRoots.put(
                    cutter,
                    geo.bones().stream()
                            .filter(bone ->
                                    GeoModel.cutterOf(bone).map(cutter::equals).orElse(false))
                            .map(GeoModel.Bone::name)
                            .toList());
        }
        withRenderLayer(new PodGlowLayer(this));
        withRenderLayer(new PodHotLayer(this));
    }

    /**
     * The look of {@code chassis} that the game draws: the winning pack's if it loads and fits its model and textures, else the mod's
     * own, after one error in the log that names the pack, the file and the place. A broken skin must not stop the client, which a
     * renderer that fails to build on a resource reload would.
     */
    public static Loaded load(ResourceManager resources, Chassis chassis) {
        try {
            return validate(resources, PodLook.read(resources, chassis));
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "The pod look of the {} does not load, so the mod's own look is drawn instead: {}",
                    chassis.id(),
                    e.getMessage());
            return validate(resources, PodLook.readBuiltIn(resources, chassis));
        }
    }

    /** Reads the geometry that {@code look} names and checks the look and its textures against it. */
    public static Loaded validate(ResourceManager resources, PodLook look) {
        try {
            GeoModel geo = readGeometry(resources, look.modelFile());
            look.check(geo);
            // The hot mask is optional: a look without one has no hot look. One that is there must fit the model.
            boolean hot = resources.getResource(look.intact().hotmask()).isPresent();
            if (hot) {
                checkTexture(resources, geo, look.intact().hotmask());
            }
            for (PodLook.Variant variant : List.of(look.intact(), look.wreck())) {
                checkTexture(resources, geo, variant.texture());
                if (variant.glow() != PodLook.Glow.NEVER) {
                    checkTexture(resources, geo, variant.glowmask());
                }
            }
            if (look.paintMask().isPresent()) {
                checkTexture(resources, geo, look.paintMask().get());
                PodPaint.check(
                        resources, look.intact().texture(), look.paintMask().get());
            }
            return new Loaded(look, geo, hot);
        } catch (RuntimeException e) {
            throw e.getMessage() != null && e.getMessage().contains(look.source())
                    ? e
                    : new IllegalArgumentException(look.source() + ": " + e.getMessage(), e);
        }
    }

    /** What {@code pod} shows now: the cutter of its drill tier, and the wreck variant if it is a wreck. */
    public Appearance appearanceOf(PodEntity pod) {
        boolean wrecked = Wrecks.isWreck(pod);
        String cutter =
                geo.cutters().isEmpty() ? null : look.cutterFor(PodComponents.effectiveTier(pod, ComponentTrack.DRILL));
        OptionalInt paint = wrecked || look.paintMask().isEmpty()
                ? OptionalInt.empty()
                : PodCoat.paintOf(pod)
                        .map(worn -> OptionalInt.of(PodPaintLook.current().colorOf(worn)))
                        .orElse(OptionalInt.empty());
        return new Appearance(cutter, wrecked ? look.wreck() : look.intact(), wrecked, paint);
    }

    /** The texture {@code appearance} is drawn with: its variant's, painted in its paint colour if it has one. */
    public Identifier textureOf(Appearance appearance) {
        Identifier texture = appearance.variant().texture();
        return appearance.paint().isPresent()
                ? PodPaint.texture(
                        texture,
                        look.paintMask().orElseThrow(),
                        appearance.paint().getAsInt())
                : texture;
    }

    /**
     * The box the game culls {@code pod} by. A cutter leads the hitbox by a block and sinks under the floor, so the box is widened to
     * the model's (every heading, cutter and drill angle), plus the headlamp beam's box ({@link PodBeams#cullingBox}).
     */
    @Override
    public AABB getBoundingBoxForCulling(PodEntity pod, float partialTick) {
        AABB box = super.getBoundingBoxForCulling(pod, partialTick).minmax(modelExtent.move(pod.position()));
        AABB beam = PodBeams.cullingBox(pod);
        return beam == null ? box : box.minmax(beam);
    }

    /** The share of the full drill spin that the cutter {@code appearance} shows turns at. */
    private float spinScaleOf(Appearance appearance) {
        String cutter = appearance.cutter();
        if (cutter == null) {
            return (float) geo.drillSpinScale();
        }
        return Objects.requireNonNull(
                spinScales.get(cutter),
                () -> "no spin scale for cutter " + cutter + ", the constructor fills one per geo.cutters()");
    }

    @Override
    public PodGeoRenderState createRenderState(PodGeoAnimatable animatable, PodEntity pod) {
        return new PodGeoRenderState();
    }

    @Override
    public void addRenderData(
            PodGeoAnimatable animatable, @Nullable PodEntity podOrNull, PodGeoRenderState state, float partialTick) {
        PodEntity pod = Objects.requireNonNull(podOrNull, "GeckoLib gives addRenderData the pod it draws");
        Appearance appearance = appearanceOf(pod);
        state.show(appearance, textureOf(appearance));
        state.cabHidden = FrontCameraFeed.hidesCab(pod);
        state.hot = hasHotMask && pod.hullBurning();
        motions.computeIfAbsent(pod, ignored -> new PodMotion())
                .advance(pod, state, pose.mountRestPitch(), spinScaleOf(appearance), partialTick);
        if (cameraRides(pod)) {
            state.shake = 0f;
        }
        // The server steers the pod, so the model faces the entity's yaw.
        state.addGeckolibData(DataTickets.ENTITY_BODY_YAW, state.heading);
        state.beam = PodBeams.beamFor(pod, state);
    }

    /**
     * Roz left a lamp burning on her Crawler (#713), so that wreck is never darker than what it lights, in a hall with
     * no lamp of its own. A wreck that a crew has lost is theirs on record, and dark as any.
     */
    @Override
    protected int getBlockLightLevel(PodEntity pod, BlockPos pos) {
        int light = super.getBlockLightLevel(pod, pos);
        return pod.chassis().equals(Chassis.CRAWLER)
                        && Wrecks.isWreck(pod)
                        && PodComponents.registration(pod).isEmpty()
                ? Math.max(ROZ_LAMP, light)
                : light;
    }

    /**
     * Whether the camera looks out of {@code pod} from a rider's eyes: in first person, or in a chase view with no
     * room behind the rider (ADR 0169). The cab is then a hand's width away and the camera does not shake with it, so
     * a shake of {@link #SHAKE} would blur the rider's own view. The camera is placed before the frame's entities are
     * read.
     */
    private static boolean cameraRides(PodEntity pod) {
        Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Entity viewer = camera.entity();
        return !camera.isDetached() && viewer != null && viewer.getVehicle() == pod;
    }

    /** The pod, then its headlamp beam, which stands in the pod's own space and is no part of the model (#248). */
    @Override
    public void submit(
            PodGeoRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState cameraState) {
        super.submit(state, poseStack, collector, cameraState);
        if (state.beam != null) {
            collector.submitCustomGeometry(poseStack, BeamDraw.renderType(), state.beam);
        }
    }

    @Override
    public void adjustRenderPose(RenderPassInfo<PodGeoRenderState> renderPassInfo) {
        super.adjustRenderPose(renderPassInfo);
        PodGeoRenderState state = renderPassInfo.renderState();
        if (state.shake > 0f) {
            float reach = SHAKE * state.shake;
            renderPassInfo
                    .poseStack()
                    .translate(
                            reach * Mth.sin(state.ageInTicks * SHAKE_SIDEWAYS_RATE),
                            reach * Mth.sin(state.ageInTicks * SHAKE_UP_RATE),
                            0f);
        }
    }

    @Override
    public void adjustModelBonesForRender(RenderPassInfo<PodGeoRenderState> renderPassInfo, BoneSnapshots snapshots) {
        PodGeoRenderState state = renderPassInfo.renderState();
        pose.apply(state, snapshots);
        if (state.cabHidden) {
            // The pilot looks through the front camera: nothing of the pod's own body, cab or cutter stands in
            // the view.
            geo.bones().forEach(bone -> snapshots.ifPresent(bone.name(), snapshot -> snapshot.skipRender(true)));
        }
        for (String name : hiddenBones(state.appearance())) {
            snapshots.ifPresent(name, snapshot -> snapshot.skipRender(true).skipChildrenRender(true));
        }
    }

    /** The bones not drawn for {@code appearance}: the cutters it does not show, and what its variant hides. */
    public List<String> hiddenBones(Appearance appearance) {
        return hidden.computeIfAbsent(appearance, each -> {
            List<String> names = new ArrayList<>(each.variant().hide());
            cutterRoots.forEach((cutter, roots) -> {
                if (!cutter.equals(each.cutter())) {
                    names.addAll(roots);
                }
            });
            return List.copyOf(names);
        });
    }

    private static GeoModel readGeometry(ResourceManager resources, Identifier id) {
        Resource resource =
                resources.getResource(id).orElseThrow(() -> new IllegalStateException("No pod model at " + id));
        try (Reader reader = resource.openAsReader()) {
            return GeoModel.parse(id.toString(), reader);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the pod model " + id, e);
        }
    }

    /** The texture is there and fits the model's UV, or this throws naming both: a missing texture would draw magenta, silently. */
    private static void checkTexture(ResourceManager resources, GeoModel geo, Identifier texture) {
        Resource resource = resources
                .getResource(texture)
                .orElseThrow(() ->
                        new IllegalStateException("No texture " + texture + " for the pod model " + geo.source()));
        try (InputStream png = resource.open()) {
            geo.checkTexture(texture.toString(), png);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Could not read the texture " + texture + " of the pod model " + geo.source(), e);
        }
    }

    /** A Mole that a player on foot looks at says whose it is (#2196). */
    @Override
    public boolean shouldShowName(PodEntity pod, double distanceSquared) {
        Minecraft client = Minecraft.getInstance();
        return pod.getAttached(PodHolder.TYPE) != null
                && pod == entityRenderDispatcher.crosshairPickEntity
                && client.player != null
                && !client.player.isPassenger();
    }

    @Override
    protected Component getNameTag(PodEntity pod) {
        PodHolder holder = Objects.requireNonNull(pod.getAttached(PodHolder.TYPE), "shown only with a holder");
        Player viewer = Minecraft.getInstance().player;
        String serial = PodComponents.registration(pod)
                .map(PodComponents.Registration::serial)
                .orElse("");
        return viewer != null && viewer.getUUID().equals(holder.player())
                ? Component.translatable("label.deepcharter.pod.yours", serial)
                : Component.translatable("label.deepcharter.pod.theirs", serial, holder.name());
    }
}
