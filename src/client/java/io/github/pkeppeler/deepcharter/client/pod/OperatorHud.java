package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * The operator's panel (#2164), at the left of the screen, drawn only for the player in a Badger's operator seat: until
 * the operator's arm and charge launcher are issued (#923), it says they are not yet and what the seat will work, so
 * the seat never reads as a dead one. It stands where the navigator's sonar scope does, a seat the same rider cannot
 * hold at once, and wears the scope's look ({@link SonarLook}): its frame and face, its title colour for the title and
 * its hint colour for the lines, so a seat with nothing to work does not read as an alert. It is as wide as its
 * widest line, at most twice the scope's side.
 */
public final class OperatorHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "operator");
    /** GUI pixels between the frame and the text inside it, and between the status and the lines under it. */
    private static final int PAD = 2;

    private static final int TITLE_GAP = 10;

    private OperatorHud() {}

    public static void init() {
        // hud-top-ok: the panel is centred on the height
        HudElementRegistry.addLast(ID, OperatorHud::extract);
        HudKeepClear.register(OperatorHud::keepClear);
    }

    /** The title over the panel. */
    public static Component title() {
        return Component.translatable("hud.deepcharter.operator.title");
    }

    /** The status: the arm and the launcher are not issued yet. */
    public static Component status() {
        return Component.translatable("hud.deepcharter.operator.status");
    }

    /** What the seat will work once they are. */
    public static Component about() {
        return Component.translatable("hud.deepcharter.operator.about");
    }

    /** Whether the local player sits in a pod's operator seat, the only seat this panel is drawn for. */
    public static boolean shown(Minecraft client) {
        LocalPlayer player = client.player;
        return player != null && player.getVehicle() instanceof PodEntity pod && PodSeat.isOperator(pod, player);
    }

    /**
     * Where everything sits on a GUI {@code guiHeight} high: the panel's box, the title over it, and the wrapped lines
     * inside, the status's first. Drawing and keeping clear both start here.
     */
    public record Layout(
            int left,
            int top,
            int width,
            int height,
            List<FormattedCharSequence> statusLines,
            List<FormattedCharSequence> aboutLines,
            int lineHeight) {
        public static Layout of(Font font, SonarLook look, int guiHeight) {
            // As wide as its widest line, and never wider than twice the scope's side: a seat with nothing to work
            // takes as little of the screen as its words do.
            int widest = Math.max(font.width(OperatorHud.status()), font.width(OperatorHud.about()));
            int width = Math.min(widest + 2 * PAD, 2 * look.scopePixels() - 1);
            List<FormattedCharSequence> status = font.split(OperatorHud.status(), width - 2 * PAD);
            List<FormattedCharSequence> about = font.split(OperatorHud.about(), width - 2 * PAD);
            int lines = status.size() + about.size();
            int height = 2 * PAD + lines * font.lineHeight + PAD;
            return new Layout(look.margin(), (guiHeight - height) / 2, width, height, status, about, font.lineHeight);
        }

        /** The box of everything the panel draws: its frame, and the title over it. */
        public HudKeepClear.Rect box(Font font) {
            int right = Math.max(left + width + 1, left + font.width(title()));
            return new HudKeepClear.Rect(
                    "operator panel", left - 1, top - TITLE_GAP, right - left + 1, height + TITLE_GAP + 1);
        }
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (!shown(client)) {
            return;
        }
        SonarLook look = SonarLook.current();
        Font font = client.font;
        Layout layout = Layout.of(font, look, graphics.guiHeight());
        int left = layout.left();
        int top = layout.top();
        graphics.fill(left - 1, top - 1, left + layout.width() + 1, top + layout.height() + 1, look.frameColor());
        graphics.fill(left, top, left + layout.width(), top + layout.height(), look.backgroundColor());
        graphics.text(font, title(), left, top - TITLE_GAP, look.titleColor());
        int y = top + PAD;
        for (FormattedCharSequence line : layout.statusLines()) {
            graphics.text(font, line, left + PAD, y, look.hintColor());
            y += layout.lineHeight();
        }
        y += PAD;
        for (FormattedCharSequence line : layout.aboutLines()) {
            graphics.text(font, line, left + PAD, y, look.hintColor());
            y += layout.lineHeight();
        }
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        if (client.gui.screen() == null && !client.gui.hud.isHidden() && shown(client)) {
            into.add(Layout.of(client.font, SonarLook.current(), guiHeight).box(client.font));
        }
    }
}
