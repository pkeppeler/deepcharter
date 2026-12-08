package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodSounder;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The checks of #399, written once for any chassis: nothing about a pod's size may be assumed, so {@link OddChassisTest} (3.9 wide, 2.9
 * tall: a 4-wide, 3-tall bore) and {@link TallChassisTest} (1.9 wide, 3.9 tall: a 2-wide, 4-tall bore) run each on a test-only chassis
 * ({@code OddPods}). Each expectation is written from the chassis ({@link Chassis#boreWidth}, {@link Chassis#boreHeight}), never as a
 * literal. The pod's width and depth are one number, so the two shapes differ in width against height.
 *
 * <p>A pod of an even bore width stands on a block corner and one of an odd width on a block's middle ({@code middle}), as the drill
 * centres it, so the Prospector's 3-wide bore runs the same checks as the Mole's 2-wide one (#400).
 *
 * <p>Each check builds its own site in layer 1, in its own range of X ({@code shift} keeps the two shapes apart), so the blocks it
 * changes never touch another test's.
 */
final class ChassisChecks {
    static final int TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1500;
    private static final AtomicInteger OWNERS = new AtomicInteger();
    private static final int Z = 9000;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final int RADIUS = 7;
    private static final int ROOM_HEIGHT = 16;
    private static final float EAST = -90f;

    private final Chassis chassis;
    private final EntityType<PodEntity> type;
    private final int shift;
    private final int width;
    private final int height;
    /** Blocks that a pod's middle stands from a block corner: 0 for an even bore, which is centred on a corner, and a half for an odd one, centred on a block. */
    private final double middle;

    /** @param shift blocks east that every site of this shape moves, so that two shapes never build on each other */
    ChassisChecks(Chassis chassis, EntityType<PodEntity> type, int shift) {
        this.chassis = chassis;
        this.type = type;
        this.shift = shift;
        this.width = chassis.boreWidth();
        this.height = chassis.boreHeight();
        this.middle = width % 2 == 0 ? 0 : 0.5;
    }

    /** A bed of stone with an open room above it, {@link #RADIUS} blocks round {@code x}, {@link #Z}. */
    private static void site(ServerLevel level, int x) {
        RoomCarver.carve(level, x - RADIUS, x + RADIUS, FLOOR - 12, FLOOR - 1, Z - RADIUS, Z + RADIUS, Blocks.STONE);
        RoomCarver.carve(level, x - RADIUS, x + RADIUS, FLOOR, FLOOR + ROOM_HEIGHT, Z - RADIUS, Z + RADIUS, Blocks.AIR);
    }

    private PodEntity spawn(ServerLevel level, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static int count(ServerLevel level, int x1, int x2, int y1, int y2, int z1, int z2, Block block) {
        int found = 0;
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    if (level.getBlockState(new BlockPos(x, y, z)).is(block)) {
                        found++;
                    }
                }
            }
        }
        return found;
    }

    // ---- bores ----

    void boresDownTheWholeFootprintAndNothingMore(GameTestHelper helper) {
        int x = 9000 + shift;
        int n = 3;
        ServerLevel level = TestLayers.level(helper, 1);
        MockPlayer pilot = MockPlayers.join(helper, chassis.id() + "-bore-down");
        PodEntity[] pod = {null};
        // Off the block grid on purpose: the pod must centre itself in its bore.
        Vec3 start = new Vec3(x + 0.3 + middle, FLOOR, Z + 0.8 + middle);
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            // The pilot arrives after the room is cut: a survival player waiting inside the rock would suffocate.
            pilot.teleportTo(level, start, 0f, 0f);
            pod[0] = spawn(level, start);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not mount the pod");
            pilot.setInput(SPRINT);
        });
        // The bore: the width x width square the pod centres on, x - width / 2 .. x + width / 2 - 1, and z + 1 as its
        // middle (a half block further for an odd width).
        int lowX = x - width / 2;
        int lowZ = Z + 1 - width / 2;
        boolean[] released = {false};
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            if (!released[0]
                    && count(level, lowX, lowX + width - 1, FLOOR - n, FLOOR - 1, lowZ, lowZ + width - 1, Blocks.AIR)
                            == width * width * n) {
                pilot.releaseInput();
                released[0] = true;
            }
            if (released[0] && pod[0].onGround() && pod[0].getY() < FLOOR - n + 0.1) {
                for (int bx = x - RADIUS + 1; bx <= x + RADIUS - 1; bx++) {
                    for (int bz = Z - RADIUS + 1; bz <= Z + RADIUS - 1; bz++) {
                        for (int by = FLOOR - n - 1; by < FLOOR; by++) {
                            boolean inBore = bx >= lowX
                                    && bx < lowX + width
                                    && bz >= lowZ
                                    && bz < lowZ + width
                                    && by >= FLOOR - n;
                            expect(
                                    helper,
                                    level.getBlockState(new BlockPos(bx, by, bz))
                                                    .isAir()
                                            == inBore,
                                    "block (%d,%d,%d) should be %s",
                                    bx,
                                    by,
                                    bz,
                                    inBore ? "air" : "solid");
                        }
                    }
                }
                expect(
                        helper,
                        Math.abs(pod[0].getX() - (x + middle)) < 0.01
                                && Math.abs(pod[0].getZ() - (Z + 1 + middle)) < 0.01,
                        "the pod should end centred in its bore at (%s, %s), it is at %s",
                        x + middle,
                        Z + 1 + middle,
                        pod[0].position());
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    void boresSidewaysTheWholeHeightAndWidth(GameTestHelper helper) {
        int x = 9048 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        // A wall of stone the pod meets: it stops when its east face touches it, then centres on its bore.
        int wallX = x + 4;
        MockPlayer pilot = MockPlayers.join(helper, chassis.id() + "-bore-side");
        Vec3 start = new Vec3(x + 0.3, FLOOR, Z + 0.3);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            RoomCarver.carve(level, wallX, wallX + 3, FLOOR, FLOOR + ROOM_HEIGHT, Z - RADIUS, Z + RADIUS, Blocks.STONE);
            // The pilot arrives after the room is cut: a survival player waiting inside the rock would suffocate.
            pilot.teleportTo(level, start, EAST, 0f);
            pod[0] = spawn(level, start);
            pod[0].setYRot(EAST);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not mount the pod");
            pilot.setInput(FORWARD);
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            // The slab it bores: the wall's first column, width wide round the pod's middle and height tall from
            // its feet.
            if (count(level, wallX, wallX, FLOOR, FLOOR + height - 1, Z - RADIUS, Z + RADIUS, Blocks.AIR)
                    == width * height) {
                expect(
                        helper,
                        count(
                                        level,
                                        wallX,
                                        wallX,
                                        FLOOR + height,
                                        FLOOR + ROOM_HEIGHT,
                                        Z - RADIUS,
                                        Z + RADIUS,
                                        Blocks.AIR)
                                == 0,
                        "the bore is taller than the pod");
                expect(
                        helper,
                        count(
                                        level,
                                        wallX + 1,
                                        wallX + 3,
                                        FLOOR,
                                        FLOOR + ROOM_HEIGHT,
                                        Z - RADIUS,
                                        Z + RADIUS,
                                        Blocks.AIR)
                                == 0,
                        "the bore went deeper than one slab");
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    // ---- lining ----

    void linesTheRingOfTheWholeFootprintAndBoxHeight(GameTestHelper helper) {
        int x = 9096 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        MockPlayer pilot = MockPlayers.join(helper, chassis.id() + "-lining");
        Vec3 start = new Vec3(x + middle, FLOOR, Z + middle);
        PodEntity[] pod = {null};
        int ring = 4 * width * height;
        int lowX = x - width / 2;
        int lowZ = Z - width / 2;
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            // The pilot arrives after the room is cut: a survival player waiting inside the rock would suffocate.
            pilot.teleportTo(level, start, 0f, 0f);
            // Survival only now, as MockPlayers advises for a long wait: a foreign block at the join spot buries a
            // survival mock, and a dead mock cannot be teleported. #1733's was a neighbour test's floor; AbsoluteWrites
            // now fails such a write, but only one made in a test's own tick.
            pilot.player().setGameMode(GameType.SURVIVAL);
            pod[0] = spawn(level, start);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not mount the pod");
            pilot.player().getInventory().add(new ItemStack(SlagBrick.item(), ring));
        });
        boolean[] begun = {false};
        TestTicks.each(helper, () -> {
            if (pod[0] == null || !pod[0].onGround()) {
                return;
            }
            if (!begun[0]) {
                // The floor is stone, so the ring is the four sides of the footprint, for the pod's whole height.
                int cells = PodLining.plan(pod[0], true).size();
                expect(
                        helper,
                        cells == ring,
                        "the ring of a %d x %d footprint, %d tall, is %d cells, the plan holds %d",
                        width,
                        width,
                        height,
                        ring,
                        cells);
                PodLining.toggle(pilot.player());
                expect(helper, PodLining.working(pod[0]), "the pilot should be lining");
                begun[0] = true;
                return;
            }
            if (!PodLining.working(pod[0])) {
                expect(
                        helper,
                        count(
                                        level,
                                        lowX - 1,
                                        lowX + width,
                                        FLOOR,
                                        FLOOR + height - 1,
                                        lowZ - 1,
                                        lowZ + width,
                                        SlagBrick.BLOCK)
                                == ring,
                        "the ring should be %d bricks",
                        ring);
                expect(helper, PodLining.plan(pod[0], true).isEmpty(), "nothing is left to line");
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    /**
     * The liner of a chassis of any size lines the whole ring that lava can reach and nothing when none can: the flood and the view are
     * measured from the footprint (#432), not from the Mole's box. The ring is the {@code 4 x width x height} cells of an open room round the
     * pod. With no lava in the room the first ring lays nothing; lava 3 blocks beside the ring, in the room, floods all of it.
     */
    void linerLinesTheWholeRingLavaCanReachAndNothingElse(GameTestHelper helper) {
        int x = 9480 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        MockPlayer owner = MockPlayers.join(helper, chassis.id() + "-liner-" + OWNERS.incrementAndGet());
        int ring = 4 * width * height;
        int lowX = x - width / 2;
        int lowZ = Z - width / 2;
        PodEntity[] pod = {null};
        Runnable due = () -> pod[0].setAttached(
                PodLiner.STATE,
                Versioned.of(new PodLiner.State(Optional.of(new PodLiner.Anchor(FLOOR + 4, lowX, lowZ)))));
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(x, FLOOR, Z), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            // Survival only now, as MockPlayers advises for a long wait: a foreign block at the join spot buries a
            // survival mock. #1733's was a neighbour test's floor; AbsoluteWrites now fails such a write, but only one
            // made in a test's own tick.
            owner.player().setGameMode(GameType.SURVIVAL);
            pod[0] = spawn(level, new Vec3(x + middle, FLOOR, Z + middle));
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod[0], ComponentTrack.LINER, 1);
            PodLining.modify(pod[0], state -> new PodLining.State(0, ring + 10, 0, false, false));
            due.run();
        });
        boolean[] lavaPlaced = {false};
        TestTicks.each(helper, () -> {
            if (pod[0] == null
                    || Versioned.readable(pod[0], PodLiner.STATE)
                                    .orElseThrow()
                                    .anchor()
                                    .orElseThrow()
                                    .feetY()
                            != FLOOR) {
                return;
            }
            int bricks = count(
                    level, lowX - 1, lowX + width, FLOOR, FLOOR + height - 1, lowZ - 1, lowZ + width, SlagBrick.BLOCK);
            if (!lavaPlaced[0]) {
                expect(
                        helper,
                        bricks == 0 && PodLining.of(pod[0]).bricks() == ring + 10,
                        "a room with no lava is not lined: %d bricks laid, %d left",
                        bricks,
                        PodLining.of(pod[0]).bricks());
                level.setBlock(new BlockPos(lowX + width + 3, FLOOR, lowZ), Blocks.LAVA.defaultBlockState(), 3);
                lavaPlaced[0] = true;
                due.run();
                return;
            }
            expect(
                    helper,
                    bricks == ring && PodLining.of(pod[0]).bricks() == 10,
                    "lava 3 blocks beside the ring of a %d x %d footprint, %d tall, floods all %d cells: %d bricks"
                            + " laid, %d left",
                    width,
                    width,
                    height,
                    ring,
                    bricks,
                    PodLining.of(pod[0]).bricks());
            pod[0].discard();
            helper.succeed();
        });
    }

    // ---- sounding ----

    private void sounds(
            GameTestHelper helper, int x, int tier, Consumer<ServerLevel> build, Consumer<PodEntity> check) {
        ServerLevel level = TestLayers.level(helper, 1);
        MockPlayer owner = MockPlayers.join(helper, chassis.id() + "-sounder-" + OWNERS.incrementAndGet());
        PodEntity[] pod = {null};
        int[] ticks = {0};
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(x, FLOOR, Z), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            build.accept(level);
            // Survival only now, as MockPlayers advises for a long wait: a foreign block at the join spot buries a
            // survival mock. #1733's was a neighbour test's floor; AbsoluteWrites now fails such a write, but only one
            // made in a test's own tick.
            owner.player().setGameMode(GameType.SURVIVAL);
            pod[0] = spawn(level, new Vec3(x + middle, FLOOR, Z + middle));
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod[0], ComponentTrack.SOUNDER, tier);
        });
        TestTicks.each(helper, () -> {
            if (pod[0] != null && ++ticks[0] == 6) {
                check.accept(pod[0]);
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    private static void pocket(ServerLevel level, int x, int y, int z) {
        level.setBlock(new BlockPos(x, y, z), HazardBlocks.GAS_POCKET.defaultBlockState(), 3);
    }

    void soundsAPocketInTheFarCornerOfTheFootprint(GameTestHelper helper) {
        int x = 9144 + shift;
        int lowX = x - width / 2;
        int lowZ = Z - width / 2;
        sounds(helper, x, 1, level -> pocket(level, lowX + width - 1, FLOOR - 1, lowZ + width - 1), pod -> {
            PodSounder.State state = PodSounder.reading(pod)
                    .orElseThrow(() -> failure(helper, "the pod has a sounder and so a reading"));
            expect(
                    helper,
                    state.down() == 1,
                    "a pocket in the far corner of the footprint is 1 slab down, the sounder reads %s",
                    state);
        });
    }

    void soundsTheSideOfAPocketAtTheTopOfTheBox(GameTestHelper helper) {
        int x = 9192 + shift;
        // The first column east of the footprint, level with the pod's top row (its height is height, so the top row is
        // height - 1 above its feet).
        sounds(helper, x, 2, level -> pocket(level, x - width / 2 + width, FLOOR + height - 1, Z), pod -> {
            PodSounder.State state = PodSounder.reading(pod)
                    .orElseThrow(() -> failure(helper, "the pod has a sounder and so a reading"));
            for (Direction side : Direction.Plane.HORIZONTAL) {
                expect(
                        helper,
                        state.marks(side) == (side == Direction.EAST),
                        "the sounder should mark %s %s, it reads %s",
                        side,
                        side == Direction.EAST ? "yes" : "no",
                        state);
            }
        });
    }

    // ---- scanning ----

    void scansLavaAMarginBeyondTheWholeBore(GameTestHelper helper) {
        // The lava cells reach a column past the claimed room on its far side.
        AbsoluteWrites.restoreOnFinish(helper);
        int x = 9240 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        MockPlayer owner = MockPlayers.join(helper, chassis.id() + "-scanner");
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(x, FLOOR, Z), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            // Survival only now, as MockPlayers advises for a long wait: a foreign block at the join spot buries a
            // survival mock. #1733's was a neighbour test's floor; AbsoluteWrites now fails such a write, but only one
            // made in a test's own tick.
            owner.player().setGameMode(GameType.SURVIVAL);
            PodEntity pod = spawn(level, new Vec3(x, FLOOR, Z));
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod, 2);
            // The pod faces south, so the plane is its own X. Its bore reaches width / 2 to one side and width / 2 - 1
            // to the other, and the
            // thermal tier looks a block beyond: lava that far out on either side is near, and a block further is not.
            int reach = width / 2 + 1;
            int[] offsets = {reach, -reach, reach + 1, -(reach + 1)};
            Cell[] expected = {Cell.LAVA_NEAR, Cell.LAVA_NEAR, Cell.ROCK, Cell.ROCK};
            for (int i = 0; i < offsets.length; i++) {
                // The plane's own cell is rock whatever the band's cave noise holds here.
                level.setBlock(new BlockPos(x, FLOOR - 1, Z + 3 + 2 * i), Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(
                        new BlockPos(x + offsets[i], FLOOR - 1, Z + 3 + 2 * i), Blocks.LAVA.defaultBlockState(), 3);
            }
            ScanSlice slice = ScanSlice.scan(level, pod, Set.of(), ScanSlice.FindReach.NONE)
                    .orElseThrow(() -> failure(helper, "the pod has a working scanner"));
            for (int i = 0; i < offsets.length; i++) {
                Cell got = slice.cell(3 + 2 * i, -1);
                expect(
                        helper,
                        got.equals(expected[i]),
                        "lava %d blocks beside the plane should read as %s, reads %s",
                        offsets[i],
                        expected[i],
                        got);
            }
            pod.discard();
            helper.succeed();
        });
    }

    // ---- landing ----

    void landsHardBySinkSpeedAndTheHullTakesIt(GameTestHelper helper) {
        int x = 9288 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 start = new Vec3(x, FLOOR + 10, Z);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            pod[0] = spawn(level, start);
        });
        helper.succeedWhen(() -> {
            expect(helper, pod[0] != null && pod[0].onGround() && pod[0].tickCount >= 5, "the pod has not landed");
            // The same fall of 10 blocks costs the Mole 28 to 34 hull (PodHardLandingTest): the cost reads sink speed
            // and stats, not the hitbox.
            float lost = PodTuning.DEFAULT.shell().fullHull() - pod[0].hull();
            expect(
                    helper,
                    lost >= 28f && lost <= 34f,
                    "a free fall of 10 blocks should cost 28 to 34 hull, cost %s",
                    lost);
            pod[0].discard();
        });
    }

    // ---- towing ----

    void trailsTowedWithoutTheTwoHullsOverlapping(GameTestHelper helper) {
        int x = 9336 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 start = new Vec3(x - 4, FLOOR + 10, Z);
        PodEntity[] pods = {null, null};
        // The pods hang and swing over the whole room, which spans two chunks: the towed pod ticks only while its
        // chunk does.
        List<BlockPos> chunks = List.of(new BlockPos(x - RADIUS, FLOOR, Z), new BlockPos(x + RADIUS, FLOOR, Z));
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] == chunks.size()) {
                // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the
                // server thread.
                site(level, x);
                pods[0] = spawn(level, start);
                pods[1] = spawn(level, start.add(-3, 0, 0));
                PodTowing.attach(pods[0], pods[1]);
            }
        });
        int[] step = {0};
        TestTicks.each(helper, () -> {
            if (pods[0] == null) {
                return;
            }
            // The tower is pinned in the air and walks 6 blocks east, so the towed pod's sinking could only be its own.
            step[0] = Math.min(step[0] + 1, 24);
            pods[0].setPos(start.x + 0.25 * step[0], start.y, start.z);
            pods[0].setDeltaMovement(Vec3.ZERO);
            if (step[0] == 24 && pods[1].tickCount > 150) {
                expect(
                        helper,
                        !pods[0].getBoundingBox().intersects(pods[1].getBoundingBox()),
                        "the towed pod's hull overlaps its tower's: %s and %s",
                        pods[0].getBoundingBox(),
                        pods[1].getBoundingBox());
                double gap = pods[0].position().distanceTo(pods[1].position());
                double trail = TowTuning.DEFAULT.trailDistance(chassis, chassis);
                expect(
                        helper,
                        gap <= trail + 0.1,
                        "the towed pod should hang within the line of %s from its tower, it is %s away",
                        trail,
                        gap);
                expect(
                        helper,
                        gap > trail - 1.0,
                        "the towed pod should hang on the line of %s from its tower, it is %s away",
                        trail,
                        gap);
                pods[0].discard();
                pods[1].discard();
                helper.succeed();
            }
        });
    }

    // ---- the economy ----

    /** Ore per slab is the cells a slab holds times the zone's chance (docs/design/mechanics.md, "Bore size and the economy"): 16 cells for the odd pod, 4 for the Mole. */
    void holdsOreInProportionToTheCellsOfASlab(GameTestHelper helper) {
        Zone zone = Zone.load("topsoil_claims");
        PodStats stats = PodStats.base();
        EarlyRunModel.Run mole = EarlyRunModel.run(Chassis.MOLE, zone, stats, 0, 0f);
        EarlyRunModel.Run odd = EarlyRunModel.run(chassis, zone, stats, 0, 0f);
        double perSlabMole = mole.ores() / mole.slabs();
        double perSlabOdd = odd.ores() / odd.slabs();
        double wanted = (double) chassis.slabCells() / Chassis.MOLE.slabCells();
        expect(
                helper,
                chassis.slabCells() == width * width && Chassis.MOLE.slabCells() == 4,
                "a slab holds the cells of its square: %s and %s",
                chassis.slabCells(),
                Chassis.MOLE.slabCells());
        expect(
                helper,
                Math.abs(perSlabOdd / perSlabMole - wanted) < 1e-9,
                "ore per slab should scale with the cells, %s over %s is not %s",
                perSlabOdd,
                perSlabMole,
                wanted);
        helper.succeed();
    }

    // ---- wrecks ----

    /**
     * A wreck keeps its chassis' box, so the bay parks the next pod clear of it: the place that {@link Hangar#freeSlot} gives is a bore
     * width and the gap from the wreck's, and its box does not meet the wreck's.
     */
    void wreckKeepsItsBoxAndTheBayParksClearOfIt(GameTestHelper helper) {
        int x = 9432 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos anchor = new BlockPos(x, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, chassis.id() + "-wreck");
        pilot.teleportTo(level, Vec3.atBottomCenterOf(anchor), 0f, 0f);
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            PodEntity wreck = spawn(level, Vec3.atBottomCenterOf(anchor));
            expect(helper, pilot.player().startRiding(wreck, true, false), "the pilot could not board the pod");
            expect(helper, !Wrecks.isWreck(wreck), "a new pod is no wreck");
            wreck.damageHull(wreck.maxHull());
            expect(helper, Wrecks.isWreck(wreck), "a pod at hull 0 is a wreck");
            expect(helper, wreck.getPassengers().isEmpty(), "a wreck holds no crew");
            expect(
                    helper,
                    wreck.getBbWidth() == chassis.width() && wreck.getBbHeight() == chassis.height(),
                    "the wreck keeps its chassis hitbox, it is %s x %s",
                    wreck.getBbWidth(),
                    wreck.getBbHeight());
            Vec3 slot = Hangar.freeSlot(level, anchor, chassis)
                    .orElseThrow(() -> failure(helper, "the bay has a place beside the wreck"));
            expect(
                    helper,
                    !type.getDimensions().makeBoundingBox(slot).intersects(wreck.getBoundingBox()),
                    "the bay's place %s meets the wreck's box %s",
                    slot,
                    wreck.getBoundingBox());
            PodEntity parked = spawn(level, slot);
            expect(
                    helper,
                    !parked.getBoundingBox().intersects(wreck.getBoundingBox()),
                    "the parked pod overlaps the wreck");
            parked.discard();
            wreck.discard();
            helper.succeed();
        });
    }

    // ---- the hangar ----

    /**
     * The bay's places are a bore width and the gap apart, so a pod of any chassis has a place its own size, and two pods never share one.
     * Run on an open site: the colony's hangar is a hall 13 blocks across that holds one 4-wide pod beside the derelict at best.
     */
    void parksInBayPlacesThatFitAndNeverOverlap(GameTestHelper helper) {
        int x = 9384 + shift;
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos anchor = new BlockPos(x, FLOOR, Z);
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> {
            // Built once the chunks are loaded: RoomSeal reads the shell, which would load them on the server thread.
            site(level, x);
            List<PodEntity> parked = new ArrayList<>();
            for (Optional<Vec3> slot = Hangar.freeSlot(level, anchor, chassis);
                    slot.isPresent() && parked.size() < 40;
                    slot = Hangar.freeSlot(level, anchor, chassis)) {
                parked.add(spawn(level, slot.get()));
            }
            // A line of places each way from the anchor, as far as the bay's radius reaches.
            int perLine = 2 * (HangarTuning.DEFAULT.bayRadius() / (width + HangarTuning.DEFAULT.slotGap())) + 1;
            expect(
                    helper,
                    parked.size() == perLine * perLine,
                    "the bay should hold %s pods, it held %s",
                    perLine * perLine,
                    parked.size());
            for (int a = 0; a < parked.size(); a++) {
                expect(
                        helper,
                        level.noCollision(parked.get(a).getBoundingBox()),
                        "the pod in place %s is inside blocks",
                        a);
                for (int b = a + 1; b < parked.size(); b++) {
                    expect(
                            helper,
                            !parked.get(a)
                                    .getBoundingBox()
                                    .intersects(parked.get(b).getBoundingBox()),
                            "the pods in places %s and %s overlap",
                            a,
                            b);
                }
            }
            parked.forEach(PodEntity::discard);
            helper.succeed();
        });
    }
}
