package io.github.pkeppeler.deepcharter.test.support;

import net.minecraft.server.level.ThreadedLevelLightEngine;

/**
 * Stops a light engine publishing: {@code deepcharter$hold} waits for the run in progress, if any, and keeps the next
 * from starting until {@code deepcharter$release}, both on the same thread. Tasks queue as they do. Never hold across
 * a tick, or over a synchronous chunk load: that load waits for the light thread. {@code LightThreadHoldMixin} makes
 * every engine one.
 */
public interface LightThreadHold {
    void deepcharter$hold();

    /** Releases the hold, if the calling thread has it. */
    void deepcharter$release();

    static LightThreadHold of(ThreadedLevelLightEngine engine) {
        return (LightThreadHold) engine;
    }
}
