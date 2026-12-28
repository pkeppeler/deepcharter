package io.github.pkeppeler.deepcharter.outpost.tower;

import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * What the light towers tell (#2736). Towers lit together run low and go dark together, and ones fed by hand seconds
 * apart, so a person hears one notice and then nothing for {@link #QUIET_TICKS}. After that, if a tower near them
 * warned in between, one more line counts every tower near them that is dark or low by then. Each line comes with one
 * sound at most, at the nearest tower they can hear, and a dark one has it before a low one. A person a creature holds
 * is told once they are free: how to get free outranks this.
 */
public final class LightTowerNotices {
    /** A tower that warns: dark, or with {@code minutes} of fuel left. */
    private record Notice(ServerLevel level, BlockPos lamp, boolean out, int minutes, double reach) {
        double distanceSqr(ServerPlayer player) {
            return player.position().distanceToSqr(Vec3.atCenterOf(lamp));
        }

        boolean near(ServerPlayer player) {
            return level == player.level() && distanceSqr(player) <= reach * reach;
        }

        /** Whether {@code player} hears this warning's sound: 16 blocks, times a volume over 1. */
        boolean heardBy(ServerPlayer player) {
            double carries = 16 * Math.max(1f, out ? OUT_VOLUME : LOW_VOLUME);
            return level == player.level() && distanceSqr(player) <= carries * carries;
        }
    }

    /** A person's quiet after a notice: until when, and whether a tower near them warned in it. */
    private record Quiet(long until, boolean added) {}

    /** How long after a notice a person gets no other. */
    private static final int QUIET_TICKS = 200;

    /** How often a held person is looked at again, so their line comes soon after they are free. */
    private static final int HELD_LOOK_TICKS = 20;

    private static final float OUT_VOLUME = 0.8f;
    /**
     * Over 1 it plays no louder: it is sent to 16 blocks times this and fades to nothing there, past the light's
     * edge.
     */
    private static final float LOW_VOLUME = 3f;

    /** This tick's warnings. Server thread only, as are the two below. */
    private static final List<Notice> PENDING = new ArrayList<>();

    /** The footings of the towers that have warned, until each is found fed or gone. */
    private static final Set<GlobalPos> WARNED = new LinkedHashSet<>();

    private static final Map<UUID, Quiet> QUIET = new HashMap<>();

    private LightTowerNotices() {}

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(LightTowerNotices::tell);
        ServerPlayerEvents.LEAVE.register(player -> QUIET.remove(player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PENDING.clear();
            WARNED.clear();
            QUIET.clear();
        });
    }

    static void out(ServerLevel level, BlockPos lamp, LightTowerTuning tuning) {
        warn(new Notice(level, lamp, true, 0, tuning.tellBlocks()));
    }

    static void low(ServerLevel level, BlockPos lamp, LightTowerTuning tuning, int minutes) {
        warn(new Notice(level, lamp, false, minutes, tuning.tellBlocks()));
    }

    private static void warn(Notice notice) {
        PENDING.add(notice);
        WARNED.add(GlobalPos.of(notice.level().dimension(), notice.lamp().below()));
    }

    private static void tell(MinecraftServer server) {
        if (PENDING.isEmpty() && QUIET.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        List<Notice> sounded = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            List<Notice> fresh = nearestFirst(PENDING, player);
            Quiet quiet = QUIET.get(player.getUUID());
            if (quiet == null && fresh.isEmpty()) {
                continue;
            }
            boolean added = !fresh.isEmpty() || (quiet != null && quiet.added());
            if (quiet != null && now < quiet.until()) {
                QUIET.put(player.getUUID(), new Quiet(quiet.until(), added));
                continue;
            }
            if (!added) {
                QUIET.remove(player.getUUID());
                continue;
            }
            if (PlayerHolds.any(player)) {
                QUIET.put(player.getUUID(), new Quiet(now + HELD_LOOK_TICKS, true));
                continue;
            }
            // The first notice says what warned now; one after a quiet, every tower near that is dark or low by then.
            List<Notice> near = quiet == null ? fresh : nearestFirst(warnedNow(player), player);
            if (near.isEmpty()) {
                QUIET.remove(player.getUUID());
                continue;
            }
            sound(player, near, sounded);
            // action-bar: message.deepcharter.light_tower.out message.deepcharter.light_tower.low
            // action-bar: message.deepcharter.light_tower.out_many message.deepcharter.light_tower.low_many
            // action-bar: message.deepcharter.light_tower.out_and_low
            player.sendOverlayMessage(line(near));
            QUIET.put(player.getUUID(), new Quiet(now + QUIET_TICKS, false));
        }
        PENDING.clear();
    }

    private static List<Notice> nearestFirst(List<Notice> notices, ServerPlayer player) {
        return notices.stream()
                .filter(notice -> notice.near(player))
                .sorted(Comparator.comparingDouble(notice -> notice.distanceSqr(player)))
                .toList();
    }

    /**
     * The towers in {@code player}'s level that have warned and still would, read as they stand now. One found fed or
     * gone is forgotten; one in a chunk that is not loaded is left for later.
     */
    private static List<Notice> warnedNow(ServerPlayer player) {
        ServerLevel level = player.level();
        LoadedBlocks blocks = new LoadedBlocks(level);
        List<Notice> now = new ArrayList<>();
        WARNED.removeIf(footing -> {
            if (footing.dimension() != level.dimension() || !blocks.canChange(footing.pos())) {
                return false;
            }
            if (!(level.getBlockEntity(footing.pos()) instanceof LightTowerBlockEntity tower)
                    || (tower.burning() && !tower.low())) {
                return true;
            }
            now.add(new Notice(
                    level, footing.pos().above(), !tower.burning(), tower.minutesLeft(), tower.tellBlocks()));
            return false;
        });
        return now;
    }

    /**
     * Plays one sound for {@code near}, the nearest first: of those {@code player} hears, a dark tower's before a low
     * one's.
     */
    private static void sound(ServerPlayer player, List<Notice> near, List<Notice> sounded) {
        List<Notice> heard =
                near.stream().filter(notice -> notice.heardBy(player)).toList();
        if (heard.isEmpty()) {
            return;
        }
        Notice first = heard.stream().filter(Notice::out).findFirst().orElse(heard.getFirst());
        // One that plays for somebody else and is heard here too, and says as much, is this person's sound.
        if (sounded.stream().noneMatch(played -> played.heardBy(player) && (played.out() || !first.out()))) {
            sounded.add(first);
            play(first);
        }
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

    private static void play(Notice notice) {
        if (notice.out()) {
            notice.level()
                    .playSound(null, notice.lamp(), DeepSound.LIGHT_OUT.event(), SoundSource.BLOCKS, OUT_VOLUME, 0.6f);
        } else {
            notice.level()
                    .playSound(null, notice.lamp(), DeepSound.LIGHT_LOW.event(), SoundSource.BLOCKS, LOW_VOLUME, 1f);
        }
    }
}
