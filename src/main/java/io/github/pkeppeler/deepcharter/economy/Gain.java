package io.github.pkeppeler.deepcharter.economy;

import net.minecraft.resources.Identifier;

/** Something a charter is paid for. It makes the {@link Income} that an account takes in. */
public sealed interface Gain extends EconomyEntry {
    /** A sum paid whole: a bonus, a reward, a bounty. */
    final class Payout implements Gain {
        private final Identifier id;
        private final Often often;
        private final long dollars;

        Payout(Identifier id, Often often, long dollars) {
            this.id = id;
            this.often = often;
            this.dollars = dollars;
        }

        @Override
        public Identifier id() {
            return id;
        }

        @Override
        public long dollars() {
            return dollars;
        }

        public Often often() {
            return often;
        }

        public Income income() {
            return new Income(dollars);
        }

        @Override
        public String toString() {
            return id.getPath();
        }
    }

    /** An item that a terminal buys, as many as a player brings. */
    final class Ware implements Gain {
        private static final int WHOLE = 100;

        private final Identifier id;
        private final long dollars;

        Ware(Identifier id, long dollars) {
            this.id = id;
            this.dollars = dollars;
        }

        @Override
        public Identifier id() {
            return id;
        }

        @Override
        public long dollars() {
            return dollars;
        }

        public Income income(int count) {
            return income(count, WHOLE);
        }

        /** What {@code count} bring where one sells for {@code percent} of its price, rounded down for each. */
        // const-param: the outpost pump and the ore processor vary it in the next commits of #2315
        public Income income(int count, int percent) {
            if (count < 0 || percent < 1 || percent > WHOLE) {
                throw new IllegalArgumentException(
                        this + ": no sale of " + count + " at " + percent + "% of the price");
            }
            return new Income(dollars * percent / WHOLE * count);
        }

        @Override
        public String toString() {
            return id.getPath();
        }
    }
}
