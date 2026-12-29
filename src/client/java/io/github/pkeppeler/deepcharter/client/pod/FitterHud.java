package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The fitter's panel (#713), at the left of the screen and drawn only for the player in the fitter's seat: the brick in
 * the rack and their pack, the hopper's spoil, whether they cover lava, press brick or have none, and the seat's two
 * keys. It stands where the operator's panel does, a seat the same rider cannot hold at once, and wears the same look.
 * It is as wide as the widest line it can show, so it never changes size.
 */
public final class FitterHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fitter");
    /** GUI pixels between the frame and the text inside it. */
    private static final int PAD = 2;

    private static final int TITLE_GAP = 10;
    /** The widest pack count the panel keeps room for: every slot of the pack full. */
    private static final int MOST_PACKED = 2304;

    private static final Component LINE = Component.keybind("key.deepcharter.line_slab");
    private static final Component INVENTORY = Component.keybind("key.inventory");

    private FitterHud() {}

    public static void init() {
        // hud-top-ok: the panel is centred on the height
        HudElementRegistry.addLast(ID, FitterHud::extract);
        HudKeepClear.register(FitterHud::keepClear, FitterHud::besideChat);
    }

    /** Whether the local player sits in a pod's fitter seat, the only seat this panel is drawn for. */
    public static boolean shown(Minecraft client) {
        LocalPlayer player = client.player;
        return player != null && player.getVehicle() instanceof PodEntity pod && PodSeat.isFitter(pod, player);
    }

    /** What the fitter is at, which the panel's third line says and its fourth line follows from. */
    private enum Work {
        PRESSING,
        /** Lava over the pod, which the watch leaves open. */
        ABOVE,
        COVERING,
        WATCHING,
        /** Nothing, while a brick of the lining cracks beside the pod (#715). */
        CRACKS,
        /** Nothing, and no brick to cover lava with. */
        DRY,
        IDLE
    }

    private static Work work(PodEntity pod, int packed) {
        if (PodPress.of(pod).working()) {
            return Work.PRESSING;
        }
        PodFitter.State watch = PodFitter.of(pod);
        if (watch.by().isPresent()) {
            return watch.above() ? Work.ABOVE : watch.shown() ? Work.COVERING : Work.WATCHING;
        }
        if (PodLining.of(pod).bricks() + packed == 0) {
            return Work.DRY;
        }
        return cracks(pod) ? Work.CRACKS : Work.IDLE;
    }

    /** Whether a cracked brick is past its hairline, which is only seen and heard, beside a running pod. */
    private static boolean cracks(PodEntity pod) {
        return PodEvents.isPowered(pod)
                && LiningStrain.sign(pod)
                        .filter(sign -> sign.phase() != LiningStrain.Phase.HAIRLINE)
                        .isPresent();
    }

    /** The panel's five lines: the brick, the spoil, what the fitter is at and the keys for the lava and the pod's screen. */
    private static List<Component> lines(PodEntity pod, LocalPlayer player, Work work, int packed) {
        PodLining.State stores = PodLining.of(pod);
        PodPress.State batch = PodPress.of(pod);
        return List.of(
                brick(stores.bricks(), PodLining.rackSize(pod), packed),
                PodLining.hasHopper(pod) ? spoil(stores.spoil()) : line("no_hopper"),
                switch (work) {
                    case PRESSING -> pressing(batch.made(), batch.batch());
                    case ABOVE -> line("above");
                    case COVERING -> line("covering");
                    case WATCHING -> line("watching");
                    case CRACKS -> line("cracks");
                    case DRY -> line("dry");
                    case IDLE -> line("idle");
                },
                switch (work) {
                    case DRY -> brickFix(pod, player);
                    case CRACKS -> line("mend", LINE);
                    case PRESSING, ABOVE, COVERING, WATCHING, IDLE ->
                        line(PodFitter.of(pod).by().isPresent() ? "stop" : "cover", LINE);
                },
                line(PodPress.fitted(pod) ? "press" : "seats", INVENTORY));
    }

    /** Where brick comes from: the press now, the press once there is spoil, or the pack of a pod with no press. */
    private static Component brickFix(PodEntity pod, LocalPlayer player) {
        if (!PodPress.fitted(pod) || !PodLining.hasHopper(pod)) {
            return line("dry_carry");
        }
        return PodPress.makes(pod, player.getInventory()) > 0 ? line("dry_press") : line("dry_dig");
    }

    private static Component line(String key, Object... args) {
        return Component.translatable("hud.deepcharter.fitter." + key, args);
    }

    private static Component brick(int racked, int size, int packed) {
        return line("brick", racked, size, packed);
    }

    private static Component spoil(int held) {
        return line("spoil", held, PodLiningTuning.DEFAULT.spoilCapacity());
    }

    private static Component pressing(int made, int batch) {
        return line("pressing", made, batch);
    }

    /** Every line the panel can show, each with its widest figure: its width is the widest of them. */
    private static List<Component> everyLine() {
        int rack = PodLining.rackSize(ComponentTrack.BRICK_RACK.maxTier());
        int batch = PodPressTuning.DEFAULT.batch();
        List<Component> lines = new ArrayList<>(List.of(
                brick(rack, rack, MOST_PACKED),
                spoil(PodLiningTuning.DEFAULT.spoilCapacity()),
                pressing(batch, batch),
                line("stop", LINE),
                line("cover", LINE),
                line("mend", LINE),
                line("press", INVENTORY)));
        for (String key : List.of(
                "no_hopper",
                "above",
                "covering",
                "watching",
                "cracks",
                "dry",
                "idle",
                "dry_press",
                "dry_carry",
                "dry_dig")) {
            lines.add(line(key));
        }
        return lines;
    }

    /** The width of the widest line, for the font, the language and the names of the keys it was measured with. */
    private record Measured(Font font, Language language, String keys, int widest) {}

    private static @Nullable Measured measured;

    /** Measured again only when something it hangs on changes: the panel asks twice a frame. */
    private static int widest(Font font) {
        String keys = LINE.getString() + "\n" + INVENTORY.getString();
        Measured last = measured;
        if (last == null
                || last.font() != font
                || last.language() != Language.getInstance()
                || !last.keys().equals(keys)) {
            int widest = everyLine().stream().mapToInt(font::width).max().orElse(0);
            last = new Measured(font, Language.getInstance(), keys, widest);
            measured = last;
        }
        return last.widest();
    }

    /** Where the panel sits on a GUI {@code guiHeight} high. Drawing and keeping clear both start here. */
    public record Layout(int left, int top, int width, int height) {
        private static final int LINES = 5;

        public static Layout of(Font font, SonarLook look, int guiHeight) {
            int height = 2 * PAD + LINES * font.lineHeight;
            return new Layout(look.margin(), (guiHeight - height) / 2, widest(font) + 2 * PAD, height);
        }

        /** The box of everything the panel draws: its frame, and the title over it. */
        public HudKeepClear.Rect box(Font font) {
            int right = Math.max(left + width + 1, left + font.width(line("title")));
            return new HudKeepClear.Rect(
                    "fitter panel", left - 1, top - TITLE_GAP, right - left + 1, height + TITLE_GAP + 1);
        }
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (!shown(client) || player == null || !(player.getVehicle() instanceof PodEntity pod)) {
            return;
        }
        SonarLook look = SonarLook.current();
        Font font = client.font;
        Layout layout = Layout.of(font, look, graphics.guiHeight());
        int left = layout.left();
        int top = layout.top();
        graphics.fill(left - 1, top - 1, left + layout.width() + 1, top + layout.height() + 1, look.frameColor());
        graphics.fill(left, top, left + layout.width(), top + layout.height(), look.backgroundColor());
        graphics.text(font, line("title"), left, top - TITLE_GAP, look.titleColor());
        int packed = player.getInventory().countItem(SlagBrick.item());
        Work work = work(pod, packed);
        int status = switch (work) {
            case ABOVE, CRACKS, DRY -> CrtTuning.current().refusalColor();
            case COVERING -> look.chargeColor();
            case PRESSING, WATCHING -> look.titleColor();
            case IDLE -> look.hintColor();
        };
        int[] colours = {look.titleColor(), look.titleColor(), status, look.hintColor(), look.hintColor()};
        List<Component> lines = lines(pod, player, work, packed);
        for (int i = 0; i < lines.size(); i++) {
            graphics.text(font, lines.get(i), left + PAD, top + PAD + i * font.lineHeight, colours[i]);
        }
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        if (client.gui.screen() == null) {
            besideChat(client, guiWidth, guiHeight, into);
        }
    }

    /** The box of the panel, which never changes size, behind a screen too; adds nothing while it is not drawn. */
    private static void besideChat(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        if (!client.gui.hud.isHidden() && shown(client)) {
            into.add(Layout.of(client.font, SonarLook.current(), guiHeight).box(client.font));
        }
    }
}
