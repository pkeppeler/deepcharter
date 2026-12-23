package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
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
    /** Ticks between the chime and the line that counts down. */
    private static final int BEAT = 20;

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
            traveller
                    .getSelfAndPassengers()
                    .filter(ServerPlayer.class::isInstance)
                    .map(ServerPlayer.class::cast)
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
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> COUNTS.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> COUNTS.clear());
    }

    /** Begins {@code player}'s count, in place of one already running. */
    static void start(ServerPlayer player, PadTravel.Plan plan, Supplier<PadTravel.Plan> again) {
        Entity traveller = Objects.requireNonNull(plan.traveller(), "a plan that goes has a traveller");
        COUNTS.put(player.getUUID(), new Count(traveller, plan.departFrom(), again));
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
        if (pressed == null) {
            COUNTS.remove(player);
            return;
        }
        Optional<String> off = calledOff(server, pressed, count);
        if (off.isPresent()) {
            COUNTS.remove(player);
            // action-bar: message.deepcharter.pad.*
            pressed.sendOverlayMessage(Component.translatable("message.deepcharter.pad." + off.get()));
            return;
        }
        ServerLevel level = (ServerLevel) count.traveller.level();
        if (count.left % BEAT == 0) {
            sound(level, count.at, DeepSound.FUEL_RETURN_CHIME);
            tell(count, Component.translatable("message.deepcharter.pad.count", count.left / BEAT));
        }
        level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK, count.at.x, count.at.y + 0.2, count.at.z, 6, 0.8, 0.1, 0.8, 0.05);
        if (--count.left > 0) {
            return;
        }
        COUNTS.remove(player);
        PadTravel.Plan plan = count.again.get();
        plan.refusal()
                .or(() -> PadTravel.go(pressed, plan))
                // action-bar: message.deepcharter.pad.*
                .ifPresent(pressed::sendOverlayMessage);
    }

    private static Optional<String> calledOff(MinecraftServer server, ServerPlayer pressed, Count count) {
        Entity traveller = pressed.getVehicle() == null ? pressed : pressed.getVehicle();
        if (!pressed.isAlive() || traveller != count.traveller || count.traveller.isRemoved()) {
            return Optional.of("off_left");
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

    private static void tell(Count count, Component line) {
        for (Entity rider :
                new ArrayList<>(count.traveller.getSelfAndPassengers().toList())) {
            if (rider instanceof ServerPlayer person) {
                // action-bar: message.deepcharter.pad.count
                person.sendOverlayMessage(line);
            }
        }
    }

    private static void sound(ServerLevel level, Vec3 at, DeepSound sound) {
        level.playSound(null, at.x, at.y, at.z, sound.event(), SoundSource.PLAYERS, 1.0F, 1.0F);
    }
}
