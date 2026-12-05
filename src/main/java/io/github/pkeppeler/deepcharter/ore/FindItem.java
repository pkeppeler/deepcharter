package io.github.pkeppeler.deepcharter.ore;

import net.minecraft.world.item.Item;

/** One find as an item (#1659): cargo with a mass ({@link CargoWeight}), never stacked, sold at a terminal. */
public final class FindItem extends Item {
    private final Find find;

    FindItem(Find find, Properties properties) {
        super(properties.component(
                OreRegistry.CARGO_WEIGHT, new CargoWeight(find.kind().mass())));
        this.find = find;
    }

    public Find find() {
        return find;
    }
}
