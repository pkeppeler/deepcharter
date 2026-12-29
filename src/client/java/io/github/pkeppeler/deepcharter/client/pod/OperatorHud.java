package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryGrip;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryTuning;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowTuning;
import io.github.pkeppeler.deepcharter.pod.ArmPayload;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.ConsumableItem;
import io.github.pkeppeler.deepcharter.repair.LauncherTuning;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The operator's panel (#2164, #923), at the left of the screen, and the mark where a shot lands, both drawn only
 * for the player in a Badger's operator seat. The panel says which charge, flare or decoy the launcher holds, how
 * many are left in the pack and what a flare or a decoy does, whether it is ready, reloading or would refuse the
 * shot and why ({@link ChargeLauncher#aim}, the sum the server makes), and what to press or where to aim instead.
 * The mark stands at the landing place, since the chase view has no crosshair and a shot falls as it flies. The
 * panel stands where the navigator's sonar scope does, a seat the same rider cannot hold at once, and wears the
 * scope's look ({@link SonarLook}). It is as wide as the widest line it can show, so it never changes size as the
 * aim moves.
 *
 * <p>While limpets are on the hull (#921) the panel and the mark are the manipulator arm's instead: how many there are,
 * which one it takes next, and the attack button that sends it ({@link HullArm}).
 */
public final class OperatorHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "operator");
    /** GUI pixels between the frame and the text inside it. */
    private static final int PAD = 2;

    private static final int TITLE_GAP = 10;
    /** The mark: four strokes this long, this far out from the middle. */
    private static final int STROKE = 4;

    private static final int STROKE_GAP = 2;
    /** GUI pixels from the middle of the arm's mark out to its corners. */
    private static final int CORNER_OUT = 8;

    /** The widest pack count the panel keeps room for: every slot of the pack full. */
    private static final int MOST_LEFT = 999;
    /** The widest distance it keeps room for: past the launcher's reach, from the pod's feet to the landing. */
    private static final int MOST_METRES = 99;

    private OperatorHud() {}

    public static void init() {
        // hud-top-ok: the panel is centred on the height
        HudElementRegistry.addLast(ID, OperatorHud::extract);
        HudKeepClear.register(OperatorHud::keepClear, OperatorHud::besideChat);
        // The attack button sends the arm out while there is something on the hull for it (#921). With nothing there it
        // is left to the game.
        ClientPreAttackCallback.EVENT.register((client, player, clicks) -> {
            if (!shown(client)
                    || !(player.getVehicle() instanceof PodEntity pod)
                    || HullArm.next(pod).isEmpty()) {
                return false;
            }
            if (clicks > 0) {
                ClientPlayNetworking.send(new ArmPayload());
            }
            return true;
        });
    }

    /** The title over the panel. */
    public static Component title() {
        return Component.translatable("hud.deepcharter.operator.title");
    }

    /** Whether the local player sits in a pod's operator seat, the only seat this panel is drawn for. */
    public static boolean shown(Minecraft client) {
        LocalPlayer player = client.player;
        return player != null && player.getVehicle() instanceof PodEntity pod && PodSeat.isOperator(pod, player);
    }

    /**
     * What the launcher would do now.
     *
     * @param charge    the explosive, flare or decoy the use button fires, empty when it fires none
     * @param thrown    whether what the hand holds instead is thrown by hand, which no launcher takes
     * @param left      how many of the charge are in the whole pack
     * @param reloading whether the wait after the last shot still runs
     * @param aim       where it would go, empty when nothing is loaded
     */
    public record Reading(
            Optional<Consumable> charge,
            boolean thrown,
            int left,
            boolean reloading,
            Optional<ChargeLauncher.Aim> aim) {
        static Reading of(PodEntity pod, LocalPlayer player) {
            // The use button takes the main hand first, and a book or a flare in it would answer: the off hand's
            // charge counts only while the main hand is empty.
            ItemStack main = player.getMainHandItem();
            ItemStack held = main.isEmpty() ? player.getOffhandItem() : main;
            if (!(held.getItem() instanceof ConsumableItem item)) {
                return new Reading(Optional.empty(), false, 0, false, Optional.empty());
            }
            if (!ChargeLauncher.takes(item.consumable())) {
                boolean thrown = item.consumable().use() == Consumable.Use.THROWN;
                return new Reading(Optional.empty(), thrown, 0, false, Optional.empty());
            }
            return new Reading(
                    Optional.of(item.consumable()),
                    false,
                    player.getInventory().countItem(item),
                    player.getCooldowns().isOnCooldown(held),
                    Optional.of(ChargeLauncher.aim(pod, player, item.consumable())));
        }

        /** Whether a press would be refused for where it aims. */
        boolean refused() {
            return aim.flatMap(ChargeLauncher.Aim::refusal).isPresent();
        }

        /**
         * The panel's three lines: what is loaded, whether it fires and why not, and what to do; empty ones draw
         * nothing.
         */
        List<Component> lines(PodEntity pod, LocalPlayer player) {
            Optional<HullSpot> limpet = HullArm.next(pod);
            if (limpet.isPresent()) {
                boolean busy = HullArm.swing(pod).isPresent();
                PodLimpets.State state = PodLimpets.of(pod);
                int on = state.grips().size();
                int coils = Undertow.coils(pod);
                Optional<RecoveryGrip> unit = RecoveryGrip.of(pod);
                Component what = coils > 0
                        ? Component.translatable(COILS, coils)
                        : unit.isPresent()
                                ? Component.translatable(RECOVERY, unit.get().hose())
                                : state.nextCrack().isPresent() && !UndertowSigns.isNear(pod)
                                        ? Component.translatable(
                                                LIMPETS_NEXT,
                                                on,
                                                state.nextCrack().getAsInt())
                                        : Component.translatable(LIMPETS, on);
                return List.of(
                        what,
                        busy ? line("arm_busy") : armOn(limpet.get()),
                        busy ? Component.empty() : Component.translatable(ARM, ATTACK));
            }
            if (thrown) {
                return List.of(line("thrown"), line("thrown_takes"), line("thrown_takes_too"));
            }
            if (charge.isEmpty() || aim.isEmpty()) {
                return List.of(
                        line("empty"),
                        line("empty_fix"),
                        PodSeats.offer(pod, player).moves()
                                ? Component.translatable("hud.deepcharter.operator.seat", INVENTORY)
                                : Component.empty());
            }
            Component next = aim.get()
                    .refusal()
                    .map(refusal -> line(refusal.key()
                            + (aim.get().waterStopped(ChargeLauncher.reachBlocks(pod, player)) ? WATER_CURE : CURE)))
                    .orElseGet(() -> reloading ? Component.empty() : fire(charge.get()));
            return List.of(loaded(charge.get(), left), status(pod, player, aim.get()), next);
        }

        private Component status(PodEntity pod, LocalPlayer player, ChargeLauncher.Aim aimed) {
            if (aimed.refusal().isPresent()) {
                ChargeLauncher.Refusal refusal = aimed.refusal().get();
                long reach = ChargeLauncher.reachBlocks(pod, player);
                // Slowed from a dry muzzle, the round fell short of dry air's reach, so no distance is named.
                return refusal.forReach() && aimed.slowed() && reach == Math.round(LauncherTuning.DEFAULT.reachBlocks())
                        ? line(refusal.key() + SLOWED)
                        : why(refusal, reach);
            }
            if (reloading) {
                return line("reloading");
            }
            long metres = Math.round(aimed.at().distanceTo(pod.position()));
            if (charge.equals(Optional.of(Consumable.THROWN_FLARE))) {
                return Component.translatable(ChargeLauncher.coversPod(pod, aimed) ? COVERS : OUTSIDE, metres);
            }
            return Component.translatable(aimed.strikes() ? STRIKES : LANDS, metres);
        }

        /** Whether a flare would fire and land where it leaves the pod in the dark: said, never refused. */
        boolean leavesPodDark(PodEntity pod) {
            return charge.equals(Optional.of(Consumable.THROWN_FLARE))
                    && aim.filter(aimed -> aimed.refusal().isEmpty() && !ChargeLauncher.coversPod(pod, aimed))
                            .isPresent();
        }
    }

    /** What a refusal's cure adds to its key. */
    private static final String CURE = "_fix";
    /** The cure where water stops the shot short, which says so. */
    private static final String WATER_CURE = "_fix_water";
    /** The status of a shot for which water, not the reach, is why nothing is in it. */
    private static final String SLOWED = "_slowed";

    private static final String LANDS = "hud.deepcharter.operator.lands";
    private static final String STRIKES = "hud.deepcharter.operator.strikes";
    private static final String COVERS = "hud.deepcharter.operator.lands_covers";
    private static final String OUTSIDE = "hud.deepcharter.operator.lands_outside";
    private static final String FIRE = "hud.deepcharter.operator.fire";
    private static final String FIRE_FLARE = "hud.deepcharter.operator.fire_flare";
    private static final String FIRE_DECOY = "hud.deepcharter.operator.fire_decoy";
    private static final String LIMPETS = "hud.deepcharter.operator.limpets";
    private static final String COILS = "hud.deepcharter.operator.coils";
    private static final String RECOVERY = "hud.deepcharter.operator.recovery";
    private static final String LIMPETS_NEXT = "hud.deepcharter.operator.limpets_next";
    private static final String ARM = "hud.deepcharter.operator.arm";
    private static final Component ATTACK = Component.keybind("key.attack");
    private static final Component USE = Component.keybind("key.use");
    private static final Component INVENTORY = Component.keybind("key.inventory");

    /** What to press, and for a flare or a decoy how long it lasts from where it lands. */
    private static Component fire(Consumable item) {
        ThrownKitTuning tuning = ThrownKitTuning.DEFAULT;
        if (item == Consumable.THROWN_FLARE) {
            return Component.translatable(
                    FIRE_FLARE, USE, PodCharge.seconds(tuning.flare().burnTicks()));
        }
        if (item == Consumable.THROWN_DECOY) {
            return Component.translatable(
                    FIRE_DECOY, USE, PodCharge.seconds(tuning.decoy().noiseTicks()));
        }
        return Component.translatable(FIRE, USE);
    }

    /** The panel's word for a refusal: out of range names the range. */
    private static Component why(ChargeLauncher.Refusal refusal, long reach) {
        return Component.translatable("hud.deepcharter.operator." + refusal.key(), reach);
    }

    /** Where the arm goes next: "ARM READY: LEFT SIDE". */
    private static Component armOn(HullSpot spot) {
        return Component.translatable("hud.deepcharter.operator.arm_on", spot.place());
    }

    private static Component line(String key) {
        return Component.translatable("hud.deepcharter.operator." + key);
    }

    /** What is loaded and how many; for a flare or a decoy, how far what it does reaches from where it lands. */
    private static Component loaded(Consumable item, int left) {
        String key = "hud.deepcharter.operator.loaded." + item.itemId().getPath();
        ThrownKitTuning tuning = ThrownKitTuning.DEFAULT;
        if (item == Consumable.THROWN_FLARE) {
            return Component.translatable(key, left, Math.round(tuning.flare().keepOffBlocks()));
        }
        if (item == Consumable.THROWN_DECOY) {
            return Component.translatable(key, left, Math.round(tuning.decoy().pullBlocks()));
        }
        return Component.translatable(key, left);
    }

    /** The reading of the last tick, for whom and which tick: a flight is worked out once a tick, not once a frame. */
    private record Kept(int player, int tick, Reading reading) {}

    private static @Nullable Kept kept;

    /** What the launcher of the local player's pod would do now, or empty in any other seat. */
    public static Optional<Reading> reading(Minecraft client) {
        LocalPlayer player = client.player;
        if (!shown(client) || player == null || !(player.getVehicle() instanceof PodEntity pod)) {
            kept = null;
            return Optional.empty();
        }
        Kept last = kept;
        if (last == null || last.player() != player.getId() || last.tick() != player.tickCount) {
            last = new Kept(player.getId(), player.tickCount, Reading.of(pod, player));
            kept = last;
        }
        return Optional.of(last.reading());
    }

    /** Every line the panel can show, each with its widest figure: its width is the widest of them. */
    private static List<Component> everyLine() {
        List<Component> lines = new ArrayList<>(List.of(
                line("empty"),
                line("empty_fix"),
                line("thrown"),
                line("thrown_takes"),
                line("thrown_takes_too"),
                Component.translatable("hud.deepcharter.operator.seat", INVENTORY),
                line("reloading"),
                Component.translatable(LANDS, MOST_METRES),
                Component.translatable(STRIKES, MOST_METRES),
                Component.translatable(COVERS, MOST_METRES),
                Component.translatable(OUTSIDE, MOST_METRES)));
        lines.add(Component.translatable(COILS, UndertowTuning.DEFAULT.coil().coils()));
        lines.add(
                Component.translatable(RECOVERY, RecoveryTuning.DEFAULT.clamp().mostOres()));
        lines.add(Component.translatable(LIMPETS, PodLimpetTuning.DEFAULT.most()));
        lines.add(Component.translatable(
                LIMPETS_NEXT, PodLimpetTuning.DEFAULT.most(), PodLimpetTuning.DEFAULT.firstCrackSeconds()));
        lines.add(line("arm_busy"));
        lines.add(Component.translatable(ARM, ATTACK));
        for (HullSpot spot : HullSpot.values()) {
            lines.add(armOn(spot));
        }
        for (ChargeLauncher.Refusal refusal : ChargeLauncher.Refusal.values()) {
            // The longer reach is the wider figure.
            lines.add(why(refusal, Math.round(LauncherTuning.DEFAULT.reachBlocks())));
            lines.add(line(refusal.key() + CURE));
            if (refusal.forReach()) {
                lines.add(line(refusal.key() + WATER_CURE));
                lines.add(line(refusal.key() + SLOWED));
            }
        }
        for (Consumable item : Consumable.values()) {
            if (ChargeLauncher.takes(item)) {
                lines.add(loaded(item, MOST_LEFT));
                lines.add(fire(item));
            }
        }
        return lines;
    }

    /** Where the panel sits on a GUI {@code guiHeight} high. Drawing and keeping clear both start here. */
    public record Layout(int left, int top, int width, int height) {
        /** Lines in the panel. */
        private static final int LINES = 3;

        public static Layout of(Font font, SonarLook look, int guiHeight) {
            int widest = everyLine().stream().mapToInt(font::width).max().orElse(0);
            int height = 2 * PAD + LINES * font.lineHeight;
            return new Layout(look.margin(), (guiHeight - height) / 2, widest + 2 * PAD, height);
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
        Optional<Reading> read = reading(client);
        if (read.isEmpty() || client.player == null || !(client.player.getVehicle() instanceof PodEntity pod)) {
            return;
        }
        Reading reading = read.get();
        SonarLook look = SonarLook.current();
        Font font = client.font;
        int refused = CrtTuning.current().refusalColor();
        Optional<HullSpot> limpet = HullArm.next(pod);
        // The mark is where the arm goes while there is work for it, and where a charge lands otherwise.
        limpet.ifPresent(spot -> mark(graphics, client, spot.hold(pod), look.chargeColor(), true));
        reading.aim()
                .filter(aim -> limpet.isEmpty())
                .ifPresent(aim ->
                        mark(graphics, client, aim.at(), reading.refused() ? refused : look.chargeColor(), false));
        Layout layout = Layout.of(font, look, graphics.guiHeight());
        int left = layout.left();
        int top = layout.top();
        graphics.fill(left - 1, top - 1, left + layout.width() + 1, top + layout.height() + 1, look.frameColor());
        graphics.fill(left, top, left + layout.width(), top + layout.height(), look.backgroundColor());
        graphics.text(font, title(), left, top - TITLE_GAP, look.titleColor());
        List<Component> lines = reading.lines(pod, client.player);
        int status = limpet.isPresent()
                ? HullArm.swing(pod).isPresent() ? look.hintColor() : look.titleColor()
                : reading.refused()
                        ? refused
                        : reading.reloading()
                                ? look.hintColor()
                                : reading.leavesPodDark(pod) ? refused : look.titleColor();
        int[] colours = {
            look.titleColor(),
            limpet.isPresent() || reading.charge().isPresent() ? status : look.hintColor(),
            look.hintColor()
        };
        for (int i = 0; i < lines.size(); i++) {
            graphics.text(font, lines.get(i), left + PAD, top + PAD + i * font.lineHeight, colours[i]);
        }
    }

    /**
     * Four strokes round the landing place, or, with {@code claw}, the four corners of a box round the limpet the arm
     * takes next, framed so they show on any rock; nothing while it is out of view.
     */
    private static void mark(GuiGraphicsExtractor graphics, Minecraft client, Vec3 at, int colour, boolean claw) {
        // The camera, not the eye: the chase view's stands blocks behind it, where a near mark lies elsewhere.
        Camera camera = client.gameRenderer.mainCamera();
        SonarMarkView.Spot spot = SonarMarkView.project(
                camera.position(),
                camera.yRot(),
                camera.xRot(),
                at,
                client.options.fov().get(),
                graphics.guiWidth(),
                graphics.guiHeight(),
                0);
        if (!spot.onScreen()) {
            return;
        }
        int frame = SonarLook.current().frameColor();
        if (claw) {
            corners(graphics, spot.x(), spot.y(), frame, colour);
            return;
        }
        int far = STROKE_GAP + STROKE;
        for (int side : new int[] {-1, 1}) {
            int low = side < 0 ? -far : STROKE_GAP + 1;
            int high = side < 0 ? -STROKE_GAP : far + 1;
            graphics.fill(spot.x() + low - 1, spot.y() - 1, spot.x() + high + 1, spot.y() + 2, frame);
            graphics.fill(spot.x() - 1, spot.y() + low - 1, spot.x() + 2, spot.y() + high + 1, frame);
            graphics.fill(spot.x() + low, spot.y(), spot.x() + high, spot.y() + 1, colour);
            graphics.fill(spot.x(), spot.y() + low, spot.x() + 1, spot.y() + high, colour);
        }
    }

    /** The corners of a square round ({@code x}, {@code y}), as a grab about to close. */
    private static void corners(GuiGraphicsExtractor graphics, int x, int y, int frame, int colour) {
        for (int sideX : new int[] {-1, 1}) {
            for (int sideY : new int[] {-1, 1}) {
                int cornerX = x + sideX * CORNER_OUT;
                int cornerY = y + sideY * CORNER_OUT;
                int left = Math.min(cornerX, cornerX - sideX * (STROKE - 1));
                int top = Math.min(cornerY, cornerY - sideY * (STROKE - 1));
                graphics.fill(left - 1, cornerY - 1, left + STROKE + 1, cornerY + 2, frame);
                graphics.fill(cornerX - 1, top - 1, cornerX + 2, top + STROKE + 1, frame);
                graphics.fill(left, cornerY, left + STROKE, cornerY + 1, colour);
                graphics.fill(cornerX, top, cornerX + 1, top + STROKE, colour);
            }
        }
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        if (client.gui.screen() == null) {
            besideChat(client, guiWidth, guiHeight, into);
        }
    }

    /** The box of the panel as it is drawn now, behind a screen too; adds nothing while it is not. */
    private static void besideChat(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        if (!client.gui.hud.isHidden() && shown(client)) {
            into.add(Layout.of(client.font, SonarLook.current(), guiHeight).box(client.font));
        }
    }
}
