package io.github.pkeppeler.deepcharter.creature.listener;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * The Echoes (#928, CREATURES.md section 5): the Lattice remembers where pods and crew were when a ping went out, and
 * now and then gives it back with a later ping, as contacts that moved. Nothing is there. They live in one ping's
 * picture alone: the next ping does not have them, the passive listener never hears them, and they are no waypoint and
 * no wreck. So a navigator who pings twice, or listens, tells them from the rest.
 *
 * <p>Held in memory only, as every ping's picture is over in seconds.
 */
final class Echoes {
    static final Identifier FIRST_MARK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_lattice_echo");

    /** (A) At most this share of the pings that may have one do. */
    private static final double CHANCE = 0.25;
    /** (A) Ticks from one pod's Echo to its next: two minutes, so that a second ping never has one too. */
    static final int APART_TICKS = 2400;
    /** The most contacts of one Echo: a pod and two of its crew. */
    private static final int MOST = 3;
    /** Ticks for which a place is still the present and not a memory. */
    private static final int OLD_TICKS = 1200;

    private static final int REMEMBERED = 48;
    /** How near the pod an Echo is, at least: a contact at the hull would send a pilot off it. */
    private static final double NEAREST = 10;

    /** Where somebody was when a ping went out, and the game time of it. */
    private record Voice(BlockPos at, long when) {}

    /** When {@code pod} last had one, and whether its crew has pinged since. */
    private record Last(long when, boolean gone) {}

    private static final Map<ResourceKey<Level>, Deque<Voice>> VOICES = new HashMap<>();
    /** Weak and by identity. Server thread only. */
    private static final Map<PodEntity, Last> LAST = new MapMaker().weakKeys().makeMap();

    private static final Map<PodEntity, RandomSource> SEEDED =
            new MapMaker().weakKeys().makeMap();

    private Echoes() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            VOICES.clear();
            LAST.clear();
            SEEDED.clear();
        });
        SonarEvents.COLLECT.register(Echoes::collect);
    }

    /** Makes {@code pod}'s rolls come from {@code random}. */
    static void seed(PodEntity pod, RandomSource random) {
        SEEDED.put(pod, random);
    }

    private static void collect(SonarPing ping, SonarEvents.Sink sink) {
        if (!Rings.inLattice(ping.level(), ping.origin())) {
            return;
        }
        long now = ping.level().getGameTime();
        Last last = LAST.get(ping.pod());
        if (last != null && !last.gone()) {
            LAST.put(ping.pod(), new Last(last.when(), true));
            tell(ping.pod());
        }
        RandomSource random = SEEDED.getOrDefault(ping.pod(), ping.level().getRandom());
        if ((last == null || now - last.when() >= APART_TICKS) && random.nextDouble() < CHANCE) {
            List<BlockPos> contacts = contacts(ping, now, random);
            contacts.forEach(at -> sink.add(SonarKind.MOVED, at));
            LAST.put(ping.pod(), new Last(now, false));
        }
        remember(ping, now);
    }

    private static void remember(SonarPing ping, long now) {
        Deque<Voice> voices = VOICES.computeIfAbsent(ping.level().dimension(), key -> new ArrayDeque<>());
        voices.addLast(new Voice(ping.pod().blockPosition(), now));
        for (ServerPlayer person : ping.level().players()) {
            if (person.getVehicle() == null
                    && !person.isSpectator()
                    && person.position().closerThan(ping.origin(), ping.rangeBlocks())) {
                voices.addLast(new Voice(person.blockPosition(), now));
            }
        }
        while (voices.size() > REMEMBERED) {
            voices.removeFirst();
        }
    }

    /**
     * One to three contacts in the ping's range: where somebody was a minute ago or longer, or, in ground that
     * remembers nobody yet, a few in file, as a crew walks.
     */
    private static List<BlockPos> contacts(SonarPing ping, long now, RandomSource random) {
        double range = SonarTuning.DEFAULT.rangeBlocks() - 1;
        int count = 1 + random.nextInt(MOST);
        List<BlockPos> old = new ArrayList<>();
        for (Voice voice : VOICES.getOrDefault(ping.level().dimension(), new ArrayDeque<>())) {
            double away = Math.sqrt(voice.at().distToCenterSqr(ping.origin()));
            if (now - voice.when() >= OLD_TICKS && away >= NEAREST && away <= range && !old.contains(voice.at())) {
                old.add(voice.at());
            }
        }
        if (!old.isEmpty()) {
            Collections.reverse(old);
            return List.copyOf(old.subList(0, Math.min(count, old.size())));
        }
        double angle = random.nextDouble() * Mth.TWO_PI;
        double away = Mth.lerp(random.nextDouble(), NEAREST + 2, range - 6);
        List<BlockPos> file = new ArrayList<>();
        for (int n = 0; n < count; n++) {
            double along = away + 2.5 * n;
            file.add(BlockPos.containing(
                    ping.origin().add(Math.cos(angle) * along, random.nextInt(3) - 1, Math.sin(angle) * along)));
        }
        return file;
    }

    /** Tells the navigator, once ever, what to do about contacts that are not there any more. */
    private static void tell(PodEntity pod) {
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player
                    && PodSeat.isNavigator(pod, player)
                    && ReadMarks.isReadable(player)
                    && !ReadMarks.isRead(player, FIRST_MARK)) {
                ReadMarks.mark(player, FIRST_MARK);
                player.sendSystemMessage(Component.translatable("creature.deepcharter.echo_gone"));
            }
        }
    }
}
