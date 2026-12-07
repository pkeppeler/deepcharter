package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The by-hand rung of the return gauge (#1275): the first time a rider's pod ever runs low on fuel down in a layer,
 * one chat line says why that is dangerous there, with the depth and what the climb costs this pod as it is loaded,
 * and names the fix (turn back; the gauge marks the climb). The show-the-cause rule: a pod that runs dry deep down was
 * not broken, it spent its climb. Once per player ever, not once per layer, kept as a read mark beside the other
 * one-time hints. A pod with a return gauge gets the line without the gauge's advert.
 */
public final class ClimbHomeHint {
    /** The read mark of the line, the player's {@code ReadMarks}. */
    public static final Identifier MARK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/deep_low_fuel");

    /**
     * The line, with the depth in metres and the litres a climb of {@link #PER_METRES} metres burns, and that climb.
     */
    public static final String LINE = "deepcharter.fuel.deep_low_fuel";

    /** The line for a pod that has a return gauge: the same, without the sentence that sells the gauge. */
    public static final String LINE_GAUGED = "deepcharter.fuel.deep_low_fuel_gauged";

    /** The line for a pod too heavy to climb at all, with the depth: no fuel is enough until it sheds load. */
    public static final String LINE_OVERLOADED = "deepcharter.fuel.deep_low_fuel_overloaded";

    /** The climb the line prices, in metres (blocks): the rule of thumb's unit. */
    public static final int PER_METRES = 100;

    private ClimbHomeHint() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, ClimbHomeHint::tick);
    }

    private static void tick(PodEntity pod) {
        if (!PodFuel.isLow(pod.fuel())
                || LayerChain.layerAt(pod.level(), pod.getBlockY()).isEmpty()) {
            return;
        }
        List<ServerPlayer> unread = new ArrayList<>();
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player
                    && !player.isSpectator()
                    && !player.isCreative()
                    && ReadMarks.isReadable(player)
                    && !ReadMarks.isRead(player, MARK)) {
                unread.add(player);
            }
        }
        if (unread.isEmpty()) {
            return;
        }
        Component line = line(pod);
        for (ServerPlayer player : unread) {
            ReadMarks.mark(player, MARK);
            player.sendSystemMessage(line);
        }
    }

    /** The line for {@code pod} where it is now. */
    public static Component line(PodEntity pod) {
        int depth = Depth.of(pod.level(), pod.getBlockY());
        OptionalDouble litres = ReturnGauge.litresToClimb(pod, PER_METRES);
        if (litres.isEmpty()) {
            return Component.translatable(LINE_OVERLOADED, depth);
        }
        return Component.translatable(
                ReturnGauge.tier(pod) > 0 ? LINE_GAUGED : LINE, depth, litres(litres.getAsDouble()), PER_METRES);
    }

    /** Litres as the fuel tab writes them: to two places. */
    public static String litres(double litres) {
        return String.format(Locale.ROOT, "%.2f", litres);
    }
}
