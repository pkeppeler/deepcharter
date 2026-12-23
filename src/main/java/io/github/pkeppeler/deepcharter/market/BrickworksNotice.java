package io.github.pkeppeler.deepcharter.market;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingEvents;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import net.minecraft.network.chat.Component;

/** What everyone online reads after the Brickworks wakes (#2206): how brick is made and laid, with its figures. */
final class BrickworksNotice {
    private BrickworksNotice() {}

    static void init() {
        BuildingEvents.WOKE.register((server, building, player) -> {
            if (building == Building.BRICKWORKS) {
                server.getPlayerList()
                        .broadcastSystemMessage(
                                Component.translatable(
                                        "message.deepcharter.building.brickworks.woke_how",
                                        Money.format(UpgradeTuning.DEFAULT.price(ComponentTrack.SPOIL_HOPPER, 1)),
                                        PodLiningTuning.DEFAULT.spoilPerBrick(),
                                        Component.keybind("key.deepcharter.line_slab")),
                                false);
            }
        });
    }
}
