package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryGrip;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The operator's manipulator arm (#921, CREATURES section 8): from the operator's seat the attack button sends it to
 * the limpet that has been on the hull longest, and a second later that one is off. It reaches every {@link HullSpot},
 * costs nothing, and takes one at a time. Which one it takes next is the same sum on both sides ({@link #next}), so the
 * operator's panel and mark show it before the press.
 *
 * <p>The swing is session only: a pod that loads or crosses has its arm at rest, and the limpet is still there to take.
 */
public final class HullArm {
    public static final int VERSION = 1;

    /**
     * The last swing.
     *
     * @param spot  where it went; empty for an arm that has not been used
     * @param since the game time of the press
     */
    public record Swing(Optional<HullSpot> spot, long since) {
        public static final Swing REST = new Swing(Optional.empty(), 0L);
        public static final StreamCodec<ByteBuf, Swing> STREAM = StreamCodec.composite(
                ByteBufCodecs.optional(HullSpot.STREAM), Swing::spot, ByteBufCodecs.VAR_LONG, Swing::since, Swing::new);
    }

    public static final AttachmentType<Versioned<Swing>> SWING = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hull_arm"),
            builder -> builder.initializer(() -> Versioned.of(Swing.REST))
                    .syncWith(Versioned.streamCodec(VERSION, Swing.STREAM), AttachmentSyncPredicate.all()));

    private HullArm() {}

    static void init() {
        PodEvents.AFTER_TICK.register(HullArm::afterTick);
    }

    /** The swing that is under way, or whose arm is still on its way back; empty at rest. Either side. */
    public static Optional<Swing> swing(PodEntity pod) {
        long now = pod.level().getGameTime();
        return Versioned.readable(pod, SWING)
                .filter(swing -> swing.spot().isPresent()
                        && now >= swing.since()
                        && now - swing.since() < PodLimpetTuning.DEFAULT.armReloadTicks());
    }

    /**
     * Something the arm takes off a hull.
     *
     * @param next where the next of it is on a pod; empty with none. Either side
     * @param pry  takes that one off the spot, with a sound of its own; false when it is gone
     */
    private record Work(Function<PodEntity, Optional<HullSpot>> next, BiPredicate<PodEntity, HullSpot> pry) {}

    /** What the arm takes, the most urgent first. */
    private static final List<Work> WORK = List.of(
            // A coil of the Undertow's lies over the roof (#922).
            new Work(
                    pod -> Undertow.coils(pod) > 0 ? Optional.of(HullSpot.TOP) : Optional.empty(),
                    (pod, spot) -> Undertow.pry(pod)),
            new Work(pod -> RecoveryGrip.of(pod).map(RecoveryGrip::spot), (pod, spot) -> RecoveryUnits.pry(pod)),
            // The limpet that has been on longest.
            new Work(
                    pod -> PodLimpets.of(pod).grips().stream().findFirst().map(PodLimpets.Grip::spot),
                    HullArm::pryLimpet));

    private static boolean pryLimpet(PodEntity pod, HullSpot spot) {
        if (!PodLimpets.pry(pod, spot)) {
            return false;
        }
        play(pod, spot, DeepSound.CREATURE_LIMPET_PRY);
        return true;
    }

    /** Where the arm would go now: to the first of its {@link #WORK} there is. Either side. */
    public static Optional<HullSpot> next(PodEntity pod) {
        return WORK.stream().flatMap(work -> work.next().apply(pod).stream()).findFirst();
    }

    /** {@code player} pressed the button: the arm of the pod they operate goes to work, or nothing happens. */
    static void pressBy(ServerPlayer player) {
        if (player.getVehicle() instanceof PodEntity pod && PodSeat.isOperator(pod, player)) {
            press(pod);
        }
    }

    /** Server only: sends the arm to the next limpet; nothing when there is none, or the arm is busy. */
    public static void press(PodEntity pod) {
        Optional<HullSpot> next = next(pod);
        if (next.isEmpty() || swing(pod).isPresent()) {
            return;
        }
        pod.setAttached(SWING, Versioned.of(new Swing(next, pod.level().getGameTime())));
        play(pod, next.get(), DeepSound.POD_ARM_REACH);
    }

    private static void afterTick(PodEntity pod) {
        Optional<Swing> swing = swing(pod);
        if (swing.isEmpty() || pod.level().getGameTime() - swing.get().since() != PodLimpetTuning.DEFAULT.armTicks()) {
            return;
        }
        HullSpot spot = swing.get().spot().orElseThrow();
        // The first that is still there; it says itself that it is off.
        for (Work work : WORK) {
            if (work.pry().test(pod, spot)) {
                return;
            }
        }
    }

    private static void play(PodEntity pod, HullSpot spot, DeepSound sound) {
        Vec3 at = spot.hold(pod);
        pod.level().playSound(null, at.x, at.y, at.z, sound.event(), SoundSource.PLAYERS, 1f, 1f);
    }
}
