package io.github.pkeppeler.deepcharter.economy;

import java.util.function.IntToLongFunction;
import net.minecraft.resources.Identifier;

/** Something a charter pays for. It makes the {@link Price} that an account pays or goes into debt for. */
public sealed interface Cost extends EconomyEntry {
    /** What the money buys. The progression model has a rule for each, so a new kind does not compile until it has. */
    enum Kind {
        /** Kept, for every later dive: a part, a suit tier, a tool, the first restore of a bigger pod. */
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

        /** What a charter gets back when one it bought is taken from it. */
        public Refund refund() {
            return new Refund(this);
        }

        public Price price() {
            return new Price(this, 1, dollars);
        }

        /** As much of it as {@code account} dollars cover, for what is never owed. There has to be a dollar there. */
        public Price priceUpTo(long account) {
            if (account < 1) {
                throw new IllegalArgumentException("nothing of " + id + " can be paid from $" + account);
            }
            long paid = Math.min(account, dollars);
            return new Price(this, (double) paid / dollars, paid);
        }

        @Override
        public String toString() {
            return id.getPath();
        }
    }

    /** What a loss costs, by how many metres down it happened. */
    final class ByDepth implements Cost {
        private final Identifier id;
        private final IntToLongFunction at;

        ByDepth(Identifier id, IntToLongFunction at) {
            this.id = id;
            this.at = at;
        }

        @Override
        public Identifier id() {
            return id;
        }

        @Override
        public Kind kind() {
            return Kind.AFTER_LOSS;
        }

        /** The least it costs: at the surface. */
        @Override
        public long dollars() {
            return dollars(0);
        }

        public long dollars(int depth) {
            return at.applyAsLong(depth);
        }

        public Price price(int depth) {
            return new Price(this, 1, dollars(depth));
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
        private final long dollars;

        Rate(Identifier id, Kind kind, long dollars) {
            this.id = id;
            this.kind = kind;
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
