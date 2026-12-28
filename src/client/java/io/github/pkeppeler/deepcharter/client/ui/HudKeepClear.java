package io.github.pkeppeler.deepcharter.client.ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;

/**
 * The parts of the HUD that a popup must never cover. Each HUD part registers a {@link Source} from its own init, next to the code
 * that draws it, so a part drawn somewhere new moves its rectangle with it and a popup that places itself with {@link #rects} stays
 * clear of it.
 */
public final class HudKeepClear {
    private static final List<Source> SOURCES = new ArrayList<>();
    /** The parts that step aside for a part that places itself ({@link #yields}). */
    private static final Set<Source> YIELDING = new HashSet<>();

    /** The boxes of the parts at the left that chat is moved right of ({@link #register(Source, Source)}). */
    private static final List<Source> BESIDE_CHAT = new ArrayList<>();

    private HudKeepClear() {}

    /** A rectangle of the GUI, in GUI pixels, and what it is, for a failure that names the thing a popup would cover. */
    public record Rect(String what, int x, int y, int width, int height) {
        public int right() {
            return x + width;
        }

        public int bottom() {
            return y + height;
        }

        /** Whether the two share at least a pixel; rectangles that only touch do not. */
        public boolean overlaps(Rect other) {
            return x < other.right() && other.x < right() && y < other.bottom() && other.y < bottom();
        }

        /** This rectangle with {@code by} more on every side. */
        public Rect grow(int by) {
            return new Rect(what, x - by, y - by, width + 2 * by, height + 2 * by);
        }
    }

    /** One HUD part's rectangles on a GUI of the given size, as it draws on it now; adds nothing when it draws nothing. */
    @FunctionalInterface
    public interface Source {
        void add(Minecraft client, int guiWidth, int guiHeight, List<Rect> into);
    }

    /** Registers a HUD part. Called once from the part's init. */
    public static void register(Source source) {
        SOURCES.add(source);
    }

    /**
     * Registers a HUD part that hangs at the left of the screen, in the rows chat fills, and stays whole there: chat is
     * moved right of it (#2731). {@code besideChat} adds its box as drawn now, behind an open screen too, the chat
     * screen being one, and at the widest it can turn while it is up, so that chat does not move with its words.
     */
    public static void register(Source source, Source besideChat) {
        register(source);
        BESIDE_CHAT.add(besideChat);
    }

    /**
     * The boxes chat is moved right of on a GUI {@code guiWidth} x {@code guiHeight} ({@link #register(Source,
     * Source)}).
     */
    public static List<Rect> besideChat(Minecraft client, int guiWidth, int guiHeight) {
        List<Rect> rects = new ArrayList<>();
        for (Source source : BESIDE_CHAT) {
            source.add(client, guiWidth, guiHeight, rects);
        }
        return rects;
    }

    /**
     * Marks a registered HUD part as one that steps aside for a part that places itself (the transmission panel): it
     * is not drawn where that part is, and adds nothing then. {@link #rectsToPlaceBy} leaves it out, since it asks
     * where that part is, and each asking the other would never end.
     */
    public static void yields(Source source) {
        YIELDING.add(source);
    }

    /** Everything a popup must keep clear of on a GUI {@code guiWidth} x {@code guiHeight}, as the HUD draws it now. Client thread. */
    public static List<Rect> rects(Minecraft client, int guiWidth, int guiHeight) {
        return rectsExcept(Set.of(), client, guiWidth, guiHeight);
    }

    /**
     * As {@link #rects}, without those of {@code skipped}: for a part that steps aside from the rest of the HUD, which
     * must not ask its own source (and so itself) where it is, nor one that asks where it is.
     */
    public static List<Rect> rectsExcept(Set<Source> skipped, Minecraft client, int guiWidth, int guiHeight) {
        List<Rect> rects = new ArrayList<>();
        for (Source source : SOURCES) {
            if (!skipped.contains(source)) {
                source.add(client, guiWidth, guiHeight, rects);
            }
        }
        return rects;
    }

    /**
     * What a part that places itself keeps clear of: {@link #rects} without its own {@code self}'s and without the
     * parts that step aside for it ({@link #yields}).
     */
    public static List<Rect> rectsToPlaceBy(Source self, Minecraft client, int guiWidth, int guiHeight) {
        List<Rect> rects = new ArrayList<>();
        for (Source source : SOURCES) {
            if (source != self && !YIELDING.contains(source)) {
                source.add(client, guiWidth, guiHeight, rects);
            }
        }
        return rects;
    }
}
