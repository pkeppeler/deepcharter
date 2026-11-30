package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Loose regolith of every colour falls like sand (#836, #1588); the packed layer and the rock under it hold, so shafts
 * and the colony pad stay put.
 */
public class RegolithFallTest {
    /** Ticks a falling block needs to drop a few blocks and land. */
    private static final int SETTLE_TICKS = 20;

    /** A loose regolith colour's name: {@code regolith}, or a colour of one or more words and {@code _regolith}. */
    private static final Pattern REGOLITH_COLOUR = Pattern.compile("([a-z0-9_]+_)?regolith");

    /**
     * The blocks named for regolith that hold and never fall: the layers under the loose topsoil (the user, #1588).
     * Shaft walls and shoring a cut rely on them standing; {@code packedRegolithAndRockDoNotFall} pins it.
     */
    private static final Set<String> HOLDING = Set.of("regolith_packed", "regolith_rock");

    private static final BlockPos HIGH = new BlockPos(1, 4, 1);

    /** The foot of a column on the structure's BASE row. */
    private static final BlockPos BASE = new BlockPos(1, 0, 1);

    /** Loose regolith with air under it falls, and lands as regolith on the BASE. */
    @GameTest
    public void looseRegolithFallsWhenNothingHoldsIt(GameTestHelper helper) {
        helper.setBlock(HIGH, SurfaceBlocks.REGOLITH);
        helper.succeedWhen(() -> {
            helper.assertBlockPresent(Blocks.AIR, HIGH);
            for (int y = HIGH.getY() - 1; y >= 0; y--) {
                if (helper.getBlockState(HIGH.atY(y)).is(SurfaceBlocks.REGOLITH)) {
                    return;
                }
            }
            throw failure(helper, "the regolith vanished instead of landing under %s", HIGH.toShortString());
        });
    }

    /** A slump over a pod does not land in it: the block spills as an item, and the pod is never inside a block. */
    @GameTest(maxTicks = 2 * SETTLE_TICKS)
    public void regolithDoesNotLandInsideAPod(GameTestHelper helper) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, helper.getLevel());
        pod.setPos(helper.absoluteVec(new Vec3(1.5, 0, 1.5)));
        helper.getLevel().addFreshEntity(pod);
        helper.setBlock(HIGH.above(3), SurfaceBlocks.REGOLITH);
        helper.runAfterDelay(SETTLE_TICKS + 5, () -> {
            AABB around = pod.getBoundingBox().inflate(1);
            for (BlockPos cell : BlockPos.betweenClosed(
                    BlockPos.containing(around.minX, around.minY, around.minZ),
                    BlockPos.containing(around.maxX, around.maxY, around.maxZ))) {
                if (helper.getLevel().getBlockState(cell).is(SurfaceBlocks.REGOLITH)) {
                    throw failure(helper, "regolith landed at %s, in or by the pod", cell.toShortString());
                }
            }
            if (helper.getLevel()
                    .getEntitiesOfClass(ItemEntity.class, around.inflate(2))
                    .isEmpty()) {
                throw failure(helper, "the refused regolith did not spill as an item");
            }
            helper.succeed();
        });
    }

    /** A cut under the skin brings it down: the packed layer is broken as the drill breaks it, and the skin lands in the cut. */
    @GameTest(maxTicks = 3 * SETTLE_TICKS)
    public void cuttingThePackedLayerUnderTheSkinSlumpsIt(GameTestHelper helper) {
        BlockPos cut = BASE.above(2);
        BlockPos skin = BASE.above(3);
        helper.setBlock(BASE, Blocks.STONE);
        helper.setBlock(BASE.above(), SurfaceBlocks.REGOLITH_PACKED);
        helper.setBlock(cut, SurfaceBlocks.REGOLITH_PACKED);
        helper.setBlock(skin, SurfaceBlocks.REGOLITH);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertBlockPresent(SurfaceBlocks.REGOLITH, skin);
            helper.getLevel().destroyBlock(helper.absolutePos(cut), false);
            helper.runAfterDelay(SETTLE_TICKS, () -> {
                helper.assertBlockPresent(Blocks.AIR, skin);
                helper.assertBlockPresent(SurfaceBlocks.REGOLITH, cut);
                helper.assertBlockPresent(SurfaceBlocks.REGOLITH_PACKED, BASE.above());
                helper.succeed();
            });
        });
    }

    /**
     * A pad of regolith on the layers the surface lays under it, with a shaft cut through its middle, stands: the skin round the shaft
     * keeps its support, so nothing falls into the shaft.
     */
    @GameTest(maxTicks = 3 * SETTLE_TICKS)
    public void aPadAndTheWallsOfAShaftThroughItHold(GameTestHelper helper) {
        int half = 2;
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                BlockPos column = BASE.offset(dx, 0, dz);
                helper.setBlock(column, SurfaceBlocks.REGOLITH_ROCK);
                helper.setBlock(column.above(1), SurfaceBlocks.REGOLITH_PACKED);
                helper.setBlock(column.above(2), SurfaceBlocks.REGOLITH_PACKED);
                helper.setBlock(column.above(3), SurfaceBlocks.REGOLITH);
            }
        }
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            for (int y = 3; y >= 1; y--) {
                helper.getLevel().destroyBlock(helper.absolutePos(BASE.above(y)), false);
            }
            helper.runAfterDelay(SETTLE_TICKS, () -> {
                for (int dx = -half; dx <= half; dx++) {
                    for (int dz = -half; dz <= half; dz++) {
                        boolean shaft = dx == 0 && dz == 0;
                        helper.assertBlockPresent(shaft ? Blocks.AIR : SurfaceBlocks.REGOLITH, BASE.offset(dx, 3, dz));
                    }
                }
                helper.assertBlockPresent(Blocks.AIR, BASE.above(1));
                helper.succeed();
            });
        });
    }

    /** Regolith resting on a block holds, as sand does. */
    @GameTest
    public void looseRegolithOnSupportStays(GameTestHelper helper) {
        helper.setBlock(HIGH.below(), SurfaceBlocks.REGOLITH_PACKED);
        helper.setBlock(HIGH, SurfaceBlocks.REGOLITH);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertBlockPresent(SurfaceBlocks.REGOLITH, HIGH);
            helper.succeed();
        });
    }

    /** Packed regolith and rock over air hang where they are. */
    @GameTest
    public void packedRegolithAndRockDoNotFall(GameTestHelper helper) {
        BlockPos rock = HIGH.east(2);
        helper.setBlock(HIGH, SurfaceBlocks.REGOLITH_PACKED);
        helper.setBlock(rock, SurfaceBlocks.REGOLITH_ROCK);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertBlockPresent(SurfaceBlocks.REGOLITH_PACKED, HIGH);
            helper.assertBlockPresent(SurfaceBlocks.REGOLITH_ROCK, rock);
            helper.succeed();
        });
    }

    /**
     * Every colour of loose regolith falls (#1588): each drops from {@code HIGH} and lands, one column apart. A colour
     * registered as a plain block, so that it hangs, fails here.
     */
    @GameTest
    public void everyRegolithColourFalls(GameTestHelper helper) {
        List<Block> colours = looseRegolith(helper);
        BlockPos last = helper.absolutePos(column(colours.size() - 1));
        if (!helper.getBounds().contains(Vec3.atCenterOf(last))) {
            throw failure(
                    helper, "%d colours do not fit the test structure, the last drops at %s", colours.size(), last);
        }
        for (int i = 0; i < colours.size(); i++) {
            helper.setBlock(column(i), colours.get(i));
        }
        helper.succeedWhen(() -> {
            for (int i = 0; i < colours.size(); i++) {
                Block colour = colours.get(i);
                BlockPos from = column(i);
                if (helper.getBlockState(from).is(colour)) {
                    throw failure(helper, "%s hangs at %s with air under it", name(colour), from.toShortString());
                }
                boolean landed = false;
                for (int y = from.getY() - 1; y >= 0 && !landed; y--) {
                    landed = helper.getBlockState(from.atY(y)).is(colour);
                }
                if (!landed) {
                    throw failure(
                            helper, "%s vanished instead of landing under %s", name(colour), from.toShortString());
                }
            }
        });
    }

    /**
     * Every block of ours named for regolith is loose regolith, the plains' own block, unless it is one of the
     * {@link #HOLDING} layers. A new regolith block, whatever its name or however it is registered, so forces a
     * choice: it falls with the plains' counterplay (a pod refuses it, a placed packed layer under it holds it), or it
     * is added to the layers that hold, with why.
     */
    @GameTest
    public void everyRegolithBlockFallsOrIsANamedHoldingLayer(GameTestHelper helper) {
        for (Block colour : looseRegolith(helper)) {
            if (colour.getClass() != SurfaceBlocks.REGOLITH.getClass()) {
                throw failure(
                        helper,
                        "%s is a %s, not the plains' %s: register it as loose regolith or add it to HOLDING",
                        name(colour),
                        colour.getClass().getSimpleName(),
                        SurfaceBlocks.REGOLITH.getClass().getSimpleName());
            }
        }
        helper.succeed();
    }

    /**
     * Every registered block of ours whose name holds {@code regolith}, bar the {@link #HOLDING} layers. Every block
     * named {@code regolith} or {@code <colour>_regolith} must be among them, the plains' and the mesa's at least, and
     * every holding layer must still be registered, so neither list goes stale.
     */
    private static List<Block> looseRegolith(GameTestHelper helper) {
        List<Identifier> named = BuiltInRegistries.BLOCK.keySet().stream()
                .filter(id -> id.getNamespace().equals(DeepCharter.MOD_ID)
                        && id.getPath().contains("regolith"))
                .sorted()
                .toList();
        for (String layer : HOLDING) {
            if (named.stream().noneMatch(id -> id.getPath().equals(layer))) {
                throw failure(helper, "HOLDING names %s, which is no longer registered", layer);
            }
            if (REGOLITH_COLOUR.matcher(layer).matches()) {
                throw failure(helper, "HOLDING names %s, a colour of loose regolith, which must fall", layer);
            }
        }
        List<Block> loose = named.stream()
                .filter(id -> !HOLDING.contains(id.getPath()))
                .map(BuiltInRegistries.BLOCK::getValue)
                .toList();
        for (Block known : List.of(SurfaceBlocks.REGOLITH, SurfaceBlocks.OCHRE_REGOLITH)) {
            if (!loose.contains(known)) {
                throw failure(helper, "the registry walk missed %s, so it checks nothing", name(known));
            }
        }
        return loose;
    }

    /** The cell a colour drops from: {@code HIGH}, two blocks further along z for each colour. */
    private static BlockPos column(int index) {
        return HIGH.south(2 * index);
    }

    private static String name(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }
}
