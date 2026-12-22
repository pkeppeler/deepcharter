package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

/**
 * In a world with a Haul Road the town's contract terminal goes dark with the town and comes on with the gate's fuse
 * (#2201): the road head's is the lit one. A world with no road keeps the town's lit from the start.
 */
final class RoadTerminals {
    private RoadTerminals() {}

    static void init() {
        Terminals.darkUntilPowered(ContractTerminal.TYPE, RoadTerminals::isTowns);
    }

    /** Whether {@code pos} is either half of the town's contract terminal in a world that has a road. */
    private static boolean isTowns(MinecraftServer server, BlockPos pos) {
        return HaulRoad.of(server).isPresent()
                && Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL)
                        .filter(anchor -> anchor.equals(pos) || anchor.above().equals(pos))
                        .isPresent();
    }
}
