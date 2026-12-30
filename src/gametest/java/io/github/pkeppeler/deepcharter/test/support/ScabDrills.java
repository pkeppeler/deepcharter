package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.creature.scab.FreshBores;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

/**
 * The stage of the Scab tests (#931): a real drill in a hall of layer 6 cut to a plan, with a pool of lava across the
 * floor from the shaft. Each test has a column of the hall's row, and each class columns of its own.
 */
public final class ScabDrills {
    public static final int X = 36194;
    public static final int Z = 36270;
    public static final int STEP = 96;
    /** The hall's floor: a pod stands on it. */
    public static final int FLOOR = CampaignBands.LAYER_6.maxY() - 100;

    public static final int DEEP = 48;
    /** Rows of an old shaft. */
    public static final int OLD = 12;
    /** Where the lava starts, in blocks from the shaft's low corner. */
    public static final int POOL = 18;

    public static final ScabTuning.Draw DRAW = ScabTuning.DEFAULT.draw();
    public static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 3000;

    private ScabDrills() {}

    public interface Watch {
        /** True once the test is done. */
        boolean tick(Stage stage, int ticks);
    }

    public record Stage(ServerLevel level, BlockPos shaft, PodEntity pod, MockPlayer pilot) {
        /** What the draw hangs on, for a failure's message. */
        public String state() {
            return "pod %.1f blocks down, drilling %s, %s rows bored, mode %s, spawn_mobs %s, difficulty %s, lava ticks %s"
                    .formatted(
                            shaft.getY() - pod.getY(),
                            pod.drilling(),
                            FreshBores.of(level, pod.getUUID()).size(),
                            pilot.player().gameMode(),
                            level.getGameRules().get(GameRules.SPAWN_MOBS),
                            level.getDifficulty(),
                            level.isPositionEntityTicking(shaft.offset(POOL - 1, 0, 0)));
        }

        public List<Scab> scabs() {
            return level.getEntities(
                    Scab.TYPE,
                    AABB.encapsulatingFullBlocks(shaft.offset(-1, -DEEP, -2), shaft.offset(23, 5, 5)),
                    scab -> true);
        }

        public int crust() {
            int cells = 0;
            for (BlockPos cell : BlockPos.betweenClosed(shaft.offset(0, -DEEP, 0), shaft.offset(3, 0, 3))) {
                cells += level.getBlockState(cell).is(ScabCrust.BLOCK) ? 1 : 0;
            }
            return cells;
        }
    }

    /** Runs {@code watch} each tick on a Hauler with the best drill at the lip of what it will bore. */
    public static void drill(GameTestHelper helper, int column, boolean lava, Watch watch) {
        drill(helper, column, FLOOR, lava, watch);
    }

    public static void drill(GameTestHelper helper, int column, int floor, boolean lava, Watch watch) {
        drill(helper, PodRegistry.HAULER, column, floor, lava, watch);
    }

    /** As {@link #drill(GameTestHelper, int, boolean, Watch)}, on a pod of {@code type}. */
    public static void drill(
            GameTestHelper helper, EntityType<PodEntity> type, int column, int floor, boolean lava, Watch watch) {
        ServerLevel level = TestLayers.level(helper, 6);
        MinecraftServer server = level.getServer();
        BlockPos shaft = new BlockPos(X + STEP * column, floor, Z);
        MockPlayer pilot = MockPlayers.join(helper, "scab-pilot-" + column);
        Stage[] stage = {null};
        int[] ticks = {0};
        // The hall lies across four chunks, and a pair comes only out of one that ticks.
        List<BlockPos> corners = List.of(
                shaft.offset(-2, 0, -3), shaft.offset(-2, 0, 6), shaft.offset(24, 0, -3), shaft.offset(24, 0, 6));
        FarChunks.awaitAllEntityTicking(helper, level, corners, () -> {
            RoomCarver.carve(
                    level, shaft.offset(-2, -DEEP, -3), shaft.offset(24, 7, 6), LayerBlocks.SCORIA.defaultBlockState());
            RoomCarver.carve(level, shaft.offset(-1, 0, -2), shaft.offset(23, 5, 5), Blocks.AIR.defaultBlockState());
            if (lava) {
                RoomCarver.carve(
                        level,
                        shaft.offset(POOL, -1, 0),
                        shaft.offset(POOL + 3, -1, 3),
                        Blocks.LAVA.defaultBlockState());
            }
            PodEntity pod = TestEntities.create(type, level);
            pod.setPos(shaft.getX() + 2, shaft.getY(), shaft.getZ() + 2);
            level.addFreshEntity(pod);
            ScannerPods.fit(
                    server,
                    pilot.player(),
                    pod,
                    ComponentTrack.DRILL,
                    pod.chassis().cap(ComponentTrack.DRILL));
            pod.setFuel(100f);
            // arrived-ok: a server test, on ground that it holds and has waited for
            pilot.teleportTo(level, pod.position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            // A creative pilot draws nothing.
            pilot.player().setGameMode(GameType.SURVIVAL);
            pilot.setInput(Inputs.SPRINT);
            stage[0] = new Stage(level, shaft, pod, pilot);
        });
        TestTicks.each(helper, () -> {
            if (stage[0] == null) {
                return;
            }
            // What the hot rock takes off a hull is another test's.
            stage[0].pod().setHull(stage[0].pod().maxHull());
            if (watch.tick(stage[0], ticks[0]++)) {
                stage[0].scabs().forEach(Scab::discard);
                pilot.leave();
                stage[0].pod().discard();
                helper.succeed();
            }
        });
    }

    public static void expectTold(GameTestHelper helper, Stage stage, String key) {
        stage.pilot().readSent();
        expect(helper, said(stage.pilot().actionBarMessages(), key) > 0, "the crew was not told %s", key);
    }

    public static long said(List<Component> messages, String key) {
        return messages.stream()
                .filter(message -> message.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(key))
                .count();
    }

    /** Takes a pod, its pilot and its pair away in one tick. */
    public static void gone(Stage stage) {
        stage.scabs().forEach(Scab::discard);
        stage.pilot().leave();
        stage.pod().discard();
    }

    /** Opens the shaft {@link #OLD} rows deep, as a dive before this one left it, with the pod at its foot. */
    public static void oldShaft(Stage stage) {
        RoomCarver.carve(
                stage.level(),
                stage.shaft().offset(0, -OLD, 0),
                stage.shaft().offset(3, -1, 3),
                Blocks.AIR.defaultBlockState());
        stage.pod().setPos(stage.pod().position().subtract(0, OLD, 0));
    }
}
