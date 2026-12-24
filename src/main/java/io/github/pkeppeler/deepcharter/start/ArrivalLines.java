package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * What a player reads as their pod is ready (#2345): three lines of chat, for somebody who skipped the hours that
 * would have told them. Which pod is theirs, what comes next and where, and what waits in the comms log.
 */
final class ArrivalLines {
    private static final String KEY = "deepcharter.start.";

    private ArrivalLines() {}

    /**
     * Tells {@code player}.
     *
     * @param pod   the pod with their parts
     * @param spare their bare Mole, when {@code pod} is a bigger one
     * @param inBay whether {@code pod} stands in the hangar, and not before its door
     */
    static void tell(ServerPlayer player, Started started, PodEntity pod, Optional<PodEntity> spare, boolean inBay) {
        player.sendSystemMessage(pod(pod, spare, inBay));
        player.sendSystemMessage(next(started, lacksProspector(started, pod)));
        player.sendSystemMessage(more(player.level().getServer(), started, pod));
    }

    private static Component pod(PodEntity pod, Optional<PodEntity> spare, boolean inBay) {
        MutableComponent line = words(inBay ? "pod.bay" : "pod.door", PodTowing.nameOf(pod));
        spare.ifPresent(mole -> line.append(" ").append(words("pod.spare", PodTowing.nameOf(mole))));
        if (PodComponents.effectiveTier(pod, ComponentTrack.COOLANT) > 0) {
            line.append(" ").append(words("pod.coolant"));
        }
        return line;
    }

    /** The hours behind the crew, the next thing to do, and the shaft to it. */
    private static Component next(Started started, boolean lacksProspector) {
        int minutes = StageKits.of(started.stage(), started.crew()).minutes();
        Component time = minutes < 60 ? words("minutes", minutes) : words("hours", minutes / 60, minutes % 60);
        return words(
                        "next",
                        time,
                        words("next."
                                + (lacksProspector
                                        ? "in_a_mole"
                                        : started.stage().getSerializedName())),
                        words(started.stage().layer() == 4 ? "shaft.wide" : "shaft"))
                .append(" ")
                .append(words(started.isDug() ? "shaft.ready" : "shaft.digging"));
    }

    /** The comms log, and what a pilot of this stage lacks: a cable for the wreck, or the pod of the layer. */
    private static Component more(MinecraftServer server, Started started, PodEntity pod) {
        int messages = TransmissionData.get(server)
                .progress(started.charter().orElseThrow())
                .fired()
                .size();
        MutableComponent line = words("comms", messages, Component.keybind("key.deepcharter.transmission_log"));
        if (started.stage() == Stage.WRECK_FOUND) {
            line.append(" ")
                    .append(Component.translatable(
                            "deepcharter.start.wreck", Money.format(Consumable.TOW_CABLE.price())));
        } else if (lacksProspector(started, pod)) {
            line.append(" ")
                    .append(Component.translatable(
                            "deepcharter.start.no_prospector",
                            Money.format(HangarPrices.restoring(Chassis.PROSPECTOR))));
        }
        return line;
    }

    /** A crew does not get its Prospectors all at once, and a Mole's pilot does not go to layer 3. */
    private static boolean lacksProspector(Started started, PodEntity pod) {
        return started.stage().layer() > 2 && pod.chassis().equals(Chassis.MOLE);
    }

    private static MutableComponent words(String key, Object... args) {
        return Component.translatable(KEY + key, args);
    }
}
