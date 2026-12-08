package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import java.util.ArrayList;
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
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "company-chest-looks" (#1836, #1843): the trapped chest, the copper chests and the barrel as a
 * player places them on the regolith plain, beside the chest, in the looks the mod gives them (ADR 0134). Stills:
 *
 * <ul>
 *   <li>{@code lineup}: west to east the chest, the trapped chest, the four copper chests from new to oxidized, and the
 *       barrel;
 *   <li>{@code trapped-front}, {@code trapped-34} and {@code trapped-open-34}: the trapped chest shut, then held open
 *       with its screen put away; the GIF runs through it opening and closing;
 *   <li>{@code trapped-double}: a double trapped chest north west of the lineup, open, and {@code copper-double},
 *       a double weathered copper chest east of it, open;
 *   <li>{@code copper-front}, {@code copper-34} and {@code copper-open-34}: the four copper chests, then the new one
 *       open;
 *   <li>{@code barrel-front}, {@code barrel-34} and {@code barrel-open-34}: the barrel shut, then open from above;
 *       the GIF holds on it shut, then open, then shut again;
 *   <li>{@code items-framed}: each of them as an item in an item frame, {@code items-gui}, in the inventory screen's
 *       slots, and {@code items-gui-zoom}, the hotbar's row of them enlarged.
 * </ul>
 *
 * The copper chests are the waxed ones, which draw their stage's look and do not weather while the scenario runs.
 */
public class CompanyChestLooksScenario extends EvidenceScenario {
    /** The blocks of the lineup stand this far apart, west to east, so no two chests join and a view has room. */
    private static final int APART = 3;
    /** The double trapped chest stands this far west and north of the lineup's west end, out of the lineup's view. */
    private static final int DOUBLE_WEST = 6;

    private static final int DOUBLE_NORTH = 4;
    /** The double copper chest stands this far east of the double trapped chest. */
    private static final int COPPER_DOUBLE_EAST = 4;
    /** The inventory screen's size and where its hotbar row's slots start in it, in GUI pixels (InventoryScreen). */
    private static final int INVENTORY_WIDTH = 176;

    private static final int INVENTORY_HEIGHT = 166;
    private static final int HOTBAR_LEFT = 8;
    private static final int HOTBAR_TOP = 142;
    private static final int SLOT = 18;
    /** The GIF holds on the barrel shut and then shut again this many frames. */
    private static final int HOLD_FRAMES = 8;
    /** The item frames hang on a wall this far east of the barrel, one block apart west to east. */
    private static final int FRAMES_EAST = 3;

    private static final double FRAMES_BACK = 2.6;
    private static final double FRONT = 2.6;
    private static final double QUARTER_EAST = 1.9;
    private static final double QUARTER_SOUTH = 2.2;
    private static final double EYE = 1.1;
    private static final double AIM = 0.45;
    private static final int SETTLE_TICKS = 10;
    /** The doors take 10 ticks to open; the GIF holds a few frames past each end. */
    private static final int SWING_FRAMES = 16;
    /** The inventory slot that starts the first row above the hotbar. */
    private static final int FIRST_ROW = 9;
    /** The plain is dark under the dusk sky: an unseen lamp of this level hangs over each block, this high. */
    private static final int LAMP = 12;

    private static final int LAMP_HEIGHT = 3;
    /** How far down a pad column is filled, so the pad's edge never hangs over a dip. */
    private static final int PAD_FOOTING = 4;

    private static final int PAD_MARGIN = 3;
    /** The pad runs this far south of the lineup, under the cameras, so no pad edge shows in front of a view. */
    private static final int PAD_SOUTH = 12;

    /** The chests of the lineup, west to east: the plain one, the trapped one, then the waxed copper ones by stage. */
    private static final List<Block> CHESTS = List.of(
            Blocks.CHEST,
            Blocks.TRAPPED_CHEST,
            Blocks.COPPER_CHEST.waxed().unaffected(),
            Blocks.COPPER_CHEST.waxed().exposed(),
            Blocks.COPPER_CHEST.waxed().weathered(),
            Blocks.COPPER_CHEST.waxed().oxidized());

    /** The lineup's blocks as items, framed on the wall and carried in the inventory. */
    private static final List<Item> ITEMS = List.of(
            Items.CHEST,
            Items.TRAPPED_CHEST,
            Items.COPPER_CHEST.waxed().unaffected(),
            Items.COPPER_CHEST.waxed().exposed(),
            Items.COPPER_CHEST.waxed().weathered(),
            Items.COPPER_CHEST.waxed().oxidized(),
            Items.BARREL);

    @Override
    protected String name() {
        return "company-chest-looks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            BlockPos west = BlockPos.containing(world.regolithPlain());
            List<BlockPos> row = new ArrayList<>();
            for (int i = 0; i <= CHESTS.size(); i++) {
                row.add(west.east(APART * i));
            }
            BlockPos trapped = row.get(1);
            BlockPos copper = row.get(2);
            BlockPos barrel = row.getLast();
            BlockPos twin = west.west(DOUBLE_WEST).north(DOUBLE_NORTH);
            BlockPos copperTwin = twin.east(COPPER_DOUBLE_EAST);
            BlockPos frames = barrel.east(FRAMES_EAST);
            world.serverDo(server -> build(server.overworld(), row, twin, copperTwin, frames));
            world.serverDo(server -> stock(player(server)));

            Vec3 middle = Vec3.atBottomCenterOf(west).add(APART * CHESTS.size() / 2.0, 0, 0);
            world.view(0, middle.add(0, EYE + 2, FRONT + 6.5), middle.add(0, AIM, 0), SETTLE_TICKS);
            world.still("lineup");

            front(world, trapped, "trapped-front");
            quarter(world, trapped, "trapped-34");
            frame(context);
            world.serverDo(server -> open(server, trapped));
            context.waitTicks(SETTLE_TICKS);
            // Put the screen away on the client alone: the server keeps the menu open, so the chest stays open.
            context.setScreen(() -> null);
            swing(context);
            world.still("trapped-open-34");
            world.serverDo(server -> player(server).closeContainer());
            swing(context);

            // The double chest's middle is half a block east of its west half. The camera moves first: a menu closes
            // when its player is out of reach.
            pairOpen(world, context, twin, "trapped-double");
            pairOpen(world, context, copperTwin, "copper-double");

            Vec3 coppers = Vec3.atBottomCenterOf(copper).add(APART * 1.5, 0, 0);
            world.view(0, coppers.add(0, EYE + 0.9, FRONT + 3), coppers.add(0, AIM, 0), SETTLE_TICKS);
            world.still("copper-front");
            world.view(
                    0, coppers.add(QUARTER_EAST + 2, EYE + 1, QUARTER_SOUTH + 2), coppers.add(0, AIM, 0), SETTLE_TICKS);
            world.still("copper-34");
            Vec3 foot = Vec3.atBottomCenterOf(copper);
            world.view(0, foot.add(QUARTER_EAST, EYE + 0.3, QUARTER_SOUTH), foot.add(0, AIM, 0), SETTLE_TICKS);
            openHeld(world, context, copper);
            world.still("copper-open-34");
            world.serverDo(server -> player(server).closeContainer());

            front(world, barrel, "barrel-front");
            quarter(world, barrel, "barrel-34");
            // From above, so the lid and the cargo under it show; the GIF holds on it shut, open, then shut again.
            Vec3 drum = Vec3.atBottomCenterOf(barrel);
            world.view(0, drum.add(QUARTER_EAST, EYE + 1.4, QUARTER_SOUTH), drum.add(0, AIM, 0), SETTLE_TICKS);
            tickFrames(context, HOLD_FRAMES);
            openHeld(world, context, barrel);
            world.still("barrel-open-34");
            world.serverDo(server -> player(server).closeContainer());
            tickFrames(context, HOLD_FRAMES + SETTLE_TICKS);

            Vec3 wall = Vec3.atBottomCenterOf(frames).add((ITEMS.size() - 1) / 2.0, 0, 1);
            world.view(0, wall.add(0, EYE, FRAMES_BACK), wall.add(0, AIM, 0), SETTLE_TICKS);
            world.still("items-framed");
            // A creative player's inventory key opens the creative screen; the survival one shows the inventory's rows.
            world.serverDo(server -> player(server).setGameMode(GameType.SURVIVAL));
            context.waitTicks(SETTLE_TICKS);
            context.setScreen(() -> new InventoryScreen(ClientSession.player(Minecraft.getInstance())));
            context.waitTicks(SETTLE_TICKS);
            world.still("items-gui");
            // The hotbar row of the inventory screen, slots 1 on, where the lineup's items ride, enlarged.
            int width = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
            int height = context.computeOnClient(client -> client.getWindow().getGuiScaledHeight());
            int left = (width - INVENTORY_WIDTH) / 2 + HOTBAR_LEFT + SLOT - 1;
            int top = (height - INVENTORY_HEIGHT) / 2 + HOTBAR_TOP - 1;
            zoomStill(context, "items-gui", "items-gui-zoom", left, top, SLOT * ITEMS.size(), SLOT);
            context.setScreen(() -> null);
            world.serverDo(server -> player(server).setGameMode(GameType.CREATIVE));
        });
    }

    /**
     * Opens the double chest whose west half is at {@code west} from its south east and takes {@code still}. The
     * double chest's middle is half a block east of its west half. The camera moves first: a menu closes when its
     * player is out of reach.
     */
    private void pairOpen(TextureTestWorld world, ClientGameTestContext context, BlockPos west, String still) {
        Vec3 pair = Vec3.atBottomCenterOf(west).add(0.5, 0, 0);
        world.view(0, pair.add(QUARTER_EAST, EYE + 0.3, QUARTER_SOUTH + 0.8), pair.add(0, AIM, 0), SETTLE_TICKS);
        openHeld(world, context, west);
        world.still(still);
        world.serverDo(server -> player(server).closeContainer());
    }

    /** Opens the block's menu, then puts the screen away on the client alone, so the block stays open. */
    private void openHeld(TextureTestWorld world, ClientGameTestContext context, BlockPos at) {
        world.serverDo(server -> open(server, at));
        context.waitTicks(SETTLE_TICKS);
        context.setScreen(() -> null);
        swing(context);
    }

    private void swing(ClientGameTestContext context) {
        tickFrames(context, SWING_FRAMES);
    }

    /** The lineup's items ride in the hotbar and again in the inventory's first row, for the inventory screen. */
    private static void stock(ServerPlayer player) {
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
     * Each chest faces south, toward the camera, and the barrel faces up, as a player places them: the lineup, a double
     * trapped chest north west of it and a double weathered copper chest east of that, and east of the barrel a short
     * wall with each item in a frame.
     */
    private static void build(
            ServerLevel level, List<BlockPos> row, BlockPos twin, BlockPos copperTwin, BlockPos frames) {
        BlockPos west = twin.west().north();
        BlockPos east = frames.east(ITEMS.size());
        // The plain is not quite flat: the scene stands on a pad of the lineup's ground, with open air above it.
        BlockState ground = level.getBlockState(row.getFirst().below());
        for (BlockPos column : BlockPos.betweenClosed(
                west.offset(-PAD_MARGIN, 0, -PAD_MARGIN), east.offset(PAD_MARGIN, 0, PAD_SOUTH))) {
            for (int down = 1; down <= PAD_FOOTING; down++) {
                level.setBlock(column.below(down), ground, Block.UPDATE_ALL);
            }
            for (int up = 0; up < 3; up++) {
                level.setBlock(column.above(up), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (int i = 0; i < CHESTS.size(); i++) {
            level.setBlock(row.get(i), south(CHESTS.get(i)), Block.UPDATE_ALL);
        }
        level.setBlock(
                row.getLast(),
                Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP),
                Block.UPDATE_ALL);
        // Facing south, vanilla's left half (the chest's own left, looking out of its front) is the east one.
        for (BlockPos half : List.of(twin, copperTwin)) {
            BlockState pair = south(
                    half == twin
                            ? Blocks.TRAPPED_CHEST
                            : Blocks.COPPER_CHEST.waxed().weathered());
            level.setBlock(half, pair.setValue(ChestBlock.TYPE, ChestType.RIGHT), Block.UPDATE_ALL);
            level.setBlock(half.east(), pair.setValue(ChestBlock.TYPE, ChestType.LEFT), Block.UPDATE_ALL);
            level.setBlock(half.above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
        }
        for (BlockPos at : row) {
            level.setBlock(at.above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
        }
        for (int i = 0; i < ITEMS.size(); i++) {
            BlockPos wall = frames.east(i);
            level.setBlock(wall, ground, Block.UPDATE_ALL);
            level.setBlock(wall.south().above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
            ItemFrame frame = new ItemFrame(level, wall.south(), Direction.SOUTH);
            frame.setItem(new ItemStack(ITEMS.get(i)));
            level.addFreshEntity(frame);
        }
    }

    private static BlockState south(Block block) {
        return block.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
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
