package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The pod switch of a pod terminal's screen (#1657): a button at the right of the header that names the pod the terminal
 * serves, and with two or more parked asks the server to serve the next one ({@link PodPick#SELECT}). The server's answer
 * is a new view, which the screen rebuilds from, so the label always names the pod the server will use. At a terminal
 * that uses every parked pod (the ore processor) it names how many, and its tooltip which.
 */
public final class PodSwitch {
    private static final int PADDING = 12;

    private PodSwitch() {}

    /**
     * The switch for {@code view}, its right edge at {@code right} and its text on the header line at {@code top}; empty
     * when the view offers no pod.
     */
    public static Optional<CrtButton> button(Font font, TerminalView view, int right, int top) {
        PodChoice pods = view.pods();
        if (pods.pods().isEmpty()) {
            return Optional.empty();
        }
        Component label = label(pods);
        int width = CrtText.width(font, label.getString()) + PADDING;
        // The text sits on the title's line and the button ends above the header rule.
        int height = font.lineHeight + CrtTuning.current().headerRuleGap();
        Optional<PodChoice.Option> next = pods.next();
        CrtButton button = new CrtButton(
                right - width,
                top - (height - font.lineHeight) / 2,
                width,
                height,
                label,
                pressed -> next.ifPresent(pod -> select(view, pod)));
        button.active = next.isPresent();
        if (pods.selected().isEmpty()) {
            button.setTooltip(Tooltip.create(Component.translatable(
                    "screen.deepcharter.terminal.pods_shared.tip",
                    pods.pods().stream().map(PodSwitch::serial).collect(Collectors.joining(", ")))));
        }
        return Optional.of(button);
    }

    /** What the switch reads: the served pod, with its place among those parked when there are several. */
    static Component label(PodChoice pods) {
        Optional<PodChoice.Option> current = pods.current();
        if (current.isEmpty()) {
            return pods.pods().size() < 2
                    ? Component.translatable(
                            "screen.deepcharter.terminal.pod",
                            serial(pods.pods().getFirst()))
                    : Component.translatable(
                            "screen.deepcharter.terminal.pods_shared",
                            pods.pods().size());
        }
        String serial = serial(current.get());
        return pods.pods().size() < 2
                ? Component.translatable("screen.deepcharter.terminal.pod", serial)
                : Component.translatable(
                        "screen.deepcharter.terminal.pod_switch",
                        serial,
                        pods.pods().indexOf(current.get()) + 1,
                        pods.pods().size());
    }

    private static String serial(PodChoice.Option pod) {
        return pod.serial().isEmpty()
                ? Component.translatable("screen.deepcharter.terminal.pod_unregistered")
                        .getString()
                : pod.serial().toUpperCase(Locale.ROOT);
    }

    private static void select(TerminalView view, PodChoice.Option pod) {
        CompoundTag args = new CompoundTag();
        args.putString(PodPick.POD_KEY, pod.id().toString());
        ClientPlayNetworking.send(new TerminalActionPayload(view.pos(), PodPick.SELECT, args));
    }
}
