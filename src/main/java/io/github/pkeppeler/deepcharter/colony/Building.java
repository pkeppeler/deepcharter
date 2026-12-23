package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Often;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.records.RecordsTerminal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;

/**
 * The town's buildings that stay shut and dark until their own fuse is in (#2205): the closed list. A building here
 * gets its fuse item, its door line, its breaker, its shutter and its saved state from this entry; where its breaker
 * and door stand is data, the colony layout's ({@link ColonyLayout.Site}, written by tools/colony/town.py). Ask {@link
 * Buildings} whether one is awake, and listen to {@link BuildingEvents#WOKE} for what waking it does.
 */
public enum Building implements StringRepresentable {
    /** The Pay Office, which trades as the Company Store. */
    PAY_OFFICE("pay_office", 100, true),
    /**
     * The Brickworks (#2206), which puts slag brick and crate pressing on the ore processor's screen. Its fuse turns up
     * in the Deep Claim.
     */
    BRICKWORKS("brickworks", 100, true),
    /** Posts the repeatable work orders, and holds the records board (#2207). */
    PERSONNEL_OFFICE("personnel_office", 100, true),
    /** The Hoist House, which runs the colony end of the pads (#2208). */
    HOIST_HOUSE("hoist_house", 1000, false);

    private final String id;
    private final Cost.Charge fuseSale;
    private final boolean openBefore;

    /**
     * @param id         the saved id, also the layout's and the lang keys'
     * @param fusePrice  what the upgrade terminal asks for a replacement fuse, in dollars
     * @param openBefore whether a town lit before this building had a door could use what is now behind it; such a
     *                   world loads with it awake, so that nobody loses what they could do yesterday
     */
    // const-param: each entry of the list has its own values; the later buildings vary all three
    Building(String id, long fusePrice, boolean openBefore) {
        this.id = id;
        this.fuseSale = Economy.charge("fuse/" + id, Cost.Kind.CHOICE, Often.ONCE_A_CHARTER, fusePrice);
        this.openBefore = openBefore;
    }

    public String id() {
        return id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public long fusePrice() {
        return fuseSale.dollars();
    }

    /** What a replacement fuse costs a charter. */
    public Cost.Charge fuseSale() {
        return fuseSale;
    }

    boolean openBefore() {
        return openBefore;
    }

    /** The item its breaker takes. */
    public Item fuse() {
        return TownFuse.of(this);
    }

    public Component title() {
        return Component.translatable("building.deepcharter." + id);
    }

    /** The one line its shut door and breaker say: what it needs and where that is. */
    public String doorLineKey() {
        return "message.deepcharter.building." + id + ".shut";
    }

    /** What the door and breaker say to a player who carries its fuse. */
    public String carriedLineKey() {
        return "message.deepcharter.building." + id + ".carried";
    }

    /** What they say once a fuse that the dig gives has turned up: where the next one is. */
    public String soldLineKey() {
        return "message.deepcharter.building." + id + ".sold";
    }

    /** The line everyone online reads when it wakes. */
    public String wokeLineKey() {
        return "message.deepcharter.building." + id + ".woke";
    }

    /** The terminal inside that trades only while the building is awake, if it has one of its own. */
    public Optional<TerminalType> terminal() {
        return switch (this) {
            case PAY_OFFICE -> Optional.of(TerminalTypes.COMPANY_STORE);
            case BRICKWORKS -> Optional.empty();
            case PERSONNEL_OFFICE -> Optional.of(RecordsTerminal.TYPE);
            case HOIST_HOUSE -> Optional.of(PadRegistry.HOIST_HOUSE);
        };
    }

    public static Optional<Building> byId(String id) {
        return Arrays.stream(values())
                .filter(building -> building.id.equals(id))
                .findFirst();
    }
}
