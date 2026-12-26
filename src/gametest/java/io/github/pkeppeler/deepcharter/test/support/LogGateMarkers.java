package io.github.pkeppeler.deepcharter.test.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * The lines the run-log gate (gradle/log-gate.gradle.kts, #1561) reads for are still the ones Minecraft logs: each string of
 * log-gate-markers.txt is in the bytes of the class it names. A version bump that rewords one would otherwise blind the gate.
 */
public final class LogGateMarkers {
    private static final String LIST = "log-gate-markers.txt";

    private LogGateMarkers() {}

    public static void assertStillLogged() {
        List<String> entries = new String(read(LIST), StandardCharsets.UTF_8)
                .lines()
                .filter(line -> !line.isBlank() && !line.startsWith("#"))
                .toList();
        if (entries.isEmpty()) {
            throw new AssertionError(LIST + " lists no marker");
        }
        for (String entry : entries) {
            String[] fields = entry.split("\\s{2,}", 2);
            // ISO 8859-1 keeps each byte as one char, and these format strings are ASCII.
            String bytes = new String(read(fields[0].replace('.', '/') + ".class"), StandardCharsets.ISO_8859_1);
            if (!bytes.contains(fields[1])) {
                throw new AssertionError(fields[0] + " no longer holds the line the run-log gate reads for, \""
                        + fields[1] + "\": find its new wording and change " + LIST);
            }
        }
    }

    private static byte[] read(String resource) {
        try (InputStream in = LogGateMarkers.class.getClassLoader().getResourceAsStream(resource)) {
            return Objects.requireNonNull(in, resource).readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
