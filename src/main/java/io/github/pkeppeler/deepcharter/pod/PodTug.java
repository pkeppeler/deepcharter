package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.Depth;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;

/**
 * The rescue tug's own rules (#1627, ADR 0128), beside the ones the parts it shares with every pod ask of it: its tank,
 * its reserve and its depth hold here; no drill in {@link PodDrill}; a cable for wrecks only in {@link PodTowing};
 * lost, not wrecked, in the wreck feature; bought and docked at the hangar.
 *
 * <p>The tug must always have the fuel to climb home with a wreck in tow. Its tank is {@link TugTuning#tankLitres},
 * full when bought. It burns at the Mole's rates, but never below the reserve of the depth it is at ({@link
 * #floorPercent}, which {@link PodFuel} keeps), and it is held from going deeper than its fuel keeps the climb home for
 * ({@link #depthLimit}, after each tick). A climb only lowers the reserve it must keep, so the fuel never falls under
 * it, and the reserve keeps a margin above sea level: the tank is never empty.
 */
public final class PodTug {
    public static final int VERSION = 1;

    /** Ticks between two lines of the same refusal to the pilot, as the drill's own refusals do. */
    private static final int LINE_TICKS = 40;
    /** The game time each held tug last told its pilot why. Weak, and holds no entity in its values. Server only. */
    private static final Map<PodEntity, Long> HELD_TOLD = Collections.synchronizedMap(new WeakHashMap<>());
    /** Blocks of rounding the depth limit forgives. */
    private static final float ROUNDING_SLACK = 1e-3f;

    /**
     * Whether the tug has left the hangar bay since it was bought: only a tug that has been out docks when it comes
     * back, so a pilot who climbs in and out in the bay does not lose it.
     */
    public record State(boolean launched) {
        public static final State NEW = new State(false);
        public static final MapCodec<State> BODY =
                Codec.BOOL.fieldOf("launched").xmap(State::new, State::launched);
    }

    /** Saved, not synced: only the hangar reads it, on the server. */
    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tug"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.NEW)));

    private PodTug() {}

    static void init() {
        PodStats.MODIFY.register(PodStats.BASE, (pod, stats) -> isTug(pod) ? withTank(stats) : stats);
        PodEvents.AFTER_TICK.register(PodTug::holdDepth);
    }

    public static boolean isTug(PodEntity pod) {
        return pod.chassis().isTug();
    }

    /**
     * A tug's stats: the tank {@link TugTuning#tankLitres} holds. Public so the handbook and a test can show what a tug
     * carries.
     */
    public static PodStats withTank(PodStats stats) {
        return stats.withTankLitres(TugTuning.DEFAULT.tankLitres(stats));
    }

    /**
     * The fuel, in percent of the tank, that the tug keeps back where it is: the climb home from its depth. Either
     * side.
     */
    public static float floorPercent(PodEntity pod) {
        PodStats stats = PodStats.of(pod);
        float litres = TugTuning.DEFAULT.reserveLitres(stats, Depth.of(pod.level(), pod.getBlockY()));
        return Math.min(
                PodTuning.DEFAULT.shell().fullFuel(),
                litres / stats.tankLitres() * PodTuning.DEFAULT.shell().fullFuel());
    }

    /**
     * The deepest depth, in metres below sea level, from which the tug's fuel still holds the climb home: the cockpit
     * shows it as the tug's range, and the tug is held at it. Either side, from the synced fuel.
     */
    public static int depthLimit(PodEntity pod) {
        PodStats stats = PodStats.of(pod);
        float litres = pod.fuel() / PodTuning.DEFAULT.shell().fullFuel() * stats.tankLitres();
        // The slack keeps a tug whose fuel is exactly its reserve at its own depth: float rounding must not lift it a
        // block a tick.
        return Mth.floor(litres / TugTuning.DEFAULT.litresPerBlock(stats) + ROUNDING_SLACK)
                - TugTuning.DEFAULT.homeMarginBlocks();
    }

    /**
     * True once the tug has left the hangar bay. Unreadable state reads as not yet (logged once), so such a tug never
     * docks.
     */
    public static boolean launched(PodEntity pod) {
        return Versioned.readable(pod, STATE).map(State::launched).orElse(false);
    }

    /** Server only: records that the tug has left the bay. Unreadable state is left alone (logged once by the read). */
    public static void markLaunched(PodEntity pod) {
        if (Versioned.readable(pod, STATE).filter(state -> !state.launched()).isPresent()) {
            Versioned.modifyOrThrow(pod, STATE, state -> new State(true));
        }
    }

    /**
     * After each tick: a tug below the depth its fuel keeps the climb home for is lifted back to it and stops sinking,
     * and its pilot is told why. A towed tug is its tower's to move.
     */
    private static void holdDepth(PodEntity pod) {
        if (!isTug(pod) || PodTowing.isTowed(pod)) {
            return;
        }
        int excess = Depth.of(pod.level(), pod.getBlockY()) - depthLimit(pod);
        if (excess <= 0) {
            return;
        }
        pod.setPos(pod.getX(), pod.getY() + excess, pod.getZ());
        pod.setDeltaMovement(pod.getDeltaMovement().multiply(1, 0, 1));
        pod.resetFallDistance();
        // The hold lifts the tug only on the ticks it has sunk a block, so the line keeps its own clock.
        long now = pod.level().getGameTime();
        Long told = HELD_TOLD.get(pod);
        if (pod.getControllingPassenger() instanceof ServerPlayer pilot && (told == null || now - told >= LINE_TICKS)) {
            HELD_TOLD.put(pod, now);
            pilot.sendOverlayMessage(Component.translatable(
                    "deepcharter.pod.tug.depth_held", String.format(Locale.ROOT, "%,d", depthLimit(pod))));
        }
    }

    /** Tells the pilot, now and then while it holds, that the tug has no drill. */
    static void refuseDrill(PodEntity pod) {
        if (pod.getControllingPassenger() instanceof ServerPlayer pilot && pod.tickCount % LINE_TICKS == 0) {
            pilot.sendOverlayMessage(Component.translatable("deepcharter.pod.tug.no_drill"));
        }
    }
}
