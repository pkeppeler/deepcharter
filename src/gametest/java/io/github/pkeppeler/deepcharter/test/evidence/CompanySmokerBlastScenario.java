package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "company-smoker-blast" (#1835): the vanilla smoker and blast furnace as a player places them on the
 * regolith plain, beside the furnace, in the look the mod gives them (the Company kiln and boiler, ADR 0134). Stills:
 *
 * <ul>
 *   <li>{@code smoker-front}, {@code smoker-34}, {@code blast-front} and {@code blast-34}: each cold, square on and
 *       from three quarters;
 *   <li>{@code smoker-lit-front}, {@code smoker-lit-34}, {@code blast-lit-front} and {@code blast-lit-34}: the same,
 *       burning coal;
 *   <li>{@code smoker-gui} and {@code blast-gui}: each screen while it cooks;
 *   <li>{@code lineup-lit}: the furnace, smoker and blast furnace in a row, burning;
 *   <li>{@code neighbours}: a smoker and a blast furnace side by side, a hopper on each and regolith around them, the
 *       case a shaped model must not open a hole in.
 * </ul>
 *
 * The three furnaces ride in the hotbar, so every screen shows their item icons. The GIF watches the blast furnace
 * light, then holds on the lit lineup.
 */
public class CompanySmokerBlastScenario extends EvidenceScenario {
    /** The blocks of the lineup stand this far apart, west to east: furnace, smoker, blast furnace. */
    private static final int APART = 3;
    /** The neighbours pair stands this far west of the furnace, out of the lineup's view. */
    private static final int PAIR_WEST = 5;

    /**
     * What the smoker cooks: the campaign world leaves out every recipe of an item it does not yield (ADR 0093), raw
     * meat's included, and smokes a fungal stalk into a stalk meal.
     */
    private static final Item STALK =
            BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fungal_stalk"));

    private static final double FRONT = 2.6;
    private static final double QUARTER_EAST = 1.9;
    private static final double QUARTER_SOUTH = 2.2;
    private static final double EYE = 1.1;
    private static final double AIM = 0.45;
    private static final int SETTLE_TICKS = 10;
    private static final int BURN_TICKS = 40;
    /** The GIF holds on the lit lineup this many frames. */
    private static final int LINEUP_FRAMES = 20;

    /** The plain is dark under the dusk sky: an unseen lamp of this level hangs over each block, this high. */
    private static final int LAMP = 12;

    private static final int LAMP_HEIGHT = 3;
    /** The flat pad the scene stands on, this far west, east, north and south of the smoker. */
    private static final int PAD_WEST = APART + PAIR_WEST + 1;

    private static final int PAD_EAST = APART + 3;

    private static final int PAD_NORTH = 3;
    private static final int PAD_SOUTH = 4;
    /** How far down a pad column is filled, so the pad's edge never hangs over a dip. */
    private static final int PAD_FOOTING = 4;

    @Override
    protected String name() {
        return "company-smoker-blast";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            BlockPos smoker = BlockPos.containing(world.regolithPlain());
            BlockPos furnace = smoker.west(APART);
            BlockPos blast = smoker.east(APART);
            BlockPos pair = furnace.west(PAIR_WEST);
            world.serverDo(server -> build(server.overworld(), furnace, smoker, blast, pair));
            world.serverDo(server -> stockHotbar(player(server)));

            front(world, smoker, "smoker-front");
            quarter(world, smoker, "smoker-34");
            front(world, blast, "blast-front");
            quarter(world, blast, "blast-34");
            world.serverDo(server -> {
                light(server.overworld(), furnace, Items.RAW_IRON);
                light(server.overworld(), smoker, STALK);
                light(server.overworld(), blast, Items.RAW_IRON);
            });
            // The GIF watches the blast furnace light.
            tickFrames(context, BURN_TICKS);
            front(world, smoker, "smoker-lit-front");
            quarter(world, smoker, "smoker-lit-34");
            front(world, blast, "blast-lit-front");
            quarter(world, blast, "blast-lit-34");
            screen(world, context, smoker, "smoker-gui");
            screen(world, context, blast, "blast-gui");

            Vec3 row = Vec3.atBottomCenterOf(smoker);
            world.view(0, row.add(0, EYE + 1.2, FRONT + 3.4), row.add(0, AIM, 0), SETTLE_TICKS);
            world.still("lineup-lit");
            tickFrames(context, LINEUP_FRAMES);
            Vec3 middle = Vec3.atBottomCenterOf(pair).add(0.5, 0, 0);
            world.view(
                    0, middle.add(QUARTER_EAST, EYE + 0.6, QUARTER_SOUTH + 0.8), middle.add(0, AIM, 0), SETTLE_TICKS);
            world.still("neighbours");
        });
    }

    private static void screen(TextureTestWorld world, ClientGameTestContext context, BlockPos at, String still) {
        world.serverDo(server -> open(server, at));
        context.waitTicks(SETTLE_TICKS);
        world.still(still);
        world.serverDo(server -> player(server).closeContainer());
        context.waitTicks(SETTLE_TICKS);
    }

    private static void stockHotbar(ServerPlayer player) {
        player.getInventory().setItem(1, new ItemStack(Items.FURNACE));
        player.getInventory().setItem(2, new ItemStack(Items.SMOKER));
        player.getInventory().setItem(3, new ItemStack(Items.BLAST_FURNACE));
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
     * Each block faces south, toward the camera: the lineup of furnace, smoker and blast furnace, and west of it the
     * smoker and blast furnace side by side with a hopper on each and regolith west, east and north of them.
     */
    private static void build(ServerLevel level, BlockPos furnace, BlockPos smoker, BlockPos blast, BlockPos pair) {
        // The plain is not quite flat: the scene stands on a pad of the smoker's ground, with open air above it.
        BlockState ground = level.getBlockState(smoker.below());
        for (BlockPos column : BlockPos.betweenClosed(
                smoker.offset(-PAD_WEST, 0, -PAD_NORTH), smoker.offset(PAD_EAST, 0, PAD_SOUTH))) {
            for (int down = 1; down <= PAD_FOOTING; down++) {
                level.setBlock(column.below(down), ground, Block.UPDATE_ALL);
            }
            for (int up = 0; up < 3; up++) {
                level.setBlock(column.above(up), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (BlockPos at : new BlockPos[] {furnace, smoker, blast, pair, pair.east()}) {
            level.setBlock(at.above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
        }
        level.setBlock(furnace, south(Blocks.FURNACE), Block.UPDATE_ALL);
        level.setBlock(smoker, south(Blocks.SMOKER), Block.UPDATE_ALL);
        level.setBlock(blast, south(Blocks.BLAST_FURNACE), Block.UPDATE_ALL);
        level.setBlock(pair, south(Blocks.SMOKER), Block.UPDATE_ALL);
        level.setBlock(pair.east(), south(Blocks.BLAST_FURNACE), Block.UPDATE_ALL);
        BlockState hopper = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN);
        level.setBlock(pair.above(), hopper, Block.UPDATE_ALL);
        level.setBlock(pair.east().above(), hopper, Block.UPDATE_ALL);
        for (BlockPos at : new BlockPos[] {
            pair.west(), pair.east(2), pair.north(), pair.east().north()
        }) {
            level.setBlock(at, ground, Block.UPDATE_ALL);
        }
    }

    private static BlockState south(Block block) {
        return block.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH);
    }

    /** Coal in the fuel slot and something to cook, so the block lights and its screen shows the flame and arrow. */
    private static void light(ServerLevel level, BlockPos at, Item cook) {
        if (level.getBlockEntity(at) instanceof AbstractFurnaceBlockEntity furnace) {
            furnace.setItem(0, new ItemStack(cook, 16));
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
