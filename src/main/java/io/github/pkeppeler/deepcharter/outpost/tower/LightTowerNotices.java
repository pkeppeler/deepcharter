package io.github.pkeppeler.deepcharter.outpost.tower;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * What the light towers tell (#2736). Towers lit together run low and go dark on one tick, so each only reports here,
 * and at the end of the tick a person gets one line for all the towers near them, with how many. One sound plays for
 * them, at the nearest, and a tower that went dark has it before one that runs low.
 */
public final class LightTowerNotices {
    /** A tower's warning of this tick: dark, or with {@code minutes} of fuel left. */
    private record Notice(ServerLevel level, BlockPos lamp, boolean out, int minutes, double reach) {
        double distanceSqr(ServerPlayer player) {
            return player.position().distanceToSqr(Vec3.atCenterOf(lamp));
        }

        /** Whether {@code player} hears this warning's sound: 16 blocks, times a volume over 1. */
        boolean heardBy(ServerPlayer player) {
            double carries = 16 * Math.max(1f, out ? OUT_VOLUME : LOW_VOLUME);
            return level == player.level() && distanceSqr(player) <= carries * carries;
        }
    }

    private static final float OUT_VOLUME = 0.8f;
    /**
     * Over 1 it plays no louder: it is sent to 16 blocks times this and fades to nothing there, past the light's
     * edge.
     */
    private static final float LOW_VOLUME = 3f;

    private static final List<Notice> PENDING = new ArrayList<>();

    private LightTowerNotices() {}

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(LightTowerNotices::tell);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PENDING.clear());
    }

    static void out(ServerLevel level, BlockPos lamp, LightTowerTuning tuning) {
        PENDING.add(new Notice(level, lamp, true, 0, tuning.tellBlocks()));
    }

    static void low(ServerLevel level, BlockPos lamp, LightTowerTuning tuning, int minutes) {
        PENDING.add(new Notice(level, lamp, false, minutes, tuning.tellBlocks()));
    }

    private static void tell(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        List<Notice> sounded = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            List<Notice> near = PENDING.stream()
                    .filter(notice -> notice.level() == player.level()
                            && notice.distanceSqr(player) <= notice.reach() * notice.reach())
                    .sorted(Comparator.comparingDouble(notice -> notice.distanceSqr(player)))
                    .toList();
            if (near.isEmpty()) {
                continue;
            }
            Notice first = near.stream().filter(Notice::out).findFirst().orElse(near.getFirst());
            // One that plays for somebody else and is heard here too, and says as much, is this person's sound.
            if (first.heardBy(player)
                    && sounded.stream().noneMatch(played -> played.heardBy(player) && (played.out() || !first.out()))) {
                sounded.add(first);
                sound(first);
            }
            // action-bar: message.deepcharter.light_tower.out message.deepcharter.light_tower.low
            // action-bar: message.deepcharter.light_tower.out_many message.deepcharter.light_tower.low_many
            // action-bar: message.deepcharter.light_tower.out_and_low
            player.sendOverlayMessage(line(near));
        }
        PENDING.clear();
    }

    /** The line for the towers {@code near} a person, the nearest first. */
    private static Component line(List<Notice> near) {
        int out = (int) near.stream().filter(Notice::out).count();
        int low = near.size() - out;
        if (out > 0 && low > 0) {
            return Component.translatable("message.deepcharter.light_tower.out_and_low", out, low);
        }
        if (out > 0) {
            return out == 1
                    ? Component.translatable("message.deepcharter.light_tower.out")
                    : Component.translatable("message.deepcharter.light_tower.out_many", out);
        }
        int minutes = near.getFirst().minutes();
        return low == 1
                ? Component.translatable("message.deepcharter.light_tower.low", minutes)
                : Component.translatable("message.deepcharter.light_tower.low_many", low, minutes);
    }

    private static void sound(Notice notice) {
        if (notice.out()) {
            notice.level()
                    .playSound(null, notice.lamp(), DeepSound.LIGHT_OUT.event(), SoundSource.BLOCKS, OUT_VOLUME, 0.6f);
        } else {
            notice.level()
                    .playSound(null, notice.lamp(), DeepSound.LIGHT_LOW.event(), SoundSource.BLOCKS, LOW_VOLUME, 1f);
        }
    }
}
