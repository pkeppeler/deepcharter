package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The count between a press and a trip, so that a pad is no way out of a fight or a lava bath: the traveller stands
 * still for {@link PadTuning#countTicks}. Moving off, leaving the pod or the seat, damage to the hull or to anyone
 * aboard, a broken plate or a logout calls it off, at no cost. When it ends every check runs again. It is held in
 * memory only: a stopped server or a logout drops it, and nothing has been taken or moved.
 */
public final class PadCountdown {
    private static final Map<UUID, Count> COUNTS = new HashMap<>();
    /** Ticks between beats: the pad's beep and the line that counts down. */
    private static final int BEAT = 20;
    /** The last beat's pitch: higher than the rest, so the ear knows it is now. */
    private static final float LAST_PITCH = 1.4f;

    private static final class Count {
        private final Entity traveller;
        private final Vec3 at;
        private final float hull;
        private final Map<UUID, Float> health = new HashMap<>();
        private final Optional<PadData.Plate> plate;
        private final Supplier<PadTravel.Plan> again;
        private int left = PadTuning.DEFAULT.countTicks();

        private Count(Entity traveller, Optional<PadData.Plate> plate, Supplier<PadTravel.Plan> again) {
            this.traveller = traveller;
            this.at = traveller.position();
            this.hull = traveller instanceof PodEntity pod ? pod.hull() : 0;
            PadTravel.riders(traveller)
                    .forEach(rider -> health.put(rider.getUUID(), rider.getHealth() + rider.getAbsorptionAmount()));
            this.plate = plate;
            this.again = again;
        }
    }

    private PadCountdown() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (UUID player : List.copyOf(COUNTS.keySet())) {
                step(server, player);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> COUNTS.clear());
    }

    /** Begins {@code player}'s count, in place of one already running. */
    static void start(ServerPlayer player, PadTravel.Plan.Trip trip, Supplier<PadTravel.Plan> again) {
        Entity traveller = trip.traveller();
        COUNTS.put(player.getUUID(), new Count(traveller, trip.departFrom(), again));
        sound((ServerLevel) traveller.level(), traveller.position(), DeepSound.TOWN_BREAKER);
    }

    /** True while {@code player} is counting. */
    // test-seam: PadTest sees a count begin, end and be called off
    public static boolean isCounting(ServerPlayer player) {
        return COUNTS.containsKey(player.getUUID());
    }

    /** One tick of {@code player}'s count: calls it off, goes on, or sends them. Nothing for one not counting. */
    // test-seam: PadTest runs a count to its end within one tick, while its swapped world data stands
    public static void step(MinecraftServer server, UUID player) {
        Count count = COUNTS.get(player);
        ServerPlayer pressed = server.getPlayerList().getPlayer(player);
        if (count == null) {
            return;
        }
        // A presser who logged out: told here, on the server thread, not from the disconnect event, which the netty
        // thread fires too.
        if (pressed == null) {
            COUNTS.remove(player);
            Component line = Component.translatable("message.deepcharter.pad.off_riders");
            tellEveryone(server, count, player, line, line);
            return;
        }
        Optional<String> off = calledOff(server, pressed, count);
        if (off.isPresent()) {
            COUNTS.remove(player);
            // To a rider, a presser who left is one more who got off.
            Component forPresser = Component.translatable("message.deepcharter.pad." + off.get());
            Component forRiders = off.get().equals("off_left")
                    ? Component.translatable("message.deepcharter.pad.off_riders")
                    : forPresser;
            tellEveryone(server, count, player, forPresser, forRiders);
            return;
        }
        ServerLevel level = (ServerLevel) count.traveller.level();
        if (count.left % BEAT == 0) {
            level.playSound(
                    null,
                    count.at.x,
                    count.at.y,
                    count.at.z,
                    DeepSound.PAD_COUNT.event(),
                    SoundSource.PLAYERS,
                    1.0F,
                    count.left == BEAT ? LAST_PITCH : 1.0F);
            tell(count, Component.translatable("message.deepcharter.pad.count", count.left / BEAT));
        }
        level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK, count.at.x, count.at.y + 0.2, count.at.z, 6, 0.8, 0.1, 0.8, 0.05);
        if (--count.left > 0) {
            return;
        }
        COUNTS.remove(player);
        Optional<Component> refusal = switch (count.again.get()) {
            case PadTravel.Plan.Refused refused -> Optional.of(refused.line());
            case PadTravel.Plan.Trip trip -> PadTravel.go(pressed, trip);
        };
        refusal.ifPresent(line -> tellEveryone(server, count, player, line, line));
    }

    private static Optional<String> calledOff(MinecraftServer server, ServerPlayer pressed, Count count) {
        Entity traveller = pressed.getVehicle() == null ? pressed : pressed.getVehicle();
        boolean sameRiders = PadTravel.riders(count.traveller)
                .map(ServerPlayer::getUUID)
                .collect(Collectors.toSet())
                .equals(count.health.keySet());
        if (!pressed.isAlive() || traveller != count.traveller || count.traveller.isRemoved()) {
            return Optional.of("off_left");
        }
        if (!sameRiders) {
            return Optional.of("off_riders");
        }
        if (traveller.position().distanceTo(count.at) > PadTuning.DEFAULT.stillBlocks()) {
            return Optional.of("off_moved");
        }
        boolean hurt = traveller instanceof PodEntity pod && pod.hull() < count.hull;
        for (Map.Entry<UUID, Float> rider : count.health.entrySet()) {
            ServerPlayer person = server.getPlayerList().getPlayer(rider.getKey());
            hurt |= person != null && person.getHealth() + person.getAbsorptionAmount() < rider.getValue();
        }
        if (hurt) {
            return Optional.of("off_hurt");
        }
        boolean gone = count.plate
                .filter(plate -> !PadPlates.isThere(server.getLevel(plate.dimension()), plate.pos()))
                .isPresent();
        return gone ? Optional.of("no_plate") : Optional.empty();
    }

    /** Why the count came to nothing, to all who were counting or are aboard now. */
    private static void tellEveryone(
            MinecraftServer server, Count count, UUID presser, Component forPresser, Component forRiders) {
        Stream.concat(
                        count.health.keySet().stream(),
                        PadTravel.riders(count.traveller).map(ServerPlayer::getUUID))
                .distinct()
                .forEach(rider -> {
                    ServerPlayer person = server.getPlayerList().getPlayer(rider);
                    if (person != null) {
                        // action-bar: message.deepcharter.pad.*
                        person.sendOverlayMessage(rider.equals(presser) ? forPresser : forRiders);
                    }
                });
    }

    private static void tell(Count count, Component line) {
        // action-bar: message.deepcharter.pad.count
        PadTravel.riders(count.traveller).toList().forEach(person -> person.sendOverlayMessage(line));
    }

    private static void sound(ServerLevel level, Vec3 at, DeepSound sound) {
        level.playSound(null, at.x, at.y, at.z, sound.event(), SoundSource.PLAYERS, 1.0F, 1.0F);
    }
}
