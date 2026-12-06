package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.item.v1.ItemComponentTooltipProviderRegistry;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Registers one ore item and one ore block per {@link OreType}, and the ore components. The blocks are what the drill
 * hits until #63 places ores in the world; no vanilla ore is ever cargo.
 */
public final class OreRegistry {
    /** Marks an ore item as heavy: a default component of every {@link OreItem}, shown as its tooltip. */
    public static final DataComponentType<OreWeight> WEIGHT = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "ore_weight"),
            DataComponentType.<OreWeight>builder()
                    .persistent(OreWeight.CODEC)
                    .networkSynchronized(OreWeight.STREAM_CODEC)
                    .build());

    /** The weight of an item that is not ore (the solid fuels): a default component, shown as its tooltip. */
    public static final DataComponentType<CargoWeight> CARGO_WEIGHT = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "cargo_weight"),
            DataComponentType.<CargoWeight>builder()
                    .persistent(CargoWeight.CODEC)
                    .networkSynchronized(CargoWeight.STREAM_CODEC)
                    .build());

    /** The mass an ore item was drilled at, set on the stack when it differs from the ore's own. */
    public static final DataComponentType<Versioned<DrilledMass>> DRILLED_MASS = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "drilled_mass"),
            DataComponentType.<Versioned<DrilledMass>>builder()
                    .persistent(Versioned.codec(DrilledMass.VERSION, DrilledMass.BODY))
                    .networkSynchronized(Versioned.streamCodec(DrilledMass.VERSION, DrilledMass.STREAM_CODEC))
                    .build());

    /**
     * What weighs on each player, for the Ore/Fuel status's tooltip (#1952). Session only (no {@code persistent}): the
     * next tick sets it again, so no save holds one. Synced to its own player only, who reads the tooltip. Registered
     * here, at init, because Fabric tells a joining client which synced attachments exist and skips one made later.
     */
    public static final AttachmentType<Versioned<OreLoad>> ORE_LOAD = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "ore_load_shown"),
            builder -> builder.initializer(() -> Versioned.of(OreLoad.NONE))
                    .syncWith(
                            Versioned.streamCodec(OreLoad.VERSION, OreLoad.STREAM),
                            AttachmentSyncPredicate.targetOnly()));

    private static final Map<OreType, Item> ITEMS = new EnumMap<>(OreType.class);
    private static final Map<OreType, Block> BLOCKS = new EnumMap<>(OreType.class);

    static {
        for (OreType type : OreType.values()) {
            ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, type.itemId());
            ITEMS.put(
                    type,
                    Registry.register(
                            BuiltInRegistries.ITEM,
                            itemKey,
                            new OreItem(
                                    type, new Item.Properties().setId(itemKey).stacksTo(1))));
            ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, type.blockId());
            Block block = Registry.register(
                    BuiltInRegistries.BLOCK,
                    blockKey,
                    new OreBlock(BlockBehaviour.Properties.of()
                            .setId(blockKey)
                            .strength(3.0F, 3.0F)
                            .sound(SoundType.STONE)));
            BLOCKS.put(type, block);
            ResourceKey<Item> blockItemKey = ResourceKey.create(Registries.ITEM, type.blockId());
            Registry.register(
                    BuiltInRegistries.ITEM,
                    blockItemKey,
                    new BlockItem(
                            block, new Item.Properties().setId(blockItemKey).useBlockDescriptionPrefix()));
        }
    }

    /** The status that shows {@link OreEncumbrance}'s slowdown: it carries no attribute modifier, so the slowdown is never counted twice. */
    public static final Holder<MobEffect> OVERBURDENED = Registry.registerForHolder(
            BuiltInRegistries.MOB_EFFECT,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "overburdened"),
            new OverburdenedEffect());

    private OreRegistry() {}

    /** Loads the class, which registers everything. */
    public static void register() {
        ItemComponentTooltipProviderRegistry.addFirst(WEIGHT);
        ItemComponentTooltipProviderRegistry.addFirst(CARGO_WEIGHT);
        HazardBlocks.register();
        FindRegistry.register();
        BuriedScrap.register();
        SlagBrick.register();
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "zone_fill"),
                ZoneFillFeature.CODEC);
    }

    public static Item item(OreType type) {
        return Objects.requireNonNull(
                ITEMS.get(type), "no item registered for ore " + type + ": the ore blocks register them all");
    }

    /** The ore block of {@code type}, as the zone fill places it. */
    public static Block block(OreType type) {
        return Objects.requireNonNull(
                BLOCKS.get(type), "no block registered for ore " + type + ": the ore blocks register them all");
    }

    /** A new stack of one ore. */
    public static ItemStack stack(OreType type) {
        return new ItemStack(item(type));
    }

    /** The ore a drilled block yields, if it is one of ours. */
    public static Optional<OreType> typeOf(Block block) {
        return BLOCKS.entrySet().stream()
                .filter(entry -> entry.getValue() == block)
                .map(Map.Entry::getKey)
                .findFirst();
    }

    /** The ore a stack holds, if it is one of ours. */
    public static Optional<OreType> typeOf(ItemStack stack) {
        return stack.getItem() instanceof OreItem ore ? Optional.of(ore.type()) : Optional.empty();
    }
}
