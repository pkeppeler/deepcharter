package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.transmission.TransmissionLogPayload;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.List;
import net.minecraft.resources.Identifier;

/** Transmission payloads for a charter with no members named and no deaths, as a test of the screen wants them. */
public final class Payloads {
    private Payloads() {}

    public static TransmissionPayload transmission(Identifier id, String charter, String director) {
        return transmission(id, charter, director, 0);
    }

    public static TransmissionPayload transmission(Identifier id, String charter, String director, int filed) {
        return new TransmissionPayload(id, charter, director, filed, 0, List.of(), 0);
    }

    public static TransmissionLogPayload log(List<Identifier> received, String charter, String director) {
        return new TransmissionLogPayload(received, charter, director, 0, List.of());
    }
}
