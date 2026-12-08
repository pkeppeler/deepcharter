package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "company-workstations" (#1837): the vanilla crafting table, smithing table and anvil as a player
 * places them on the regolith plain, beside the furnace and the chest, in the look the mod gives them (the Company
 * workbench, press and cast anvil, ADR 0134). Stills:
 *
 * <ul>
 *   <li>{@code bench-front}, {@code bench-34}, {@code press-front} and {@code press-34}: each square on and from three
 *       quarters;
 *   <li>{@code anvil-34}, {@code chipped-anvil-34} and {@code damaged-anvil-34}: each stage of the anvil from three
 *       quarters, and {@code anvils}: the three in a row, new to worn;
 *   <li>{@code set}: the workbench, press and anvil beside the firebox and the supply crate;
 *   <li>{@code neighbours}: a workbench and a press side by side with regolith round them, the case a shaped model must
 *       not open a hole in;
 *   <li>{@code armor-stand-34}: an armour stand placed south of the workbench, in the Company look too;
 *   <li>{@code crafting-gui}: the crafting screen empty, and {@code crafting-recipe}: an anvil's recipe laid out with
 *       its result;
 *   <li>{@code smithing-gui}: the smithing screen empty, {@code smithing-template}: an upgrade template in, so the base
 *       and addition slots show their hints, and {@code smithing-full}: template, chestplate and ingot in, which the
 *       campaign refuses (it yields no template, so no smithing recipe is loaded) with the cross over the arrow;
 *   <li>{@code anvil-gui}: an item to name, and the refusal cross while nothing changes; {@code anvil-rename}: the item
 *       renamed, its cost shown; {@code anvil-too-expensive}: a much-repaired tool repaired again, past the limit;
 *   <li>{@code items-gui}: the five in the inventory screen's slots, and {@code items-gui-zoom}, the hotbar's row of
 *       them enlarged.
 * </ul>
 *
 * The five ride in the hotbar, so every screen shows their item icons. The GIF holds on the anvils, then on the set.
 * The anvil's cost shows only to a survival player, so its stills are taken in survival with levels to spend.
 */
public class CompanyWorkstationsScenario extends EvidenceScenario {
    /** The blocks of the set stand this far apart, west to east: chest, furnace, workbench, press, anvil. */
    private static final int APART = 3;
    /** The anvils' row stands this far south of the set, its three stages this far apart west to east. */
    private static final int ANVILS_SOUTH = 4;

    private static final int ANVILS_APART = 2;
    /** The neighbours pair stands this far west of the chest. */
    private static final int PAIR_WEST = 4;
    /** The armour stand stands this far south of the workbench. */
    private static final int STAND_SOUTH = 2;

    /** The workbench, press and anvil stages as items, carried in the inventory. */
    private static final List<Item> ITEMS =
            List.of(Items.CRAFTING_TABLE, Items.SMITHING_TABLE, Items.ANVIL, Items.CHIPPED_ANVIL, Items.DAMAGED_ANVIL);

    private static final List<Block> ANVILS = List.of(Blocks.ANVIL, Blocks.CHIPPED_ANVIL, Blocks.DAMAGED_ANVIL);
    private static final List<String> ANVIL_STILLS = List.of("anvil-34", "chipped-anvil-34", "damaged-anvil-34");

    /** The inventory screen's size, and its hotbar row's first slot, for the enlarged crop of the items. */
    private static final int INVENTORY_WIDTH = 176;

    private static final int INVENTORY_HEIGHT = 166;
    private static final int HOTBAR_LEFT = 8;
    private static final int HOTBAR_TOP = 142;
    private static final int SLOT = 18;
    /** The levels the survival player has to spend at the anvil, and the repair cost that puts an item past it. */
    private static final int LEVELS = 30;

    private static final int WORN_OUT = 45;
    /** What the anvil's stills rename an item to. */
    private static final String NEW_NAME = "Charter spare";

    private static final double FRONT = 2.6;
    /** The inventory slot that starts the first row above the hotbar. */
    private static final int FIRST_ROW = 9;

    private static final double QUARTER_EAST = 1.9;
    private static final double QUARTER_SOUTH = 2.2;
    private static final double EYE = 1.1;
    private static final double AIM = 0.45;
    private static final int SETTLE_TICKS = 10;
    /** The GIF holds on the anvils' row and on the set this many frames each. */
    private static final int HOLD_FRAMES = 20;

    /** The plain is dark under the night sky: an unseen lamp of this level hangs over each block, this high. */
    private static final int LAMP = 12;

    private static final int LAMP_HEIGHT = 3;
    /** The flat pad the scene stands on, this far west, east, north and south of the workbench. */
    private static final int PAD_WEST = APART * 2 + PAIR_WEST + 2;

    private static final int PAD_EAST = APART * 2 + 3;
    private static final int PAD_NORTH = 3;
    private static final int PAD_SOUTH = ANVILS_SOUTH + 5;
    /** How far down a pad column is filled, so the pad's edge never hangs over a dip. */
    private static final int PAD_FOOTING = 4;

    @Override
    protected String name() {
        return "company-workstations";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            BlockPos bench = BlockPos.containing(world.regolithPlain());
            BlockPos press = bench.east(APART);
            BlockPos anvil = press.east(APART);
            BlockPos anvils = press.south(ANVILS_SOUTH);
            world.serverDo(server -> build(server.overworld(), bench, anvils));
            world.serverDo(server -> stockHotbar(player(server)));

            front(world, bench, "bench-front");
            quarter(world, bench, "bench-34");
            front(world, press, "press-front");
            quarter(world, press, "press-34");
            for (int i = 0; i < ANVILS.size(); i++) {
                quarter(world, anvilAt(anvils, i), ANVIL_STILLS.get(i));
            }
            Vec3 row = Vec3.atBottomCenterOf(anvils);
            world.view(0, row.add(0, EYE + 0.9, FRONT + 1.6), row.add(0, AIM, 0), SETTLE_TICKS);
            world.still("anvils");
            tickFrames(context, HOLD_FRAMES);

            Vec3 set = Vec3.atBottomCenterOf(bench);
            world.view(0, set.add(0.4, EYE + 1.6, FRONT + 4.6), set.add(0, AIM, 0), SETTLE_TICKS);
            world.still("set");
            tickFrames(context, HOLD_FRAMES);
            Vec3 pair = Vec3.atBottomCenterOf(bench.west(APART * 2 + PAIR_WEST)).add(0.5, 0, 0);
            world.view(0, pair.add(QUARTER_EAST, EYE + 0.9, QUARTER_SOUTH + 0.8), pair.add(0, AIM, 0), SETTLE_TICKS);
            world.still("neighbours");

            quarter(world, bench.south(STAND_SOUTH), "armor-stand-34");

            openAt(world, context, bench);
            world.still("crafting-gui");
            // The anvil's own recipe: three iron blocks over an ingot over three ingots.
            fill(
                    world,
                    context,
                    List.of(
                            Items.IRON_BLOCK,
                            Items.IRON_BLOCK,
                            Items.IRON_BLOCK,
                            Items.AIR,
                            Items.IRON_INGOT,
                            Items.AIR,
                            Items.IRON_INGOT,
                            Items.IRON_INGOT,
                            Items.IRON_INGOT));
            world.still("crafting-recipe");
            close(world, context);

            openAt(world, context, press);
            world.still("smithing-gui");
            fill(world, context, List.of(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
            world.still("smithing-template");
            fill(
                    world,
                    context,
                    List.of(
                            Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE,
                            Items.DIAMOND_CHESTPLATE,
                            Items.NETHERITE_INGOT));
            world.still("smithing-full");
            close(world, context);

            // A creative player is never charged, so the anvil's cost shows only in survival.
            world.serverDo(server -> {
                player(server).setGameMode(GameType.SURVIVAL);
                player(server).setExperienceLevels(LEVELS);
            });
            openAt(world, context, anvil);
            fill(world, context, List.of(Items.IRON_PICKAXE));
            world.still("anvil-gui");
            rename(context);
            world.still("anvil-rename");
            // A rename alone is capped at 39 levels; a repair on a much-repaired tool runs past the limit.
            ItemStack worn = new ItemStack(Items.IRON_PICKAXE);
            worn.set(DataComponents.REPAIR_COST, WORN_OUT);
            worn.setDamageValue(worn.getMaxDamage() / 2);
            world.serverDo(server -> {
                player(server).containerMenu.getSlot(0).set(worn.copy());
                player(server).containerMenu.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
            });
            context.waitTicks(SETTLE_TICKS);
            rename(context);
            world.still("anvil-too-expensive");
            close(world, context);

            // A creative player's inventory key opens the creative screen; the survival one shows the inventory's rows.
            context.setScreen(() -> new InventoryScreen(ClientSession.player(Minecraft.getInstance())));
            context.waitTicks(SETTLE_TICKS);
            world.still("items-gui");
            // The hotbar row of the inventory screen, slots 1 on, where the five ride, enlarged.
            int width = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
            int height = context.computeOnClient(client -> client.getWindow().getGuiScaledHeight());
            int left = (width - INVENTORY_WIDTH) / 2 + HOTBAR_LEFT + SLOT - 1;
            int top = (height - INVENTORY_HEIGHT) / 2 + HOTBAR_TOP - 1;
            zoomStill(context, "items-gui", "items-gui-zoom", left, top, SLOT * ITEMS.size(), SLOT);
            context.setScreen(() -> null);
            world.serverDo(server -> player(server).setGameMode(GameType.CREATIVE));
        });
    }

    /** Opens the block's screen from in front of it, since vanilla closes a workstation's menu beyond reach. */
    private static void openAt(TextureTestWorld world, ClientGameTestContext context, BlockPos at) {
        lookAtFront(world, at);
        world.serverDo(server -> open(server, at));
        context.waitTicks(SETTLE_TICKS);
    }

    /** Puts the items in the open menu's input slots in order, from its first input; air leaves a slot empty. */
    private static void fill(TextureTestWorld world, ClientGameTestContext context, List<Item> items) {
        world.serverDo(server -> {
            AbstractContainerMenu menu = player(server).containerMenu;
            int first = menu instanceof CraftingMenu ? 1 : 0;
            for (int i = 0; i < items.size(); i++) {
                menu.getSlot(first + i).set(new ItemStack(items.get(i)));
            }
        });
        context.waitTicks(SETTLE_TICKS);
    }

    /** Types the new name into the open anvil's name field, as a player would, so the server prices the rename. */
    private static void rename(ClientGameTestContext context) {
        context.runOnClient(client -> {
            if (client.gui.screen() instanceof AnvilScreen anvil) {
                for (GuiEventListener child : anvil.children()) {
                    if (child instanceof EditBox name) {
                        name.setValue(NEW_NAME);
                        return;
                    }
                }
            }
            throw new AssertionError("no anvil name field on " + client.gui.screen());
        });
        context.waitTicks(SETTLE_TICKS);
    }

    /** Empties the open menu's input slots and closes it; the server hands the player what was in them. */
    private static void close(TextureTestWorld world, ClientGameTestContext context) {
        world.serverDo(server -> {
            AbstractContainerMenu menu = player(server).containerMenu;
            for (Slot slot : menu.slots) {
                if (!(slot.container instanceof Inventory)) {
                    slot.set(ItemStack.EMPTY);
                }
            }
            player(server).closeContainer();
        });
        context.waitTicks(SETTLE_TICKS);
    }

    /** The five ride in the hotbar and again in the inventory's first row, for the inventory screen. */
    private static void stockHotbar(ServerPlayer player) {
        for (int i = 0; i < ITEMS.size(); i++) {
            player.getInventory().setItem(1 + i, new ItemStack(ITEMS.get(i)));
            player.getInventory().setItem(FIRST_ROW + i, new ItemStack(ITEMS.get(i)));
        }
    }

    private static void front(TextureTestWorld world, BlockPos at, String still) {
        lookAtFront(world, at);
        world.still(still);
    }

    private static void lookAtFront(TextureTestWorld world, BlockPos at) {
        Vec3 foot = Vec3.atBottomCenterOf(at);
        world.view(0, foot.add(0, EYE, FRONT), foot.add(0, AIM, 0), SETTLE_TICKS);
    }

    /** The {@code index}th anvil stage of the row, the middle one under {@code anvils}. */
    private static BlockPos anvilAt(BlockPos anvils, int index) {
        return anvils.east((index - 1) * ANVILS_APART);
    }

    private static void quarter(TextureTestWorld world, BlockPos at, String still) {
        Vec3 foot = Vec3.atBottomCenterOf(at);
        world.view(0, foot.add(QUARTER_EAST, EYE + 0.3, QUARTER_SOUTH), foot.add(0, AIM, 0), SETTLE_TICKS);
        world.still(still);
    }

    /**
     * West to east: the chest, the furnace, the workbench, the press and the anvil, facing south toward the camera;
     * south of the press, the three anvil stages; west of the chest, a workbench and a press side by side with regolith
     * west, east and north of them; south of the workbench, an armour stand.
     */
    private static void build(ServerLevel level, BlockPos bench, BlockPos anvils) {
        // The plain is not quite flat: the scene stands on a pad of the workbench's ground, with open air above it.
        BlockState ground = level.getBlockState(bench.below());
        for (BlockPos column :
                BlockPos.betweenClosed(bench.offset(-PAD_WEST, 0, -PAD_NORTH), bench.offset(PAD_EAST, 0, PAD_SOUTH))) {
            for (int down = 1; down <= PAD_FOOTING; down++) {
                level.setBlock(column.below(down), ground, Block.UPDATE_ALL);
            }
            for (int up = 0; up < 3; up++) {
                level.setBlock(column.above(up), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        BlockPos furnace = bench.west(APART);
        BlockPos chest = furnace.west(APART);
        BlockPos press = bench.east(APART);
        BlockPos anvil = press.east(APART);
        BlockPos pair = chest.west(PAIR_WEST);
        BlockPos stand = bench.south(STAND_SOUTH);
        for (BlockPos at : new BlockPos[] {
            chest,
            furnace,
            bench,
            press,
            anvil,
            pair,
            pair.east(),
            anvilAt(anvils, 0),
            anvilAt(anvils, 1),
            anvilAt(anvils, 2),
            stand
        }) {
            level.setBlock(at.above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
        }
        level.setBlock(
                chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(
                furnace,
                Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH),
                Block.UPDATE_ALL);
        level.setBlock(bench, Blocks.CRAFTING_TABLE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(press, Blocks.SMITHING_TABLE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(anvil, anvil(Blocks.ANVIL), Block.UPDATE_ALL);
        for (int i = 0; i < ANVILS.size(); i++) {
            level.setBlock(anvilAt(anvils, i), anvil(ANVILS.get(i)), Block.UPDATE_ALL);
        }
        level.setBlock(pair, Blocks.CRAFTING_TABLE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pair.east(), Blocks.SMITHING_TABLE.defaultBlockState(), Block.UPDATE_ALL);
        for (BlockPos at : new BlockPos[] {
            pair.west(), pair.east(2), pair.north(), pair.east().north(), pair.above()
        }) {
            level.setBlock(at, ground, Block.UPDATE_ALL);
        }
        ArmorStand armorStand = new ArmorStand(level, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        armorStand.setShowArms(true);
        level.addFreshEntity(armorStand);
    }

    /** An anvil turned so its long side faces south, toward the camera, as a player facing north places it. */
    private static BlockState anvil(Block block) {
        return block.defaultBlockState().setValue(AnvilBlock.FACING, Direction.EAST);
    }

    private static void open(MinecraftServer server, BlockPos at) {
        ServerLevel level = server.overworld();
        MenuProvider menu = Objects.requireNonNull(
                level.getBlockState(at).getMenuProvider(level, at), () -> "no menu at " + at.toShortString());
        player(server).openMenu(menu);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
