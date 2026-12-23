package io.github.pkeppeler.deepcharter.records;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import net.minecraft.resources.Identifier;

/**
 * The records board in the Personnel Office. Anyone may read it, on a charter or not, and it takes no action. It needs
 * no power of its own: the building it stands in is shut until the Personnel fuse is in.
 */
public final class RecordsTerminal {
    public static final TerminalType TYPE = TerminalTypes.registerAlwaysOnline(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "records_board"), TerminalType.Access.ANYONE);

    private RecordsTerminal() {}

    /** Loads the class, which registers the terminal. */
    static void register() {}
}
