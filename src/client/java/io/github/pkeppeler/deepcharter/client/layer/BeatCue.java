package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The beat of layer 7 (#2813), heard at the ears of everybody in the layer: the sound starts when the beat begins to
 * swell and strikes with it, and the stroke shakes dust from the bone overhead. The client works the time out itself
 * ({@link Beat}).
 */
final class BeatCue {
    /** The number of the last beat played, so that a game time the server set back plays none twice. */
    private static long played = Long.MIN_VALUE;

    /** Ticks late that the sound may still start: a client's time jumps a tick or two when the server sets it. */
    private static final int LATE = 4;

    /** Blocks round the player that a stroke shakes dust from, and the places it tries there each tick. */
    private static final int DUST_REACH = 10;

    private static final int DUST_TRIES = 160;

    private BeatCue() {}

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(BeatCue::tick);
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null || client.isPaused()) {
            return;
        }
        Beat.at(level, player.getBlockY()).filter(Beat::strikes).ifPresent(beat -> dust(level, player.blockPosition()));
        Beat.at(level, player.getBlockY())
                .filter(beat -> beat.until() <= BeatTuning.DEFAULT.swell()
                        && beat.until() > BeatTuning.DEFAULT.swell() - LATE
                        && beat.number() != played)
                .ifPresent(beat -> {
                    played = beat.number();
                    // At the ears: the whole layer beats, and each client hears it for itself.
                    client.getSoundManager()
                            .play(SimpleSoundInstance.forUI(DeepSound.AMBIENT_LAYER_7_BEAT.event(), 1.0f, 1.0f));
                });
    }

    /** The stroke shakes dust from the undersides of the bone round {@code eyes}. */
    private static void dust(ClientLevel level, BlockPos eyes) {
        RandomSource random = level.getRandom();
        for (int i = 0; i < DUST_TRIES; i++) {
            BlockPos at = eyes.offset(
                    random.nextInt(2 * DUST_REACH + 1) - DUST_REACH,
                    random.nextInt(DUST_REACH + 1),
                    random.nextInt(2 * DUST_REACH + 1) - DUST_REACH);
            BlockState above = level.getBlockState(at.above());
            if (level.getBlockState(at).isAir() && Beat.isBone(above)) {
                level.addParticle(
                        new BlockParticleOption(ParticleTypes.FALLING_DUST, above),
                        at.getX() + random.nextDouble(),
                        at.getY() + 0.95,
                        at.getZ() + random.nextDouble(),
                        0,
                        0,
                        0);
            }
        }
    }
}
