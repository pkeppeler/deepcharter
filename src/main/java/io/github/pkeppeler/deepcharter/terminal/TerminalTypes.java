package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.terminal.TerminalType.Access;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Every kind of terminal. {@link #register} makes the block and its item, and adds the block to the one block entity
 * type. A type made with {@link #register} is dead until the town has power ({@link TownPower}); one made with {@link
 * #registerAlwaysOnline} works from the start, as the contract terminal of #72 does.
 *
 * <p>The colony terminals that the fuse starts are registered here. Their issues add actions and screens to them:
 * {@link TerminalActions#register}, and on the client {@code TerminalScreens.register}. Register more types only while
 * mods initialise, before registries freeze.
 */
public final class TerminalTypes {
    private static final Map<Identifier, TerminalType> TYPES = new LinkedHashMap<>();

    public static final TerminalType FUEL_PUMP = register(id("fuel_pump"));
    public static final TerminalType ORE_PROCESSOR = register(id("ore_processor"));
    public static final TerminalType UPGRADE_TERMINAL = register(id("upgrade_terminal"));
    public static final TerminalType REPAIR_STATION = register(id("repair_station"));
    /** The Company Store in the Pay Office: it trades only while that building is awake ({@code colony/Building}). */
    public static final TerminalType COMPANY_STORE = register(id("company_store"));

    private TerminalTypes() {}

    /** Loads the class, which registers the colony terminals. */
    public static void register() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    /** Registers a terminal, for charters only, that the town's power starts. */
    public static TerminalType register(Identifier id) {
        return create(id, Access.CHARTER_ONLY, true);
    }

    /** Registers a terminal that needs no power: it is online from the start. */
    // const-param: access is a real per-terminal choice (Access also has CHARTER_ONLY); the contract terminal and the
    // test terminals all pick ANYONE today
    public static TerminalType registerAlwaysOnline(Identifier id, Access access) {
        return create(id, access, false);
    }

    private static TerminalType create(Identifier id, Access access, boolean needsPower) {
        if (TYPES.containsKey(id)) {
            throw new IllegalArgumentException("terminal type " + id + " is already registered");
        }
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        // Unbreakable like bedrock in survival (hardness -1), and it takes a blast no vanilla block survives.
        Block block = Registry.register(
                BuiltInRegistries.BLOCK,
                blockKey,
                new TerminalBlock(
                        BlockBehaviour.Properties.of()
                                .setId(blockKey)
                                .strength(-1.0F, Blocks.BEDROCK.getExplosionResistance())
                                .sound(SoundType.METAL)
                                .noOcclusion()
                                .noLootTable(),
                        !needsPower));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Registry.register(
                BuiltInRegistries.ITEM,
                itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        TerminalBlockEntity.TYPE.addValidBlock(block);
        TerminalType type = new TerminalType(id, block, access, needsPower);
        TYPES.put(id, type);
        return type;
    }

    /** Every type, in the order registered. */
    public static List<TerminalType> all() {
        return List.copyOf(TYPES.values());
    }

    public static Optional<TerminalType> get(Identifier id) {
        return Optional.ofNullable(TYPES.get(id));
    }

    public static Optional<TerminalType> of(Block block) {
        return TYPES.values().stream().filter(type -> type.block() == block).findFirst();
    }
}
