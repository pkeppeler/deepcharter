package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/**
 * Which screen a working terminal opens: the screen its feature registered with {@link #register}, or the generic
 * online {@link TerminalScreen} when there is none. A dead terminal sends no view.
 */
public final class TerminalScreens {
    private static final Map<TerminalType, Function<TerminalView, ? extends Screen>> ONLINE = new HashMap<>();

    /**
     * The page that was open at each press not yet answered, oldest first: the server answers every press, in order.
     * Empty for a press with no page open.
     */
    private static final Deque<Optional<Screen>> ASKED = new ArrayDeque<>();

    private TerminalScreens() {}

    /**
     * Sends a page's press. Every page presses through here, so that its answer's line is not drawn on a page opened
     * since (#2534). Call on the client thread.
     */
    public static void press(TerminalActionPayload press) {
        ASKED.add(Optional.ofNullable(Minecraft.getInstance().gui.screen()));
        ClientPlayNetworking.send(press);
    }

    /**
     * Sets the screen {@code type} opens once it has power. The view says which terminal, and what the server sent.
     * Once per type.
     */
    public static void register(TerminalType type, Function<TerminalView, ? extends Screen> online) {
        if (ONLINE.putIfAbsent(type, online) != null) {
            throw new IllegalArgumentException("terminal " + type.id() + " already has an online screen");
        }
    }

    /** True for any terminal's screen. */
    public static boolean isTerminalScreen(@Nullable Screen screen) {
        return screen instanceof TerminalViewScreen;
    }

    /**
     * Shows {@code view}: updates the open screen if it accepts the view, or opens a new one. The answer to a press
     * opens none: its page was closed meanwhile. What it says it did then goes to the action bar, as it does when the
     * open page is not the one that was pressed. Call on the client thread.
     */
    static void show(TerminalView view) {
        Minecraft client = Minecraft.getInstance();
        if (view.opens()) {
            ASKED.clear();
        }
        Optional<Screen> asker = Optional.ofNullable(ASKED.poll()).flatMap(page -> page);
        if (client.gui.screen() instanceof TerminalViewScreen open && open.accepts(view)) {
            if (asker.isEmpty() || asker.get() == open) {
                open.take(view);
                return;
            }
            open.take(view.silenced());
        } else if (view.opens()) {
            client.gui.setScreen(create(view));
            return;
        }
        // action-bar: deepcharter.hangar.moved deepcharter.hangar.moved.back deepcharter.hangar.moved.capped
        // action-bar: deepcharter.hangar.tug_bought deepcharter.hangar.tug_free deepcharter.hangar.restored
        // action-bar: deepcharter.hangar.restored_with deepcharter.market.pressed
        // action-bar: message.deepcharter.fuel.reserve_bought
        view.said().ifPresent(said -> client.gui.hud.setOverlayMessage(said.bar(), false));
    }

    /** Closes the page of the terminal at {@code pos}, if it is open. Call on the client thread. */
    static void close(BlockPos pos) {
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() instanceof TerminalViewScreen open && open.isAt(pos)) {
            open.closeForServer();
        }
    }

    /** The screen {@code view} opens: the type's online screen. A test builds every terminal screen through this. */
    public static Screen create(TerminalView view) {
        TerminalType type = TerminalTypes.get(view.type())
                .orElseThrow(() -> new IllegalStateException("unknown terminal type " + view.type()));
        return ONLINE.getOrDefault(type, TerminalScreen::new).apply(view);
    }
}
