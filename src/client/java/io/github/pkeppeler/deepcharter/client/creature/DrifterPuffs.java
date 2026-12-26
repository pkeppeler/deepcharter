package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.state.KeyFrameEvent;
import com.geckolib.cache.animation.keyframeevent.ParticleKeyframeData;
import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.renderer.base.RenderPassInfo;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * The spores a sac breathes out of its gills (#1205), at the moments its loops name, so that a puff leaves with the
 * breath it is drawn with. It harms nothing: it is bone-white and gone within a block, where gas is violet at its edge
 * and hangs. A sac that swells holds its breath, and lets none out. A chain that bursts lets out one from each link as
 * it pops (#1206).
 */
public final class DrifterPuffs {
    /** Specks in one puff at rest, of the three to a breath, and in the one of a pant, which must be seen from afar. */
    private static final int SPECKS = 9;

    private static final int SPECKS_PANTING = 16;
    /** How wide the ring of gills is that they leave by, in blocks from its middle. */
    private static final double GILLS = 0.45;
    /** Blocks a tick they leave at, down and out, before the air slows them. */
    private static final double DOWN = 0.07;

    private static final double OUT = 0.035;
    private static final float DRAG = 0.9f;
    private static final int SPECK_TICKS = 26;
    private static final float SPECK_SIZE = 0.8f;
    private static final float SPECK_ALPHA = 0.8f;

    /** Seconds a puff may be late. */
    private static final double LATE = 0.25;

    /** Specks in the puff of one link, and how fast they leave it every way, in blocks a tick. */
    private static final int SPECKS_LINK = 7;

    private static final double POP = 0.045;
    /** The moment of its burst, in seconds, up to which a drifter has let out its puffs. */
    private static final DataTicket<Float> LET_OUT = DataTicket.create("deepcharter_drifter_let_out", Float.class);

    private DrifterPuffs() {}

    static void register() {
        ParticleProviderRegistry.getInstance()
                .register(
                        CreatureRegistry.SPORE_PUFF,
                        sprites -> (_, level, x, y, z, dx, dy, dz, random) ->
                                new Speck(level, new Vec3(x, y, z), new Vec3(dx, dy, dz), sprites.get(random)));
    }

    /**
     * One puff from the gills, at {@code moment} of a loop. A drifter that comes back into view is told of every moment
     * it missed at once: it lets out at most one puff.
     */
    static void breatheOut(KeyFrameEvent<DrifterAnimatable, ParticleKeyframeData> moment) {
        if (Math.abs(moment.getAnimationTick() - moment.keyframeData().getTime()) > LATE) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null
                || !(moment.renderState() instanceof DrifterRenderState drifter)
                || drifter.swell > 0f
                || drifter.burst > 0f) {
            return;
        }
        RandomSource random = level.getRandom();
        for (int i = drifter.drawn ? SPECKS_PANTING : SPECKS; i > 0; i--) {
            double way = random.nextDouble() * Math.PI * 2;
            Vec3 out = new Vec3(Math.cos(way), 0, Math.sin(way));
            Vec3 from =
                    new Vec3(drifter.x, drifter.y, drifter.z).add(out.scale(GILLS * Math.sqrt(random.nextDouble())));
            double push = 0.5 + random.nextDouble();
            level.addParticle(
                    CreatureRegistry.SPORE_PUFF,
                    from.x,
                    from.y,
                    from.z,
                    out.x * OUT * push,
                    -DOWN * push,
                    out.z * OUT * push);
        }
    }

    /**
     * The puffs of {@code motion}, a burst, since the last frame of this drifter, each from where its bone is drawn.
     * One that comes into view late in its burst does not let out what it missed.
     */
    static void burst(RenderPassInfo<DrifterRenderState> pass, DrifterMotion motion) {
        AnimatableManager<?> own = pass.getGeckolibData(DataTickets.ANIMATABLE_MANAGER);
        if (own == null) {
            return;
        }
        float now = pass.renderState().burst / SharedConstants.TICKS_PER_SECOND;
        Float before = own.getAnimatableData(LET_OUT);
        own.setAnimatableData(LET_OUT, now);
        // A burst further on than this one was another drifter's, which had the same id before a restart.
        float since = before == null || before > now ? 0f : before;
        float from = Math.max(since, now - (float) LATE);
        for (DrifterMotion.Puff puff : motion.puffs(from, now)) {
            // The model is drawn more than once a frame, for its skin and its light: one of them lets the puff out.
            AtomicBoolean out = new AtomicBoolean();
            pass.addBonePositionListener(puff.bone(), (world, _, _) -> {
                if (world != null && !out.getAndSet(true)) {
                    pop(world);
                }
            });
        }
    }

    private static void pop(Vec3 at) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        RandomSource random = level.getRandom();
        for (int i = SPECKS_LINK; i > 0; i--) {
            level.addParticle(
                    CreatureRegistry.SPORE_PUFF,
                    at.x,
                    at.y,
                    at.z,
                    random.nextGaussian() * POP,
                    random.nextGaussian() * POP,
                    random.nextGaussian() * POP);
        }
    }

    private static final class Speck extends SingleQuadParticle {
        private final float size;

        private Speck(ClientLevel level, Vec3 at, Vec3 push, TextureAtlasSprite sprite) {
            super(level, at.x, at.y, at.z, sprite);
            setParticleSpeed(push.x, push.y, push.z);
            friction = DRAG;
            hasPhysics = false;
            lifetime = SPECK_TICKS + random.nextInt(SPECK_TICKS / 2);
            size = quadSize * SPECK_SIZE;
            quadSize = size;
            setAlpha(SPECK_ALPHA);
        }

        @Override
        protected Layer getLayer() {
            return Layer.TRANSLUCENT;
        }

        @Override
        public int getLightCoords(float partialTick) {
            return LightCoordsUtil.FULL_BRIGHT;
        }

        /** It spreads as it thins out. */
        @Override
        public void tick() {
            super.tick();
            float spent = Math.min(1f, (age + 1f) / lifetime);
            quadSize = size * (1f + spent);
            setAlpha(SPECK_ALPHA * (1f - spent));
        }
    }
}
