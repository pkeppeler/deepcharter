package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayShape;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;

/** Server GameTests for the shapes of the explored mine in 3D (#2292): plain Java, so no client is needed. */
public class XrayShapeTest {
    private static final int SIDE = 16 * 16;

    private static XrayShape shape() {
        return new XrayShape();
    }

    /** A bore 3 blocks wide along x through a cube of {@code round}. */
    private static XrayShape bore(short round) {
        return shape().fill(round).set(0, 5, 5, 15, 7, 7, XrayShape.TUNNEL);
    }

    @GameTest
    public void aTunnelIsClosedAllRoundWhateverIsKnownBesideIt(GameTestHelper helper) {
        for (short round : new short[] {XrayShape.ROCK, XrayShape.CAVE, 0}) {
            XrayShape bore = bore(round);
            for (Direction direction : Direction.values()) {
                int expected = direction.getAxis() == Direction.Axis.X ? 9 : 48;
                expect(
                        helper,
                        bore.wall(direction) == expected,
                        "in ground %s a tunnel shows %s blocks %s, not %s",
                        round,
                        bore.wall(direction),
                        direction,
                        expected);
            }
        }
        expect(
                helper,
                bore((short) 0).faces() == 6,
                "a straight tunnel is 6 faces, not %s",
                bore((short) 0).faces());
        helper.succeed();
    }

    @GameTest
    public void aTunnelGoesOnIntoTheNextCubeWithNoWallBetween(GameTestHelper helper) {
        XrayShape bore = bore(XrayShape.ROCK).beside(Direction.EAST, bore(XrayShape.ROCK));
        expect(
                helper,
                bore.wall(Direction.EAST) == 0,
                "%s blocks of wall lie across the tunnel",
                bore.wall(Direction.EAST));
        expect(helper, bore.farWall(Direction.EAST) == 0, "from afar a wall lies across the tunnel");
        expect(helper, bore.wall(Direction.WEST) == 9, "the end that goes nowhere is open");
        helper.succeed();
    }

    @GameTest
    public void aCaveShowsWallsOnlyWhereRockWasSeen(GameTestHelper helper) {
        // The cave's floor was seen, and nothing past its other sides.
        XrayShape cave = shape().set(4, 4, 4, 9, 9, 9, XrayShape.CAVE).set(4, 3, 4, 9, 3, 9, XrayShape.ROCK);
        for (Direction direction : Direction.values()) {
            int expected = direction == Direction.DOWN ? 36 : 0;
            expect(
                    helper,
                    cave.wall(direction) == expected,
                    "a cave shows %s blocks of wall %s, not %s",
                    cave.wall(direction),
                    direction,
                    expected);
        }
        helper.succeed();
    }

    @GameTest
    public void theKnownGroundHasAnEdgeOnlyWhereItEnds(GameTestHelper helper) {
        XrayShape known = shape().fill(XrayShape.ROCK).beside(Direction.UP, shape().fill(XrayShape.CAVE));
        expect(helper, known.edge(Direction.UP) == 0, "an edge lies between two known cubes");
        expect(
                helper,
                known.edge(Direction.DOWN) == SIDE,
                "the edge is %s blocks, not a side",
                known.edge(Direction.DOWN));
        expect(helper, known.faces() == 0, "rock alone has %s faces of its own", known.faces());
        expect(helper, shape().edge(Direction.UP) == 0, "a cube never seen has an edge");
        helper.succeed();
    }

    @GameTest
    public void aVeinIsOneMarkForEachOreInTheMiddleOfIt(GameTestHelper helper) {
        XrayShape vein = shape().fill(XrayShape.ROCK)
                .set(8, 8, 8, 10, 8, 8, XrayShape.ORE)
                .set(9, 9, 8, 9, 9, 8, XrayShape.OTHER_ORE);
        List<BlockPos> expected = List.of(new BlockPos(9, 8, 8), new BlockPos(9, 9, 8));
        expect(helper, vein.marks().equals(expected), "the marks lie at %s, not %s", vein.marks(), expected);
        helper.succeed();
    }

    /** Near is within two cells of 4 blocks, over the border of a cube too. */
    @GameTest
    public void oreIsNearSpaceWithinTwoCellsOfIt(GameTestHelper helper) {
        XrayShape rock = shape().fill(XrayShape.ROCK);
        XrayShape space = shape().fill(XrayShape.ROCK).set(0, 5, 5, 0, 5, 5, XrayShape.CAVE);
        expect(helper, space.isNearSpace(11, 5, 5, rock), "ore 11 blocks from space is not near it");
        expect(helper, !space.isNearSpace(12, 5, 5, rock), "ore 12 blocks from space is near it");
        expect(helper, rock.isNearSpace(8, 5, 5, space), "ore 8 blocks from space in the next cube is not near it");
        expect(helper, !rock.isNearSpace(7, 5, 5, space), "ore 9 blocks from space in the next cube is near it");
        expect(helper, !rock.isNearSpace(8, 5, 5, rock), "ore in rock alone is near space");
        helper.succeed();
    }

    @GameTest
    public void lavaShowsItsSurfaceUnderTheOpenSpaceOverIt(GameTestHelper helper) {
        XrayShape lake = shape().fill(XrayShape.CAVE).set(0, 0, 0, 15, 3, 15, XrayShape.LAVA);
        expect(helper, lake.wall(Direction.UP) == SIDE, "the lake's surface is %s blocks", lake.wall(Direction.UP));
        expect(helper, lake.wall(Direction.DOWN) == 0, "the cave shows a floor of its own on the lake");
        helper.succeed();
    }
}
