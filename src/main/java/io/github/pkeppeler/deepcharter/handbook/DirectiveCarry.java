package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;

/**
 * How a saved set of completed directives reaches the directives this build ships, for both stores that hold one
 * ({@link HandbookProgressData}, {@link PersonalHandbookData}): a renamed id on every load (ADR 0047), and a step added
 * to a finished chapter once, when a store of the version before it is read (ADR 0107). Chapter 1's charter step
 * (#1585) is granted only in the personal store: a charter has always done it (ADR 0132). Chapter 7's lava loop (#1667)
 * is granted in both.
 */
final class DirectiveCarry {
    /** A directive whose id changed, by its old id: whoever completed the old one has completed the new one. */
    private static final Map<Identifier, Identifier> RENAMED =
            Map.of(welcome("mine_iron_ore"), welcome("gather_scrap"));

    /** Chapter 1 as version 1 stores knew it, before the charcoal step. */
    private static final Set<Identifier> CHAPTER_ONE_BEFORE_CHARCOAL = Set.of(
            welcome("gather_wood"),
            welcome("craft_crafting_table"),
            welcome("craft_stone_tools"),
            welcome("gather_scrap"),
            welcome("smelt_iron"),
            welcome("craft_scanner"),
            welcome("make_light"));

    /** Version 1 stores predate chapter 1's charcoal step: finishing the old chapter counts as doing it (#1423). */
    private static final Map<Identifier, Set<Identifier>> ADDED_AFTER_VERSION_1 =
            Map.of(welcome("smelt_charcoal"), CHAPTER_ONE_BEFORE_CHARCOAL);

    /** Chapter 1 as version 2 stores knew it, before the charter step (#1585). */
    private static final Set<Identifier> CHAPTER_ONE_BEFORE_THE_GATE = Stream.concat(
                    CHAPTER_ONE_BEFORE_CHARCOAL.stream(), Stream.of(welcome("smelt_charcoal")))
            .collect(Collectors.toUnmodifiableSet());

    /** Chapter 7 as the stores knew it before the lava loop: the hull repaired and the Deep Claim reached. */
    private static final Set<Identifier> CHAPTER_SEVEN_BEFORE_THE_LAVA_LOOP =
            Set.of(stayingSafe("repair_hull"), stayingSafe("reach_deep_claim"));

    /** The lava loop's steps (#1667), in the order the chapter lists them. */
    private static final List<Identifier> LAVA_LOOP =
            List.of(stayingSafe("fit_hopper"), stayingSafe("fuse_brick"), stayingSafe("line_slab"));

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

    /** {@code completed} as a version 1 store saved it, read as this build's: renamed, then given the steps added. */
    static List<Identifier> fromVersion1(List<Identifier> completed) {
        Set<Identifier> carried = renamed(completed);
        ADDED_AFTER_VERSION_1.forEach((added, chapter) -> {
            if (carried.containsAll(chapter)) {
                carried.add(added);
            }
        });
        return List.copyOf(carried);
    }

    /**
     * A version 2 personal store read as version 3: a player who finished chapter 1 on no charter before #1585 has done
     * its new first step too, so the chapter does not reopen for them (ADR 0132).
     */
    static List<Identifier> beforeTheGate(List<Identifier> completed) {
        Set<Identifier> carried = renamed(completed);
        if (carried.containsAll(CHAPTER_ONE_BEFORE_THE_GATE)) {
            carried.add(HandbookProgress.JOIN_CHARTER);
        }
        return List.copyOf(carried);
    }

    /**
     * A store saved before #1667, read as this build's: a crew that finished chapter 7 as it was has gone past where the
     * lava loop's steps teach, and has done them, so the chapter does not reopen (ADR 0107).
     */
    static List<Identifier> beforeTheLavaLoop(List<Identifier> completed) {
        Set<Identifier> carried = renamed(completed);
        if (carried.containsAll(CHAPTER_SEVEN_BEFORE_THE_LAVA_LOOP)) {
            carried.addAll(LAVA_LOOP);
        }
        return List.copyOf(carried);
    }

    private static Identifier stayingSafe(String directive) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/staying_safe/" + directive);
    }

    private static Identifier welcome(String directive) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/welcome/" + directive);
    }
}
