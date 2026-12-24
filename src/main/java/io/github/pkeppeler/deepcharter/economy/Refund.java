package io.github.pkeppeler.deepcharter.economy;

import java.util.List;

/**
 * What a charter gets back for a thing it bought and that was taken from it: all it cost. Only a {@link Cost.Charge}
 * makes one, for one of it, so no reward can be paid this way.
 */
public final class Refund implements Payment {
    private final Part part;

    Refund(Cost.Charge charge) {
        this.part = new Part(charge, 1, charge.dollars());
    }

    @Override
    public List<Part> parts() {
        return List.of(part);
    }

    @Override
    public String toString() {
        return "refund of $" + dollars() + " " + part;
    }
}
