package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.LamplessFigure;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerBlockEntity;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerRegistry;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerTuning;
import io.github.pkeppeler.deepcharter.outpost.tower.TowerLattice;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "light-tower" (#1614): a light tower in a dark chamber of layer 2, from placed and dry to lit, what
 * it says, what it does to a Retained, and how it runs dry.
 *
 * <p>Stills, in order: {@code dark-before} (the chamber with the tower dry, no night vision); {@code dry-readout} (the
 * dry tower seen with night vision, its readout line and hint); {@code release-line} (a Retained holding the pilot's
 * pod lets go as the tower is lit, with the pilot's line); {@code lit-after} (the {@code dark-before} view, lit);
 * {@code lit-edge} (the tower and the edge of its light in one view); {@code tower-near}; {@code lit-readout} (an empty
 * hand's reading of a fed tower); {@code figure-at-edge}; {@code low-line} and {@code dark-line} (the warning a minute
 * from dry, and the line as it goes dark). Clip: {@code light-tower-edge}, a figure walking up to the light's edge and
 * turning.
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
    /** Where the pod of the release still stands, beside the tower. */
    private static final double POD_X = TOWER_X - 6.5;
    /** The yaw that faces -z. */
    private static final float FACING_NORTH = 180f;

    private static final int EDGE_FRAMES = 90;
    /** Blocks from the light's edge at which the figure counts as at it. */
    private static final double NEAR_EDGE = 5;

    private static final int TICKS_PER_FRAME = 4;
    /** Ticks for the light to spread: one pass over the lattice, and a margin. */
    private static final int SPREAD_TICKS = TowerLattice.of(TUNING).size() / TUNING.surveyPointsPerTick() + 40;
    /** Ticks for an action-bar line to reach the client and be drawn. */
    private static final int LINE_TICKS = 10;
    /** The burn of the run-dry stills: fast, so a few seconds of fuel are under the warning and run out soon. */
    private static final float FAST_SECONDS_PER_LITRE = 30;
    /** Litres left for the run-dry stills: under the warning's minute at the fast burn, and gone in about 4 seconds. */
    private static final float LAST_LITRES = 0.15f;
    /** Ticks for the last litres to burn out at the fast burn, with a margin. */
    private static final int RUN_DRY_TICKS = 120;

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
                setUp(context, chamber);
                Vec3 eye = RetainedChamber.at(CAMERA_X, EYE_HEIGHT, 0.5);
                Vec3 tower = RetainedChamber.at(TOWER_X + 0.5, 1.5, 0.5);
                look(context, chamber, eye, tower);
                screenshot(context, "dark-before");

                dryReadout(context, chamber);
                release(context, chamber, singleplayer);

                context.waitTicks(SPREAD_TICKS); // tick-wait: the tower's light spreads a few lattice points a tick
                look(context, chamber, eye, tower);
                screenshot(context, "lit-after");

                look(
                        context,
                        chamber,
                        RetainedChamber.at(TOWER_X - 6, 4, -4),
                        RetainedChamber.at(TOWER_X + 6, 0.5, 0.5));
                screenshot(context, "lit-edge");

                lookAtTower(context, chamber);
                screenshot(context, "tower-near");
                emptyHand(chamber);
                ClientChecks.withHudShown(context, () -> {
                    context.waitTicks(LINE_TICKS); // tick-wait: the readout line reaches the client
                    screenshot(context, "lit-readout");
                });

                edge(context, chamber);
                runDry(context, chamber);
            } finally {
                EvidencePins.reset();
                context.runOnClient(client -> client.options.setCameraType(cameraType));
            }
        }
    }

    private static void setUp(ClientGameTestContext context, RetainedChamber chamber) {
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
    }

    /** The dry tower, seen with night vision so it shows: the crosshair's readout and an empty hand's line. */
    private void dryReadout(ClientGameTestContext context, RetainedChamber chamber) {
        chamber.nightVision(true);
        lookAtTower(context, chamber);
        emptyHand(chamber);
        ClientChecks.withHudShown(context, () -> {
            context.waitTicks(LINE_TICKS); // tick-wait: the readout line reaches the client
            screenshot(context, "dry-readout");
        });
        chamber.nightVision(false);
    }

    /**
     * The pilot's pod beside the dry tower, held by a Retained. Fed from the seat, the tower lights, and the figure lets
     * go: the still shows the pilot's line beside the figure.
     */
    private void release(ClientGameTestContext context, RetainedChamber chamber, TestSingleplayerContext world) {
        Vec3 podAt = RetainedChamber.at(POD_X, 1, 0.5);
        chamber.look(podAt.add(-6, 1.6, -6), podAt);
        ClientWait.arrived(context, world.getServer());
        chamber.awaitEntityTicking(podAt);
        chamber.serverDo(server -> {
            ServerLevel level = RetainedChamber.layer(server);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(podAt);
            // Facing north, so the chase camera behind it sees the figure that comes to its east side.
            pod.setYRot(FACING_NORTH);
            level.addFreshEntity(pod);
            ServerPlayer pilot = server.getPlayerList().getPlayers().getFirst();
            pilot.getAbilities().flying = false;
            pilot.setNoGravity(false);
            pilot.onUpdateAbilities();
            if (!pilot.startRiding(pod)) {
                throw new AssertionError("the pilot could not board the pod");
            }
            LamplessFigure figure = TestEntities.mob(CreatureRegistry.LAMPLESS_FIGURE, level);
            figure.setPos(RetainedChamber.at(POD_X + 5, 1, 0.5));
            figure.setLamp(true);
            figure.setHeading(Direction.WEST);
            level.addFreshEntity(figure);
            figureId = figure.getId();
        });
        ClientWait.until(
                context,
                "the figure holding the pod",
                () -> chamber.serverGet(server ->
                        TestEntities.require(RetainedChamber.layer(server), figureId) instanceof LamplessFigure figure
                                && figure.isClinging()),
                () -> "the figure has not taken hold");
        feed(chamber);
        ClientWait.until(
                context,
                "the figure letting go",
                () -> chamber.serverGet(server ->
                        TestEntities.require(RetainedChamber.layer(server), figureId) instanceof LamplessFigure figure
                                && !figure.isClinging()),
                () -> "the figure still holds the pod in the tower's light");
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        ClientChecks.withHudShown(context, () -> {
            context.waitTicks(LINE_TICKS); // tick-wait: the pilot's line reaches the client
            screenshot(context, "release-line");
        });
        chamber.serverDo(server -> {
            ServerLevel level = RetainedChamber.layer(server);
            ServerPlayer pilot = server.getPlayerList().getPlayers().getFirst();
            Entity pod = pilot.getVehicle();
            pilot.stopRiding();
            pilot.getAbilities().flying = true;
            pilot.setNoGravity(true);
            pilot.onUpdateAbilities();
            if (pod != null) {
                pod.discard();
            }
            TestEntities.require(level, figureId).discard();
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
    }

    /** Moves the camera and waits until the client has it there, then until the view has settled. */
    private static void look(ClientGameTestContext context, RetainedChamber chamber, Vec3 eye, Vec3 target) {
        chamber.look(eye, target);
        ClientWait.until(
                context,
                "the camera at " + eye,
                client ->
                        client.player != null && client.player.getEyePosition().distanceTo(eye) < 0.5);
        chamber.settle();
    }

    private static void lookAtTower(ClientGameTestContext context, RetainedChamber chamber) {
        look(
                context,
                chamber,
                RetainedChamber.at(TOWER_X - 3.5, 2.2, 3.5),
                RetainedChamber.at(TOWER_X + 0.5, 1.6, 0.5));
    }

    private static BlockPos towerFooting() {
        return BlockPos.containing(RetainedChamber.at(TOWER_X, 1, 0));
    }

    private static LightTowerBlockEntity tower(ServerLevel level) {
        if (!(level.getBlockEntity(towerFooting()) instanceof LightTowerBlockEntity tower)) {
            throw new AssertionError("no light tower at " + towerFooting().toShortString());
        }
        return tower;
    }

    /** The camera's player uses {@code stack} on the tower's footing by the use path a click takes. */
    private static void use(RetainedChamber chamber, ItemStack stack) {
        chamber.serverDo(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            BlockPos footing = towerFooting();
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            BlockHitResult hit = new BlockHitResult(
                    Vec3.atCenterOf(footing).relative(Direction.WEST, 0.5), Direction.WEST, footing, false);
            player.gameMode.useItemOn(player, RetainedChamber.layer(server), stack, InteractionHand.MAIN_HAND, hit);
        });
    }

    private static void emptyHand(RetainedChamber chamber) {
        use(chamber, ItemStack.EMPTY);
    }

    /** The camera's player feeds the tower two coals, and it lights. */
    private static void feed(RetainedChamber chamber) {
        ItemStack coal = new ItemStack(Items.COAL, 2);
        use(chamber, coal);
        use(chamber, coal);
        if (!chamber.serverGet(server -> tower(RetainedChamber.layer(server)).burning())) {
            throw new AssertionError("the tower did not light when fed");
        }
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
        look(context, chamber, RetainedChamber.at(edge - 12, 2.5, -8), RetainedChamber.at(edge + 3, 1, 0.5));
        double nearest = Double.MAX_VALUE;
        boolean stillTaken = false;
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
        System.out.println("[light-tower-segment] light-tower-edge 1-" + EDGE_FRAMES);
        System.out.printf("[light-tower] the figure came to %.1f blocks of the light's edge%n", nearest);
        if (!stillTaken) {
            throw new AssertionError("the figure never reached the light's edge: it came to " + nearest + " blocks");
        }
        if (nearest < -1.5) {
            throw new AssertionError("the figure walked " + -nearest + " blocks into the tower's light");
        }
        chamber.serverDo(server ->
                TestEntities.require(RetainedChamber.layer(server), figureId).discard());
    }

    /**
     * The tower runs dry: on a fast burn with a few seconds of fuel left, the warning comes at once and the dark line a
     * few seconds later. The still is the line as the people near the tower read it.
     */
    private void runDry(ClientGameTestContext context, RetainedChamber chamber) {
        lookAtTower(context, chamber);
        chamber.serverDo(server -> {
            ServerLevel level = RetainedChamber.layer(server);
            LightTowerBlockEntity tower = tower(level);
            tower.useTuning(new LightTowerTuning(
                    TUNING.radius(),
                    TUNING.latticeSpacing(),
                    TUNING.glowLevel(),
                    TUNING.surveyPointsPerTick(),
                    TUNING.glowRemovalsPerTick(),
                    TUNING.tankLitres(),
                    FAST_SECONDS_PER_LITRE,
                    TUNING.lowWarningSeconds(),
                    TUNING.tellBlocks()));
            CompoundTag saved = tower.saveCustomOnly(level.registryAccess());
            saved.putFloat("litres", LAST_LITRES);
            saved.putBoolean("warned", false);
            tower.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
        });
        ClientChecks.withHudShown(context, () -> {
            context.waitTicks(LINE_TICKS); // tick-wait: the warning reaches the client
            screenshot(context, "low-line");
            ClientWait.until(
                    context,
                    "the tower gone dry",
                    () -> !chamber.serverGet(
                            server -> tower(RetainedChamber.layer(server)).burning()),
                    () -> "the tower still burns " + RUN_DRY_TICKS + " ticks on");
            context.waitTicks(LINE_TICKS); // tick-wait: the dark line reaches the client
            screenshot(context, "dark-line");
        });
    }
}
