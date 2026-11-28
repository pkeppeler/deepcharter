package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;

/** Red-first stub of the wreck locator (#1676). */
public final class WreckLocator {
    private WreckLocator() {}

    public record Reading(boolean found, int dx, int dy, int dz) {
        public static final Reading NONE = new Reading(false, 0, 0, 0);

        public int metresAcross() {
            return 0;
        }

        public int metresDown() {
            return 0;
        }

        public int metresUp() {
            return 0;
        }

        public int bearingDegrees() {
            return 0;
        }

        public String compassPoint() {
            return "";
        }
    }

    public static Optional<Reading> reading(PodEntity pod) {
        return Optional.empty();
    }

    public static int reach(PodEntity pod) {
        return 0;
    }

    public static Reading locate(ServerLevel level, PodEntity pod) {
        return Reading.NONE;
    }
}
