package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The navigator's passive listening (#1028, CREATURES.md section 8): a pod with the passive listener part hears the
 * creatures that move near it, with no ping. It listens every {@link ListeningTuning#intervalTicks()} while the pod has
 * power, and a creature with a sonar signature that is moving faster than {@link SonarTuning#movingSpeed()} within
 * {@link #range} ({@link ListeningTuning#rangeBlocks()}, or {@link ListeningTuning#sensorRangeBlocks()} with the
 * fossil sensor fitted, #1878) becomes a {@link HeardContact}. It is silent: it costs no power, plays no sound
 * and fires no {@link SonarEvents#PINGED}, so nothing that hears a ping hears it. What it hears is what the ping cannot
 * tell apart: a Drifter that pings as an empty cave hisses when it moves. Moloch's hollow things ({@link
 * SonarTags#HOLLOW}) make no sound for it either, and nothing that stands still is heard.
 *
 * <p>What it hears is the pod's {@link State}, synced, which the navigator's scope draws. {@link #heard} is the one
 * read of it, on both sides, so another part that shows what the listener hears (#1878's fossil sensor) reads that and
 * never the listener's own workings.
 */
public final class PodListening {
    public static final int VERSION = 2;

    /**
     * What the pod's listener hears now.
     *
     * @param powered false when the last listen found the pod without power, so the scope can say the listener is off
     *                rather than that nothing moves; true for a pod not yet listened to, so boarding shows no false OFF
     * @param heard   the contacts, nearest first, each held {@link ListeningTuning#holdTicks()} after it was last heard
     */
    public record State(boolean powered, List<HeardContact> heard) {
        public static final State EMPTY = new State(true, List.of());
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                State::powered,
                HeardContact.STREAM.apply(ByteBufCodecs.list()),
                State::heard,
                State::new);

        public State {
            heard = List.copyOf(heard);
        }
    }

    /**
     * Session only, as the Drifter alarm is: no {@code persistent}, so a pod saved and loaded again hears nothing until
     * its next listen, half a second later. What it heard a moment before a restart is no use after one.
     */
    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_listening"),
            builder -> builder.initializer(() -> Versioned.of(State.EMPTY))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /**
     * What moves and is no entity (#920).
     *
     * @param id   its own, so that one heard again updates its contact
     * @param kind the id the fossil sensor names it by
     */
    public record Voice(UUID id, Identifier kind, Vec3 at) {}

    /** Asked at every listen for what moves in a level now that no entity query finds. Never throws. */
    public static final Event<Voices> VOICES = EventFactory.createArrayBacked(Voices.class, listeners -> level -> {
        List<Voice> all = new ArrayList<>();
        for (Voices listener : listeners) {
            all.addAll(listener.voices(level));
        }
        return all;
    });

    @FunctionalInterface
    public interface Voices {
        List<Voice> voices(ServerLevel level);
    }

    private PodListening() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodListening::afterTick);
    }

    /** True when the pod has a passive listener that works: fitted, and counting for the pod's owner. Both sides. */
    public static boolean fitted(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.LISTENER) > 0;
    }

    /**
     * Whether the pod's listener had power at its last listen. Both sides, from the synced state; true when it cannot
     * be read, which {@link #heard} then shows as nothing heard.
     */
    public static boolean powered(PodEntity pod) {
        return Versioned.readable(pod, STATE).map(State::powered).orElse(true);
    }

    /**
     * What the pod's listener hears now, nearest first: empty without a working listener, without power, and when the
     * state cannot be read (logged once). Never throws. Works on both sides, from the synced state.
     */
    public static List<HeardContact> heard(PodEntity pod) {
        return Versioned.readable(pod, STATE).map(State::heard).orElse(List.of());
    }

    /**
     * True when the pod has a working fossil sensor (#1878) beside its listener: the scanner then shows what the
     * listener hears, by kind, and the listener hears {@link ListeningTuning#sensorRangeBlocks}. Both sides.
     */
    public static boolean sensed(PodEntity pod) {
        return fitted(pod) && PodComponents.effectiveTier(pod, ComponentTrack.FOSSIL_SENSOR) > 0;
    }

    /** How far the pod's listener hears: farther with a fossil sensor fitted. */
    public static int range(PodEntity pod) {
        return sensed(pod) ? ListeningTuning.DEFAULT.sensorRangeBlocks() : ListeningTuning.DEFAULT.rangeBlocks();
    }

    private static void afterTick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        Optional<State> read = Versioned.readable(pod, STATE);
        long now = level.getGameTime();
        // Pods listen on different ticks, by their id, so a colony of them does not all query on one.
        if (read.isEmpty() || Math.floorMod(now + pod.getId(), ListeningTuning.DEFAULT.intervalTicks()) != 0) {
            return;
        }
        boolean powered = PodEvents.isPowered(pod);
        State after = new State(
                powered, fitted(pod) && powered ? listen(pod, level, read.get().heard(), now) : List.of());
        if (!after.equals(read.get())) {
            pod.setAttached(STATE, Versioned.of(after));
        }
    }

    /**
     * The contacts after a listen at game time {@code now}: those heard now, and those of {@code before} still held.
     */
    private static List<HeardContact> listen(PodEntity pod, ServerLevel level, List<HeardContact> before, long now) {
        ListeningTuning tuning = ListeningTuning.DEFAULT;
        Map<UUID, HeardContact> contacts = new LinkedHashMap<>();
        for (HeardContact contact : before) {
            if (now - contact.heardAt() < tuning.holdTicks()) {
                contacts.put(contact.id(), contact);
            }
        }
        double range = range(pod);
        double moving = SonarTuning.DEFAULT.movingSpeed();
        Vec3 origin = pod.position();
        // entity-query: the listener hears what is loaded round the pod, which is in the pod's own and neighbouring
        // chunks; a creature in an unloaded chunk makes no sound, which is a miss, not a wrong answer.
        for (Entity creature : level.getEntities(
                pod,
                AABB.ofSize(origin, 2 * range, 2 * range, 2 * range),
                e -> e.isAlive() && SonarTags.isHeard(e) && !pod.hasPassenger(e))) {
            double away = creature.position().distanceTo(origin);
            if (away <= range && SonarEchoes.speedSquared(creature) >= moving * moving) {
                contacts.put(
                        creature.getUUID(),
                        new HeardContact(
                                creature.getUUID(),
                                EntityType.getKey(creature.getType()),
                                creature.blockPosition(),
                                (float) away,
                                now));
            }
        }
        for (Voice voice : VOICES.invoker().voices(level)) {
            double away = voice.at().distanceTo(origin);
            if (away <= range) {
                contacts.put(
                        voice.id(),
                        new HeardContact(voice.id(), voice.kind(), BlockPos.containing(voice.at()), (float) away, now));
            }
        }
        return contacts.values().stream()
                .sorted(Comparator.comparingDouble(HeardContact::distanceBlocks))
                .limit(tuning.maxContacts())
                .toList();
    }
}
