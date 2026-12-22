package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.item.v1.ItemComponentTooltipProviderRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The units: one item for each {@link ComponentTrack#hasUnit} track, which {@link PartFitting} turns into a part when
 * it is used on the player's pod. No recipe makes one (#2195). Deep crates and find sets give some tracks' units; the
 * rest are only what a player holds from before tier 1 was sold, which still fits. The scanner's unit is {@link
 * ScannerRegistry#SCANNER_UNIT} and the others are registered here as {@code <track>_unit}. A unit carries no label:
 * its serial and charter are stamped when it is fitted.
 *
 * <p>A unit is tier 1 unless it carries {@link #UNIT_TIER}: a deep crate's free unit (#1653) is of its layer's tier,
 * and fits over the tier below it as the upgrade terminal sells it.
 */
public final class PartUnits {
    private static final Map<ComponentTrack, Item> UNITS = new EnumMap<>(ComponentTrack.class);

    /**
     * The tier a unit fits, when it is not 1 (#1653): set on a deep crate's unit by its loot table, shown in its
     * tooltip.
     */
    public static final DataComponentType<UnitTier> UNIT_TIER = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "unit_tier"),
            DataComponentType.<UnitTier>builder()
                    .persistent(UnitTier.CODEC)
                    .networkSynchronized(UnitTier.STREAM_CODEC)
                    .build());

    static {
        for (ComponentTrack track : ComponentTrack.values()) {
            if (!track.hasUnit()) {
                continue;
            }
            if (track == ComponentTrack.SCANNER) {
                UNITS.put(track, ScannerRegistry.SCANNER_UNIT);
            } else {
                ResourceKey<Item> key = ResourceKey.create(
                        Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, track.id() + "_unit"));
                UNITS.put(
                        track,
                        Registry.register(
                                BuiltInRegistries.ITEM,
                                key,
                                new Item(new Item.Properties().setId(key).stacksTo(1))));
            }
        }
    }

    private PartUnits() {}

    /** Loads the class, which registers the units, and adds the unit tier's tooltip. */
    public static void register() {
        ItemComponentTooltipProviderRegistry.addFirst(UNIT_TIER);
    }

    /** The tier a unit stack fits: its {@link #UNIT_TIER}, or 1. */
    public static int tierOf(ItemStack stack) {
        UnitTier tier = stack.get(UNIT_TIER);
        return tier == null ? 1 : tier.tier();
    }

    /** Whether {@code item} is a unit: no recipe makes one. */
    public static boolean isUnit(Item item) {
        return UNITS.containsValue(item);
    }

    /** The unit of {@code track}. Fails for a track without one ({@link ComponentTrack#hasUnit}). */
    public static Item unit(ComponentTrack track) {
        return Objects.requireNonNull(UNITS.get(track), () -> "track " + track.id() + " has no unit");
    }

    /** The track a stack is the unit of, if it is one. */
    public static Optional<ComponentTrack> trackOf(ItemStack stack) {
        return UNITS.entrySet().stream()
                .filter(entry -> stack.is(entry.getValue()))
                .map(Map.Entry::getKey)
                .findFirst();
    }
}
