package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Fails a server GameTest that sets a block through its helper outside its own structure (#1889): the runner reuses
 * one grid for every batch and clears only each test's structure, so a stray block lands in a later batch's test.
 * Called by {@code GameTestHelperBoundsMixin}. Writes straight to the level are not checked: {@code TestSites} guards
 * the far sites.
 */
public final class HelperBounds {
    /**
     * Test-id prefixes of the classes that set blocks past their structure when the guard came in. Temporary: #1895
     * keeps each inside its own and deletes this list.
     */
    public static final Set<String> LEAKS = Set.of(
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

    private HelperBounds() {}

    /** Throws if {@code relative} lies outside the structure of {@code helper}'s test, {@code test} its id's path. */
    public static void requireInside(GameTestHelper helper, String test, BlockPos relative, BlockState state) {
        boolean inside = helper.getBounds().contains(Vec3.atCenterOf(helper.absolutePos(relative)));
        if (!inside && LEAKS.stream().noneMatch(test::startsWith)) {
            throw failure(
                    helper,
                    "setBlock(%s, %s) is outside the test's structure %s: the runner never clears it, so it lands in a"
                            + " later batch's test; keep the write inside, or give the test a structure large enough",
                    relative,
                    state,
                    helper.getRelativeBounds());
        }
    }
}
