package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.decoration.ItemFrame;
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
 *   <li>{@code crafting-gui}, {@code smithing-gui} and {@code anvil-gui}: each screen, the anvil's with an item to
 *       name;
 *   <li>{@code items-framed}: the five as items in item frames, and {@code items-gui}, the five in the inventory
 *       screen's slots.
 * </ul>
 *
 * The five ride in the hotbar, so every screen shows their item icons. The GIF holds on the anvils, then on the set.
 */
public class CompanyWorkstationsScenario extends EvidenceScenario {
    /** The blocks of the set stand this far apart, west to east: chest, furnace, workbench, press, anvil. */
    private static final int APART = 3;
    /** The anvils' row stands this far south of the set, its three stages this far apart west to east. */
    private static final int ANVILS_SOUTH = 4;

    private static final int ANVILS_APART = 2;
    /** The neighbours pair stands this far west of the chest. */
    private static final int PAIR_WEST = 4;
    /** The item frames hang on a wall this far north of the set's middle, one block apart west to east. */
    private static final int FRAMES_NORTH = 3;

    private static final double FRAMES_BACK = 2.2;

    /** The workbench, press and anvil stages as items: framed on the wall and carried in the inventory. */
    private static final List<Item> ITEMS =
            List.of(Items.CRAFTING_TABLE, Items.SMITHING_TABLE, Items.ANVIL, Items.CHIPPED_ANVIL, Items.DAMAGED_ANVIL);

    private static final List<Block> ANVILS = List.of(Blocks.ANVIL, Blocks.CHIPPED_ANVIL, Blocks.DAMAGED_ANVIL);
    private static final List<String> ANVIL_STILLS = List.of("anvil-34", "chipped-anvil-34", "damaged-anvil-34");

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
    private static final int PAD_NORTH = FRAMES_NORTH + 1;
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
                quarter(world, anvils.east((i - 1) * ANVILS_APART), ANVIL_STILLS.get(i));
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

            screen(world, context, bench, "crafting-gui", false);
            screen(world, context, press, "smithing-gui", false);
            screen(world, context, anvil, "anvil-gui", true);

            Vec3 frames = Vec3.atBottomCenterOf(press.north(FRAMES_NORTH - 1));
            world.view(0, frames.add(0, EYE, FRAMES_BACK), frames.add(0, AIM, 0), SETTLE_TICKS);
            world.still("items-framed");
            // A creative player's inventory key opens the creative screen; the survival one shows the inventory's rows.
            world.serverDo(server -> player(server).setGameMode(GameType.SURVIVAL));
            context.waitTicks(SETTLE_TICKS);
            context.setScreen(() -> new InventoryScreen(ClientSession.player(Minecraft.getInstance())));
            context.waitTicks(SETTLE_TICKS);
            world.still("items-gui");
            context.setScreen(() -> null);
            world.serverDo(server -> player(server).setGameMode(GameType.CREATIVE));
        });
    }

    /**
     * Opens the block's screen from in front of it, since vanilla closes a workstation's menu beyond reach; for the
     * anvil, an item in its first slot, so its name field takes the item's name.
     */
    private static void screen(
            TextureTestWorld world, ClientGameTestContext context, BlockPos at, String still, boolean withItem) {
        Vec3 foot = Vec3.atBottomCenterOf(at);
        world.view(0, foot.add(0, EYE, FRONT), foot.add(0, AIM, 0), SETTLE_TICKS);
        world.serverDo(server -> {
            open(server, at);
            if (withItem) {
                player(server).containerMenu.getSlot(0).set(new ItemStack(Items.ANVIL));
            }
        });
        context.waitTicks(SETTLE_TICKS);
        world.still(still);
        world.serverDo(server -> {
            if (withItem) {
                player(server).containerMenu.getSlot(0).set(ItemStack.EMPTY);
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
        Vec3 foot = Vec3.atBottomCenterOf(at);
        world.view(0, foot.add(0, EYE, FRONT), foot.add(0, AIM, 0), SETTLE_TICKS);
        world.still(still);
    }

    private static void quarter(TextureTestWorld world, BlockPos at, String still) {
        Vec3 foot = Vec3.atBottomCenterOf(at);
        world.view(0, foot.add(QUARTER_EAST, EYE + 0.3, QUARTER_SOUTH), foot.add(0, AIM, 0), SETTLE_TICKS);
        world.still(still);
    }

    /**
     * West to east: the chest, the furnace, the workbench, the press and the anvil, facing south toward the camera;
     * south of the press, the three anvil stages; west of the chest, a workbench and a press side by side with regolith
     * west, east and north of them; north of the press, a short wall with the five items in frames.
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
        for (BlockPos at : new BlockPos[] {
            chest,
            furnace,
            bench,
            press,
            anvil,
            pair,
            pair.east(),
            anvils.west(ANVILS_APART),
            anvils,
            anvils.east(ANVILS_APART)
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
            level.setBlock(anvils.east((i - 1) * ANVILS_APART), anvil(ANVILS.get(i)), Block.UPDATE_ALL);
        }
        level.setBlock(pair, Blocks.CRAFTING_TABLE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pair.east(), Blocks.SMITHING_TABLE.defaultBlockState(), Block.UPDATE_ALL);
        for (BlockPos at : new BlockPos[] {
            pair.west(), pair.east(2), pair.north(), pair.east().north(), pair.above()
        }) {
            level.setBlock(at, ground, Block.UPDATE_ALL);
        }
        for (int i = 0; i < ITEMS.size(); i++) {
            BlockPos wall = press.offset(i - 2, 0, -FRAMES_NORTH);
            level.setBlock(wall, ground, Block.UPDATE_ALL);
            level.setBlock(wall.south().above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
            ItemFrame frame = new ItemFrame(level, wall.south(), Direction.SOUTH);
            frame.setItem(new ItemStack(ITEMS.get(i)));
            level.addFreshEntity(frame);
        }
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
