package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.BrickworksFuseBox;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2206: a pilot who only holds the drill has the Brickworks' fuse by the second row of the Deep
 * Claim, and finds its box lit in the wall of the bore first. The world's Brickworks is shut, as a new world's is.
 */
public class BrickworksFuseBoxTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1000;
    private static final int Z = 3400;
    /** Rows of Stone Benches the pod bores through before the Deep Claim. */
    private static final int ABOVE = 2;
    /** Rows of the Deep Claim by which the fuse must be in the pack. */
    private static final int BY_ROW = 2;

    @GameTest(maxTicks = MAX_TICKS)
    public void aStraightDownPilotHasTheFuseAsTheDrillEntersTheDeepClaim(GameTestHelper helper) {
        drillDown(helper, 9800, "fuse-finder", ItemStack.EMPTY);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotWhoAlreadyHasTheFuseIsShownNoBox(GameTestHelper helper) {
        drillDown(helper, 9864, "fuse-holder", new ItemStack(Building.BRICKWORKS.fuse()));
    }

    private static void drillDown(GameTestHelper helper, int x, String name, ItemStack held) {
        ServerLevel level = TestLayers.level(helper, 1);
        int deepTop = TestLayers.zoneSpan(CampaignBands.ofLayer(1), 2).high();
        int floor = deepTop + 1 + ABOVE;
        RoomCarver.carve(level, x - 4, x + 3, deepTop - 8, floor - 1, Z - 4, Z + 4, Blocks.STONE);
        RoomCarver.carve(level, x - 4, x + 3, floor, floor + 6, Z - 4, Z + 4, Blocks.AIR);
        boolean fresh = held.isEmpty();
        MockPlayer pilot = MockPlayers.join(helper, name);
        Vec3 at = new Vec3(x, floor, Z + 1);
        pilot.teleportTo(level, at, 0f, 0f);
        PodEntity[] pods = new PodEntity[1];
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(at), () -> {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(at);
            level.addFreshEntity(pod);
            if (!held.isEmpty()) {
                pilot.player().getInventory().add(held);
            }
            if (!pilot.player().startRiding(pod)) {
                throw failure(helper, "the pilot could not mount the pod");
            }
            pilot.setInput(SPRINT);
            pods[0] = pod;
        });
        boolean[] boxSeen = {false};
        TestTicks.each(helper, () -> {
            PodEntity pod = pods[0];
            if (pod == null) {
                return;
            }
            boolean box = boxes(level, x, deepTop, floor) > 0;
            boxSeen[0] |= box;
            boolean fuse = pilot.player().getInventory().contains(stack -> stack.is(Building.BRICKWORKS.fuse()));
            if (fresh && box && pod.getY() > deepTop + 1.5) {
                throw failure(helper, "a box above the Deep Claim, pod at %s", pod.position());
            }
            // The floor of the pod's bore: BY_ROW rows into the Deep Claim.
            if (pod.onGround() && pod.getY() <= deepTop + 1 - BY_ROW - 1 + 0.1) {
                if (fresh && !(fuse && boxSeen[0])) {
                    throw failure(helper, "rows %s in: box seen %s, fuse in the pack %s", BY_ROW, boxSeen[0], fuse);
                }
                if (!fresh && boxSeen[0]) {
                    throw failure(helper, "a pilot who has the fuse was shown a box");
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    private static int boxes(ServerLevel level, int x, int deepTop, int floor) {
        int found = 0;
        for (BlockPos pos : BlockPos.betweenClosed(x - 4, deepTop - 8, Z - 4, x + 3, floor, Z + 4)) {
            if (level.getBlockState(pos).is(BrickworksFuseBox.BLOCK)) {
                found++;
            }
        }
        return found;
    }
}
