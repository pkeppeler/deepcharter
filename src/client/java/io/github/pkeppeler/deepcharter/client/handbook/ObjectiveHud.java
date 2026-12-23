package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveTogglePayload;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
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

    private ObjectiveHud() {}

    static void init() {
        HudElementRegistry.addLast(ID, ObjectiveHud::extract);
        HudKeepClear.register(SOURCE);
        // The transmission panel and the sidebar do not ask where it is: it places itself by them.
        HudKeepClear.yields(SOURCE);
        // The chat and action bar lines the server sends name keys too.
        ClientReceiveMessageEvents.MODIFY_GAME.register(
                (message, overlay) -> message.getContents() instanceof TranslatableContents words
                                && words.getKey().contains(DeepCharter.MOD_ID + ".")
                        ? worded(Minecraft.getInstance().options, message)
                        : message);
    }

    static void set(Optional<ObjectiveLine> next) {
        line = next;
    }

    static void forget() {
        line = Optional.empty();
    }

    /** Asks the server to hide the line, or to show the hidden one: it keeps the choice over a relog. Client thread. */
    public static void toggle() {
        ClientPlayNetworking.send(new ObjectiveTogglePayload());
    }

    /** The line as it reads for the local player now, or empty while none is shown. */
    // test-seam: the client test reads the words and the arrow, which reach the screen only as glyphs
    public static Optional<Component> shown(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            return Optional.empty();
        }
        return line.map(found -> {
            Component words = worded(client.options, found.text());
            return found.target()
                    .flatMap(target -> heading(player, target))
                    .<Component>map(heading ->
                            Component.empty().append(heading).append(" ").append(words))
                    .orElse(words);
        });
    }

    /**
     * {@code text} with each key it names worded for the player: an unchanged binding reads as the plain action or key
     * ("right-click", "Space"), a rebound one in brackets.
     */
    // test-seam: the client test words a line with a rebound key without changing the client's options
    public static Component worded(Options options, Component text) {
        // Rebuilt around the same style and siblings, so a line keeps its colors, its hover and its click.
        MutableComponent said = switch (text.getContents()) {
            case KeybindContents keybind ->
                Arrays.stream(options.keyMappings)
                        .filter(mapping -> mapping.getName().equals(keybind.getName()))
                        .findFirst()
                        .map(mapping -> keyName(mapping).copy())
                        .orElseGet(() -> MutableComponent.create(keybind));
            case TranslatableContents words ->
                Component.translatableWithFallback(
                        words.getKey(),
                        words.getFallback(),
                        Arrays.stream(words.getArgs())
                                .map(arg -> arg instanceof Component part ? worded(options, part) : arg)
                                .toArray());
            default -> MutableComponent.create(text.getContents());
        };
        said.setStyle(text.getStyle());
        text.getSiblings().forEach(sibling -> said.append(worded(options, sibling)));
        return said;
    }

    private static Component keyName(KeyMapping mapping) {
        if (!mapping.isDefault()) {
            return Component.literal("[")
                    .append(mapping.getTranslatedKeyMessage())
                    .append("]");
        }
        return mapping.getName().equals("key.use")
                ? Component.translatable("hud.deepcharter.objective.right_click")
                : mapping.getTranslatedKeyMessage();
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
        List<FormattedCharSequence> rows = font.split(text.get(), guiWidth - 2 * (look.objectiveMargin() + pad));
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
