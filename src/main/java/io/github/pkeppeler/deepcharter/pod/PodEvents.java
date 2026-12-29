package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The hooks other features use to change what a pod does, so that they never edit {@link PodEntity}.
 * With no listener registered, every hook leaves the pod's M1 behaviour as it was.
 *
 * <p>Every hook runs on the server only, except where a hook says otherwise. Predicates are
 * combined with AND: one listener that says no is enough ({@link #IGNORES_BLOCK_COLLISION} is the
 * one OR). Call the static methods ({@link #canMount}, {@link #isPowered}, {@link #extraMass},
 * {@link #ignoresBlockCollision}), not the events' invokers, so the built-in rules and the
 * validation stay in one place.
 *
 * <ul>
 *   <li>{@link #HULL_DEPLETED}: wrecks (#67)</li>
 *   <li>{@link #CAN_MOUNT}: ownership (#65), wrecks (#67)</li>
 *   <li>{@link #IS_POWERED}: wrecks (#67), lights (#75)</li>
 *   <li>{@link #EXTRA_MASS}: towing (#76)</li>
 *   <li>{@link #IGNORES_BLOCK_COLLISION}: towing (#76)</li>
 *   <li>{@link #AFTER_TICK}: lights (#75), towing (#76); reads of the pod's state, such as the handbook's, use {@link #OBSERVE}</li>
 *   <li>{@link #REGISTERED}: the hangar's list of a charter's pods (#380)</li>
 *   <li>{@link #BORED}: the ramp-up's first dig (#2199), Hal's line at it (#2203)</li>
 *   <li>{@link #ORE_KEPT}, {@link #HARD_LANDED}: Hal's lines at them (#2203)</li>
 *   <li>{@link #HULL_LOST}: the play log's hull by cause (#2317)</li>
 *   <li>{@link #BEAT_MET}: the play log's count of beats (#2813)</li>
 * </ul>
 *
 * <p>Pod stats (#60) and components (#65) are not events of this class: {@code PodStats.of(pod)} is the seam for
 * them, and a feature changes a stat by registering on {@link PodStats#MODIFY}. Unload and crossing of a pod need no hook of ours: use Fabric's
 * {@code ServerEntityEvents.ENTITY_UNLOAD} and {@link io.github.pkeppeler.deepcharter.layer.BreachEvents#CROSSED}.
 */
public final class PodEvents {
    /** The pod's hull has just reached 0 from above. Not fired for a pod that loads with no hull: that is #67's to restore. */
    public static final Event<HullDepleted> HULL_DEPLETED =
            EventFactory.createArrayBacked(HullDepleted.class, listeners -> pod -> {
                for (HullDepleted listener : listeners) {
                    listener.onHullDepleted(pod);
                }
            });

    /**
     * {@link HullLosses#take} is about to take {@code amount} of hull, never more than was left, for {@code cause}.
     * Server only. A listener must not move or change the pod.
     */
    public static final Event<HullLost> HULL_LOST =
            EventFactory.createArrayBacked(HullLost.class, listeners -> (pod, cause, amount) -> {
                for (HullLost listener : listeners) {
                    listener.onHullLost(pod, cause, amount);
                }
            });

    /** A beat of layer 7 has met the pod's drill in bone (#2813): it jarred the hull, or the pilot let go. Server only. */
    public static final Event<BeatMet> BEAT_MET =
            EventFactory.createArrayBacked(BeatMet.class, listeners -> (pod, jarred) -> {
                for (BeatMet listener : listeners) {
                    listener.onBeatMet(pod, jarred);
                }
            });

    /** Asked before an entity is added as a passenger, which includes every player's use of the pod. */
    public static final Event<CanMount> CAN_MOUNT =
            EventFactory.createArrayBacked(CanMount.class, listeners -> (pod, passenger) -> {
                for (CanMount listener : listeners) {
                    if (!listener.canMount(pod, passenger)) {
                        return false;
                    }
                }
                return true;
            });

    /** A player has just boarded a pod by using it, server side. */
    public static final Event<Boarded> BOARDED =
            EventFactory.createArrayBacked(Boarded.class, listeners -> (pod, player) -> {
                for (Boarded listener : listeners) {
                    listener.onBoarded(pod, player);
                }
            });

    /**
     * Whether the pod is a written-off wreck still in the world, kept only because this build cannot read what it holds
     * (#2196). Nobody may tow it, salvage it or open its screen. An OR: one yes is enough.
     */
    public static final Event<WrittenOff> WRITTEN_OFF =
            EventFactory.createArrayBacked(WrittenOff.class, listeners -> pod -> {
                for (WrittenOff listener : listeners) {
                    if (listener.isWrittenOff(pod)) {
                        return true;
                    }
                }
                return false;
            });

    /**
     * Whether the pod with this id is on anybody's record, loaded or not (#2590): a tow cable to one that is not leads
     * to nothing. Yes is no proof that the pod still exists. A listener whose records cannot be read answers yes. An
     * OR: one yes is enough.
     */
    public static final Event<OnRecord> ON_RECORD =
            EventFactory.createArrayBacked(OnRecord.class, listeners -> (server, pod) -> {
                for (OnRecord listener : listeners) {
                    if (listener.isOnRecord(server, pod)) {
                        return true;
                    }
                }
                return false;
            });

    /**
     * Whether {@code player} holds the pod as their own issued Mole, whatever charter it is recorded to. An OR: one yes
     * is enough; no listener answers no.
     */
    public static final Event<HeldBy> HELD_BY =
            EventFactory.createArrayBacked(HeldBy.class, listeners -> (pod, player) -> {
                for (HeldBy listener : listeners) {
                    if (listener.isHeldBy(pod, player)) {
                        return true;
                    }
                }
                return false;
            });

    /** Asked whenever the pod would use power: to move, drill or burn fuel. A pod without power ignores its pilot. */
    public static final Event<Powered> IS_POWERED = EventFactory.createArrayBacked(Powered.class, listeners -> pod -> {
        for (Powered listener : listeners) {
            if (!listener.isPowered(pod)) {
                return false;
            }
        }
        return true;
    });

    /** Mass added to the pod's cargo mass when its lift is worked out. Listeners' values are summed. */
    public static final Event<ExtraMass> EXTRA_MASS =
            EventFactory.createArrayBacked(ExtraMass.class, listeners -> pod -> {
                float total = 0f;
                for (ExtraMass listener : listeners) {
                    total += listener.extraMass(pod);
                }
                return total;
            });

    /** Whether the pod passes through blocks (a towed pod, #76). Unlike the other predicates this is an OR: one yes is enough. */
    public static final Event<IgnoresBlockCollision> IGNORES_BLOCK_COLLISION =
            EventFactory.createArrayBacked(IgnoresBlockCollision.class, listeners -> pod -> {
                for (IgnoresBlockCollision listener : listeners) {
                    if (listener.ignoresBlockCollision(pod)) {
                        return true;
                    }
                }
                return false;
            });

    /**
     * The {@link #AFTER_TICK} phase of listeners that read the pod where its own tick left it. It runs before the default phase,
     * where towing ({@code PodTowing.follow}) and other listeners move the pod, so a deed such as towing a Prospector onto the pad
     * is judged from the position the pod ticked to. Listeners here must not move or change the pod; anything that does belongs in the default phase.
     */
    public static final Identifier OBSERVE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "observe");

    /** Fired at the end of each server tick of the pod, after its own movement, drill and fuel. */
    public static final Event<AfterTick> AFTER_TICK =
            EventFactory.createArrayBacked(AfterTick.class, listeners -> pod -> {
                for (AfterTick listener : listeners) {
                    listener.afterTick(pod);
                }
            });

    static {
        AFTER_TICK.addPhaseOrdering(OBSERVE, Event.DEFAULT_PHASE);
    }

    /** A pod has just been registered to its owner charter. Server only. */
    public static final Event<Registered> REGISTERED =
            EventFactory.createArrayBacked(Registered.class, listeners -> (pod, owner) -> {
                for (Registered listener : listeners) {
                    listener.onRegistered(pod, owner);
                }
            });

    /** {@code towed} has just been put on a cable from {@code tower}. Server only. */
    public static final Event<HookedUp> HOOKED_UP =
            EventFactory.createArrayBacked(HookedUp.class, listeners -> (tower, towed) -> {
                for (HookedUp listener : listeners) {
                    listener.onHookedUp(tower, towed);
                }
            });

    /** The pod's drill has just broken a slab of rock. Server only. A listener must not move or change the pod. */
    public static final Event<Bored> BORED = EventFactory.createArrayBacked(Bored.class, listeners -> pod -> {
        for (Bored listener : listeners) {
            listener.onBored(pod);
        }
    });

    /** The pod has just landed hard enough to lose hull, which may be all it had. Server only. */
    public static final Event<HardLanded> HARD_LANDED =
            EventFactory.createArrayBacked(HardLanded.class, listeners -> pod -> {
                for (HardLanded listener : listeners) {
                    listener.onHardLanded(pod);
                }
            });

    /** The pod's own drilling has just put ore in its hold. Server only, after {@link #BORED} of the same slab. */
    public static final Event<OreKept> ORE_KEPT = EventFactory.createArrayBacked(OreKept.class, listeners -> pod -> {
        for (OreKept listener : listeners) {
            listener.onOreKept(pod);
        }
    });

    private PodEvents() {}

    /** True when no listener forbids {@code passenger} from boarding. */
    public static boolean canMount(PodEntity pod, Entity passenger) {
        return CAN_MOUNT.invoker().canMount(pod, passenger);
    }

    /** True when a listener says the pod passes through blocks. */
    public static boolean ignoresBlockCollision(PodEntity pod) {
        return IGNORES_BLOCK_COLLISION.invoker().ignoresBlockCollision(pod);
    }

    /** True unless the pod is stranded (the built-in reason) or a listener says it has no power. */
    public static boolean isPowered(PodEntity pod) {
        return !pod.stranded() && IS_POWERED.invoker().isPowered(pod);
    }

    /** The listeners' total extra mass. A negative or NaN total is a bug in a listener, so it fails loudly. */
    public static float extraMass(PodEntity pod) {
        float mass = EXTRA_MASS.invoker().extraMass(pod);
        // NaN fails >= 0, so this refuses it too. Deliberate: a listener bug must not become a silent no-lift pod.
        if (!(mass >= 0f)) {
            throw new IllegalStateException("pod extra mass must not be negative, got " + mass);
        }
        return mass;
    }

    @FunctionalInterface
    public interface HullDepleted {
        void onHullDepleted(PodEntity pod);
    }

    @FunctionalInterface
    public interface BeatMet {
        void onBeatMet(PodEntity pod, boolean jarred);
    }

    @FunctionalInterface
    public interface HullLost {
        void onHullLost(PodEntity pod, HullCause cause, float amount);
    }

    @FunctionalInterface
    public interface CanMount {
        /** Runs on the server only: the client's use of the pod is a guess the server then settles. */
        boolean canMount(PodEntity pod, Entity passenger);
    }

    @FunctionalInterface
    public interface Powered {
        /** May be asked on either side if a client feature calls {@link PodEvents#isPowered}; answer from synced state. */
        boolean isPowered(PodEntity pod);
    }

    @FunctionalInterface
    public interface ExtraMass {
        float extraMass(PodEntity pod);
    }

    @FunctionalInterface
    public interface IgnoresBlockCollision {
        boolean ignoresBlockCollision(PodEntity pod);
    }

    @FunctionalInterface
    public interface OreKept {
        void onOreKept(PodEntity pod);
    }

    @FunctionalInterface
    public interface HardLanded {
        void onHardLanded(PodEntity pod);
    }

    @FunctionalInterface
    public interface Bored {
        void onBored(PodEntity pod);
    }

    @FunctionalInterface
    public interface HookedUp {
        void onHookedUp(PodEntity tower, PodEntity towed);
    }

    @FunctionalInterface
    public interface Registered {
        void onRegistered(PodEntity pod, CharterId owner);
    }

    @FunctionalInterface
    public interface AfterTick {
        void afterTick(PodEntity pod);
    }

    @FunctionalInterface
    public interface Boarded {
        void onBoarded(PodEntity pod, ServerPlayer player);
    }

    @FunctionalInterface
    public interface OnRecord {
        boolean isOnRecord(MinecraftServer server, UUID pod);
    }

    @FunctionalInterface
    public interface HeldBy {
        boolean isHeldBy(PodEntity pod, UUID player);
    }

    @FunctionalInterface
    public interface WrittenOff {
        boolean isWrittenOff(PodEntity pod);
    }
}
