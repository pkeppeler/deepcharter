package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Makes a test's own pod the Mole a player holds, without the hangar's record, which only the hangar writes. The
 * listener stays for the run, and answers only for the pods a test names.
 */
public final class TestHolders {
    private static final Set<Map.Entry<UUID, UUID>> HELD = ConcurrentHashMap.newKeySet();

    static {
        PodEvents.HELD_BY.register((pod, player) -> HELD.contains(Map.entry(pod.getUUID(), player)));
    }

    private TestHolders() {}

    public static void hold(PodEntity pod, UUID player) {
        HELD.add(Map.entry(pod.getUUID(), player));
    }
}
