package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.economy.Economy;

/**
 * Server entry point for the transmission feature, called from DeepCharter. Issues: #62.
 * Each part of the feature registers itself from here, one line per part.
 */
public final class TransmissionInit {
    private TransmissionInit() {}

    public static void init() {
        Economy.load(Transmission.Bonus.class);
        TransmissionRegistry.register();
    }
}
