package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * What the Great Listener's body (#929) shows of the fight, for every client that is near: how far its legs are down,
 * and what each does. It names moments of the game's clock, not counts, so it is sent only when something else begins,
 * and every client works out from it where a leg is now. The truth is {@link GreatListenerFight}.
 *
 * @param phase     what the whole of it does
 * @param drop      how far its legs are down
 * @param heldUntil when a sonar burst lets go of it
 * @param legs      its legs
 */
public record GreatListenerPose(Phase phase, Drop drop, long heldUntil, List<Leg> legs) {
    /** Blocks from the lair's floor to the hub that its legs turn on. */
    public static final double HUB = 26;
    /** Blocks along a thigh, from the middle of the hub to the knee, out and up. */
    private static final double THIGH_OUT = 13;

    private static final double THIGH_UP = 5.25;
    /** Blocks from the floor to the ankle of a leg that stands on it: the node and the spike are under that. */
    public static final double ANKLE = 5;
    /** How far to the side a thigh follows its foot: the more, the less. */
    private static final double THIGH_STAYS = 30;
    /** Blocks from the hub's axis, and down from the knee, to the ankle of a leg that is drawn up. */
    private static final double DRAWN_OUT = 11;

    private static final double DRAWN_DOWN = 11;
    /** The same of a leg that a charge has broken: it hangs further in. */
    private static final double FOLDED_OUT = 8;

    /** Ticks in which a charge's blast throws a leg up. */
    private static final int FOLDS_TICKS = 24;

    /** Of the ticks before a strike: in the first it swings over the place, in the last it draws back and falls. */
    private static final int SWING_TICKS = 16;

    private static final int DRAWS_BACK_TICKS = 6;
    private static final int FALLS_TICKS = 2;
    /** Ticks after a strike for which it stays in the ground, and in which it goes back to its foot. */
    private static final int STUCK_TICKS = 6;

    private static final int BACK_TICKS = 18;
    /** Ticks after a strike until its foot is home. */
    static final int AWAY_TICKS = STUCK_TICKS + BACK_TICKS;
    /** Ticks in which what a pose jumps by is made up: a burst has all of its legs down at once. */
    static final int EASE_TICKS = 8;
    /** Blocks further up that its foot hangs before a strike, over a pod too, and how far it draws back. */
    private static final double HANGS = 4;

    private static final double DRAWS_BACK = 1.5;
    private static final double SWING_UP = 3;

    /** What the whole of it does. */
    public enum Phase {
        /** One more cluster of crystal in the roof. */
        SLEEPS,
        WARNS,
        LISTENS,
        LEAVES;

        private static final StreamCodec<ByteBuf, Phase> STREAM =
                ByteBufCodecs.idMapper(i -> values()[i], Phase::ordinal);
    }

    /** What a crew sees of a node. */
    public enum Node {
        /** Its foot is not on the ground. */
        AWAY,
        SHUT,
        /** It would take a charge. */
        LIT,
        /** A charge burns on it. */
        BURNS;

        private static final StreamCodec<ByteBuf, Node> STREAM =
                ByteBufCodecs.idMapper(i -> values()[i], Node::ordinal);
    }

    /**
     * How far its legs are down, in ticks of {@code downTicks}.
     *
     * @param from how far they were
     * @param at   when that was
     * @param way  1 while they come down, -1 while they go up
     */
    public record Drop(int from, long at, int way) {
        static final Drop UP = new Drop(0, 0, -1);
        private static final StreamCodec<ByteBuf, Drop> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Drop::from,
                ByteBufCodecs.VAR_LONG,
                Drop::at,
                ByteBufCodecs.INT,
                Drop::way,
                Drop::new);

        double ticks(double now) {
            return Mth.clamp(
                    from + way * Math.max(0, now - at),
                    0,
                    GreatListenerTuning.DEFAULT.legs().downTicks());
        }

        /** This, as long as it says that they are {@code down} at {@code now}. */
        Drop at(int down, long now) {
            double was = ticks((double) now);
            return was == down ? this : new Drop(down, now, down > ticks(now - 1.0) ? 1 : -1);
        }

