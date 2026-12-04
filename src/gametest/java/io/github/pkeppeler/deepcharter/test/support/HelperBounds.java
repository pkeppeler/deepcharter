package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Fails a server GameTest that sets a block through its helper outside its own structure (#1889), called by
 * {@code GameTestHelperBoundsMixin} before each of the helper's {@code setBlock}s. The runner reuses the same grid for
 * every batch and clears only each test's structure and padding, so a block set past them stays there and lands in
 * whatever test the next batch builds on it. Only the helper's {@code setBlock} is checked: a write straight to the
 * level is also how a test stages at a far site of the shared worlds, which {@code TestSites} guards instead.
 * {@code HelperBoundsTest} shows that it fires.
 */
public final class HelperBounds {
    /**
     * The test-id prefixes of the classes that already set blocks past their structure when the guard came in, each a
     * floor or pad a block or two wider than its 8 by 8 structure. Temporary: #1895 keeps each inside its own and
     * deletes this list.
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
        if (helper.getBounds().contains(Vec3.atCenterOf(helper.absolutePos(relative)))) {
            return;
        }
        if (LEAKS.stream().noneMatch(test::startsWith)) {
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
