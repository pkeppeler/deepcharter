package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Server GameTests for the fuel can the Haul Road's hauler gives (#2200). */
public class FuelCanTest {
    @GameTest
    public void theCanFillsStrandedPodAndIsUsedUp(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = pod(helper);
        pod.setFuel(0);
        pod.setStranded(true);
        MockPlayer pourer = MockPlayers.join(helper, "can-pourer");
        pourer.player().setGameMode(GameType.SURVIVAL);
        pourer.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(FuelRegistry.FUEL_CAN));

        UseEntity.on(pourer.player(), level, InteractionHand.MAIN_HAND, pod);

        // A stock Mole's tank is the can's own 10 litres, so full.
        float full = PodTuning.DEFAULT.shell().fullFuel();
        expect(helper, pod.fuel() == full, "the pod holds %s of %s", pod.fuel(), full);
        expect(helper, !pod.stranded(), "the pod is still stranded");
        expect(helper, pourer.player().getItemInHand(InteractionHand.MAIN_HAND).isEmpty(), "the can was not used up");
        helper.succeed();
    }

    @GameTest
    public void aPodWithTenLitresLeavesTheCanInTheHand(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = pod(helper);
        pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
        MockPlayer pourer = MockPlayers.join(helper, "can-keeper");
        pourer.player().setGameMode(GameType.SURVIVAL);
        pourer.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(FuelRegistry.FUEL_CAN));

        InteractionResult result = UseEntity.on(pourer.player(), level, InteractionHand.MAIN_HAND, pod);

        expect(
                helper,
                pourer.player().getItemInHand(InteractionHand.MAIN_HAND).is(FuelRegistry.FUEL_CAN),
                "a full pod took the can (%s)",
                result);
        helper.succeed();
    }

    private static PodEntity pod(GameTestHelper helper) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, helper.getLevel());
        pod.setPos(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
        return pod;
    }
}