        /** They go up from where they are now. */
        Drop up(long now) {
            return way < 0 ? this : new Drop((int) ticks((double) now), now, -1);
        }
    }

    /**
     * A strike, before it falls and after.
     *
     * @param at    the place
     * @param on    how far over it a pod's roof is that the foot comes down on; 0 for the ground
     * @param falls when it falls there
     */
    public record Strike(Vec3 at, float on, long falls) {
        private static final StreamCodec<ByteBuf, Strike> STREAM = StreamCodec.composite(
                Vec3.STREAM_CODEC,
                Strike::at,
                ByteBufCodecs.FLOAT,
                Strike::on,
                ByteBufCodecs.VAR_LONG,
                Strike::falls,
                Strike::new);
    }

    /**
     * A leg that a charge has broken.
     *
     * @param since  when
     * @param stands when it stands again; {@link #LATER} until it is on its way down
     */
    public record Fold(long since, long stands) {
        static final long LATER = Long.MAX_VALUE;
        private static final StreamCodec<ByteBuf, Fold> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Fold::since, ByteBufCodecs.VAR_LONG, Fold::stands, Fold::new);

        /** How far it is folded, from 0 to 1. */
        double share(double now) {
            double rises = stands == LATER
                    ? 1
                    : (stands - now) / GreatListenerTuning.DEFAULT.legs().riseTicks();
            return smooth((now - since) / FOLDS_TICKS) * smooth(rises);
        }
    }

    /**
     * One of its legs.
     *
     * @param foot   where it stands
     * @param strike its last strike, or the next
     * @param fold   how it is folded, while it is
     * @param node   what its node shows
     * @param blows  when the charge on its node goes off
     */
    public record Leg(BlockPos foot, Optional<Strike> strike, Optional<Fold> fold, Node node, long blows) {
        private static final StreamCodec<ByteBuf, Leg> STREAM = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                Leg::foot,
                ByteBufCodecs.optional(Strike.STREAM),
                Leg::strike,
                ByteBufCodecs.optional(Fold.STREAM),
                Leg::fold,
                Node.STREAM,
                Leg::node,
                ByteBufCodecs.VAR_LONG,
                Leg::blows,
                Leg::new);

        Leg(BlockPos foot) {
            this(foot, Optional.empty(), Optional.empty(), Node.AWAY, 0);
        }

        /** Drawn up as it is, with nothing going on but that it is broken. */
        Leg broken() {
            return new Leg(foot, Optional.empty(), fold.map(was -> new Fold(was.since(), Fold.LATER)), Node.AWAY, 0);
        }

        /** Where it stands. */
        public Vec3 stand() {
            return Vec3.atBottomCenterOf(foot);
        }
    }

    static final StreamCodec<ByteBuf, GreatListenerPose> STREAM = StreamCodec.composite(
            Phase.STREAM,
            GreatListenerPose::phase,
            Drop.STREAM,
            GreatListenerPose::drop,
            ByteBufCodecs.VAR_LONG,
            GreatListenerPose::heldUntil,
            Leg.STREAM.apply(ByteBufCodecs.list()),
            GreatListenerPose::legs,
            GreatListenerPose::new);

    static final GreatListenerPose NONE = new GreatListenerPose(Phase.SLEEPS, Drop.UP, 0, List.of());

    public GreatListenerPose {
        legs = List.copyOf(legs);
    }

    static GreatListenerPose asleep(LairData.Lair lair) {
        return new GreatListenerPose(
                Phase.SLEEPS, Drop.UP, 0, lair.feet().stream().map(Leg::new).toList());
    }

    /** Whether a sonar burst holds it at {@code now}. */
    public boolean isHeld(double now) {
        return now < heldUntil;
    }

    /** Ticks since {@code strike} was announced, at which it stands still while a burst holds it. */
    private double lifted(Strike strike, double now) {
        return GreatListenerTuning.DEFAULT.strike().liftTicks() - (strike.falls() - Math.max(now, (double) heldUntil));
    }

    /** Ticks until {@code strike} falls, which stand still while a burst holds it; less than 0 once it has. */
    public double left(Strike strike, double now) {
        return GreatListenerTuning.DEFAULT.strike().liftTicks() - lifted(strike, now);
    }

    /** What is left of the time from the lift of {@code strike} to its fall, from 1 to 0. */
    public double closes(Strike strike, double now) {
        return Mth.clamp(
                left(strike, now) / GreatListenerTuning.DEFAULT.strike().liftTicks(), 0, 1);
    }

    /**
     * Where the ankle of {@code leg} is at {@code now}: over its foot, over the place it is to strike, or drawn up.
     *
     * @param middle of the lair's floor
     */
    public Vec3 ankle(Leg leg, Vec3 middle, double now) {
        Vec3 own = leg.stand().subtract(middle).multiply(1, 0, 1).normalize();
        Vec3 stands = leg.stand().add(0, ANKLE, 0);
        double high = middle.y + HUB + THIGH_UP - DRAWN_DOWN;
        Vec3 up = new Vec3(middle.x, high, middle.z).add(own.scale(DRAWN_OUT));
        Vec3 at = stands.lerp(up, drawn(now));
        double folded = folded(leg, now);
        if (folded > 0) {
            at = at.lerp(new Vec3(middle.x, high, middle.z).add(own.scale(FOLDED_OUT)), folded);
        }
        if (leg.strike().isPresent()) {
            Strike strike = leg.strike().get();
            double since = lifted(strike, now);
            double over = over(since);
            at = at.lerp(strike.at().add(0, ANKLE + height(strike, now), 0), over)
                    .add(0, SWING_UP * Math.sin(Math.PI * over), 0);
        }
        return at;
    }

    /** How far a charge has broken {@code leg}, from 0 to 1. */
    public double folded(Leg leg, double now) {
        return leg.fold().map(fold -> fold.share(now)).orElse(0.0);
    }

    /** How far its legs are drawn up to the hub, from 0 to 1. */
    public double drawn(double now) {
        return 1 - smooth(drop.ticks(now) / GreatListenerTuning.DEFAULT.legs().downTicks());
    }

    /** How far a leg is on its way from its foot to the place it strikes, and back, {@code since} it was announced. */
    private static double over(double since) {
        double left = since - GreatListenerTuning.DEFAULT.strike().liftTicks() - STUCK_TICKS;
        return left <= 0 ? smooth(since / SWING_TICKS) : 1 - smooth(left / BACK_TICKS);
    }

    /** How high over the place its spike is. */
    private double height(Strike strike, double now) {
        double left = GreatListenerTuning.DEFAULT.strike().liftTicks() - lifted(strike, now);
        if (left <= 0) {
            return strike.on();
        }
        double back = Math.max(HANGS, strike.on() + DRAWS_BACK)
                + DRAWS_BACK * smooth((DRAWS_BACK_TICKS + FALLS_TICKS - left) / DRAWS_BACK_TICKS);
        return left < FALLS_TICKS ? Mth.lerp(left / FALLS_TICKS, strike.on(), back) : back;
    }

    /** Blocks further up than on the ground that the foot of {@code leg} hangs over the place it is to strike. */
    public double hangs(Leg leg, double now) {
        return leg.strike().map(strike -> height(strike, now)).orElse(0.0);
    }

    /**
     * How far the claws of {@code leg} are spread at {@code now}, from 0 to 1. Spread, their points stand on the ground
     * in a ring as wide as the strike reaches, while its foot still hangs.
     */
    public double claws(Leg leg, double now) {
        return leg.strike().map(strike -> over(lifted(strike, now))).orElse(0.0);
    }

    /** Where the knee of a leg whose foot stands at {@code foot} is while its ankle is at {@code ankle}. */
    public static Vec3 knee(Vec3 foot, Vec3 middle, Vec3 ankle) {
        Vec3 own = foot.subtract(middle).multiply(1, 0, 1).normalize();
        Vec3 way = own.scale(THIGH_STAYS)
                .add(ankle.subtract(middle).multiply(1, 0, 1))
                .normalize();
        return middle.add(way.x * THIGH_OUT, HUB + THIGH_UP, way.z * THIGH_OUT);
    }

    static double smooth(double share) {
        double t = Mth.clamp(share, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
