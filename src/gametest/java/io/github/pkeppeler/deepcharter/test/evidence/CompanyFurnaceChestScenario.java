package io.github.pkeppeler.deepcharter.test.evidence;

import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "company-furnace-chest" (#1421): the vanilla furnace and chest as a player places them on the
 * regolith plain, in the look the mod gives them (the Company firebox and supply crate, ADR 0134). Stills:
 *
 * <ul>
 *   <li>{@code furnace-front} and {@code furnace-34}: a cold furnace square on and from three quarters;
 *   <li>{@code furnace-lit-front} and {@code furnace-lit-34}: the same furnace burning coal, and {@code furnace-gui},
 *       its screen while it smelts;
 *   <li>{@code furnace-neighbours}: a furnace with a hopper on it and blocks beside it, the case a shaped model must
 *       not open a hole in;
 *   <li>{@code chest-front} and {@code chest-34}: a closed chest square on and from three quarters;
 *   <li>{@code chest-gui}: its screen, then {@code chest-open-34}, the chest held open with its screen put away; the
 *       GIF runs through it opening and closing;
 *   <li>{@code chest-double}: a double chest, open;
 *   <li>{@code barrel-gui}, {@code ender-chest-gui} and {@code minecart-chest-gui}: the other screens vanilla draws
 *       from the chest's panel.
 * </ul>
 *
 * The furnace, chest and barrel ride in the hotbar, so every screen shows their item icons.
 */
public class CompanyFurnaceChestScenario extends EvidenceScenario {
    /** The chest stands this far east of the furnace, and the double chest and the stacked furnace this far west. */
    private static final int APART = 4;
    /** The camera's distances: square on, and from three quarters to the south east. */
    private static final double FRONT = 2.6;

    private static final double QUARTER_EAST = 1.9;
    private static final double QUARTER_SOUTH = 2.2;
    private static final double EYE = 1.1;
    private static final double AIM = 0.45;
    private static final int SETTLE_TICKS = 10;
    /** The lid or doors take 10 ticks to open; the GIF holds a few frames past each end. */
    private static final int SWING_FRAMES = 16;

    private static final int BURN_TICKS = 40;
    /** The barrel, ender chest and chest minecart stand this far south of the double chest's row, further west. */
    private static final int OTHERS_SOUTH = 3;
    /** The plain is dark under the dusk sky: an unseen lamp of this level hangs over each block, this high. */
    private static final int LAMP = 12;

    private static final int LAMP_HEIGHT = 3;
    /** The flat pad the scene stands on: this far west and east of the furnace, and this far north and south. */
    private static final int PAD_WEST = 2 * APART + 6;

    private static final int PAD_EAST = APART + 3;
    private static final int PAD_DEPTH = 4;
    /** How far down a pad column is filled, so the pad's edge never hangs over a dip. */
    private static final int PAD_FOOTING = 4;

    @Override
    protected String name() {
        return "company-furnace-chest";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            Vec3 plain = world.regolithPlain();
            BlockPos furnace = BlockPos.containing(plain);
            BlockPos chest = furnace.east(APART);
            BlockPos stacked = furnace.west(APART);
            BlockPos twin = furnace.west(2 * APART);
            // The other screens drawn from the chest's panel, in a row south west of the double chest.
            BlockPos others = twin.west(APART).south(OTHERS_SOUTH);
            world.serverDo(server -> build(server.overworld(), furnace, chest, stacked, twin));
            world.serverDo(server -> buildOthers(server.overworld(), others));
            world.serverDo(server -> stockHotbar(player(server)));

            front(world, furnace, "furnace-front");
            quarter(world, furnace, "furnace-34");
            world.serverDo(server -> light(server.overworld(), furnace));
            context.waitTicks(BURN_TICKS);
            front(world, furnace, "furnace-lit-front");
            quarter(world, furnace, "furnace-lit-34");
            world.serverDo(server -> open(server, furnace));
            context.waitTicks(SETTLE_TICKS);
            world.still("furnace-gui");
            world.serverDo(server -> player(server).closeContainer());
            context.waitTicks(SETTLE_TICKS);
            quarter(world, stacked, "furnace-neighbours");

            front(world, chest, "chest-front");
            quarter(world, chest, "chest-34");
            frame(context);
            world.serverDo(server -> open(server, chest));
            context.waitTicks(SETTLE_TICKS);
            world.still("chest-gui");
            // Put the screen away on the client alone: the server keeps the menu open, so the chest stays open.
            context.setScreen(() -> null);
            swing(context);
            world.still("chest-open-34");
            world.serverDo(server -> player(server).closeContainer());
            swing(context);

            // The double chest's middle is half a block east of its west half. The camera moves first: a menu closes
            // when its player is out of reach.
            Vec3 middle = Vec3.atBottomCenterOf(twin).add(0.5, 0, 0);
            world.view(
                    0, middle.add(QUARTER_EAST, EYE + 0.3, QUARTER_SOUTH + 0.8), middle.add(0, AIM, 0), SETTLE_TICKS);
            world.serverDo(server -> open(server, twin));
            context.waitTicks(SETTLE_TICKS);
            context.setScreen(() -> null);
            swing(context);
            world.still("chest-double");
            world.serverDo(server -> player(server).closeContainer());
            frame(context);

            Vec3 row = Vec3.atBottomCenterOf(others);
            world.view(0, row.add(0, EYE + 0.5, FRONT + 1), row.add(0, AIM, 0), SETTLE_TICKS);
            screen(world, context, others.west(), "barrel-gui");
            // An ender chest opens its player's own ender inventory, as EnderChestBlock does, not a menu of its block.
            world.serverDo(server -> player(server)
                    .openMenu(new SimpleMenuProvider(
                            (id, inventory, player) ->
                                    ChestMenu.threeRows(id, inventory, player.getEnderChestInventory()),
                            Component.translatable("container.enderchest"))));
            context.waitTicks(SETTLE_TICKS);
            world.still("ender-chest-gui");
            world.serverDo(server -> player(server).closeContainer());
            context.waitTicks(SETTLE_TICKS);
            world.serverDo(server -> player(server).openMenu(minecart(server.overworld(), others.east())));
            context.waitTicks(SETTLE_TICKS);
            world.still("minecart-chest-gui");
            world.serverDo(server -> player(server).closeContainer());
            frame(context);
        });
    }

    private static void screen(TextureTestWorld world, ClientGameTestContext context, BlockPos at, String still) {
        world.serverDo(server -> open(server, at));
        context.waitTicks(SETTLE_TICKS);
        world.still(still);
        world.serverDo(server -> player(server).closeContainer());
        context.waitTicks(SETTLE_TICKS);
    }

    /** A barrel, an ender chest and a chest minecart west to east, each facing south: every one opens a chest screen. */
    private static void buildOthers(ServerLevel level, BlockPos middle) {
        level.setBlock(
                middle.west(),
                Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP),
                Block.UPDATE_ALL);
        level.setBlock(
                middle,
                Blocks.ENDER_CHEST.defaultBlockState().setValue(EnderChestBlock.FACING, Direction.SOUTH),
                Block.UPDATE_ALL);
        MinecartChest cart =
                Objects.requireNonNull(EntityTypes.CHEST_MINECART.create(level, EntitySpawnReason.COMMAND));
        Vec3 east = Vec3.atBottomCenterOf(middle.east());
        cart.setPos(east.x, east.y, east.z);
        level.addFreshEntity(cart);
    }

    private static MinecartChest minecart(ServerLevel level, BlockPos at) {
        return level.getEntitiesOfClass(MinecartChest.class, new AABB(at)).stream()
                .findFirst()
                .orElseThrow(() -> new AssertionError("no chest minecart at " + at.toShortString()));
    }

    /** The furnace, chest and barrel in the hotbar, so every screen still shows their item icons. */
    private static void stockHotbar(ServerPlayer player) {
        player.getInventory().setItem(1, new ItemStack(Items.FURNACE));
        player.getInventory().setItem(2, new ItemStack(Items.CHEST, 4));
        player.getInventory().setItem(3, new ItemStack(Items.BARREL));
    }

    private void swing(ClientGameTestContext context) {
        for (int i = 0; i < SWING_FRAMES; i++) {
            context.waitTicks(1);
            frame(context);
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
     * Each block faces south, toward the camera: the furnace, the chest, a furnace with a hopper on it and regolith on
     * either side, and a double chest whose halves run west to east.
     */
    private static void build(ServerLevel level, BlockPos furnace, BlockPos chest, BlockPos stacked, BlockPos twin) {
        // The plain is not quite flat: the scene stands on a pad of the furnace's ground, with open air above it.
        BlockState ground = level.getBlockState(furnace.below());
        for (BlockPos column : BlockPos.betweenClosed(
                furnace.offset(-PAD_WEST, 0, -PAD_DEPTH), furnace.offset(PAD_EAST, 0, PAD_DEPTH))) {
            for (int down = 1; down <= PAD_FOOTING; down++) {
                level.setBlock(column.below(down), ground, Block.UPDATE_ALL);
            }
            for (int up = 0; up < 3; up++) {
                level.setBlock(column.above(up), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (BlockPos at : new BlockPos[] {furnace, chest, stacked, twin}) {
            level.setBlock(at.above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
        }
        BlockState south = Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.SOUTH);
        level.setBlock(furnace, south, Block.UPDATE_ALL);
        level.setBlock(stacked, south, Block.UPDATE_ALL);
        level.setBlock(
                stacked.above(),
                Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN),
                Block.UPDATE_ALL);
        BlockState beside = level.getBlockState(stacked.below());
        level.setBlock(stacked.west(), beside, Block.UPDATE_ALL);
        level.setBlock(stacked.north(), beside, Block.UPDATE_ALL);
        BlockState crate = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
        level.setBlock(chest, crate, Block.UPDATE_ALL);
        // Facing south, the left half (seen from the front) is the west one.
        level.setBlock(twin, crate.setValue(ChestBlock.TYPE, ChestType.RIGHT), Block.UPDATE_ALL);
        level.setBlock(twin.east(), crate.setValue(ChestBlock.TYPE, ChestType.LEFT), Block.UPDATE_ALL);
    }

    /** Coal in the fuel slot and iron ore to smelt, so the furnace lights and its screen shows the flame and arrow. */
    private static void light(ServerLevel level, BlockPos at) {
        if (level.getBlockEntity(at) instanceof FurnaceBlockEntity furnace) {
            furnace.setItem(0, new ItemStack(Items.RAW_IRON, 16));
            furnace.setItem(1, new ItemStack(Items.COAL, 8));
        } else {
            throw new AssertionError("no furnace at " + at.toShortString());
        }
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
