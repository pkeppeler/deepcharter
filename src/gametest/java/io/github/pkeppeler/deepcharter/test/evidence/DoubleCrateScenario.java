package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "double-crate" (#1842): a double chest drawn as one supply crate two blocks long, on the regolith
 * plain. Stills:
 *
 * <ul>
 *   <li>{@code double-front} and {@code double-34}: the double crate shut, square on and from three quarters;
 *   <li>{@code double-open-front} and {@code double-open-34}: held open with its screen put away; the GIF runs through
 *       it opening and closing;
 *   <li>{@code double-outline}: the HUD on, the crosshair on the crate and vanilla's high-contrast outline, so the
 *       outline shows against what is drawn;
 *   <li>{@code double-split}: its east half broken, the west half left a single crate;
 *   <li>{@code vanilla-doubles}: a double trapped chest and a double copper chest, which keep vanilla's look.
 * </ul>
 */
public class DoubleCrateScenario extends EvidenceScenario {
    /** The trapped and copper doubles stand this far east of the crate, one after the other. */
    private static final int APART = 4;

    private static final double FRONT = 3.2;
    private static final double QUARTER_EAST = 2.4;
    private static final double QUARTER_SOUTH = 2.6;
    private static final double EYE = 1.3;
    private static final double AIM = 0.45;
    private static final int SETTLE_TICKS = 10;
    /** The doors take 10 ticks to open; the GIF holds a few frames past each end. */
    private static final int SWING_FRAMES = 16;
    /** The plain is dark under the dusk sky: an unseen lamp of this level hangs over each chest, this high. */
    private static final int LAMP = 12;

    private static final int LAMP_HEIGHT = 3;
    /** The flat pad the scene stands on: this far west and east of the crate, and this far north and south. */
    private static final int PAD_WEST = 3;

    private static final int PAD_EAST = 2 * APART + 3;
    private static final int PAD_DEPTH = 4;
    /** How far down a pad column is filled, so the pad's edge never hangs over a dip. */
    private static final int PAD_FOOTING = 4;

    @Override
    protected String name() {
        return "double-crate";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            BlockPos crate = BlockPos.containing(world.regolithPlain());
            BlockPos trapped = crate.east(APART);
            BlockPos copper = crate.east(2 * APART);
            world.serverDo(server -> build(server.overworld(), crate, trapped, copper));
            // A double chest's middle is half a block east of its west half.
            Vec3 middle = Vec3.atBottomCenterOf(crate).add(0.5, 0, 0);

            front(world, middle);
            world.still("double-front");
            quarter(world, middle);
            world.still("double-34");
            frame(context);
            world.serverDo(server -> open(server, crate));
            context.waitTicks(SETTLE_TICKS);
            // Put the screen away on the client alone: the server keeps the menu open, so the crate stays open.
            context.setScreen(() -> null);
            swing(context);
            world.still("double-open-34");
            front(world, middle);
            world.still("double-open-front");
            world.serverDo(server -> player(server).closeContainer());
            swing(context);

            quarter(world, middle);
            // Vanilla's outline is a thin dark line that the dusk swallows; its high-contrast option draws it light.
            boolean contrastWas = context.computeOnClient(
                    client -> client.options.highContrastBlockOutline().get());
            context.runOnClient(
                    client -> client.options.highContrastBlockOutline().set(true));
            try {
                ClientChecks.withHudShown(context, () -> world.still("double-outline"));
            } finally {
                context.runOnClient(
                        client -> client.options.highContrastBlockOutline().set(contrastWas));
            }

            world.serverDo(server -> server.overworld().destroyBlock(crate.east(), false));
            context.waitTicks(SETTLE_TICKS);
            world.serverDo(server -> {
                ChestType left = server.overworld().getBlockState(crate).getValue(ChestBlock.TYPE);
                if (left != ChestType.SINGLE) {
                    throw new AssertionError("the half left after a break is " + left + ", not a single chest");
                }
            });
            world.still("double-split");

            Vec3 others = Vec3.atBottomCenterOf(trapped).add(APART / 2.0 + 0.5, 0, 0);
            world.view(0, others.add(0, EYE + 1, FRONT + 3), others.add(0, AIM, 0), SETTLE_TICKS);
            world.still("vanilla-doubles");
        });
    }

    private void swing(ClientGameTestContext context) {
        for (int i = 0; i < SWING_FRAMES; i++) {
            context.waitTicks(1);
            frame(context);
        }
    }

    private static void front(TextureTestWorld world, Vec3 foot) {
        world.view(0, foot.add(0, EYE, FRONT), foot.add(0, AIM, 0), SETTLE_TICKS);
    }

    private static void quarter(TextureTestWorld world, Vec3 foot) {
        world.view(0, foot.add(QUARTER_EAST, EYE + 0.3, QUARTER_SOUTH), foot.add(0, AIM, 0), SETTLE_TICKS);
    }

    /** Three doubles facing south, toward the camera, their halves west to east: the crate, a trapped and a copper. */
    private static void build(ServerLevel level, BlockPos crate, BlockPos trapped, BlockPos copper) {
        BlockState ground = level.getBlockState(crate.below());
        for (BlockPos column :
                BlockPos.betweenClosed(crate.offset(-PAD_WEST, 0, -PAD_DEPTH), crate.offset(PAD_EAST, 0, PAD_DEPTH))) {
            for (int down = 1; down <= PAD_FOOTING; down++) {
                level.setBlock(column.below(down), ground, Block.UPDATE_ALL);
            }
            for (int up = 0; up < 3; up++) {
                level.setBlock(column.above(up), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (BlockPos at : new BlockPos[] {crate, trapped, copper}) {
            level.setBlock(at.above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
            level.setBlock(at.east().above(LAMP_HEIGHT), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
        }
        placeDouble(level, Blocks.CHEST, crate);
        placeDouble(level, Blocks.TRAPPED_CHEST, trapped);
        placeDouble(level, Blocks.COPPER_CHEST.weathering().unaffected(), copper);
    }

    /** Facing south, a double's west half is its right one (ChestBlock.getConnectedDirection). */
    private static void placeDouble(ServerLevel level, Block chest, BlockPos west) {
        BlockState south = chest.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
        level.setBlock(west, south.setValue(ChestBlock.TYPE, ChestType.RIGHT), Block.UPDATE_ALL);
        level.setBlock(west.east(), south.setValue(ChestBlock.TYPE, ChestType.LEFT), Block.UPDATE_ALL);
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
