package io.github.pkeppeler.deepcharter.test.support;

/** Implemented on {@code GameTestSequence} by {@code GameTestSequenceMixin}: how far a sequence has got. */
public interface SequenceProgress {
    /** Steps that have run and passed. */
    int deepcharter$ran();

    /** Steps still to run, the one the sequence is waiting at included. */
    int deepcharter$pending();

    /** Marks a sequence that is meant to be unfinished when its test succeeds. */
    void deepcharter$watch();

    boolean deepcharter$watches();
}
