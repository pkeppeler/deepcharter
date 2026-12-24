package io.github.pkeppeler.deepcharter.scanner.explored;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The readings one player's map uses, each by a number from 1, so that a block costs a number and not a block state.
 * It only grows, and holds one entry for each different block a scanner has shown: a few hundred at most.
 */
final class ReadingTable {
    /** The number of a block that was never seen. */
    static final int UNKNOWN = 0;

    /** The highest number a section can hold. */
    static final int MAX = Short.MAX_VALUE;

    private final List<Reading> readings = new ArrayList<>();
    private final List<Reference2IntOpenHashMap<BlockState>> numbers = new ArrayList<>();

    ReadingTable() {
        for (int kind = 0; kind < Reading.Kind.values().length; kind++) {
            numbers.add(new Reference2IntOpenHashMap<>());
        }
    }

    /** The number of {@code reading}, given now if it has none. */
    int number(Reading reading) {
        Reference2IntOpenHashMap<BlockState> ofKind = numbers.get(reading.kind().ordinal());
        int number = ofKind.getInt(reading.state());
        if (number == UNKNOWN) {
            if (readings.size() >= MAX) {
                throw new IllegalStateException("an explored map holds at most " + MAX + " different readings");
            }
            readings.add(reading);
            number = readings.size();
            ofKind.put(reading.state(), number);
        }
        return number;
    }

    Reading reading(int number) {
        return readings.get(number - 1);
    }

    int size() {
        return readings.size();
    }

    /** The readings in number order, from 1. */
    List<Reading> inOrder() {
        return List.copyOf(readings);
    }
}
