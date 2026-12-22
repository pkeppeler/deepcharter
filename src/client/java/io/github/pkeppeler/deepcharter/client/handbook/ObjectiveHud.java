package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
 * hides it and shows it again ({@link #toggle}); a new line shows itself.
 */
public final class ObjectiveHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "objective_line");

    /** Eight ways, clockwise from straight ahead. */
    private static final String ARROWS = "↑↗→↘↓↙←↖";

    /** Nearer than this, in blocks, the arrow is left out: the player is there. */
    private static final double THERE = 3;

    private static final HudKeepClear.Source SOURCE = ObjectiveHud::keepClear;

    private static Optional<ObjectiveLine> line = Optional.empty();
    private static boolean hidden;

    private ObjectiveHud() {}

    static void init() {
        HudElementRegistry.addLast(ID, ObjectiveHud::extract);
        HudKeepClear.register(SOURCE);
        // The transmission panel and the sidebar do not ask where it is: it places itself by them.
        HudKeepClear.yields(SOURCE);
    }

    /** Takes what the server sent. A line that says something else than the last one is shown again. */
    static void set(Optional<ObjectiveLine> next) {
        if (!next.map(ObjectiveLine::text).equals(line.map(ObjectiveLine::text))) {
            hidden = false;
        }
        line = next;
    }

    static void forget() {
        line = Optional.empty();
        hidden = false;
    }

    /** Hides the line, or shows it again. Client thread. */
    public static void toggle() {
        hidden = !hidden;
    }

    /** The line as it reads for the local player now, or empty while none is shown. */
    // test-seam: the client test reads the words and the arrow, which reach the screen only as glyphs
    public static Optional<Component> shown(Minecraft client) {
        LocalPlayer player = client.player;
        if (hidden || player == null) {
            return Optional.empty();
        }
        return line.map(found -> found.target()
                .flatMap(target -> heading(player, target))
                .<Component>map(heading -> Component.empty()
                        .append(heading)
                        .append(" ")
                        .append(found.text()))
                .orElse(found.text()));
    }

    private static Optional<Component> heading(LocalPlayer player, BlockPos target) {
        double dx = target.getX() + 0.5 - player.getX();
        double dz = target.getZ() + 0.5 - player.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < THERE) {
            return Optional.empty();
        }
        float to = (float) Math.toDegrees(Math.atan2(-dx, dz));
        int way = Math.floorMod(Math.round(Mth.wrapDegrees(to - player.getYRot()) / 45f), ARROWS.length());
        return Optional.of(Component.translatable(
                "hud.deepcharter.objective.heading", ARROWS.substring(way, way + 1), (int) Math.round(distance)));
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
        Font font = client.font;
        HudLook look = HudLook.current();
        int pad = look.objectivePad();
        List<FormattedCharSequence> rows =
                font.split(text.get(), guiWidth - 2 * (look.objectiveMargin() + pad));
        int width = rows.stream().mapToInt(font::width).max().orElse(0) + 2 * pad;
        int height = rows.size() * (font.lineHeight + 1) - 1 + 2 * pad;
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(SOURCE, client, guiWidth, guiHeight);
        List<Integer> tops = new ArrayList<>(List.of(look.objectiveMargin()));
        avoid.forEach(rect -> tops.add(rect.bottom() + pad));
        return tops.stream()
                .sorted()
                .map(top -> new HudKeepClear.Rect("objective line", (guiWidth - width) / 2, top, width, height))
                // The lower half is where the player looks and where the hotbar is.
                .filter(box -> box.bottom() <= guiHeight / 2)
                .filter(box -> avoid.stream().noneMatch(box::overlaps))
                .findFirst()
                .map(box -> new Placed(box, rows));
    }

    /** How {@code text} fits one row on a GUI {@code guiWidth} wide, with no arrow before it. */
    // test-seam: the lang-fit gate (#1559) measures every line the server can send
    public static TextFit fit(Component text, int guiWidth) {
        HudLook look = HudLook.current();
        int room = guiWidth - 2 * (look.objectiveMargin() + look.objectivePad());
        return new TextFit(Minecraft.getInstance().font.width(text) - room, "one " + room + " px row");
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
        HudLook look = HudLook.current();
        HudKeepClear.Rect box = placed.get().box();
        graphics.fill(box.x(), box.y(), box.right(), box.bottom(), look.objectiveBackColor());
        int y = box.y() + look.objectivePad();
        for (FormattedCharSequence row : placed.get().rows()) {
            graphics.text(
                    client.font,
                    row,
                    box.x() + (box.width() - client.font.width(row)) / 2,
                    y,
                    look.objectiveColor(),
                    true);
            y += client.font.lineHeight + 1;
        }
    }
}
