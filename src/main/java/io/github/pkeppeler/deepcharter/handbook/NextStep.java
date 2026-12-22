package io.github.pkeppeler.deepcharter.handbook;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * The step a finished step's popup names (ADR 0206): the first open one after it in its chapter, else the first open
 * one of the first chapter the player can read. A chapter the player cannot read in full is never named from.
 */
public final class NextStep {
    private NextStep() {}

    /**
     * The step to name after {@code finished}.
     *
     * @param chapters  the directive ids of each chapter, in handbook order
     * @param completed the directives the charter has completed, {@code finished} among them
     * @return the step to name, or empty when nothing readable is open
     */
    public static Optional<Identifier> after(
            List<List<Identifier>> chapters, Set<Identifier> completed, Identifier finished) {
        List<HandbookVisibility> visibility = HandbookVisibility.of(chapters, completed);
        for (int index = 0; index < chapters.size(); index++) {
            List<Identifier> chapter = chapters.get(index);
            if (chapter.contains(finished) && visibility.get(index) == HandbookVisibility.FULL) {
                Optional<Identifier> later = chapter.subList(chapter.indexOf(finished) + 1, chapter.size()).stream()
                        .filter(step -> !completed.contains(step))
                        .findFirst();
                if (later.isPresent()) {
                    return later;
                }
            }
        }
        for (int index = 0; index < chapters.size(); index++) {
            if (visibility.get(index) == HandbookVisibility.FULL) {
                Optional<Identifier> open = chapters.get(index).stream()
                        .filter(step -> !completed.contains(step))
                        .findFirst();
                if (open.isPresent()) {
                    return open;
                }
            }
        }
        return Optional.empty();
    }
}
