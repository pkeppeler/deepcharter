package io.github.pkeppeler.deepcharter.scanner.explored;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

/** A client's side of what it is sent of its crew's explored ground (#2290), for tests with no client. */
public final class CrewView {
    private final List<Reading> readings = new ArrayList<>();
    private final Map<Long, short[]> cubes = new HashMap<>();
    private boolean whole;

    /** What a client holds that was sent {@code payloads}. */
    public static CrewView of(List<CrewCubesPayload> payloads) {
        CrewView view = new CrewView();
        payloads.forEach(view::receive);
        return view;
    }

    void receive(CrewCubesPayload payload) {
        if (payload.afresh()) {
            readings.clear();
            cubes.clear();
        }
        readings.addAll(payload.readings());
        payload.cubes().forEach(cube -> cubes.put(cube.section(), ExploredSection.unpack(cube.packed())));
        payload.gone().forEach(cubes::remove);
        whole = !payload.more();
    }

    /** Whether the last payload said that there is no more. */
    public boolean whole() {
        return whole;
    }

    /** What it was sent of the block at {@code pos}. */
    public Optional<Reading> at(BlockPos pos) {
        short[] cells = cubes.get(SectionPos.asLong(pos));
        int number = cells == null ? 0 : cells[ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())];
        return number == 0 ? Optional.empty() : Optional.of(readings.get(number - 1));
    }

    /** How many blocks of a cube it was sent. */
    long known(long section) {
        short[] cells = cubes.get(section);
        return cells == null ? 0 : known(cells);
    }

    static long known(short[] cells) {
        return IntStream.range(0, cells.length).filter(i -> cells[i] != 0).count();
    }

    public Set<Long> cubes() {
        return cubes.keySet();
    }
}
