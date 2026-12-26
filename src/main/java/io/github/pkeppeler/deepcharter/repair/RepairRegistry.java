package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.TetherItem;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Registers the consumables, the thrown kit's projectile and flare block, the teleporters' arrival ticket, and the
 * repair station's actions.
 */
public final class RepairRegistry {
    /** Nothing repairs a drill at an anvil: a worn one is bought again. Before the items, which read it. */
    private static final TagKey<Item> NO_REPAIR =
            TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "repairs_nothing"));

    private static final Map<Consumable, Item> ITEMS = new EnumMap<>(Consumable.class);

    static {
        for (Consumable consumable : Consumable.values()) {
            if (consumable == Consumable.TOW_CABLE) {
                // The tow feature registers its own item; this list only sells it.
                ITEMS.put(consumable, PodRegistry.TOW_CABLE);
                continue;
            }
            if (consumable == Consumable.FUEL_CAN) {
                ITEMS.put(consumable, FuelRegistry.FUEL_CAN);
                continue;
            }
            ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, consumable.itemId());
            Item item = switch (consumable.kind()) {
                case TOOL -> tool(consumable, new Item.Properties().setId(key).stacksTo(1));
                // The bolts are ammunition the driver spends: a plain item that stacks to a pack.
                case CONSUMED ->
                    consumable == Consumable.BOLT
                            ? new Item(new Item.Properties().setId(key).stacksTo(64))
                            : new ConsumableItem(
                                    consumable, new Item.Properties().setId(key).stacksTo(16));
            };
            ITEMS.put(consumable, Registry.register(BuiltInRegistries.ITEM, key, item));
        }
    }

    private static final ResourceKey<EntityType<?>> THROWN_KIT_KEY = ResourceKey.create(
            Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "thrown_kit"));

    /** What a flare, decoy or charge is while it flies and lies. Not saved: one lost to an unloaded chunk is spent, as the pod's fuse is. */
    public static final EntityType<ThrownKitEntity> THROWN_KIT = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            THROWN_KIT_KEY,
            EntityType.Builder.<ThrownKitEntity>of(ThrownKitEntity::new, MobCategory.MISC)
                    .sized(0.25f, 0.25f)
                    .noSave()
                    .clientTrackingRange(8)
                    .updateInterval(10)
                    .build(THROWN_KIT_KEY));

    private static final ResourceKey<Block> FLARE_LIGHT_KEY =
            ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "flare_light"));

    /** A burning flare: light, and no item, since nothing places it by hand. It puts itself out ({@link FlareLightBlock}). */
    public static final Block FLARE_LIGHT = Registry.register(
            BuiltInRegistries.BLOCK,
            FLARE_LIGHT_KEY,
            new FlareLightBlock(
                    BlockBehaviour.Properties.of().setId(FLARE_LIGHT_KEY).sound(SoundType.WOOD)));

    /**
     * Holds a teleporter's landing chunk (#1353, {@link Teleports}) until the pilot's own chunk tickets arrive: it
     * loads and simulates the chunks, keeps the dimension active, and is not saved. It lapses
     * {@link RepairTuning#arrivalTicketTicks()} ticks after its chunk is ready to save ({@code ChunkHolder.saveSync}
     * settles): vanilla counts a timed ticket down only from then, well after the chunk ticks entities.
     */
    static final TicketType TELEPORT_ARRIVAL = Registry.register(
            BuiltInRegistries.TICKET_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "teleport_arrival"),
            new TicketType(
                    RepairTuning.DEFAULT.arrivalTicketTicks(),
                    TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE));

    private RepairRegistry() {}

    private static Item tool(Consumable consumable, Item.Properties properties) {
        return switch (consumable) {
            case TETHER -> new TetherItem(properties);
            case BOLT_DRIVER -> new BoltDriverItem(properties);
            case HAND_DRILL -> drill(HandDrill.HAND_DRILL, properties);
            case ROCK_DRILL -> drill(HandDrill.ROCK_DRILL, properties);
            // enum-default: only item()'s TOOL arm calls this, so a new tool needs its own arm and the throw refuses
            // any other member at registration
            default -> throw new IllegalStateException(consumable + " is not a tool");
        };
    }

    /**
     * A drill is a pickaxe to everything but the rock ({@code HandBreak} sets its speed there): iron's speed, drops and
     * damage, and its tier's uses as durability, one a block.
     */
    private static Item drill(HandDrill drill, Item.Properties properties) {
        ToolMaterial material = new ToolMaterial(
                BlockTags.INCORRECT_FOR_IRON_TOOL,
                drill.tier().uses(),
                ToolMaterial.IRON.speed(),
                ToolMaterial.IRON.attackDamageBonus(),
                ToolMaterial.IRON.enchantmentValue(),
                NO_REPAIR);
        // No enchantment reaches it: each one's supported-item tag lists vanilla's items, not the drills, so neither a
        // table nor a book can put Unbreaking or Mending on it and lift the uses it is priced for (ADR 0131).
        return new Item(properties.pickaxe(material, 1.0F, -2.8F));
    }

    public static void register() {
        ThrownKitEntity.init();
        RepairStation.register();
    }

    public static Item item(Consumable consumable) {
        return Objects.requireNonNull(
                ITEMS.get(consumable),
                "no item registered for " + consumable + "; the static block registers every Consumable");
    }
}
