package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * A pod in a block of plain rock of its own in layer 4, cut as a case needs, for the tests of #2792. The cases of its
 * three classes ({@code DrownedShaftTest}, {@code DrownedShaftCurrentTest}, {@code DrownedShaftLinesTest}) stand in
 * one row, each on a place of its own: {@link TestSiteTable} says which places are whose.
 */
public final class DrownedShaft {
    public static final int LAYER = 4;
    public static final int X = 49_000;
    public static final int Z = 56_000;
    public static final int APART = 64;
    /** Blocks of rock each way round a case's middle. */
    public static final int ROCK = 12;

    public static final int FLOOR = TestLayers.worldY(LAYER, 100);
    /** Rows of shaft or rock over the floor. */
    public static final int TALL = 24;

    public static final int BRICKS = 48;
    public static final int LINING_TICKS = 700;
    public static final int STILL = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private DrownedShaft() {}

    /** One case: its pod at the middle of its rock, on the floor, with its pilot aboard. */
    public static final class Case {
        public final ServerLevel level;
        public final int x;
        public final MockPlayer pilot;
        public final PodEntity pod;
        public int ticks;

        private Case(ServerLevel level, int x, MockPlayer pilot, PodEntity pod) {
            this.level = level;
            this.x = x;
            this.pilot = pilot;
            this.pod = pod;
        }

        /** A cell {@code dx}, {@code dy}, {@code dz} from the middle of the floor; a Mole stands on -1 and 0. */
        public BlockPos at(int dx, int dy, int dz) {
            return new BlockPos(x + dx, FLOOR + dy, Z + dz);
        }

        /** The pod's bore runs from {@code low} to {@code high}, both ways across. */
        public int low() {
            return -(pod.chassis().boreWidth() / 2);
        }

        public int high() {
            return low() + pod.chassis().boreWidth() - 1;
        }

        public void cut(int x1, int x2, int y1, int y2, int z1, int z2) {
            BlockPos.betweenClosed(at(x1, y1, z1), at(x2, y2, z2))
                    .forEach(cell -> level.setBlock(cell, Blocks.AIR.defaultBlockState(), STILL));
        }

        public boolean isBrick(BlockPos cell) {
            return level.getBlockState(cell).is(SlagBrick.BLOCK);
        }

        public int bricksIn(BlockPos from, BlockPos to) {
            int bricks = 0;
            for (BlockPos cell : BlockPos.betweenClosed(from, to)) {
                bricks += isBrick(cell) ? 1 : 0;
            }
            return bricks;
        }

        public boolean lavaIn(BlockPos from, BlockPos to) {
            return BlockPos.betweenClosedStream(from, to)
                    .anyMatch(cell -> level.getFluidState(cell).is(FluidTags.LAVA));
        }

        /** The bricks in the box of {@link DrownedShaft#tunnel}. */
        public int tunnelBricks() {
            return bricksIn(at(-8, 0, -1), at(8, 2, 0));
        }

        public boolean lavaInTunnel() {
            return lavaIn(at(-8, 0, -1), at(8, 2, 0));
        }

        /** Presses the lining key until it finds nothing more, as often as {@code presses}; true once it is through. */
        public boolean lined(int[] presses) {
            if (PodLining.working(pod)) {
                return false;
            }
            if (presses[0] == 0) {
                return true;
            }
            presses[0]--;
            PodLining.toggle(pilot.player());
            return false;
        }
    }

    public interface Stage {
        void set(Case scene);
    }

    /** Called each tick; true when the case is done. */
    public interface Step {
        boolean tick(Case scene);
    }

    public static void run(GameTestHelper helper, int place, EntityType<PodEntity> type, Stage stage, Step step) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        int x = X + place * APART;
        MockPlayer pilot = MockPlayers.join(helper, "drowned-shaft-" + place);
        List<BlockPos> ground = new ArrayList<>();
        for (int dx = -16; dx <= 16; dx += 16) {
            for (int dz = -16; dz <= 16; dz += 16) {
                ground.add(new BlockPos(x + dx, FLOOR, Z + dz));
            }
        }
        Case[] scene = {null};
        FarChunks.awaitAllEntityTicking(helper, level, ground, () -> {
            RoomCarver.carve(
                    level, x - ROCK, x + ROCK, FLOOR - 6, FLOOR + TALL, Z - ROCK, Z + ROCK, LayerBlocks.SILTSTONE);
            PodEntity pod = TestEntities.create(type, level);
            double middle = pod.chassis().boreWidth() % 2 == 0 ? 0 : 0.5;
            pod.setPos(x + middle, FLOOR, Z + middle);
            scene[0] = new Case(level, x, pilot, pod);
            int low = scene[0].low();
            int high = scene[0].high();
            scene[0].cut(low, high, 0, pod.chassis().boreHeight() - 1, low, high);
            level.addFreshEntity(pod);
            PodLining.modify(pod, state -> LiningStocks.state(0, BRICKS, 0, false, false));
            // arrived-ok: a server GameTest's mock, sent into chunks the test holds
            pilot.teleportTo(level, pod.position(), 0f, 0f);
            pilot.player().setGameMode(GameType.SURVIVAL);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            stage.set(scene[0]);
        });
        TestTicks.each(helper, () -> {
            Case now = scene[0];
            if (now == null) {
                return;
            }
            now.ticks++;
            now.pilot.player().setAirSupply(now.pilot.player().getMaxAirSupply());
            if (step.tick(now)) {
                now.pod.discard();
                pilot.leave();
                helper.succeed();
            }
        });
    }

    /** A tunnel through the pod, east to west, as wide and tall as its bore. */
    public static void tunnel(Case scene) {
        scene.cut(-8, 8, 0, 2, -1, 0);
    }

    /** The tunnel a row up, so that the pod stands in a pit under it. */
    public static void tunnelOverAPit(Case scene) {
        scene.cut(-8, 8, 1, 3, -1, 0);
    }

    /** Still lava over the whole of the pod's roof row and two rows on: as wide as its bore, a way up. */
    public static void lavaOverThePod(Case scene) {
        BlockPos.betweenClosed(scene.at(-1, 3, -1), scene.at(0, 5, 0))
                .forEach(cell -> scene.level.setBlock(cell, Blocks.LAVA.defaultBlockState(), STILL));
    }
}
