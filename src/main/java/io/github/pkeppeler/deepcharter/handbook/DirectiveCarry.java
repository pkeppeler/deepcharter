package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * How a saved set of completed directives reaches the directives this build ships, for both stores that hold one
 * ({@link HandbookProgressData}, {@link PersonalHandbookData}): a renamed id on every load (ADR 0047), and a step added
 * to a finished chapter once, when a store of the version before it is read.
 */
final class DirectiveCarry {
    /** A directive whose id changed, by its old id: whoever completed the old one has completed the new one. */
    private static final Map<Identifier, Identifier> RENAMED =
            Map.of(welcome("mine_iron_ore"), welcome("gather_scrap"));

    /** Version 1 stores predate chapter 1's charcoal step: finishing the old chapter counts as doing it (#1423). */
    private static final Map<Identifier, Set<Identifier>> ADDED_AFTER_VERSION_1 = Map.of(
            welcome("smelt_charcoal"),
            Set.of(
                    welcome("gather_wood"),
                    welcome("craft_crafting_table"),
                    welcome("craft_stone_tools"),
                    welcome("gather_scrap"),
                    welcome("smelt_iron"),
                    welcome("craft_scanner"),
                    welcome("make_light")));

    /**
     * Version 2 stores predate chapter 7's lava loop (#1667): a crew that finished the old chapter, the hull repaired
     * and the Deep Claim reached, has gone past where the steps teach and is not sent back for them.
     */
    private static final Map<Identifier, Set<Identifier>> ADDED_AFTER_VERSION_2 = lavaLoop();

    /** The steps added after each version, by the version they came after; a store of version n gets entry n and on. */
    private static final List<Map<Identifier, Set<Identifier>>> ADDED_AFTER =
            List.of(ADDED_AFTER_VERSION_1, ADDED_AFTER_VERSION_2);

    private DirectiveCarry() {}

    /** {@code completed}, in order, with the new id of each renamed one it holds added after it. */
    static Set<Identifier> renamed(Collection<Identifier> completed) {
        Set<Identifier> carried = new LinkedHashSet<>(completed);
        RENAMED.forEach((old, renamed) -> {
            if (carried.contains(old)) {
                carried.add(renamed);
            }
        });
        return carried;
    }

    /**
     * {@code completed} as a store of {@code version} saved it, read as this build's: renamed, then given each step
     * added since whose chapter, as it was before the step, it had finished.
     */
    static List<Identifier> fromVersion(int version, List<Identifier> completed) {
        Set<Identifier> carried = renamed(completed);
        for (Map<Identifier, Set<Identifier>> added : ADDED_AFTER.subList(version - 1, ADDED_AFTER.size())) {
            added.forEach((step, chapter) -> {
                if (carried.containsAll(chapter)) {
                    carried.add(step);
                }
            });
        }
        return List.copyOf(carried);
    }

    private static Map<Identifier, Set<Identifier>> lavaLoop() {
        Set<Identifier> chapter = Set.of(stayingSafe("repair_hull"), stayingSafe("reach_deep_claim"));
        Map<Identifier, Set<Identifier>> added = new LinkedHashMap<>();
        for (String step : List.of("fit_hopper", "fuse_brick", "line_slab")) {
            added.put(stayingSafe(step), chapter);
        }
        return Collections.unmodifiableMap(added);
    }

    private static Identifier stayingSafe(String directive) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/staying_safe/" + directive);
    }

    private static Identifier welcome(String directive) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/welcome/" + directive);
    }
}
