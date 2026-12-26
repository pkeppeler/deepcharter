package io.github.pkeppeler.deepcharter.client.creature.undertow;

import io.github.pkeppeler.deepcharter.client.theme.UndertowLook;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The Undertow's water as a player sees and feels it (#922): silt that streams the way it goes, which is where it lies,
 * and, for a person swimming in it, the push itself. A pod is carried by the server.
 */
public final class UndertowSilt {
    /** How many times faster than the pod the silt goes: it is seen to pass. */
    private static final double AHEAD = 3.2;

    private static final int MOTE_TICKS = 30;
    private static final float MOTE_SIZE = 0.9f;
    /** Share of the current that a swimmer takes on each tick, against the water's own drag. */
    private static final double PUSH = 0.25;

    private UndertowSilt() {}

    public static void register() {
        ParticleProviderRegistry.getInstance()
                .register(
                        CreatureRegistry.SILT,
                        sprites -> (_, level, x, y, z, dx, dy, dz, random) ->
                                new Mote(level, new Vec3(x, y, z), new Vec3(dx, dy, dz), sprites.get(random)));
        ClientTickEvents.END_CLIENT_TICK.register(UndertowSilt::tick);
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null || client.isPaused()) {
            return;
        }
        Entity body = player.getVehicle() instanceof PodEntity pod ? pod : player;
        UndertowSigns.Signs signs = UndertowSigns.of(body);
        Vec3 flow = signs.flow();
        if (flow.equals(Vec3.ZERO)) {
            return;
        }
        strew(client, level, flow);
        if (body == player && player.isInWater() && signs.does() != UndertowSigns.Does.DRIFTS) {
            player.addDeltaMovement(flow.scale(PUSH));
        }
    }

    private static void strew(Minecraft client, ClientLevel level, Vec3 flow) {
        UndertowLook look = UndertowLook.current();
        RandomSource random = level.getRandom();
        Vec3 eye = client.gameRenderer.mainCamera().position();
        Vec3 speed = flow.scale(AHEAD);
        double full = flow.length() / UndertowTuning.DEFAULT.draw().pull();
        int motes = (int) Math.min(40, Math.ceil(look.siltMotes() * Math.max(1, full / 2)));
        double reach = look.siltReach();
        for (int i = 0; i < motes; i++) {
            // Started upstream, so that they cross the view.
            Vec3 at = eye.add(
                            (random.nextDouble() * 2 - 1) * reach,
                            (random.nextDouble() * 2 - 1) * reach / 2,
                            (random.nextDouble() * 2 - 1) * reach)
                    .subtract(speed.scale(MOTE_TICKS / 2.0));
            if (level.getFluidState(BlockPos.containing(at)).is(FluidTags.WATER)) {
                level.addParticle(CreatureRegistry.SILT, at.x, at.y, at.z, speed.x, speed.y, speed.z);
            }
        }
    }

    private static final class Mote extends SingleQuadParticle {
        private Mote(ClientLevel level, Vec3 at, Vec3 speed, TextureAtlasSprite sprite) {
            super(level, at.x, at.y, at.z, sprite);
            setParticleSpeed(speed.x, speed.y, speed.z);
            friction = 1f;
            hasPhysics = false;
            lifetime = MOTE_TICKS;
            quadSize *= MOTE_SIZE;
            int colour = UndertowLook.current().siltColor();
            setColor((colour >> 16 & 0xFF) / 255f, (colour >> 8 & 0xFF) / 255f, (colour & 0xFF) / 255f);
            setAlpha(0);
        }

        @Override
        protected Layer getLayer() {
            return Layer.TRANSLUCENT;
        }

        /** The crew's eyes are used to the dark: silt that no lamp reached would be silt nobody could read. */
        @Override
        public int getLightCoords(float partialTick) {
            return LightCoordsUtil.FULL_BRIGHT;
        }

        /** It comes and goes softly. */
        @Override
        public void tick() {
            super.tick();
            setAlpha((float) Math.sin(Math.PI * Math.min(1, (age + 1.0) / lifetime)) * 0.75f);
        }
    }
}
