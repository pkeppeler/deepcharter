package io.github.pkeppeler.deepcharter.terminal;

import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Why a terminal operation was refused. A refusal changes nothing. */
public enum TerminalRefusal {
    /** No terminal block (with its block entity) at that position. */
    NO_SUCH_TERMINAL,
    /** The player is more than {@link TerminalTuning#maxDistance()} blocks away. */
    TOO_FAR,
    /** A seated player asked for a terminal and none is within reach of their pod. */
    NONE_IN_REACH,
    NOT_ON_A_CHARTER,
    /** A terminal that needs the town's power, before the fuse is in. */
    NO_POWER,
    /** A terminal inside a building whose own fuse is not in ({@code colony/Buildings}). */
    BUILDING_SHUT,
    NO_SUCH_ACTION,
    /** The pod the page showed is not the one the press would act on now (#2518). */
    POD_CHANGED,
    /** The world's saved power data is of a version this build cannot read, so no terminal that needs power works. */
    STATE_UNREADABLE,
    /** The action's own handler refused: the player was told why. */
    ACTION_REFUSED;

    public String translationKey() {
        return "deepcharter.terminal.refusal." + name().toLowerCase(Locale.ROOT);
    }

    public Component message() {
        return Component.translatable(translationKey());
    }
}
