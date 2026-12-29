package io.github.pkeppeler.deepcharter.creature.scab;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

/** What a crew is told of the Scabs (#931), and when. */
public final class ScabWords {
    /** The mark of a person who has been told once what the Scabs do. */
    public static final Identifier FIRST_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_scab_lid");

    /** Lids whose readout says what to press as well. */
    private static final int LESSONS = 3;

    /** One for each lid that a person was shut under, one more than the lessons. */
    private static final List<Identifier> LID_MARKS = IntStream.rangeClosed(1, LESSONS + 1)
            .mapToObj(lid -> Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/scab_lid_" + lid))
            .toList();

    private static final int SECOND_TICKS = 20;
    private static final int MINUTE_TICKS = 60 * SECOND_TICKS;

    private ScabWords() {}

    /** Whether {@code player} still reads what to press under a lid. Either side. */
    public static boolean isLearning(Player player) {
        return !ReadMarks.isRead(player, LID_MARKS.getLast());
    }

    /** A pair comes out: it may be far off, so the crew hears it through the rock, at the pod. */
    static void come(PodEntity pod) {
        pod.level().playSound(null, pod, DeepSound.CREATURE_SCAB_STIR.event(), SoundSource.HOSTILE, 1f, 1f);
        Component line = Component.translatable(
                "creature.deepcharter.scabs_come", ScabTuning.DEFAULT.draw().quietTicks() / SECOND_TICKS);
        // action-bar: creature.deepcharter.scabs_come
        crew(pod, player -> player.sendOverlayMessage(line));
    }

    /** The drill has rested for long enough. */
    static void turnBack(PodEntity pod) {
        crew(pod, player -> player.sendOverlayMessage(Component.translatable("creature.deepcharter.scabs_go")));
    }

    /** The first row of a lid is shut. */
    static void shut(PodEntity pod) {
        crew(pod, player -> {
            if (!ReadMarks.isReadable(player)) {
                return;
            }
            LID_MARKS.stream()
                    .filter(mark -> !ReadMarks.isRead(player, mark))
                    .findFirst()
                    .ifPresent(mark -> ReadMarks.mark(player, mark));
            if (!ReadMarks.isRead(player, FIRST_MARK)) {
                ReadMarks.mark(player, FIRST_MARK);
                ScabTuning.Crust crust = ScabTuning.DEFAULT.crust();
                player.sendSystemMessage(Component.translatable(
                        "creature.deepcharter.scabs_first",
                        Math.ceilDiv(crust.coolTicks() + crust.crumbleTicks(), MINUTE_TICKS),
                        Component.keybind("key.deepcharter.line_slab")));
            }
        });
    }

    /** A row of hot crust has taken {@code lost} points of the hull. It is told with what is left, so once will do. */
    public static void burned(PodEntity pod, float lost) {
        Component line = Component.translatable(
                "creature.deepcharter.scab_burns", Math.max(1, Math.round(lost)), Math.round(pod.hull()));
        // action-bar: creature.deepcharter.scab_burns
        crew(pod, player -> player.sendOverlayMessage(line));
    }

    private static void crew(PodEntity pod, Consumer<ServerPlayer> tell) {
        pod.getPassengers().stream()
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast)
                .forEach(tell);
    }
}
