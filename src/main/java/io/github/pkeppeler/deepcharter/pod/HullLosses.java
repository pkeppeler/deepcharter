package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;

/**
 * Takes hull off a pod with a {@link HullCause}, and when the hull runs out logs one INFO line saying what drained it
 * (#1675): the pod's serial, where it was, the final cause and the last few losses with their amounts.
 *
 * <p>The record is in memory only, not saved state (m2-rules: pod state is an attachment): it is a debugging aid, so
 * a restart or a breach crossing (a new entity) starts it afresh, and the line then lists fewer losses. A run of one
 * cause, such as a pod sitting in lava, is one entry while each tick follows the last within {@link #MERGE_TICKS}. An
 * amount is the hit as dealt, so the last one can be more than the hull that was left.
 */
public final class HullLosses {
    /** The final cause of a pod whose hull ran out with no loss on record. */
    private static final String UNRECORDED = "unrecorded (hull set to 0 directly, or lost before a restart or breach)";

    /** How many losses the wreck line lists, newest last. */
    static final int KEPT = 5;
    /** Ticks between two losses of one cause that still count as one run. */
    static final int MERGE_TICKS = 20;

    /** The latest losses per pod. Server thread only; weak-keyed, and a {@link Loss} holds no entity. */
    private static final Map<PodEntity, Deque<Loss>> LOSSES = new WeakHashMap<>();

    private HullLosses() {}

    public static void init() {
        PodEvents.HULL_DEPLETED.register(HullLosses::log);
    }

    /** Takes {@code damage} (not negative) off the hull for {@code cause}, through {@link PodEntity#damageHull}. */
    public static void take(PodEntity pod, HullCause cause, float damage) {
        if (!pod.level().isClientSide() && damage > 0f) {
            record(pod, cause, damage);
        }
        pod.damageHull(damage);
    }

    private static void record(PodEntity pod, HullCause cause, float damage) {
        long now = pod.level().getGameTime();
        Deque<Loss> losses = LOSSES.computeIfAbsent(pod, p -> new ArrayDeque<>());
        Loss last = losses.peekLast();
        if (last != null && last.cause() == cause && now - last.lastTick() <= MERGE_TICKS) {
            losses.pollLast();
            losses.addLast(new Loss(cause, last.amount() + damage, last.firstTick(), now));
            return;
        }
        losses.addLast(new Loss(cause, damage, now, now));
        while (losses.size() > KEPT) {
            losses.pollFirst();
        }
    }

    /** The pod's latest losses, oldest first. */
    static List<Loss> losses(PodEntity pod) {
        Deque<Loss> losses = LOSSES.get(pod);
        return losses == null ? List.of() : List.copyOf(losses);
    }

    private static void log(PodEntity pod) {
        DeepCharter.LOGGER.info(line(pod));
        LOSSES.remove(pod);
    }

    /** The log line for {@code pod}, whose hull has just run out. */
    static String line(PodEntity pod) {
        String serial = PodComponents.registration(pod)
                .map(PodComponents.Registration::serial)
                .orElse("unregistered");
        BlockPos at = pod.blockPosition();
        List<Loss> losses = losses(pod);
        String finalCause =
                losses.isEmpty() ? UNRECORDED : losses.getLast().cause().words();
        String history =
                losses.isEmpty() ? "none" : losses.stream().map(Loss::describe).collect(Collectors.joining("; "));
        return String.format(
                Locale.ROOT,
                "Hull ran out on pod %s (%s) at %d %d %d in %s: final cause %s; last hull losses, oldest first: %s",
                serial,
                pod.getUUID(),
                at.getX(),
                at.getY(),
                at.getZ(),
                pod.level().dimension().identifier(),
                finalCause,
                history);
    }

    /** One run of hull loss of one cause, from {@code firstTick} to {@code lastTick} (game time). */
    record Loss(HullCause cause, float amount, long firstTick, long lastTick) {
        String describe() {
            long ticks = lastTick - firstTick;
            String over = ticks == 0 ? "" : String.format(Locale.ROOT, " over %.1fs", (ticks + 1) / 20.0);
            return String.format(Locale.ROOT, "%s %.1f%s", cause.words(), amount, over);
        }
    }
}
