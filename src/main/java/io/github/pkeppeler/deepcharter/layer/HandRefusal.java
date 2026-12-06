package io.github.pkeppeler.deepcharter.layer;

/**
 * Why a hand cannot break a block at all (#1647, ADR 0131), with the two ways it is said: a chat line the first time a
 * session, and a short hint that the crosshair readout shows and the action bar echoes on a refused swing.
 */
public enum HandRefusal {
    /** A crust or Company rock, which no hand tool cuts. */
    POD_ONLY("deepcharter.layer.pod_only.refused", "hint.deepcharter.pod_drill_only"),
    /** Buried scrap (#1959), which only a pod's drill frees: a charge shatters it. */
    POD_DRILL_ONLY("deepcharter.layer.buried_scrap.refused", "hint.deepcharter.buried_scrap_pod_drill"),
    /** Rock below layer 1 and a tool that is no drill, or no tool at all. */
    TOO_HARD("deepcharter.layer.hand.too_hard", "hint.deepcharter.too_hard_by_hand"),
    /** Rock below the held drill's reach, which a better drill reaches. */
    BEYOND_DRILL("deepcharter.layer.hand.beyond_drill", "hint.deepcharter.beyond_drill"),
    /** Rock below every drill's reach: only a pod cuts it. */
    BEYOND_EVERY_DRILL("deepcharter.layer.hand.beyond_every_drill", "hint.deepcharter.beyond_every_drill");

    private final String chat;
    private final String hint;

    HandRefusal(String chat, String hint) {
        this.chat = chat;
        this.hint = hint;
    }

    /** The lang key of the chat line, said once a session. */
    public String chat() {
        return chat;
    }

    /** The lang key of the short hint: the readout's, and the action bar's on a refused swing. */
    public String hint() {
        return hint;
    }
}
