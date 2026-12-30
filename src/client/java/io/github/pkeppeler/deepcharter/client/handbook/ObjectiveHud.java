package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.KeyWords;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveTogglePayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/**
 * Draws the objective line (ADR 0208), the same on foot and seated: centred, at the highest place clear of the rest of
 * the HUD. A line with a place has an arrow to it, turned by where the player looks, and the distance. The dismiss key
 * hides it and shows it again ({@link #toggle}).
 */
public final class ObjectiveHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "objective_line");

    /** Eight ways, clockwise from straight ahead. */
    private static final String ARROWS = "↑↗→↘↓↙←↖";

    /** Nearer than this, in blocks, the arrow is left out: the player is there. */
    private static final double THERE = 3;

    /** A line wraps onto this many rows at most. */
    private static final int MOST_ROWS = 2;

    private static final HudKeepClear.Source SOURCE = ObjectiveHud::keepClear;

    private static Optional<ObjectiveLine> line = Optional.empty();

    /** The last line that was cut in two, which is asked for several times a frame. */
    private record Two(String words, Component text, List<FormattedCharSequence> rows) {}

    private static final Two NONE_CUT = new Two("", Component.empty(), List.of());

    private static Two two = NONE_CUT;

    private ObjectiveHud() {}

    static void init() {
        HudElementRegistry.addLast(ID, ObjectiveHud::extract);
        // hud-top-ok: it places itself clear of the rest, HudTop's margin strip included
        HudKeepClear.register(SOURCE);
        // The transmission panel and the sidebar do not ask where it is: it places itself by them.
        HudKeepClear.yields(SOURCE);
    }

    static void set(Optional<ObjectiveLine> next) {
        line = next;
    }

    static void forget() {
        two = NONE_CUT;
        line = Optional.empty();
    }

    /** Asks the server to hide the line, or to show the hidden one: it keeps the choice over a relog. Client thread. */
    public static void toggle() {
        ClientPlayNetworking.send(new ObjectiveTogglePayload());
    }

    /**
     * The place the line shown now draws an arrow to for {@code player}; empty while none is shown, or it gives only up
     * or down, or the player is there.
     */
    public static Optional<BlockPos> arrowTarget(LocalPlayer player) {
        return line.flatMap(ObjectiveLine::target)
                .filter(to -> Math.abs(to.getY() - player.getBlockY()) <= ObjectiveLine.LEVEL_REACH
                        && Math.hypot(to.getX() + 0.5 - player.getX(), to.getZ() + 0.5 - player.getZ()) >= THERE);
    }

    /** The line as it reads for the local player now, or empty while none is shown. */
    // test-seam: the client test reads the words and the arrow, which reach the screen only as glyphs
    public static Optional<Component> shown(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            return Optional.empty();
        }
        return line.map(found -> {
            Component words = KeyWords.worded(client.options, found.text());
            return found.target()
                    .flatMap(target -> heading(player, target))
                    .or(() -> found.eighth().map(eighth -> pointer(player, eighth)))
                    .<Component>map(heading ->
                            Component.empty().append(heading).append(" ").append(words))
                    .orElse(words);
        });
    }

    /** The way to {@code target}: up or down when it is mostly that, else an arrow and the distance. */
    private static Optional<Component> heading(LocalPlayer player, BlockPos target) {
        int rise = target.getY() - player.getBlockY();
        if (Math.abs(rise) > ObjectiveLine.LEVEL_REACH) {
            return Optional.of(Component.translatable(
                    rise > 0 ? "hud.deepcharter.objective.up" : "hud.deepcharter.objective.down", Math.abs(rise)));
        }
        double dx = target.getX() + 0.5 - player.getX();
        double dz = target.getZ() + 0.5 - player.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < THERE) {
            return Optional.empty();
        }
        return Optional.of(arrow(player, dx, dz, (int) Math.round(distance)));
    }

    /** The arrow along {@code dx}, {@code dz} from where {@code player} looks, and {@code blocks} to go. */
    public static Component arrow(LocalPlayer player, double dx, double dz, int blocks) {
        float to = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return Component.translatable("hud.deepcharter.objective.heading", glyph(player, to), blocks);
    }

    /** The arrow along the middle of {@code eighth} of the compass (0 for north), with no distance. */
    private static Component pointer(LocalPlayer player, int eighth) {
        // The game's yaw is 180 at north and, as the compass does, grows clockwise.
        return Component.literal(glyph(player, 180f + eighth * 45f));
    }

    /** The arrow to the yaw {@code to} from where {@code player} looks. */
    private static String glyph(LocalPlayer player, float to) {
        int way = Math.floorMod(Math.round(Mth.wrapDegrees(to - player.getYRot()) / 45f), ARROWS.length());
        return ARROWS.substring(way, way + 1);
    }

    /** Where the line goes on a GUI, and its rows. */
    public record Placed(HudKeepClear.Rect box, List<FormattedCharSequence> rows) {}

    /** The line on a GUI {@code guiWidth} x {@code guiHeight}; empty while none is shown or nothing has room. */
    // lang-fit: objective_line
    public static Optional<Placed> place(Minecraft client, int guiWidth, int guiHeight) {
        Optional<Component> text = shown(client);
        if (text.isEmpty()) {
            return Optional.empty();
        }
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(SOURCE, client, guiWidth, guiHeight);
        int margin = HudLook.current().objectiveMargin();
        return layOut(client.font, "objective line", text.get(), avoid, margin, 0, guiWidth, guiHeight)
                .or(() -> laid(
                        "objective line",
                        client.font,
                        inTwo(client.font, text.get()),
                        avoid,
                        margin,
                        0,
                        guiWidth,
                        guiHeight));
    }

    /** {@code text} on two rows as short as they go: a pilot's scanner leaves no room for one long one (#713). */
    private static List<FormattedCharSequence> inTwo(Font font, Component text) {
        // Kept by the words as they read, which a rebound key changes and the component does not (#2619).
        if (!two.words().equals(text.getString()) || !two.text().equals(text)) {
            two = new Two(text.getString(), text, split(font, text));
        }
        return two.rows();
    }

    private static List<FormattedCharSequence> split(Font font, Component text) {
        int width = font.width(text) / 2;
        List<FormattedCharSequence> rows = font.split(text, width);
        while (rows.size() > MOST_ROWS) {
            width += font.lineHeight;
            rows = font.split(text, width);
        }
        return rows;
    }

    /**
     * {@code text} laid out in the objective line's style: centred, at the highest of {@code first} and the places just
     * under each rect of {@code avoid} that is clear of them all and not above {@code ceiling}; empty when nothing has
     * room.
     */
    public static Optional<Placed> layOut(
            Font font,
            String what,
            Component text,
            List<HudKeepClear.Rect> avoid,
            int first,
            int ceiling,
            int guiWidth,
            int guiHeight) {
        HudLook look = HudLook.current();
        int room = guiWidth - 2 * (look.objectiveMargin() + look.objectivePad());
        return laid(what, font, font.split(text, room), avoid, first, ceiling, guiWidth, guiHeight);
    }

    private static Optional<Placed> laid(
            String what,
            Font font,
            List<FormattedCharSequence> rows,
            List<HudKeepClear.Rect> avoid,
            int first,
            int ceiling,
            int guiWidth,
            int guiHeight) {
        int pad = HudLook.current().objectivePad();
        int width = rows.stream().mapToInt(font::width).max().orElse(0) + 2 * pad;
        int height = rows.size() * (font.lineHeight + 1) - 1 + 2 * pad;
        List<Integer> tops = new ArrayList<>(List.of(first));
        avoid.forEach(rect -> tops.add(rect.bottom() + pad));
        return tops.stream()
                .sorted()
                .filter(top -> top >= ceiling)
                .map(top -> new HudKeepClear.Rect(what, (guiWidth - width) / 2, top, width, height))
                // The lower half is where the player looks and where the hotbar is.
                .filter(box -> box.bottom() <= guiHeight / 2)
                .filter(box -> avoid.stream().noneMatch(box::overlaps))
                .findFirst()
                .map(box -> new Placed(box, rows));
    }

    /** How {@code text} fits two rows on a GUI {@code guiWidth} wide, with no arrow before it. */
    // test-seam: the lang-fit gate (#1559) measures every line the server can send
    public static TextFit fit(Component text, int guiWidth) {
        HudLook look = HudLook.current();
        int room = guiWidth - 2 * (look.objectiveMargin() + look.objectivePad());
        int rows = Minecraft.getInstance().font.split(text, room).size();
        return new TextFit(rows <= MOST_ROWS ? 0 : rows - MOST_ROWS, MOST_ROWS + " rows of " + room + " px");
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        place(client, guiWidth, guiHeight).ifPresent(placed -> into.add(placed.box()));
    }

    private static void extract(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        Optional<Placed> placed = place(client, graphics.guiWidth(), graphics.guiHeight());
        if (placed.isEmpty()) {
            return;
        }
        draw(graphics, client.font, placed.get());
    }

    /** Draws a line laid out by {@link #layOut}. */
    public static void draw(GuiGraphicsExtractor graphics, Font font, Placed placed) {
        HudLook look = HudLook.current();
        HudKeepClear.Rect box = placed.box();
        graphics.fill(box.x(), box.y(), box.right(), box.bottom(), look.objectiveBackColor());
        int y = box.y() + look.objectivePad();
        for (FormattedCharSequence row : placed.rows()) {
            graphics.text(font, row, box.x() + (box.width() - font.width(row)) / 2, y, look.objectiveColor(), true);
            y += font.lineHeight + 1;
        }
    }
}
