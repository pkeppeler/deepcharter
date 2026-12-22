package io.github.pkeppeler.deepcharter.client.ui;

import java.util.function.Supplier;

/**
 * Reveals a text one letter at a time at a fixed rate. Pure logic with no game state, so the timing is testable
 * with explicit time steps. Every character counts as a letter, spaces included.
 */
public final class Typewriter {
    /** Guards against {@code 0.05 * 20} adding up to {@code 0.9999999}, which would hold a letter back a step. */
    private static final double EPSILON = 1e-9;

    /**
     * Called once per letter, in order, as the letter appears. A tick can reveal several letters (the tuned rate
     * is 2 per tick), so the hook can fire several times in a row: a sound consumer must throttle. The letter is
     * given so that a hook can stay silent for spaces.
     */
    @FunctionalInterface
    public interface LetterHook {
        void onLetter(int index, char letter);
    }

    private final Supplier<String> text;
    private final double lettersPerSecond;
    private final LetterHook hook;
    private double elapsed;
    private int revealed;

    public Typewriter(String text, double lettersPerSecond, LetterHook hook) {
        this(() -> text, lettersPerSecond, hook);
    }

    private Typewriter(Supplier<String> text, double lettersPerSecond, LetterHook hook) {
        if (lettersPerSecond <= 0) {
            throw new IllegalArgumentException("lettersPerSecond must be positive, got " + lettersPerSecond);
        }
        this.text = text;
        this.lettersPerSecond = lettersPerSecond;
        this.hook = hook;
    }

    /** A typewriter at the tuned rate, {@link CrtTuning#lettersPerSecond()}. */
    public Typewriter(String text, LetterHook hook) {
        this(text, CrtTuning.current().lettersPerSecond(), hook);
    }

    /**
     * A typewriter at the tuned rate whose text is asked for each time: a screen's greeting that changes while the
     * screen is open goes on typing from the letters already shown.
     */
    public static Typewriter of(Supplier<String> text, LetterHook hook) {
        return new Typewriter(text, CrtTuning.current().lettersPerSecond(), hook);
    }

    /** Moves time forward and reveals the letters it uncovers, firing the hook for each, in order. */
    // const-param: each caller passes its own SECONDS_PER_TICK, and tests advance by other amounts to step the reveal
    public void advance(double seconds) {
        if (seconds < 0) {
            throw new IllegalArgumentException("seconds must not be negative, got " + seconds);
        }
        elapsed += seconds;
        String now = text.get();
        int target = (int) Math.min(now.length(), Math.floor(elapsed * lettersPerSecond + EPSILON));
        while (revealed < target) {
            hook.onLetter(revealed, now.charAt(revealed));
            revealed++;
        }
    }

    public int revealed() {
        return revealed;
    }

    public boolean done() {
        return revealed >= text.get().length();
    }

    /** The part of the text revealed so far. */
    public String visible() {
        String now = text.get();
        return now.substring(0, Math.min(revealed, now.length()));
    }

    /** The whole text, revealed or not. */
    public String text() {
        return text.get();
    }
}
