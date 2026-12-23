package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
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
 *
 * <p>Beside it, above the layers too (#2254): the first time a pod runs low with a rider who carries pod fuel, that
 * rider is told once to put it in. A rider gets one of the two lines at a time: the climb line goes first, and the
 * other waits {@link #APART_TICKS}.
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

    /** The read mark of the carried-fuel line. */
    public static final Identifier CARRIED_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/low_fuel_carried");

    /** The line for a rider who carries pod fuel, with the inventory key. */
    public static final String LINE_CARRIED = "deepcharter.fuel.low_carried";

    /** Ticks between the two lines for one rider: by then the first has faded from the chat. */
    public static final int APART_TICKS = 300;

    /** When each rider was last told either line, in the server's ticks. Server thread only. */
    private static final Map<UUID, Integer> TOLD_AT = new HashMap<>();

    /** The climb the line prices, in metres (blocks): the rule of thumb's unit. */
    public static final int PER_METRES = 100;

    private ClimbHomeHint() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, ClimbHomeHint::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> TOLD_AT.clear());
    }

    private static void tick(PodEntity pod) {
        if (!PodFuel.isLow(pod.fuel())) {
            return;
        }
        boolean inLayer = LayerChain.layerAt(pod.level(), pod.getBlockY()).isPresent();
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player
                    && !player.isSpectator()
                    && !player.isCreative()
                    && ReadMarks.isReadable(player)
                    && !toldLately(player)) {
                if (inLayer && !ReadMarks.isRead(player, MARK)) {
                    tell(player, MARK, line(pod));
                } else if (!ReadMarks.isRead(player, CARRIED_MARK)
                        && player.getInventory().contains(PodFuelItems.TAG)) {
                    tell(
                            player,
                            CARRIED_MARK,
                            Component.translatable(LINE_CARRIED, Component.keybind("key.inventory")));
                }
            }
        }
    }

    private static boolean toldLately(ServerPlayer player) {
        Integer at = TOLD_AT.get(player.getUUID());
        return at != null && player.level().getServer().getTickCount() - at < APART_TICKS;
    }

    private static void tell(ServerPlayer player, Identifier mark, Component line) {
        ReadMarks.mark(player, mark);
        TOLD_AT.put(player.getUUID(), player.level().getServer().getTickCount());
        player.sendSystemMessage(line);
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
