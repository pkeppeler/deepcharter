package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.pad.TestPads;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes.Hall;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for pad arrivals beside the hole a pod leaves in a hall's floor (#2355): whatever pod has gone
 * down, every pod still finds a spot by a plate in any place the rules allow, and stays where it is put.
 */
public class PadLandingTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    /** Ticks a landed pod is watched for sliding or tipping in. */
    private static final int REST_TICKS = 60;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400 + 3 * REST_TICKS;
    private static final List<EntityType<PodEntity>> PODS =
            List.of(PodRegistry.POD, PodRegistry.PROSPECTOR, PodRegistry.BADGER, PodRegistry.HAULER);

    /** The holes by low and high cell from the middle: none, a Prospector's, a Badger's four, and two Badgers'. */
    private static final int[][] HOLES = {
        {1, 1, 0, 0}, {-1, -1, 1, 1}, {-1, -1, 2, 2}, {-2, -1, 1, 2}, {-1, -2, 2, 1}, {-2, -2, 1, 1}, {-2, -2, 2, 2}
    };

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void everyPodFindsASpotByEveryPlateWhateverHoleIsOpenAndRestsThere(GameTestHelper helper) {
        Hall hall = SuitScenes.stageHall(helper, 1, 8260, "pad-landing");
        // Where each kind of pod arrives with the widest hole open, the last of HOLES.
        Map<EntityType<PodEntity>, Vec3> last = new HashMap<>();
        GameTestSequence sequence = SuitScenes.hallSequence(helper, hall);
        sequence.thenExecute(() -> SuitScenes.withFreshOutposts(hall, () -> {
            Outpost outpost = hall.build();
            List<BlockPos> plates = BlockPos.betweenClosedStream(
                            hall.floor().offset(-4, 1, -4), hall.floor().offset(4, 1, 4))
                    .filter(pos -> hall.level().getBlockState(pos).isAir() && TestPads.maySet(hall.player(), pos))
                    .map(BlockPos::immutable)
                    .toList();
            expect(helper, plates.size() > 10, "the rules leave places for a plate: %s", plates);
            // The owner stands in the hall after the build, and nobody lands on a person.
            hall.mock()
                    .teleportTo(hall.level(), Vec3.atBottomCenterOf(hall.floor().above(9)), 0f, 0f);
            for (int[] hole : HOLES) {
                open(hall, hole);
                for (EntityType<PodEntity> type : PODS) {
                    PodEntity pod = TestEntities.create(type, hall.level());
                    for (BlockPos plate : plates) {
                        Optional<Vec3> spot = TestPads.arrival(hall.level(), pod, plate, outpost);
                        expect(
                                helper,
                                spot.isPresent(),
                                "a %s finds no spot by the plate at %s with the hole %s open",
                                pod.chassis().id(),
                                plate.subtract(hall.floor()),
                                Arrays.toString(hole));
                        last.put(type, spot.orElseThrow());
                    }
                }
            }
        }));
        for (EntityType<PodEntity> type : PODS) {
            PodEntity pod = TestEntities.create(type, hall.level());
            sequence.thenExecute(() -> {
                        pod.setPos(Objects.requireNonNull(last.get(type), "every kind found a spot"));
                        hall.level().addFreshEntity(pod);
                    })
                    .thenExecuteAfter(REST_TICKS, () -> {
                        Vec3 spot = Objects.requireNonNull(last.get(type), "every kind found a spot");
                        expect(
                                helper,
                                pod.onGround() && pod.position().distanceTo(spot) < 0.05,
                                "a %s put down at %s rests there, it is at %s",
                                pod.chassis().id(),
                                spot,
                                pod.position());
                        pod.discard();
                    });
        }
        sequence.thenSucceed();
    }

    /** Lays the floor whole and opens {@code hole} in it. */
    private static void open(Hall hall, int[] hole) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean gap = dx >= hole[0] && dz >= hole[1] && dx <= hole[2] && dz <= hole[3];
                hall.level()
                        .setBlock(
                                hall.floor().offset(dx, 0, dz),
                                (gap ? Blocks.AIR : Blocks.STONE).defaultBlockState(),
                                3);
            }
        }
    }
}
