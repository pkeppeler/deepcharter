package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.theme.PodPaintLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The pod switch of a pod terminal's screen (#1657), at the right of the header. With one pod parked it is a plain
 * label naming the pod the terminal serves. With two or more it is a cycle button, as vanilla's option buttons are
 * ({@code MOLE-0001 PLUM  1/2 >}, a swatch of the paint before it): a press makes the next pod the player's active pod
 * ({@link PodPick#SELECT}), a shift-press the one before. The server's answer is a new view, which the screen rebuilds
 * from, so the switch always names the pod the server will use.
 *
 * <p>A swatch of the pod's paint stands left of the switch and the paint's name follows the serial (#1601), so the
 * pod named on the screen matches the one in the bay. An unowned pod and a wreck show neither.
 */
public final class PodSwitch {
    private static final int PADDING = 12;

    private PodSwitch() {}

    /**
     * Adds the switch for {@code view}, its right edge at {@code right} and its text on the header line at
     * {@code top}: a button through {@code widgets} with several pods parked, a label through {@code labels} with
     * one, nothing with none.
     */
    public static void add(
            Font font,
            TerminalView view,
            int right,
            int top,
            Consumer<CrtButton> widgets,
            Consumer<Renderable> labels) {
        PodChoice pods = view.pods();
        Optional<PodChoice.Option> current = pods.current();
        if (current.isEmpty()) {
            return;
        }
        Optional<PodChoice.Option> next = pods.next();
        Optional<PodChoice.Option> previous = pods.previous();
        if (next.isEmpty() || previous.isEmpty()) {
            String label = Component.translatable("screen.deepcharter.terminal.pod", name(current.get()))
                    .getString();
            int x = right - CrtText.width(font, label);
            labels.accept((graphics, mouseX, mouseY, partialTick) -> CrtDraw.glowText(
                    graphics, font, label, x, top, CrtTuning.current().phosphorColor()));
            chip(font, current.get(), x, top, labels);
            return;
        }
        Component label = Component.translatable(
                "screen.deepcharter.terminal.pod_switch",
                name(current.get()),
                pods.pods().indexOf(current.get()) + 1,
                pods.pods().size());
        int width = CrtText.width(font, label.getString()) + PADDING;
        // The text sits on the title's line and the button ends above the header rule.
        int height = font.lineHeight + CrtTuning.current().headerRuleGap();
        widgets.accept(new CrtButton(
                right - width,
                top - (height - font.lineHeight) / 2,
                width,
                height,
                label,
                pressed -> select(view, Minecraft.getInstance().hasShiftDown() ? previous.get() : next.get())));
        chip(font, current.get(), right - width, top, labels);
    }

    /** The swatch of {@code pod}'s paint, ending a gap left of {@code left}, on the text line at {@code top}. */
    private static void chip(Font font, PodChoice.Option pod, int left, int top, Consumer<Renderable> labels) {
        pod.paint()
                .ifPresent(paint -> labels.accept((graphics, mouseX, mouseY, partialTick) -> {
                    PodPaintLook look = PodPaintLook.current();
                    CrtDraw.swatch(
                            font,
                            look.colorOf(paint),
                            look.swatchBorderColor(),
                            left - CrtDraw.SWATCH_GAP - CrtDraw.swatchSize(font),
                            top);
                }));
    }

    /**
     * What the switch calls {@code pod}: its serial and its paint's name after the paint's swatch, so a player who
     * cannot tell two paints apart by colour still matches the pod (#1601). The swatch stands where the word POD would,
     * which keeps the longest switch clear of the longest title. A pod that shows no paint (a wreck) or has no serial
     * is named with the word.
     */
    private static String name(PodChoice.Option pod) {
        if (pod.serial().isEmpty()) {
            return Component.translatable("screen.deepcharter.terminal.pod_unregistered")
                    .getString();
        }
        String serial = pod.serial().toUpperCase(Locale.ROOT);
        return pod.paint()
                .map(paint -> serial + " "
                        + Component.translatable(paint.nameKey()).getString().toUpperCase(Locale.ROOT))
                .orElseGet(() -> Component.translatable("screen.deepcharter.terminal.pod_unpainted", serial)
                        .getString());
    }

    private static void select(TerminalView view, PodChoice.Option pod) {
        CompoundTag args = new CompoundTag();
        args.putString(PodPick.POD_KEY, pod.id().toString());
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), PodPick.SELECT, args));
    }
}
