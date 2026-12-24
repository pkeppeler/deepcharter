package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * What a player reads as their pod is ready (#2345): three lines of chat, for somebody who skipped the hours that
 * would have told them. Which pod is theirs, what comes next and where, and what they have to get or
 * what waits in the comms log.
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
        Component comms = comms(player.level().getServer(), started);
        Optional<Component> toGet = toGet(started, pod);
        MutableComponent first = pod(pod, spare, inBay);
        // One with something to get has no spare to be told of, so the log's count fits on their first line.
        player.sendSystemMessage(toGet.isPresent() ? first.append(" ").append(comms) : first);
        player.sendSystemMessage(next(started, lacksProspector(started, pod)));
        player.sendSystemMessage(toGet.orElse(comms));
    }

    private static MutableComponent pod(PodEntity pod, Optional<PodEntity> spare, boolean inBay) {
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
                                        : started.stage().getSerializedName())))
                .append(" ")
                .append(words(started.isDug() ? "shaft.ready" : "shaft.digging"));
    }

    private static Component comms(MinecraftServer server, Started started) {
        int messages = TransmissionData.get(server)
                .progress(started.charter().orElseThrow())
                .fired()
                .size();
        return words("comms", messages, Component.keybind("key.deepcharter.transmission_log"));
    }

    /** What a pilot of this stage has to get: the wreck at the end of the passage, or a Prospector of their own. */
    private static Optional<Component> toGet(Started started, PodEntity pod) {
        if (started.stage() == Stage.WRECK_FOUND) {
            return Optional.of(
                    Component.translatable("deepcharter.start.wreck", Money.format(Consumable.TOW_CABLE.price())));
        }
        if (!lacksProspector(started, pod)) {
            return Optional.empty();
        }
        HangarTuning.Catalyst catalyst =
                HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR).catalyst().orElseThrow();
        MutableComponent line = Component.empty();
        finder(WreckLocator.tier(pod)).ifPresent(finder -> line.append(finder).append(" "));
        return Optional.of(line.append(Component.translatable(
                "deepcharter.start.no_prospector",
                Money.format(Consumable.TOW_CABLE.price()),
                Money.format(HangarPrices.restoring(Chassis.PROSPECTOR)),
                catalyst.count(),
                OreRegistry.stack(catalyst.ore()).getHoverName())));
    }

    /** How far a wreck locator of {@code tier} finds a wreck of nobody's; empty for one that finds only its crew's. */
    static Optional<Component> finder(int tier) {
        return tier < 1 || WreckTuning.DEFAULT.locatorOwnOnly(tier)
                ? Optional.empty()
                : Optional.of(words(
                        "no_prospector.finder",
                        Component.keybind("key.deepcharter.wreck_locator"),
                        WreckTuning.DEFAULT.locatorRange(tier)));
    }

    /** A crew does not get its Prospectors all at once, and a Mole's pilot does not go to layer 3. */
    private static boolean lacksProspector(Started started, PodEntity pod) {
        return started.stage().layer() > 2 && pod.chassis().equals(Chassis.MOLE);
    }

    private static MutableComponent words(String key, Object... args) {
        return Component.translatable(KEY + key, args);
    }
}
