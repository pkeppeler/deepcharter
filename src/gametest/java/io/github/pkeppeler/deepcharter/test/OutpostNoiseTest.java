package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.BlockRatings;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.OutpostNoise;
import io.github.pkeppeler.deepcharter.outpost.OutpostNoise.Heard;
import io.github.pkeppeler.deepcharter.outpost.OutpostNoise.Kind;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.OutpostRiskNotices;
import io.github.pkeppeler.deepcharter.outpost.OutpostRiskNotices.Unattended;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.Ratings;
import io.github.pkeppeler.deepcharter.outpost.ShellTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms.Room;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.WreckState;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for what a creature outside an outpost hears (#926, ADR 0179). A machine, a parked pod or a pad is
 * heard when it faces air too big to be a room ({@code OutpostShell}); fungal felt round it, or across the hall's one
 * opening, damps it. Each hall is a room of {@link SettlingRooms} in layer 3, in the hollows, with a shaft over the
 * span for its opening; the test pack makes lodestone a pad. Outside the hollows nothing listens, so nothing is heard.
 */
public class OutpostNoiseTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;
    private static final ShellTuning TUNING = ShellTuning.DEFAULT;

    private static BlockState felt() {
        return OutpostRegistry.FUNGAL_FELT.defaultBlockState();
    }

    /** The sources heard from {@code room}'s hall now, surveyed as the live sweep surveys it. */
    private static List<Heard> heard(Room room) {
        return OutpostNoise.heard(
                room.level(), room.outpost(), OutpostSettling.shell(room.level(), room.outpost(), room.zone()), TUNING);
    }

    /** How loud {@code heard} is in all: the sum of its sources' loudness. */
    private static int loudness(List<Heard> heard) {
        return heard.stream().mapToInt(source -> source.kind().loudness(TUNING)).sum();
    }

    /** Wraps {@code pos} in felt on every face that is not already a block. */
    private static void booth(Room room, BlockPos pos) {
        for (Direction face : Direction.values()) {
            BlockPos next = pos.relative(face);
            if (room.level().getBlockState(next).isAir()) {
                room.level().setBlock(next, felt(), 3);
            }
        }
    }

    /**
     * A furnace on the floor of an open hall is heard at a machine's loudness, and the pump's risk line counts it; a
     * booth of felt round it damps it.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aMachineOnOutsideAirIsHeardAndAFeltBoothDampsIt(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 40, SettlingRooms.nobody(), 3);
        BlockPos furnace = room.floor().offset(-3, 1, -3);
        room.level().setBlock(furnace, Blocks.FURNACE.defaultBlockState(), 3);
        whenLoaded(helper, room)
                .thenExecute(() -> {
                    List<Heard> open = heard(room);
                    expect(
                            helper,
                            open.equals(List.of(new Heard(furnace, Kind.MACHINE))),
                            "the furnace on outside air is heard: %s",
                            open);
                    expect(
                            helper,
                            loudness(open) == TUNING.machineLoudness(),
                            "a machine is as loud as the tuning says: %s",
                            loudness(open));
                    expect(
                            helper,
                            // light-wait-ok: whenLoaded waited for the carve's light, and the furnace placed after it
                            // gives no light; this reads only what is heard
                            OutpostRiskNotices.unattended(room.level(), room.outpost())
                                            .orElseThrow()
                                            .heard()
                                    == 1,
                            "the pump's risk line counts the heard furnace");
                    booth(room, furnace);
                    expect(helper, heard(room).isEmpty(), "a felt booth damps the furnace: %s", heard(room));
                })
                .thenSucceed();
    }

    /**
     * A hall with a furnace, a smoker and a fuel pump is heard in full while its shaft is open, the pump once for both
     * its blocks; felt across the shaft's foot brings it to silence.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aCurtainAcrossTheOpeningBringsTheHallToSilence(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 41, SettlingRooms.nobody(), 3);
        room.level().setBlock(room.floor().offset(-3, 1, -3), Blocks.FURNACE.defaultBlockState(), 3);
        room.level().setBlock(room.floor().offset(-3, 1, 0), Blocks.SMOKER.defaultBlockState(), 3);
        BlockPos pump = room.floor().offset(3, 1, -3);
        BlockState lower = TerminalTypes.FUEL_PUMP.block().defaultBlockState();
        room.level().setBlock(pump, lower, 3);
        room.level().setBlock(pump.above(), lower.setValue(TerminalBlock.HALF, DoubleBlockHalf.UPPER), 3);
        whenLoaded(helper, room)
                .thenExecute(() -> {
                    List<Heard> open = heard(room);
                    expect(
                            helper,
                            open.size() == 3
                                    && loudness(open) == 3 * TUNING.machineLoudness()
                                    && open.stream()
                                            .anyMatch(source -> source.pos().equals(pump)),
                            "three machines are heard, the pump once at its lower block: %s",
                            open);
                    room.level().setBlock(SettlingRooms.shaftFoot(room), felt(), 3);
                    expect(
                            helper,
                            heard(room).isEmpty() && loudness(heard(room)) == 0,
                            "felt across the shaft brings the hall to noise 0: %s",
                            heard(room));
                })
                .thenSucceed();
    }

    /**
     * A pod parked in the open hall counts as an engine; the same pod with felt across the shaft counts nothing; a
     * wreck never counts.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aParkedPodIsAnEngineUnlessCurtainedAndAWreckIsSilent(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 42, SettlingRooms.nobody(), 3);
        PodEntity[] pods = {null, null};
        whenLoaded(helper, room)
                .thenExecute(() -> {
                    PodEntity pod = TestEntities.create(PodRegistry.POD, room.level());
                    pod.setPos(Vec3.atBottomCenterOf(room.floor().offset(-2, 1, 2)));
                    room.level().addFreshEntity(pod);
                    pods[0] = pod;
                    List<Heard> open = heard(room);
                    expect(
                            helper,
                            open.size() == 1
                                    && open.getFirst().kind() == Kind.ENGINE
                                    && loudness(open) == TUNING.engineLoudness(),
                            "a parked pod on outside air is an engine: %s",
                            open);
                    pod.setAttached(WreckRegistry.STATE, Versioned.of(WreckState.WRECKED));
                    expect(helper, heard(room).isEmpty(), "a wreck makes no noise: %s", heard(room));
                    PodEntity other = TestEntities.create(PodRegistry.POD, room.level());
                    other.setPos(Vec3.atBottomCenterOf(room.floor().offset(2, 1, 2)));
                    room.level().addFreshEntity(other);
                    pods[1] = other;
                    room.level().setBlock(SettlingRooms.shaftFoot(room), felt(), 3);
                    expect(helper, heard(room).isEmpty(), "a pod in a curtained hall is not heard: %s", heard(room));
                })
                .thenExecute(() -> {
                    for (PodEntity pod : pods) {
                        pod.discard();
                    }
                })
                .thenSucceed();
    }

    /** A pad (lodestone, in the test pack) is the loudest source, and no visit or burst ever breaks it. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aPadIsTheLoudestAndNeverBroken(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 43, SettlingRooms.nobody(), 3);
        BlockPos pad = room.floor().offset(0, 1, 0);
        room.level().setBlock(pad, Blocks.LODESTONE.defaultBlockState(), 3);
        room.level().setBlock(room.floor().offset(-3, 1, -3), Blocks.FURNACE.defaultBlockState(), 3);
        whenLoaded(helper, room)
                .thenExecute(() -> {
                    List<Heard> open = heard(room);
                    expect(
                            helper,
                            open.size() == 2
                                    && open.getFirst().equals(new Heard(pad, Kind.PAD))
                                    && loudness(open) == TUNING.padLoudness() + TUNING.machineLoudness(),
                            "the pad is heard first and loudest: %s",
                            open);
                    expect(
                            helper,
                            !OutpostSettling.shell(room.level(), room.outpost(), room.zone())
                                    .candidates()
                                    .contains(pad),
                            "a pad is never a candidate to break");
                })
                .thenSucceed();
    }

    /**
     * Felt across the hall's one opening quiets it but is itself on outside air, rated for nothing: the pump counts
     * the felt as the one block a visit can reach, no gap and nothing heard (the furnace inside is muffled).
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void feltAcrossTheOpeningIsQuietButExposed(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 45, SettlingRooms.nobody(), 3);
        whenLoaded(helper, room)
                .thenExecute(() -> {
                    room.level().setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
                    room.level().setBlock(room.floor().offset(-3, 1, -3), Blocks.FURNACE.defaultBlockState(), 3);
                    // The shaft goes on one block higher, so the air over the felt still spans more than a room.
                    BlockPos foot = SettlingRooms.shaftFoot(room);
                    BlockPos higher = foot.above(ShellTuning.DEFAULT.openSpan() + 1);
                    RoomCarver.carve(room.level(), higher, higher, Blocks.AIR.defaultBlockState());
                    room.level().setBlock(foot, felt(), 3);
                    // light-wait-ok: whenLoaded waited for the carve's light; the furnace and felt give none, and the
                    // shaft cut after it opens into rock that holds none
                    Optional<Unattended> line = OutpostRiskNotices.unattended(room.level(), room.outpost());
                    expect(
                            helper,
                            line.equals(Optional.of(new Unattended(1, 0, true, 0))),
                            "felt across the opening is the one exposed block, with no gap and nothing heard: %s",
                            line);
                })
                .thenSucceed();
    }

    /**
     * Felt hung inside a closed, rated shell: a slag hall, its opening plugged with slag and a felt curtain under the
     * plug round a furnace, lit by glowstone. Nothing is exposed, nothing heard and the hall is lit: SEALED AND QUIET.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void feltInsideARatedShellIsSealedAndQuiet(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 46, SettlingRooms.nobody(), 3);
        SettlingRooms.lineShell(room, SlagBrick.BLOCK.defaultBlockState());
        SettlingRooms.openToOutside(room);
        FarChunks.Deadline[] litBy = {null};
        TestTicks.each(helper, () -> {
            if (litBy[0] == null) {
                return;
            }
            Optional<Unattended> line = OutpostRiskNotices.unattended(room.level(), room.outpost());
            boolean sealed = line.equals(Optional.of(new Unattended(0, 0, false, 0)));
            litBy[0].await(helper, room.level(), sealed, () -> "the hall is not sealed and quiet: " + line);
            if (sealed) {
                helper.succeed();
            }
        });
        whenLoaded(helper, room).thenExecute(() -> {
            BlockPos foot = SettlingRooms.shaftFoot(room);
            room.level().setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            room.level().setBlock(foot, SlagBrick.BLOCK.defaultBlockState(), 3);
            room.level().setBlock(foot.below(), felt(), 3);
            BlockPos furnace = room.floor().offset(-3, 1, -3);
            room.level().setBlock(furnace, Blocks.FURNACE.defaultBlockState(), 3);
            booth(room, furnace);
            for (BlockPos lamp : List.of(
                    foot.offset(-2, 0, -2), foot.offset(2, 0, -2), foot.offset(-2, 0, 2), foot.offset(2, 0, 2))) {
                room.level().setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), 3);
            }
            litBy[0] = FarChunks.deadline();
        });
    }

    /** In layer 1, outside the hollows, nothing hunts by ear: an open hall's furnace is not heard. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void nothingIsHeardOutsideTheHollows(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 44, SettlingRooms.nobody(), 1);
        room.level().setBlock(room.floor().offset(-3, 1, -3), Blocks.FURNACE.defaultBlockState(), 3);
        whenLoaded(helper, room)
                .thenExecute(() -> expect(helper, heard(room).isEmpty(), "layer 1 hears nothing: %s", heard(room)))
                .thenSucceed();
    }

    /**
     * The sequence of a test that carved {@code room}: it starts once every chunk of its zone ticks entities, so a
     * drifter and the blocks it reaches stay live for the whole test, and the zone is loaded.
     */
    static GameTestSequence whenLoaded(GameTestHelper helper, Room room) {
        BoundingBox zone = room.zone();
        List<BlockPos> corners = List.of(
                new BlockPos(zone.minX(), room.floor().getY(), zone.minZ()),
                new BlockPos(zone.maxX(), room.floor().getY(), zone.minZ()),
                new BlockPos(zone.minX(), room.floor().getY(), zone.maxZ()),
                new BlockPos(zone.maxX(), room.floor().getY(), zone.maxZ()));
        boolean[] ticking = new boolean[corners.size()];
        FarChunks.awaitEntityTicking(helper, room.level(), corners, index -> ticking[index] = true);
        Runnable lit = SettlingRooms.requireLit(helper, room);
        return helper.startSequence().thenWaitUntil(() -> {
            for (boolean each : ticking) {
                expect(helper, each, "waiting for the chunks of the room's zone to tick entities");
            }
            SettlingRooms.requireLoaded(helper, room);
            lit.run();
        });
    }

    /**
     * In the Lattice (#928) a machine that runs is heard, for a Listener comes to it: a cold furnace and a parked pod
     * are not, and damped crystal across the one opening silences the hall and holds there, which felt does not.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void inTheLatticeOnlyAMachineThatRunsIsHeard(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 47, SettlingRooms.nobody(), 5);
        BlockPos furnace = room.floor().offset(-3, 1, -3);
        room.level().setBlock(furnace, Blocks.FURNACE.defaultBlockState(), 3);
        PodEntity[] pods = {null};
        whenLoaded(helper, room)
                .thenExecute(() -> {
                    PodEntity pod = TestEntities.create(PodRegistry.POD, room.level());
                    pod.setPos(Vec3.atBottomCenterOf(room.floor().offset(-2, 1, 2)));
                    room.level().addFreshEntity(pod);
                    pods[0] = pod;
                    expect(helper, heard(room).isEmpty(), "nothing runs, so nothing rings: %s", heard(room));
                    room.level()
                            .setBlock(
                                    furnace,
                                    Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.LIT, true),
                                    Block.UPDATE_CLIENTS);
                    expect(
                            helper,
                            heard(room).equals(List.of(new Heard(furnace, Kind.MACHINE))),
                            "the furnace burns and is heard, the parked pod is not: %s",
                            heard(room));
                    BlockState damped = OutpostRegistry.DAMPED_CRYSTAL.defaultBlockState();
                    room.level().setBlock(SettlingRooms.shaftFoot(room), damped, 3);
                    expect(helper, heard(room).isEmpty(), "damped crystal silences the hall: %s", heard(room));
                    Ratings lattice = DepthRatings.forLayer(5).orElseThrow();
                    expect(
                            helper,
                            BlockRatings.of(damped).meets(lattice)
                                    && !BlockRatings.of(felt()).meets(lattice),
                            "and holds at that depth, which felt does not");
                })
                .thenExecute(() -> pods[0].discard())
                .thenSucceed();
    }
}
