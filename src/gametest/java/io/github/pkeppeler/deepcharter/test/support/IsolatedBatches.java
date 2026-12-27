package io.github.pkeppeler.deepcharter.test.support;

/**
 * Batches of one test each, for a test whose subject is a world-global drain ({@code LayerStructures.drawPending}) that any test
 * firing a chunk load, {@code BEGUN} or {@code SERVER_STARTED} also runs. Tests of one batch run together and batches run one after
 * another, so a test in a batch of its own is the only one that can draw the chunks it waits on, and it cannot pass for another's work.
 */
public final class IsolatedBatches {
    public static final String STRUCTURE_DRAIN_SWAP = "deepcharter-test:isolated_structure_drain_swap";
    public static final String STRUCTURE_DRAIN_STARTED = "deepcharter-test:isolated_structure_drain_started";
    public static final String STRUCTURE_DRAIN_BEGUN = "deepcharter-test:isolated_structure_drain_begun";

    /**
     * A test that fills a level's whole band of figures ({@code maxPerBand}): every figure test of that level, in any
     * class, sees the
     * band full while it runs, so none of them can share its batch (#1694). It is a batch of its own.
     */
    public static final String FIGURE_BAND_CAP = "deepcharter-test:isolated_figure_band_cap";

    /**
     * A batch of its own for the test that turns {@code spawn_mobs}, the whole server's rule, on for its own drilling
     * (#921).
     */
    public static final String LIMPET_CADENCE = "deepcharter-test:isolated_limpet_cadence";

    /** The same for the test that digs by hand (#921). */
    public static final String LIMPET_DIGGING = "deepcharter-test:isolated_limpet_digging";

    /** The same for the test of where Listeners stand (#928). */
    public static final String LISTENER_STANDS = "deepcharter-test:isolated_listener_stands";

    /** The same for the digs that count how often one wakes (#928). */
    public static final String LISTENER_DIGS = "deepcharter-test:isolated_listener_digs";

    public static final String LISTENER_COST = "deepcharter-test:isolated_listener_cost";

    /** The same for the test that also turns the whole server Peaceful (#921). */
    public static final String LIMPET_PEACEFUL = "deepcharter-test:isolated_limpet_peaceful";

    private IsolatedBatches() {}
}
