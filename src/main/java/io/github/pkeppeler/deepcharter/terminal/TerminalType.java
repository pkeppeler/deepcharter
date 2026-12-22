package io.github.pkeppeler.deepcharter.terminal;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

/**
 * A kind of terminal: its block, who may use it, and whether it needs the town's power. Make one with {@link
 * TerminalTypes#register} or {@link TerminalTypes#registerAlwaysOnline}.
 *
 * @param id         also the id of the block and its item
 * @param access     who may open it and run its actions
 * @param needsPower dead until the fuse is in ({@link TownPower}), or online from the start
 */
public record TerminalType(Identifier id, Block block, Access access, boolean needsPower) {
    /** Who may use a terminal. Nothing else changes with it: distance and the power are checked for everyone. */
    public enum Access {
        /** Only a player on a charter. */
        CHARTER_ONLY,
        /** Any player, charter or not: the contract terminal, where a player founds a charter, works this way. */
        ANYONE
    }
}
