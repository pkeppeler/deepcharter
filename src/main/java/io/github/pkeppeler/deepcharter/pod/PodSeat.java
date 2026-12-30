package io.github.pkeppeler.deepcharter.pod;

import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;

/**
 * Where a rider sits in a pod, which is the order they boarded: the first aboard is the pilot, who drives, and the second is the
 * navigator, who sees the scanner and works the sonar ({@link PodSonar}). A Badger's third aboard is the operator
 * (#2164), who fires charges from the pod ({@code ChargeLauncher}, #923). A rider may also take the operator's seat
 * while it is free, and give it up again ({@link PodSeats#swap}). When the pilot gets off, the navigator is the first
 * aboard, and is the pilot, and the operator is the navigator. The fourth aboard, on a chassis with that many seats, is
 * the fitter (#713), who works the brick press and covers lava while the pod drives ({@link PodFitter}); their seat is
 * taken and given up as the operator's is.
 */
public enum PodSeat {
    PILOT,
    NAVIGATOR,
    OPERATOR,
    FITTER;

    static final StreamCodec<ByteBuf, PodSeat> STREAM =
            ByteBufCodecs.idMapper(index -> values()[index], PodSeat::ordinal);

    /**
     * The seat of {@code rider} in {@code pod}, or empty when the rider holds no seat. The seat comes from the server's assignment ({@link PodSeats}), so
     * a client that has not loaded another rider still gives each rider its role. A rider the assignment has not reached yet (a tick after boarding)
     * takes the next seat after the listed ones, so it is empty only for an entity that is not aboard or sits past the
     * last role: a render or tick path treats that as no readout and never throws.
     */
    public static Optional<PodSeat> find(PodEntity pod, Entity rider) {
        return PodSeats.seat(pod, rider.getUUID());
    }

    /** True when {@code rider} is the operator, the third seat of a Badger. */
    public static boolean isOperator(PodEntity pod, Entity rider) {
        return find(pod, rider).filter(seat -> seat == OPERATOR).isPresent();
    }

    /** True when {@code rider} is the navigator, who works the sonar. */
    public static boolean isNavigator(PodEntity pod, Entity rider) {
        return find(pod, rider).filter(seat -> seat == NAVIGATOR).isPresent();
    }

    /** True when {@code rider} is the fitter, the fourth seat. */
    public static boolean isFitter(PodEntity pod, Entity rider) {
        return find(pod, rider).filter(seat -> seat == FITTER).isPresent();
    }

    /**
     * True for a seat a rider can choose, whatever their place in the boarding order: the operator's and the fitter's.
     */
    boolean isWorkSeat() {
        return this == OPERATOR || this == FITTER;
    }

    /** True when {@code chassis} has this seat: seats are taken in this order. */
    boolean isOn(Chassis chassis) {
        return chassis.seats() > ordinal();
    }

    /**
     * True when {@code rider} minds the pod ({@link PodSeats#onWatch}): the pilot, or an operator alone aboard. They
     * see the pod's hull, fuel, cargo and depth and hear its alarms.
     */
    public static boolean showsPodStatus(PodEntity pod, Entity rider) {
        return find(pod, rider)
                .filter(seat -> seat == PILOT || PodSeats.onWatch(pod) == rider)
                .isPresent();
    }
}
