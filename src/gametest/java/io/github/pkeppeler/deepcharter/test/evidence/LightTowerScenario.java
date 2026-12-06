package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerBlockEntity;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerRegistry;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerTuning;
import io.github.pkeppeler.deepcharter.outpost.tower.TowerLattice;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "light-tower" (#1614): a light tower in a dark chamber of layer 2, the same view before it is fed
 * and after its light has spread, a wide view of the lit circle, and a Retained walking in from the dark that turns at
 * the light's edge.
 *
 * <p>Stills: {@code dark-before}, {@code lit-after}, {@code lit-wide}, {@code tower-near}, {@code figure-at-edge}.
 * Clip:
 * {@code light-tower-edge}, the figure walking up to the edge and turning.
 */
public class LightTowerScenario extends EvidenceScenario {
    private static final LightTowerTuning TUNING = LightTowerTuning.DEFAULT;
    private static final int LENGTH = 90;
    private static final int HALF_WIDTH = 30;
    private static final int HEIGHT = 10;
    /** Where the tower stands, along the chamber. */
    private static final int TOWER_X = 30;
    /** Where the camera stands for the before and after stills, along the chamber, and its eye height. */
    private static final double CAMERA_X = 12.5;

    private static final double EYE_HEIGHT = 3; // fixed-pos: a height over the chamber floor, not a world Y
    /** Where the figure starts, in the dark east of the light. */
    private static final double FIGURE_START_X = TOWER_X + TUNING.radius() + 14;

    private static final int EDGE_FRAMES = 90;
    /** Blocks from the light's edge at which the figure counts as at it. */
    private static final double NEAR_EDGE = 5;

    private static final int TICKS_PER_FRAME = 4;
    /** Ticks for the light to spread: one pass over the lattice, and a margin. */
    private static final int SPREAD_TICKS = TowerLattice.of(TUNING).size() / TUNING.surveyPointsPerTick() + 40;

    private int figureId;

    @Override
    protected String name() {
        return "light-tower";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        ClientChecks.withHudHidden(context, () -> runHidden(context));
    }

    private void runHidden(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            RetainedChamber chamber = new RetainedChamber(context, singleplayer);
            CameraType cameraType = context.computeOnClient(client -> client.options.getCameraType());
            EvidencePins.lightFlickerOff = true;
            try {
                chamber.enterLayer(
                        LENGTH,
                        HALF_WIDTH,
                        HEIGHT,
                        RetainedChamber.FLOOR.getX() + CAMERA_X,
                        RetainedChamber.FLOOR.getY() + 1,
                        RetainedChamber.FLOOR.getZ() + 0.5,
                        270f,
                        0f);
                context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
                chamber.serverDo(server -> {
                    ServerPlayer camera = server.getPlayerList().getPlayers().getFirst();
                    camera.setGameMode(GameType.CREATIVE);
                    camera.getAbilities().mayfly = true;
                    camera.getAbilities().flying = true;
                    camera.onUpdateAbilities();
                    camera.setNoGravity(true);
                    camera.setPermanentlyInvulnerable(true);
                    ServerLevel level = RetainedChamber.layer(server);
                    BlockPos footing = towerFooting();
                    BlockState lower = LightTowerRegistry.LIGHT_TOWER.defaultBlockState();
                    level.setBlock(footing, lower, Block.UPDATE_ALL);
                    level.setBlock(
                            footing.above(),
                            lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER),
                            Block.UPDATE_ALL);
                });
                Vec3 eye = RetainedChamber.at(CAMERA_X, EYE_HEIGHT, 0.5);
                Vec3 tower = RetainedChamber.at(TOWER_X + 0.5, 1.5, 0.5);
                chamber.look(eye, tower);
                chamber.settle();
                screenshot(context, "dark-before");

                feed(chamber);
                context.waitTicks(SPREAD_TICKS); // tick-wait: the tower's light spreads a few lattice points a tick
                chamber.settle();
                screenshot(context, "lit-after");

                chamber.look(
                        RetainedChamber.at(TOWER_X - 20, HEIGHT - 2, HALF_WIDTH - 12),
                        RetainedChamber.at(TOWER_X + 0.5, 0, 0.5));
                chamber.settle();
                screenshot(context, "lit-wide");

                chamber.look(RetainedChamber.at(TOWER_X - 3.5, 2.2, 3.5), RetainedChamber.at(TOWER_X + 0.5, 1.6, 0.5));
                chamber.settle();
                screenshot(context, "tower-near");

                edge(context, chamber);
            } finally {
                EvidencePins.reset();
                context.runOnClient(client -> client.options.setCameraType(cameraType));
            }
        }
    }

    private static BlockPos towerFooting() {
        return BlockPos.containing(RetainedChamber.at(TOWER_X, 1, 0));
    }

    /** The camera's player feeds the tower two coals by the use path a click takes. */
    private static void feed(RetainedChamber chamber) {
        chamber.serverDo(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = RetainedChamber.layer(server);
            BlockPos footing = towerFooting();
            ItemStack coal = new ItemStack(Items.COAL, 2);
            player.setItemInHand(InteractionHand.MAIN_HAND, coal);
            for (int i = 0; i < 2; i++) {
                BlockHitResult hit = new BlockHitResult(
                        Vec3.atCenterOf(footing).relative(Direction.WEST, 0.5), Direction.WEST, footing, false);
                player.gameMode.useItemOn(player, level, coal, InteractionHand.MAIN_HAND, hit);
            }
            if (!(level.getBlockEntity(footing) instanceof LightTowerBlockEntity fed) || !fed.burning()) {
                throw new AssertionError("the tower did not light when fed");
            }
        });
    }

    /**
     * A Retained with its helmet lamp walks west from the dark toward the tower and turns at the edge of its light. The
     * camera stands inside the light near its east edge, looking east along the chamber.
     */
    private void edge(ClientGameTestContext context, RetainedChamber chamber) {
        Vec3 start = RetainedChamber.at(FIGURE_START_X, 1, 0.5);
        chamber.awaitEntityTicking(start);
        chamber.serverDo(server -> {
            ServerLevel level = RetainedChamber.layer(server);
            LamplessFigure figure = TestEntities.mob(CreatureRegistry.LAMPLESS_FIGURE, level);
            figure.setPos(start);
            figure.setLamp(true);
            figure.setHeading(Direction.WEST);
            level.addFreshEntity(figure);
            figureId = figure.getId();
        });
        ClientWait.until(
                context,
                "the figure on the client",
                client -> client.level != null && client.level.getEntity(figureId) instanceof LamplessFigure);
        double edge = TOWER_X + 0.5 + TUNING.radius();
        double edgeX = RetainedChamber.at(edge, 0, 0).x;
        chamber.look(RetainedChamber.at(edge - 12, 2.5, -8), RetainedChamber.at(edge + 3, 1, 0.5));
        chamber.settle();
        double nearest = Double.MAX_VALUE;
        boolean stillTaken = false;
        int first = 1;
        for (int i = 0; i < EDGE_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the clip is cut at fixed frames
            frame(context);
            double x = chamber.serverGet(server -> TestEntities.require(RetainedChamber.layer(server), figureId)
                    .getX());
            double fromEdge = x - edgeX;
            // A walker turns where the point it walks toward, a few blocks ahead, is in the light.
            if (!stillTaken && fromEdge < NEAR_EDGE) {
                screenshot(context, "figure-at-edge");
                stillTaken = true;
            }
            nearest = Math.min(nearest, fromEdge);
        }
        System.out.println("[light-tower-segment] light-tower-edge " + first + "-" + EDGE_FRAMES);
        System.out.printf("[light-tower] the figure came to %.1f blocks of the light's edge%n", nearest);
        if (!stillTaken) {
            throw new AssertionError("the figure never reached the light's edge: it came to " + nearest + " blocks");
        }
        if (nearest < -1.5) {
            throw new AssertionError("the figure walked " + -nearest + " blocks into the tower's light");
        }
    }
}
