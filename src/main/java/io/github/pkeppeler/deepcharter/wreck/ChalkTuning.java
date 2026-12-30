package io.github.pkeppeler.deepcharter.wreck;

/**
 * Tunables for Roz's chalk on the siphon pipes ({@link SiphonChalk}), read as {@code ChalkTuning.DEFAULT.thing()}.
 *
 * @param lookTicks ticks between two looks round each player
 * @param near      blocks from a pipe within which whoever sees it reads its chalk
 * @param apart     blocks from the last pipe that a player read to the next that says something: a river has many
 * @param again     ticks away from the last pipe after which it says it again to somebody who comes back
 * @param keeps     ticks after the last pipe that a player read for which their objective line keeps the way
 * @param close     metres under which it says no figure
 * @param tow       metres past which it says to bring a Hauler: a rescue tug is a poor tow that far (ADR 0315)
 */
public record ChalkTuning(int lookTicks, int near, int apart, int again, int keeps, int close, int tow) {
    public static final ChalkTuning DEFAULT = new ChalkTuning(20, 16, 200, 1_200, 12_000, 100, 500);

    public ChalkTuning {
        if (lookTicks < 1 || again < 1 || keeps < again || near < 1 || apart < near || close >= tow) {
            throw new IllegalArgumentException("chalk is looked for now and then, near a pipe, and says close by"
                    + " before it asks for a Hauler: " + lookTicks + ", " + again + ", " + keeps + ", " + near + ", "
                    + apart + ", "
                    + close + ", "
                    + tow);
        }
    }
}
