package io.github.pkeppeler.deepcharter.economy;

import net.minecraft.resources.Identifier;

/** Something a charter pays for. It makes the {@link Price} that an account pays or goes into debt for. */
public sealed interface Cost extends EconomyEntry {
    /** What the money buys. The progression model has a rule for each, so a new kind does not compile until it has. */
    enum Kind {
        /** Kept, and it makes later dives better or deeper: a part, a suit tier, the first restore of a bigger pod. */
        LASTING,
        /** Paid on dive after dive: fuel, hull repair, blasting charges. */
        RUNNING,
        /** A player can do without it: consumables, a repaint, a trip by pad. */
        CHOICE,
        /** What a mistake costs: a tug, a new Mole, a write-off, a restore. */
        AFTER_LOSS
    }

    Kind kind();

    /** A thing bought whole, one at a time. */
    final class Charge implements Cost {
        private final Identifier id;
        private final Kind kind;
        private final Often often;
        private final long dollars;

        Charge(Identifier id, Kind kind, Often often, long dollars) {
            this.id = id;
            this.kind = kind;
            this.often = often;
            this.dollars = dollars;
        }

        @Override
        public Identifier id() {
            return id;
        }

        @Override
        public Kind kind() {
            return kind;
        }

        @Override
        public long dollars() {
            return dollars;
        }

        // test-seam: the balance model, which is a test, reads every entry
        public Often often() {
            return often;
        }

        public Price price() {
            return new Price(this, 1, dollars);
        }

        @Override
        public String toString() {
            return id.getPath();
        }
    }

    /** A thing sold by a unit that a player can name: a litre, a hull point, a canister. */
    final class Rate implements Cost {
        private final Identifier id;
        private final Kind kind;
        private final String unit;
        private final long dollars;

        Rate(Identifier id, Kind kind, String unit, long dollars) {
            this.id = id;
            this.kind = kind;
            this.unit = unit;
            this.dollars = dollars;
        }

        @Override
        public Identifier id() {
            return id;
        }

        @Override
        public Kind kind() {
            return kind;
        }

        /** What one unit is, in English, for a message to a developer. */
        public String unit() {
            return unit;
        }

        @Override
        public long dollars() {
            return dollars;
        }

        public Price price(long units) {
            return price(units, 1);
        }

        /** What {@code units} cost where each costs {@code factor} times as much. */
        public Price price(long units, int factor) {
            return new Price(this, units, dollars * factor * units);
        }

        /** What {@code parts} cost where {@code whole} of them make one unit, rounded up to the dollar. */
        public Price priceOfParts(long parts, long whole) {
            return new Price(this, (double) parts / whole, Math.ceilDiv(parts * dollars, whole));
        }

        /** What a measured amount costs, rounded up to the dollar. */
        public Price priceOf(float units) {
            return new Price(this, units, (long) Math.ceil(units * dollars));
        }

        @Override
        public String toString() {
            return id.getPath();
        }
    }
}
