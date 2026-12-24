package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.lang.reflect.Field;

/**
 * Lets a pod work the best scanner, for a test of tier 5: no chassis the game ships takes it. A pod is one entity on
 * the server and another on the client, so a test that looks at the client's too raises both.
 */
public final class TopScanner {
    private TopScanner() {}

    public static void allow(PodEntity pod) {
        Chassis of = pod.chassis();
        try {
            Field chassis = PodEntity.class.getDeclaredField("chassis");
            chassis.setAccessible(true);
            chassis.set(
                    pod, new Chassis(of.id(), of.seats(), ComponentTrack.SCANNER.maxTier(), of.width(), of.height()));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("could not raise the pod's tier cap", failure);
        }
    }
}
