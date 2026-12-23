package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodMovement;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.buffer.ByteBuf;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The return gauge (#1275, docs/design/mechanics.md): a pod part that marks on the fuel gauge the fuel the climb home
 * takes, so the pilot can read when to turn back. Tier 1 draws the mark; tier 2 adds a chime as the tank nears it.
 *
 * <p>The mark is the fuel a climb straight up on the held rotor burns from the pod's height to the colony's pad (one
 * block over its ground), at the pod's load, engine and soot now. It is worked out from the same rules the pod moves
 * and burns by ({@link PodMovement#thrust}, {@link PodTuning.Movement#fall}, {@link PodFuel#drainPercentPerTick}), so
 * the two cannot drift apart, and {@code ReturnGaugeTest} drives the real pod up to hold it to the fuel burned.
 *
 * <p>It prices one climb: straight up an open bore on the held rotor alone. Each other way up costs more, and the
 * terminal's note and the handbook say so: a sprint (W with sprint) burns {@code PodSteeringTuning.sprintBurn} times
 * the moving rate and climbs no faster; a climb that bores into rock on the way burns the drilling rate ({@code
 * PodFuel.activity} checks the drill before the rotor); a shaft that has caved in or flooded since must be dug again;
 * and the drive across the surface to the pad is not counted.
 *
 * <p>A rescue tug has the tier 2 gauge built in (#2276), since a tow that runs dry on the climb drops the tug and its
 * load. It flies home to the hangar bay, so its mark is the way there: the same climb, and the drive straight across to
 * the bay. Its pilot is also told in words, once, as the tank nears the mark.
 *
 * <p>The server works the mark out, since only it knows the colony, and syncs it to every client. The client draws it
 * on the fuel bar, which is the pilot's ({@code PodSeat.showsPodStatus}), so the pilot sees it and a passenger does
 * not. A pod with no gauge has no mark.
 */
public final class ReturnGauge {
    public static final int VERSION = 1;

    /** Ticks between two workings of a pod's mark: often enough to follow a climb, rare enough to sync little. */
    public static final int REFRESH_TICKS = 10;

    /**
     * Ticks of climb the working follows tick by tick before it takes the climb speed as settled: past them a climb
     * that has not settled is one too slow to matter, and the rest is counted at its last speed.
     */
    private static final int MOST_STEPPED_TICKS = 2_000;

    /** A change of the climb speed under this, in blocks a tick, counts as settled. */
    private static final double SETTLED = 1e-7;

    /** The least change of the mark, in percent of the tank, that is synced again. */
    private static final float RESYNC_PERCENT = 0.05f;

    /**
     * What the pilot's client draws.
     *
     * @param fitted  the pod has a working gauge and a pad to climb to; false is {@link #NONE}, which draws nothing
     * @param percent the fuel the climb home takes, in percent of the tank: 0 at or above the pad; never negative
     * @param climbs  false when the pod cannot climb at all with its load (the cockpit's OVERLOADED), so no fuel is
     *                enough; {@code percent} is then 0
     * @param chimes  a tier 2 gauge: the pilot hears the point-of-no-return chime
     */
    public record Mark(boolean fitted, float percent, boolean climbs, boolean chimes) {
        /** No gauge, or no pad to climb to. */
        public static final Mark NONE = new Mark(false, 0f, false, false);

        public static final StreamCodec<ByteBuf, Mark> STREAM = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Mark::fitted,
                ByteBufCodecs.FLOAT,
                Mark::percent,
                ByteBufCodecs.BOOL,
                Mark::climbs,
                ByteBufCodecs.BOOL,
                Mark::chimes,
                Mark::new);

        public Mark {
            // NaN fails >= 0, so the wire refuses it too.
            if (!(percent >= 0f) || Float.isInfinite(percent)) {
                throw new IllegalArgumentException("a return mark is a finite share of the tank, got " + percent);
            }
            if (!climbs && percent != 0f) {
                throw new IllegalArgumentException("a pod that cannot climb has no mark to draw, got " + percent);
            }
            if (!fitted && (climbs || chimes)) {
                throw new IllegalArgumentException("a pod with no gauge has no mark, got " + percent + ", " + chimes);
            }
        }
    }

    /**
     * Synced and not saved: the server works it out again within {@link #REFRESH_TICKS} of a load. {@link Mark#NONE} on
     * a pod with no working gauge. Unreadable (a newer build's version on the wire) reads as no mark.
     */
    public static final AttachmentType<Versioned<Mark>> MARK = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "return_mark"),
            builder -> builder.initializer(() -> Versioned.of(Mark.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, Mark.STREAM), AttachmentSyncPredicate.all()));

    /** The line a tug's pilot is told as the tank nears the way home: the tank, the way home and the inventory key. */
    public static final String TUG_LINE = "deepcharter.hangar.tug_way_home";

    /** The line once the tank is under the way home: there is too little to get there, so only more fuel helps. */
    public static final String TUG_SHORT_LINE = "deepcharter.hangar.tug_short";

    /** The line, once a player, that says what the mark on a tug's fuel bar is, and its read mark. */
    public static final String TUG_MARK_LINE = "deepcharter.hangar.tug_mark";

    public static final Identifier TUG_MARK_READ =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/tug_way_home");

    /** What a tug's pilot has been told: who, and whether the tank was already under the way home. */
    private record Warned(UUID pilot, boolean short_) {}

    /**
     * The pilot each tug last warned, until the tank is back over the re-arm headroom or they leave. Ephemeral: a
     * reload tells a pilot again. Server thread only.
     */
    private static final Map<PodEntity, Warned> WARNED = new WeakHashMap<>();

    private ReturnGauge() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, ReturnGauge::refresh);
    }

    /** The pod's mark as last synced, on either side; empty with no gauge fitted. */
    public static Optional<Mark> mark(PodEntity pod) {
        return Versioned.readable(pod, MARK).filter(Mark::fitted);
    }

    /** The tier of the pod's gauge as it works, 0 for none. Server only: the parts are the server's. */
    public static int tier(PodEntity pod) {
        return pod.chassis().isTug() ? 2 : PodComponents.effectiveTier(pod, ComponentTrack.RETURN_GAUGE);
    }

    /**
     * The litres a climb of {@code blocks} straight up from rest burns, for {@code pod} as it is now: its stats, its
     * load and its engine's soot. Empty when the held rotor cannot climb at all. Either side.
     */
    public static OptionalDouble litresToClimb(PodEntity pod, double blocks) {
        PodStats stats = PodStats.of(pod);
        double gravity = pod.gravityPull(PodTuning.DEFAULT.movement().gravity());
        return percentToClimb(stats, PodLoad.of(pod, stats).lift(), gravity, EngineSoot.burnMultiplier(pod), blocks)
                .stream()
                .map(percent -> percent / PodTuning.DEFAULT.shell().fullFuel() * stats.tankLitres())
                .findFirst();
    }

    /**
     * The fuel, in percent of the tank, that a climb of {@code blocks} from rest burns on the held rotor, for a pod of
     * {@code stats} with {@code lift} of its engine left over its load, under {@code gravity}, burning {@code burn}
     * times the clean rate. It follows the pod's own tick: the rotor's push and gravity under the drag, capped at the
     * climb speed, with the moving burn for each tick of it. Empty when the rotor's push does not beat gravity.
     */
    public static OptionalDouble percentToClimb(PodStats stats, float lift, double gravity, float burn, double blocks) {
        if (blocks <= 0) {
            return OptionalDouble.of(0);
        }
        PodTuning.Movement movement = PodTuning.DEFAULT.movement();
        double thrust = lift > 0f ? PodMovement.thrust(stats, lift) : 0.0;
        if (thrust <= gravity) {
            return OptionalDouble.empty();
        }
        double perTick = PodFuel.drainPercentPerTick(stats, PodFuel.Activity.MOVING) * burn;
        double height = 0;
        double speed = 0;
        long ticks = 0;
        while (height < blocks && ticks < MOST_STEPPED_TICKS) {
            double next = Math.min(movement.fall(speed + thrust, gravity), stats.maxClimbSpeed());
            ticks++;
            height += next;
            boolean settled = Math.abs(next - speed) < SETTLED;
            speed = next;
            if (settled) {
                break;
            }
        }
        if (height < blocks) {
            if (!(speed > 0)) {
                return OptionalDouble.empty();
            }
            ticks += (long) Math.ceil((blocks - height) / speed);
        }
        return OptionalDouble.of(ticks * perTick);
    }

    /**
     * The handbook's rule of thumb (#1275): the litres a stock Mole with an empty bay burns climbing
     * {@link ClimbHomeHint#PER_METRES} straight up, from the same working as the mark, so a retune cannot leave the
     * page behind.
     */
    public static double stockLitresPerHundredMetres() {
        PodStats stock = PodStats.base();
        double percent = percentToClimb(
                        stock,
                        stock.enginePower(),
                        PodTuning.DEFAULT.movement().gravity(),
                        1f,
                        ClimbHomeHint.PER_METRES)
                .orElseThrow(() -> new IllegalStateException("a stock Mole with an empty bay must climb"));
        return percent / PodTuning.DEFAULT.shell().fullFuel() * stock.tankLitres();
    }

    /**
     * Whether a tier 2 gauge chimes now (#1275): the tank of {@code fuelPercent} has fallen to the chime's headroom
     * over the mark, and the chime is {@code armed}. Never for a pod at the pad (no climb) or one that cannot climb at
     * all, which the cockpit's OVERLOADED lamp already says.
     */
    public static boolean chimes(boolean armed, float fuelPercent, Mark mark) {
        return armed
                && mark.chimes()
                && mark.climbs()
                && mark.percent() > 0f
                && fuelPercent
                        <= mark.percent()
                                * (1f + FuelTuning.DEFAULT.returnGauge().chimeHeadroom());
    }

    /** Whether the chime re-arms: the tank of {@code fuelPercent} is back over the re-arm headroom over the mark. */
    public static boolean rearms(float fuelPercent, Mark mark) {
        return !mark.climbs()
                || fuelPercent
                        > mark.percent()
                                * (1f + FuelTuning.DEFAULT.returnGauge().rearmHeadroom());
    }

    /**
     * The height a pod stands at on the colony's pad: one over its ground. Empty before the colony is built, when its
     * data is unreadable, and for a pod outside the overworld, the colony's level, which has no climb to it.
     */
    private static OptionalDouble homeY(ServerLevel level) {
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return OptionalDouble.empty();
        }
        return Colony.placed(level.getServer()).stream()
                .mapToDouble(colony -> colony.groundY() + 1.0)
                .findFirst();
    }

    /** The mark for {@code pod} now, or empty when it has no working gauge or no home to climb to. Server only. */
    static Optional<Mark> working(PodEntity pod) {
        int tier = tier(pod);
        if (tier <= 0) {
            return Optional.empty();
        }
        if (!(pod.level() instanceof ServerLevel level)) {
            return Optional.empty();
        }
        OptionalDouble home = homeY(level);
        if (home.isEmpty()) {
            return Optional.empty();
        }
        boolean chimes = tier >= 2;
        OptionalDouble litres = litresToClimb(pod, home.getAsDouble() - pod.getY());
        if (litres.isEmpty()) {
            return Optional.of(new Mark(true, 0f, false, chimes));
        }
        float percent = (float) (litres.getAsDouble()
                / PodStats.of(pod).tankLitres()
                * PodTuning.DEFAULT.shell().fullFuel());
        if (pod.chassis().isTug()) {
            percent += (float) percentToBay(level, pod);
        }
        return Optional.of(new Mark(true, percent, true, chimes));
    }

    /** The fuel, in percent of the tank, that driving straight across to the hangar bay burns: 0 before it is built. */
    private static double percentToBay(ServerLevel level, PodEntity pod) {
        Optional<BlockPos> bay = Colony.anchor(level.getServer(), ColonyAnchor.HANGAR);
        if (bay.isEmpty()) {
            return 0;
        }
        PodStats stats = PodStats.of(pod);
        Vec3 middle = Vec3.atBottomCenterOf(bay.get());
        double blocks = Math.hypot(pod.getX() - middle.x, pod.getZ() - middle.z);
        double ticks = blocks / stats.horizontalSpeed();
        return ticks * PodFuel.drainPercentPerTick(stats, PodFuel.Activity.MOVING) * EngineSoot.burnMultiplier(pod);
    }

    /**
     * Tells a tug's pilot, once each, that the tank nears the fuel the way home takes, and that it is under it: in
     * litres, as the tug's own fuel gauge reads. The first time a player pilots one, says what the mark is.
     */
    private static void warnTug(PodEntity pod, Mark now) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot) || pod.stranded()) {
            WARNED.remove(pod);
            return;
        }
        if (now.fitted() && ReadMarks.isReadable(pilot) && !ReadMarks.isRead(pilot, TUG_MARK_READ)) {
            ReadMarks.mark(pilot, TUG_MARK_READ);
            pilot.sendSystemMessage(Component.translatable(TUG_MARK_LINE));
        }
        Warned last = WARNED.get(pod);
        if (last != null && !last.pilot().equals(pilot.getUUID())) {
            last = null;
        }
        boolean tooLittle = now.climbs() && pod.fuel() < now.percent();
        boolean tell = tooLittle ? last == null || !last.short_() : chimes(last == null, pod.fuel(), now);
        if (tell) {
            WARNED.put(pod, new Warned(pilot.getUUID(), tooLittle));
            double litresPerPercent =
                    PodStats.of(pod).tankLitres() / PodTuning.DEFAULT.shell().fullFuel();
            // action-bar: deepcharter.hangar.tug_way_home deepcharter.hangar.tug_short
            pilot.sendOverlayMessage(Component.translatable(
                    tooLittle ? TUG_SHORT_LINE : TUG_LINE,
                    ClimbHomeHint.litres(pod.fuel() * litresPerPercent),
                    ClimbHomeHint.litres(now.percent() * litresPerPercent),
                    Component.keybind("key.inventory")));
        } else if (last != null && rearms(pod.fuel(), now)) {
            WARNED.remove(pod);
        }
    }

    private static void refresh(PodEntity pod) {
        if (pod.tickCount % REFRESH_TICKS != 0) {
            return;
        }
        Mark now = working(pod).orElse(Mark.NONE);
        if (pod.chassis().isTug()) {
            warnTug(pod, now);
        }
        Optional<Mark> synced = Versioned.readable(pod, MARK);
        if (synced.isEmpty() || differs(synced.get(), now)) {
            pod.setAttached(MARK, Versioned.of(now));
        }
    }

    private static boolean differs(Mark synced, Mark now) {
        return synced.fitted() != now.fitted()
                || synced.climbs() != now.climbs()
                || synced.chimes() != now.chimes()
                || Math.abs(synced.percent() - now.percent()) >= RESYNC_PERCENT
                // Reaching the pad clears the mark at once, however small the last one was.
                || (synced.percent() > 0f) != (now.percent() > 0f);
    }
}
