package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;

/**
 * Server entry point for the creature feature, called from DeepCharter. Issues: #83.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class CreatureInit {
    private CreatureInit() {}

    public static void init() {
        CreatureRegistry.register();
        LamplessFigures.init();
        Drifters.init();
        DrifterAlarm.init();
        SporeClouds.init();
        DrawSources.init();
        FootGrips.init();
        Tallies.init();
        Hush.init();
        Limpets.init();
        Listeners.init();
        Undertow.init();
        GreatListener.init();
        ScabCrust.init();
        Scabs.init();
        HeldFlag.init();
        BossFightFlag.init();
    }
}
