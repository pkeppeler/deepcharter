package io.github.pkeppeler.deepcharter.playlog;

/** Server entry point of the play log, called from DeepCharter (#2317). */
public final class PlayLogInit {
    private PlayLogInit() {}

    public static void init() {
        PlayLog.init();
    }
}
