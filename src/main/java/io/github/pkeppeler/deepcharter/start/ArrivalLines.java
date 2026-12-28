package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.handbook.ObjectiveLines;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.HardRock;
import io.github.pkeppeler.deepcharter.pod.HardRockTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;

/**
 * What a player reads as their pod is ready (#2345): three lines of chat, and one on a layer's hard rock, for somebody who skipped the hours that
 * would have told them. Which pod is theirs, what comes next and where, what they have to get or what waits in the
 * comms log, how to drop down the shaft, and to brake on the way.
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
        MinecraftServer server = player.level().getServer();
        MutableComponent first = words(inBay ? "pod.bay" : "pod.door", PodTowing.nameOf(pod));
        spare.ifPresent(mole -> first.append(" ").append(words("pod.spare", PodTowing.nameOf(mole))));
        Optional<Component> toGet = toGet(started, pod);
        if (toGet.isPresent()) {
            // No room is left for the log's count.
            brake(server, started, pod).ifPresent(brake -> first.append(" ").append(brake));
        } else {
            coolant(pod).ifPresent(coolant -> first.append(" ").append(coolant));
        }
        player.sendSystemMessage(first);
        player.sendSystemMessage(next(started, lacksProspector(started, pod)));
        player.sendSystemMessage(toGet.orElseGet(() -> {
            MutableComponent last = Component.empty();
            brake(server, started, pod).ifPresent(brake -> last.append(brake).append(" "));
            return last.append(comms(server, started));
        }));
        rock(started, pod).ifPresent(player::sendSystemMessage);
    }

    /**
     * What rock that asks for a better drill does to {@code pod}, where the stage's layer is of it (#2624), and what
     * mends that: the drill, for a pod that takes it, or a crewmate who has one that does.
     */
    private static Optional<Component> rock(Started started, PodEntity pod) {
        int drill = PodComponents.effectiveTier(pod, ComponentTrack.DRILL);
        int layer = started.stage().layer();
        Block ground = LayerBlocks.layerGround(layer);
        int slows = HardRock.slows(ground.defaultBlockState(), drill);
        if (slows == 1) {
            return Optional.empty();
        }
        int asked = HardRockTuning.DEFAULT.drillTier();
        return Optional.of(
                pod.chassis().tierCap() >= asked
                        ? words(
                                "rock.fits",
                                ground.getName(),
                                layer,
                                slows,
                                asked,
                                Money.format(UpgradeTuning.DEFAULT.priceOver(ComponentTrack.DRILL, asked, drill)))
                        : words("rock.never_fits", ground.getName(), layer, slows, asked));
    }

    /** What a free fall down the shaft costs {@code pod}, which layer 1 would have taught them; empty if nothing. */
    private static Optional<Component> brake(MinecraftServer server, Started started, PodEntity pod) {
        BlockPos mouth =
                started.shaft().or(() -> ObjectiveLines.digGround(server)).orElseThrow();
        int drop = StageShaft.drop(server.overworld(), started.stage(), mouth);
        int cost = Math.round(HardLanding.freeFallDamage(pod, drop));
        return cost < 1
                ? Optional.empty()
                : Optional.of(words(
                        "brake",
                        Component.keybind("key.sprint"),
                        Component.keybind("key.jump"),
                        cost,
                        Math.round(pod.hull())));
    }

    /** Its racks are handed out empty. One with a Prospector to find has no room for this: the cockpit shows it. */
    private static Optional<Component> coolant(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.COOLANT) > 0
                ? Optional.of(words("pod.coolant"))
                : Optional.empty();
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
            MutableComponent wreck =
                    Component.translatable("deepcharter.start.wreck", Money.format(Consumable.TOW_CABLE.price()));
            coolant(pod).ifPresent(coolant -> wreck.append(" ").append(coolant));
            return Optional.of(wreck);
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

    /** How far a wreck locator of {@code tier} finds a wreck of nobody's; empty for none. */
    static Optional<Component> finder(int tier) {
        return tier < 1
                ? Optional.empty()
                : Optional.of(words(
                        WreckTuning.DEFAULT.locatorFindsAny(tier)
                                ? "no_prospector.finder"
                                : "no_prospector.finder_unowned",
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
