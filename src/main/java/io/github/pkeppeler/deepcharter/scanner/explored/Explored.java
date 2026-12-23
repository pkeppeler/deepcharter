package io.github.pkeppeler.deepcharter.scanner.explored;

/** Server entry point for the explored map (#2264), called from ScannerInit. */
public final class Explored {
    private Explored() {}

    public static void init() {
        ExploredMaps.init();
        ExploredRecorder.init();
    }
}
