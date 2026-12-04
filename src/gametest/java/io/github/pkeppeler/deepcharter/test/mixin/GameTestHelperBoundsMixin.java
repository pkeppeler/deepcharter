package io.github.pkeppeler.deepcharter.test.mixin;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import net.minecraft.core.BlockPos;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fails a server GameTest that sets a block through its helper outside its own structure (#1889). The runner reuses
 * the same grid for every batch and clears only each test's structure and padding, so a block set past them stays
 * there and lands in whatever test the next batch builds on it. A case that needs more room asks for a larger
 * structure. Only the helper's {@code setBlock} is checked: a write straight to the level is also how a test stages
 * at a far site of the shared worlds, which {@code TestSites} guards instead.
 */
@Mixin(value = GameTestHelper.class, remap = false)
public abstract class GameTestHelperBoundsMixin {
    /**
     * The test-id prefixes of the classes that already set blocks past their structure when the guard came in, mostly
     * a 9 by 9 floor on an 8 by 8 structure. Temporary: #1895 keeps each inside its own and deletes this list.
     */
    @Unique
    private static final Set<String> LEAKS = Set.of(
            "founding_mole_hangar_test_",
            "fuel_pump_test_",
            "handbook_chapters_six_to_nine_test_",
            "hangar_foreign_wreck_test_",
            "lava_shield_test_",
            "layer_terrain_test_",
            "mole_slot_test_",
            "move_parts_test_",
            "pod_coat_test_",
            "pod_dismount_test_",
            "pod_heat_shield_test_",
            "pod_lights_test_",
            "pod_lining_test_",
            "pod_sync_test_",
            "prospector_chassis_test_",
            "regolith_fall_test_",
            "rescue_tug_hangar_test_",
            "rescue_tug_test_",
            "terminal_pod_pick_test_");

    @Shadow
    @Final
    private GameTestInfo testInfo;

    @Inject(
            method =
                    "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutside(BlockPos relative, BlockState state, CallbackInfo ci) {
        deepcharter$requireInside(relative, state);
    }

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/Direction;)V",
            at = @At("HEAD"))
    private void deepcharter$refuseOutsideFacing(
            BlockPos relative, BlockState state, Direction facing, CallbackInfo ci) {
        deepcharter$requireInside(relative, state);
    }

    @Unique
    private void deepcharter$requireInside(BlockPos relative, BlockState state) {
        GameTestHelper helper = (GameTestHelper) (Object) this;
        if (helper.getBounds().contains(Vec3.atCenterOf(helper.absolutePos(relative)))) {
            return;
        }
        String test = testInfo.id().getPath();
        if (LEAKS.stream().noneMatch(test::startsWith)) {
            throw failure(
                    helper,
                    "setBlock(%s, %s) is outside the test's structure %s: the runner never clears it, so it lands in a"
                            + " later batch's test; give the test a structure large enough",
                    relative,
                    state,
                    helper.getRelativeBounds());
        }
    }
}
