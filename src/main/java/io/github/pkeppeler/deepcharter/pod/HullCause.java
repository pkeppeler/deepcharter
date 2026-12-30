package io.github.pkeppeler.deepcharter.pod;

/**
 * What took hull off a pod (#1675), named in the server log when the hull runs out, so a wreck can be explained. Every
 * hull loss in the game goes through {@link HullLosses#take} with one of these.
 */
public enum HullCause {
    LAVA("lava"),
    HARD_LANDING("hard landing"),
    GAS_BLAST("gas blast"),
    CRUST_SQUEEZE("grained crust squeeze"),
    CRUST_SKATE("grained crust skate"),
    CRUST_BORE("boring floor crust"),
    CUTTER_HEAT("rock cutter heat"),
    HOT_ROCK("boring hot rock"),
    SPORES("drifter spores"),
    CHARGE("charge blast"),
    HUSH("the Hush's grip"),
    COLLISION("collision with a pod of its charter"),
    LIMPETS("water pressing in at limpets"),
    LISTENERS("Listeners' cuts"),
    UNDERTOW("the Undertow"),
    GREAT_LISTENER("the Great Listener's strikes"),
    SCAB_CRUST("fresh Scab crust");

    private final String words;

    HullCause(String words) {
        this.words = words;
    }

    /** The cause in plain words, as the log line says it. */
    public String words() {
        return words;
    }
}
