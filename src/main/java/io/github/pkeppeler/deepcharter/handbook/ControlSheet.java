package io.github.pkeppeler.deepcharter.handbook;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * A topic of the handbook's controls, in the order they are bound, and the step (or thing met) that binds it; none for
 * the one a new book holds. The client words its lines; the server reads only which are in a player's book.
 */
public enum ControlSheet {
    HANDBOOK(),
    COMMS(HandbookProgress.JOIN_CHARTER),
    CARDS(HandbookProgress.JOIN_CHARTER),
    FLYING(HandbookTriggers.BOARD_MOLE),
    COCKPIT(HandbookTriggers.BOARD_MOLE),
    POD_SCREEN(HandbookTriggers.DRILL_DOWN),
    ACCOUNTS(HandbookTriggers.SELL_ORE),
    CHARGES(HandbookTriggers.BUY_COMPONENT),
    CATALOGUE(HandbookTriggers.BUY_COMPONENT),
    SCANNER(HandbookTriggers.INSTALL_SCANNER),
    TOW(HandbookTriggers.MET_RECOVERY),
    LOCATOR(HandbookTriggers.MET_RECOVERY);

    private final Optional<Identifier> after;

    ControlSheet() {
        this.after = Optional.empty();
    }

    ControlSheet(Identifier after) {
        this.after = Optional.of(after);
    }

    /** Whether a book with {@code completed} holds it. */
    public boolean isBound(Set<Identifier> completed) {
        return after.map(completed::contains).orElse(true);
    }

    /** The lang key of its line {@code row}. */
    public String key(String row) {
        return "deepcharter.handbook.controls." + name().toLowerCase(Locale.ROOT) + "." + row;
    }

    public String titleKey() {
        return key("title");
    }
}
