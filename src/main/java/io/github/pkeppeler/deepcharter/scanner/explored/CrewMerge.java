package io.github.pkeppeler.deepcharter.scanner.explored;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Lays the maps of a player's crewmates over each other and leaves out what the player's own map says already, so a
 * crew that rode together costs next to nothing to send (#2290, ADR 0237). It holds the numbers one client was given
 * for the crew's readings. Used off the server thread, one job after another.
 */
final class CrewMerge {
    private final ReadingTable numbers = new ReadingTable();
    private int numbersSent;

    /**
     * One cube.
     *
     * @param own the player's own memory of it
     * @param crew each crewmate's that has one
     */
    record Cube(long section, Optional<Source> own, List<Source> crew) {}

    /** One player's memory of a cube, and the readings that its numbers name, from 1. */
    record Source(List<Reading> readings, ExploredSection.Snapshot cube) {
        private Memory unpacked() {
            return new Memory(readings, ExploredSection.unpack(cube.packed().get()));
        }
    }

    @SuppressWarnings("ArrayRecordComponent") // never compared
    private record Memory(List<Reading> readings, short[] cells) {
        @Nullable
        Reading at(int index) {
            return cells[index] == ReadingTable.UNKNOWN ? null : readings.get(cells[index] - 1);
        }
    }

    /** What goes to the client: the readings it has not had, and the cubes that add something. */
    record Merged(List<Reading> readings, List<ExploredCubesPayload.Cube> cubes) {}

    Merged merge(List<Cube> cubes) {
        List<ExploredCubesPayload.Cube> merged = new ArrayList<>();
        for (Cube cube : cubes) {
            merge(cube).ifPresent(packed -> merged.add(new ExploredCubesPayload.Cube(cube.section(), packed)));
        }
        List<Reading> all = numbers.inOrder();
        List<Reading> fresh = all.subList(numbersSent, all.size());
        numbersSent = all.size();
        return new Merged(fresh, merged);
    }

    /** What the crew adds to a cube, packed, or empty when that is nothing. */
    private Optional<byte[]> merge(Cube cube) {
        List<Memory> crew = cube.crew().stream().map(Source::unpacked).toList();
        Optional<Memory> own = cube.own().map(Source::unpacked);
        short[] cells = new short[ExploredSection.BLOCKS];
        boolean adds = false;
        for (int i = 0; i < cells.length; i++) {
            Reading theirs = null;
            for (Memory memory : crew) {
                Reading one = memory.at(i);
                if (one != null) {
                    theirs = theirs == null ? one : theirs.with(one);
                }
            }
            Reading mine = own.isPresent() ? own.get().at(i) : null;
            if (theirs != null && (mine == null || theirs.addsTo(mine))) {
                cells[i] = (short) numbers.number(theirs);
                adds = true;
            }
        }
        return adds ? Optional.of(ExploredSection.pack(cells)) : Optional.empty();
    }
}
