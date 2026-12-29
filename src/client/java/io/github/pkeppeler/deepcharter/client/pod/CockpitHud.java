package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.fuel.ReturnChime;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud.Kind;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud.Line;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook.Gauge;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook.Layout;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook.Decal;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.client.ui.PixelDigits;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.SignalDecay.Fault;
import io.github.pkeppeler.deepcharter.pod.SignalDecay.Instrument;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.metadata.gui.GuiMetadataSection;
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The cockpit HUD (#247, {@link CockpitLook}): while the local player sits in a pod and the GUI is big enough for the Ribbon, the ribbon along the top edge, its gauges and
 * warning lamps, the scanner window hung from its end and the readout plate under that are the HUD, and the vanilla hearts, food, armour, air and experience are not drawn.
 * The vanilla hotbar and the held item's name stay (#1457): the pilot picks dynamite and the other consumables from the seat, so it must see the slot it is on
 * ({@link SeatedHotbar} lists it for {@link HudKeepClear}, and the plate stops short of it). The action bar stays too: the game says things there that a pilot must read
 * (a grab on the hull, a refusal), and the Ribbon has no other place for them. On foot, and with a GUI smaller than the Ribbon needs (or a pack that sets {@code enabled}
 * to 0), nothing here draws or hides anything.
 *
 * <p>Every piece goes through {@link #draw}, so the signal decay near the bottom of a layer (#502, {@link CockpitDecay}) wraps one place and not each gauge. It darkens a
 * gauge or the scanner's window, draws static over the scanner, makes a gauge or the plate's numbers jump, and swaps the plate for a tag. It never touches the hull lamp,
 * the burning lamp or the overloaded lamp, which stay true so that a pilot who dies or sticks in the dark still sees why, and the scanner's cells are drawn by
 * {@link ScannerHud} unchanged.
 *
 * <p>The cargo slot's gauge reads the pod's load against its climb limit (#1449, {@link CockpitReading#load}): a mark in the limit colour after
 * {@link Layout#loadLimit} segments, and the bar in that colour at and over it.
 *
 * <p>Each gauge is titled (#1436, a playtester could not tell what H or the plate's coloured numbers were): a tab under
 * its bar, riding the band's lower edge, holds the gauge's icon and its name in the gauge's colour ({@link Meter}), and
 * under them its value with its unit in the pixel digits (#1625, {@link #value}): fuel {@code 7.80/10L}, hull
 * {@code 100/100HP}, load {@code 13/50} (the ore tooltips' unitless mass), depth {@code 87/480m} and heat {@code 0%}.
 * The plate's tally holds only what no gauge shows: the bay's ore count over its slots, after the {@link Icon#CART}.
 *
 * <p>While the pod sinks fast, a SINK plate hangs under the band's middle (#1432, {@link CockpitReading#sink}, coloured
 * by {@link #sinkColor}). It reads the depth gauge's signal, as the altimeter does. Its title is the plate's own, a bar
 * beside it and the sink in metres a second under both ({@link #sinkValue}), so it needs no tab.
 * <p>The FUEL tab names what the engine burns ({@link #title}, #1438), so the plate needs no row for it: a row there
 * would push the plate over the seated hotbar at the smallest GUIs.
 */
public final class CockpitHud {
    /** How many warning lamps the Ribbon has: low fuel, low hull, burning, any other warning of the readout, and overloaded. */
    public static final int LAMPS = 5;

    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "cockpit");
    /**
     * The vanilla elements a seated pilot does not get: health, armour, hunger, air and experience, which the pod's gauges stand in for. The hotbar and the held item's name
     * are not here (#1457): the pilot uses consumables from the selected slot.
     */
    public static final List<Identifier> HIDDEN_WHILE_SEATED = List.of(
            VanillaHudElements.ARMOR_BAR,
            VanillaHudElements.HEALTH_BAR,
            VanillaHudElements.FOOD_BAR,
            VanillaHudElements.AIR_BAR,
            VanillaHudElements.MOUNT_HEALTH,
            VanillaHudElements.INFO_BAR,
            VanillaHudElements.EXPERIENCE_LEVEL);

    /** The pieces of the Ribbon that move or can fail, each drawn through {@link #draw}, and the instrument of the signal decay that fails with it. */
    public enum Part {
        FUEL(Instrument.FUEL),
        HULL(Instrument.HULL),
        CARGO(Instrument.CARGO),
        DEPTH(Instrument.DEPTH),
        HEAT(Instrument.HEAT),
        LAMPS(Instrument.LAMPS),
        SCANNER(Instrument.SCANNER),
        PLATE(Instrument.PLATE);

        private final Instrument instrument;

        Part(Instrument instrument) {
            this.instrument = instrument;
        }

        public Instrument instrument() {
            return instrument;
        }
    }

    /**
     * The icons a gauge's title and the plate's tally carry, each a GUI sprite {@code icon_<name>} ({@link Layout#sprite}) in white that is drawn tinted. A gauge's
     * is its {@link Meter#icon}; the {@link #CART} is no gauge's: it marks the tally's count of the ore in the bay, which is not the LOAD gauge's weight.
     */
    public enum Icon {
        FUEL,
        HULL,
        WEIGHT,
        DEPTH,
        HEAT,
        CART;

        String sprite() {
            return "icon_" + name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The gauges, in the order they sit on the band: each one's {@link Part}, its title's lang key under
     * {@code hud.deepcharter.cockpit.}, its icon, its colour when it is not in warning (its title's, its icon's and its
     * value's), its bar, and the widest value it shows (#1625), which its tab is sized for: every wide glyph of the
     * pixel digits is as wide as a digit, so the template only counts glyphs. {@code tools/cockpit_ribbon.py} holds the
     * same templates ({@code VALUE_TEMPLATES}): a tank of up to 99 litres, a hull of up to 9999 HP (a tier 6 hull is
     * 1800), a load of up to 999, the deepest floor in metres and a full share. The cargo slot's gauge reads the load
     * (#1449).
     */
    public enum Meter {
        FUEL(Part.FUEL, "fuel", Icon.FUEL, CockpitLook::fuelColor, Layout::fuel, "00.00/00L"),
        HULL(Part.HULL, "hull", Icon.HULL, CockpitLook::hullColor, Layout::hull, "0000/0000HP"),
        CARGO(Part.CARGO, "load", Icon.WEIGHT, CockpitLook::cargoColor, Layout::cargo, "000/000"),
        DEPTH(Part.DEPTH, "depth", Icon.DEPTH, CockpitLook::depthColor, Layout::depth, "0000/0000m"),
        HEAT(Part.HEAT, "heat", Icon.HEAT, CockpitLook::heatColor, Layout::heat, "000%");

        private final Part part;
        private final String title;
        private final Icon icon;
        private final ToIntFunction<CockpitLook> color;
        private final Function<Layout, Gauge> bar;
        private final String widest;

        Meter(
                Part part,
                String title,
                Icon icon,
                ToIntFunction<CockpitLook> color,
                Function<Layout, Gauge> bar,
                String widest) {
            this.part = part;
            this.title = title;
            this.icon = icon;
            this.color = color;
            this.bar = bar;
            this.widest = widest;
        }

        public Part part() {
            return part;
        }

        /** The gauge's title, as the tab under its bar shows it. */
        public Component title() {
            return Component.translatable("hud.deepcharter.cockpit." + title);
        }

        public Icon icon() {
            return icon;
        }

        public int color(CockpitLook look) {
            return color.applyAsInt(look);
        }

        public Gauge bar(Layout layout) {
            return bar.apply(layout);
        }

        /** The widest value the gauge shows, in the glyphs its tab is sized for. */
        public String widest() {
            return widest;
        }
    }

    /** The widest sink the SINK plate shows, in metres a second, which it is sized for. */
    public static final String SINK_WIDEST = "00m/s";

    /** As many as the knocks of the beat's sound. */
    private static final int BEAT_BARS = 4;

    /** Client ticks in a second: the sink is kept in blocks a tick, and read in metres a second. */
    private static final int TICKS_PER_SECOND = 20;

    private static final String PUMP_TITLE = "deepcharter.fuel.short.pump";

    /** The lang key of the plate's own row, the ore in the bay over its slots, which no plain readout has. */
    private static final String TALLY = "hud.deepcharter.pod.tally_cargo";

    private static final String HULL = "hud.deepcharter.pod.hull";
    private static final String OVERLOADED_FALLS = "hud.deepcharter.pod.overloaded_falls";

    /** The lang key of every short name the FUEL tab can show besides FUEL, which the tab's size reads. */
    private static final List<String> SHORT_KEYS = List.of(
            PUMP_TITLE,
            "deepcharter.fuel.short.minecraft.coal",
            "deepcharter.fuel.short.minecraft.charcoal",
            "deepcharter.fuel.short.deepcharter.biofuel",
            "deepcharter.fuel.short.mix");

    private static double burning;
    /** What is left on the gauge of the last slab of hot rock. */
    private static double seared;

    /** The pod whose slabs of hot rock {@link #hotSlabs} counts. */
    private static WeakReference<@Nullable PodEntity> hotPod = new WeakReference<>(null);

    private static int hotSlabs;
    /** Client ticks the SINK plate stays up: reset while the pod sinks past its show share, counted down after. */
    private static int sinkHold;

    private CockpitHud() {}

    public static void init() {
        for (Identifier element : HIDDEN_WHILE_SEATED) {
            // keep-clear-ok: this takes vanilla's own bars away while seated; it draws nothing of its own
            HudElementRegistry.replaceElement(element, original -> (graphics, deltaTracker) -> {
                if (seated(Minecraft.getInstance()).isEmpty()) {
                    original.extractRenderState(graphics, deltaTracker);
                }
            });
        }
        // After the vanilla overlays (the vignette darkens the corners of whatever is under it, and the scanner sits in
        // one) and the front camera's feed, which is the first element,
        // and before the crosshair and everything the other features draw (the altimeter, a transmission), which stay
        // over the Ribbon.
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, ID, CockpitHud::extract);
        ClientTickEvents.END_CLIENT_TICK.register(CockpitHud::tick);
        HudKeepClear.register(CockpitHud::keepClear);
        SeatedHotbar.init();
    }

    /** The layout in force when the local player sits in a pod and the Ribbon fits the GUI; empty on foot, with the cockpit off, or on a GUI too small for it. */
    public static Optional<Layout> seated(Minecraft client) {
        return seated(
                client,
                client.getWindow().getGuiScaledWidth(),
                client.getWindow().getGuiScaledHeight());
    }

    /** {@link #seated(Minecraft)} on a GUI {@code guiWidth} x {@code guiHeight}, which the client's window need not have. */
    public static Optional<Layout> seated(Minecraft client, int guiWidth, int guiHeight) {
        if (client.player == null || !(client.player.getVehicle() instanceof PodEntity)) {
            return Optional.empty();
        }
        CockpitLook look = CockpitLook.current();
        return look.fits(guiWidth, guiHeight)
                ? Optional.of(look.ribbon().below(HudTop.margin(client)))
                : Optional.empty();
    }

    /**
     * Whether the cockpit's plate shows the text readout: the local player is the pilot of a pod and the Ribbon fits.
     * The plain HUD's readout stays quiet then.
     */
    public static boolean showsReadout(Minecraft client) {
        return showsReadout(
                client,
                client.getWindow().getGuiScaledWidth(),
                client.getWindow().getGuiScaledHeight());
    }

    /** {@link #showsReadout(Minecraft)} on a GUI {@code guiWidth} x {@code guiHeight}. */
    public static boolean showsReadout(Minecraft client, int guiWidth, int guiHeight) {
        LocalPlayer player = client.player;
        return player != null
                && seated(client, guiWidth, guiHeight).isPresent()
                && player.getVehicle() instanceof PodEntity pod
                && PodSeat.showsPodStatus(pod, player);
    }

    /**
     * What a popup keeps clear of while the cockpit is up: the ribbon, which holds the gauges, the lamps and the altimeter's recess,
     * the scanner's bezel when the pod has a map, and, with the readout, each gauge's title and the plate where it hangs.
     */
    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        into.addAll(covers(client, guiWidth, guiHeight));
    }

    /**
     * What the cockpit covers on a GUI {@code guiWidth} x {@code guiHeight} as it draws now, the rectangles
     * {@link #keepClear} gives a popup; empty when it is not drawn. The account line reads it to stay clear (#1642).
     */
    public static List<HudKeepClear.Rect> covers(Minecraft client, int guiWidth, int guiHeight) {
        List<HudKeepClear.Rect> into = new ArrayList<>();
        Optional<Layout> seated = seated(client, guiWidth, guiHeight);
        PodEntity pod = seatedPod(client);
        if (seated.isEmpty() || pod == null || client.player == null) {
            return into;
        }
        Layout layout = seated.get();
        into.add(rect("cockpit ribbon", layout.band(), guiWidth, guiHeight));
        if (ScannerHud.hasMap()) {
            into.add(rect("cockpit scanner window", layout.scanner(), guiWidth, guiHeight));
            into.add(rect("cockpit scanner bezel", layout.cap(), guiWidth, guiHeight));
        }
        if (showsReadout(client, guiWidth, guiHeight)) {
            CockpitLook look = CockpitLook.current();
            for (Meter gauge : Meter.values()) {
                if (gauge.bar(layout).on()) {
                    into.add(titleBox(client.font, layout, look, gauge, guiWidth, guiHeight)
                            .rect("cockpit " + gauge.name().toLowerCase(Locale.ROOT) + " title"));
                }
            }
            beat(pod).ifPresent(beat -> {
                into.add(beatBox(client.font, layout, look, guiWidth, guiHeight).rect("cockpit beat"));
                if (beat.swell() > 0) {
                    into.add(beatBarsBox(look, guiWidth, guiHeight).rect("cockpit beat bars"));
                }
            });
            if (sinkShown(pod)) {
                into.add(sinkBox(client.font, layout, look, guiWidth, guiHeight).rect("cockpit sink"));
            }
            plate(client, guiWidth, guiHeight).ifPresent(into::add);
        }
        return into;
    }

    /**
     * Where the readout plate is on a GUI {@code guiWidth} x {@code guiHeight} as it draws now; empty when the cockpit
     * shows no readout. Chat keeps clear of it ({@link ChatKeepsClear}, #1888).
     */
    public static Optional<HudKeepClear.Rect> plate(Minecraft client, int guiWidth, int guiHeight) {
        Optional<Layout> seated = seated(client, guiWidth, guiHeight);
        PodEntity pod = seatedPod(client);
        if (seated.isEmpty() || pod == null || client.player == null || !showsReadout(client, guiWidth, guiHeight)) {
            return Optional.empty();
        }
        Layout layout = seated.get();
        CockpitLook look = CockpitLook.current();
        List<Row> rows = plateRows(
                client.font,
                layout,
                look,
                rows(pod, look, PodStatusHud.readout(client.player, pod)),
                SeatedHotbar.slots(client, guiWidth, guiHeight),
                guiWidth,
                guiHeight);
        return Optional.of(
                plateBox(client.font, layout, look, rows, guiWidth, guiHeight).rect("cockpit readout plate"));
    }

    private static HudKeepClear.Rect rect(String what, Decal decal, int guiWidth, int guiHeight) {
        return new HudKeepClear.Rect(what, decal.left(guiWidth), decal.top(guiHeight), decal.width(), decal.height());
    }

    /** The heat gauge's reading, 0 to 1: the burning of the hull, eased, and the jump at each slab of hot rock. */
    public static double heat() {
        return Math.max(burning, seared);
    }

    /** The part of {@link #heat} that is lava on the hull, eased: what heats the outside camera's lens. */
    public static double burning() {
        return burning;
    }

    private static void tick(Minecraft client) {
        if (client.player == null || !(client.player.getVehicle() instanceof PodEntity pod)) {
            burning = 0;
            seared = 0;
            // What the pod bores while nobody looks at the gauge is not shown later.
            hotPod.clear();
            sinkHold = 0;
            return;
        }
        CockpitLook look = CockpitLook.current();
        burning = pod.hullBurning()
                ? Math.min(1.0, burning + look.heatRisePerTick())
                : Math.max(0.0, burning - look.heatFallPerTick());
        seared = pod == hotPod.get() && pod.hotSlabs() != hotSlabs
                ? look.heatHotSlab()
                : Math.max(0.0, seared - look.heatFallPerTick());
        hotPod = new WeakReference<>(pod);
        hotSlabs = pod.hotSlabs();
        if (pod.onGround()) {
            sinkHold = 0;
        } else if (CockpitReading.of(pod, heat()).sink() >= look.sink().showShare()) {
            sinkHold = look.sink().holdTicks() + 1;
        } else if (sinkHold > 0) {
            sinkHold--;
        }
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        PodEntity pod = seatedPod(client);
        Optional<Layout> seated = seated(client);
        if (player == null || pod == null || seated.isEmpty()) {
            return;
        }
        Layout layout = seated.get();
        CockpitLook look = CockpitLook.current();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        CockpitDecay decay = CockpitDecay.of(client, pod, look);
        decal(graphics, layout.sprite("part_a"), layout.band(), width, height);
        // A pod with no scanner has no map to show, so it hangs no bezel either. The bezel is the cab's, not the
        // signal's: it stays when the window goes dark.
        if (ScannerHud.hasMap()) {
            draw(
                    graphics,
                    decay,
                    Part.SCANNER,
                    layout.scanner(),
                    () -> ScannerHud.drawInWindow(graphics, client, layout.scanner()));
            decal(graphics, layout.sprite("cap"), layout.cap(), width, height);
            if (decay.fault(Part.SCANNER) != Fault.DROP) {
                ScannerHud.drawTitleUnder(graphics, client, layout.scanner());
            }
        }
        if (!showsReadout(client)) {
            return;
        }
        CockpitReading reading = CockpitReading.of(pod, heat());
        List<Line> lines = PodStatusHud.readout(player, pod);
        boolean fuelLow = PodFuel.isLow(pod.fuel());
        boolean hullLow = reading.hull() <= look.hullLowFraction() || BeatFeel.flashes(pod);
        bar(graphics, decay, layout, Meter.FUEL, reading.fuel(), fuelLow, look);
        if (decay.fault(Part.FUEL) != Fault.DROP) {
            ReturnGauge.mark(pod).ifPresent(mark -> returnMark(graphics, layout, mark, look));
        }
        bar(graphics, decay, layout, Meter.HULL, reading.hull(), hullLow, look);
        draw(
                graphics,
                decay,
                Part.CARGO,
                layout.cargo().area(),
                () -> loadGauge(graphics, layout, decay, reading, look));
        bar(graphics, decay, layout, Meter.DEPTH, reading.depth(), false, look);
        bar(graphics, decay, layout, Meter.HEAT, reading.heat(), false, look);
        titles(graphics, client.font, layout, look, pod, reading, decay);
        // The beat takes hull, so the signal's decay never hides it, as it never hides the hull's lamp.
        beat(pod).ifPresent(beat -> {
            beatReadout(graphics, client.font, layout, look, beat);
            beatBars(graphics, look, beat);
        });
        if (sinkShown(pod) && decay.fault(Part.DEPTH) != Fault.DROP) {
            double bar = Math.min(
                    1.0, reading.sink() * look.sink().limit() / look.sink().segments());
            sinkReadout(
                    graphics,
                    client.font,
                    layout,
                    look,
                    decay.shown(Part.DEPTH, bar),
                    decay.garbled(Part.DEPTH, sinkValue(reading.sinkSpeed())));
        }
        draw(
                graphics,
                decay,
                Part.LAMPS,
                null,
                () -> lamps(
                        graphics,
                        layout.lamps(),
                        decayedLamps(decay, lampsLit(fuelLow, hullLow, pod.hullBurning(), reading.overloaded(), lines)),
                        new int[] {
                            look.lowColor(), look.lowColor(), look.heatColor(), look.depthColor(), look.lowColor()
                        },
                        look));
        draw(
                graphics,
                decay,
                Part.PLATE,
                null,
                () -> plate(graphics, client, layout, look, decay, rows(pod, look, lines)));
    }

    private static @Nullable PodEntity seatedPod(Minecraft client) {
        LocalPlayer player = client.player;
        return player != null && player.getVehicle() instanceof PodEntity pod ? pod : null;
    }

    /**
     * Draws one piece of the Ribbon in the signal decay's frame: a part that is dark is not drawn and its {@code slot} is filled with the dead colour (a piece with no slot, the
     * lamps and the plate, handles its own dark), and the scanner's window gets its static. A part that jumps draws through {@link CockpitDecay#shown}.
     */
    private static void draw(
            GuiGraphicsExtractor graphics, CockpitDecay decay, Part part, @Nullable Decal slot, Runnable piece) {
        if (slot != null && decay.fault(part) == Fault.DROP) {
            decay.dead(graphics, slot);
            return;
        }
        piece.run();
        if (part == Part.SCANNER && decay.intensity() > 0) {
            decay.noise(graphics, Objects.requireNonNull(slot, "the scanner is drawn into its window"));
        }
    }

    /**
     * The lamps as the decay lets them read: the fuel lamp and the alert lamp go dark or show a false state, and the hull lamp, the burning lamp and the overloaded
     * lamp never change, so a pilot who is dying or stuck in the dark still sees why.
     */
    public static boolean[] decayedLamps(CockpitDecay decay, boolean[] lit) {
        return new boolean[] {decay.lampShown(lit[0], 0), lit[1], lit[2], decay.lampShown(lit[3], 1), lit[4]};
    }

    /** The altimeter's reading as the decay lets it read: gone when the depth gauge is dark, its digits jumping when it jumps. Not seated in a pod, the reading as given; empty only on a drop-out of the depth gauge. */
    public static Optional<Component> altimeter(Minecraft client, int guiWidth, int guiHeight, Component reading) {
        PodEntity pod = seatedPod(client);
        if (pod == null || seated(client, guiWidth, guiHeight).isEmpty()) {
            return Optional.of(reading);
        }
        CockpitDecay decay = CockpitDecay.of(client, pod, CockpitLook.current());
        return decay.fault(Part.DEPTH) == Fault.DROP
                ? Optional.empty()
                : Optional.of(decay.garbled(Part.DEPTH, reading));
    }

    private static void decal(GuiGraphicsExtractor graphics, Identifier sprite, Decal decal, int width, int height) {
        if (decal.on()) {
            CrtDraw.sprite(graphics, sprite, decal.left(width), decal.top(height), decal.width(), decal.height());
        }
    }

    /** {@code meter}'s bar at {@code value} in its colour, or the low colour when {@code low}, through {@link #draw} in the signal decay's frame. */
    private static void bar(
            GuiGraphicsExtractor graphics,
            CockpitDecay decay,
            Layout layout,
            Meter meter,
            double value,
            boolean low,
            CockpitLook look) {
        Gauge bar = meter.bar(layout);
        int color = low ? look.lowColor() : meter.color(look);
        draw(
                graphics,
                decay,
                meter.part(),
                bar.area(),
                () -> gauge(graphics, bar, decay.shown(meter.part(), value), color, look));
    }

    /** Draws one bar gauge at {@code value} (0 to 1): segments of {@code color} lit from its start, at least one when the value is above 0, over unlit ones. */
    private static void gauge(GuiGraphicsExtractor graphics, Gauge gauge, double value, int color, CockpitLook look) {
        if (!gauge.on()) {
            return;
        }
        int left = gauge.area().left(graphics.guiWidth());
        int top = gauge.area().top(graphics.guiHeight());
        int width = gauge.area().width();
        int height = gauge.area().height();
        int lit = (int) Math.ceil(value * gauge.segments() - 1e-9);
        switch (gauge.kind()) {
            case ACROSS -> {
                for (int i = 0; i < gauge.segments(); i++) {
                    int from = left + i * width / gauge.segments();
                    int to = left + (i + 1) * width / gauge.segments() - 1;
                    graphics.fill(from, top, to, top + height, i < lit ? color : look.offColor());
                }
            }
            case UP -> {
                for (int i = 0; i < gauge.segments(); i++) {
                    int bottom = top + height - i * height / gauge.segments();
                    int from = top + height - (i + 1) * height / gauge.segments() + 1;
                    graphics.fill(left, from, left + width, bottom, i < lit ? color : look.offColor());
                }
            }
        }
    }

    /**
     * Which of the {@link #LAMPS} are lit: low fuel, low hull, the hull burning, any line of the readout that is a warning ({@link Kind#ALERT}), and a load the rotor
     * cannot climb with.
     */
    public static boolean[] lampsLit(
            boolean fuelLow, boolean hullLow, boolean burning, boolean overloaded, List<Line> readout) {
        return new boolean[] {
            fuelLow, hullLow, burning, readout.stream().anyMatch(line -> line.kind() == Kind.ALERT), overloaded
        };
    }

    /**
     * The load gauge: the load as a share of the bar, which runs to {@code segments / loadLimit} of the climb limit, in the gauge's colour under the limit and the limit
     * colour at and over it, and the limit's mark, a line in the limit colour through the gap before segment {@code loadLimit} and a pixel past the bar each side.
     * The brake limit's mark ({@link #brakeMark}) is a line the same height in the SINK warning colour.
     */
    private static void loadGauge(
            GuiGraphicsExtractor graphics,
            Layout layout,
            CockpitDecay decay,
            CockpitReading reading,
            CockpitLook look) {
        Gauge gauge = layout.cargo();
        if (!gauge.on()) {
            return;
        }
        double share = Math.min(1.0, reading.load() * layout.loadLimit() / gauge.segments());
        gauge(
                graphics,
                gauge,
                decay.shown(Part.CARGO, share),
                reading.overloaded() ? look.lowColor() : look.cargoColor(),
                look);
        int left = gauge.area().left(graphics.guiWidth());
        int top = gauge.area().top(graphics.guiHeight());
        int mark = left + layout.loadLimit() * gauge.area().width() / gauge.segments() - 1;
        graphics.fill(mark, top - 1, mark + 1, top + gauge.area().height() + 1, look.lowColor());
        int brake = brakeMark(gauge, layout, reading, left);
        if (brake >= 0) {
            graphics.fill(
                    brake,
                    top - 1,
                    brake + 1,
                    top + gauge.area().height() + 1,
                    look.sink().warnColor());
        }
    }

    /**
     * The return gauge's mark on the fuel bar (#1275): a line across the bar where the fuel the climb to the pad takes
     * falls, a pixel past the bar each side, as the load gauge's limit mark is drawn. In the return colour while the
     * tank can pay the climb, and in the warning colour at the bar's far end when it cannot: a climb that takes more
     * than a full tank, or a load the rotor cannot climb with at all. It flashes in the warning colour as the tier 2
     * chime sounds ({@link ReturnChime#flashLit}).
     */
    private static void returnMark(
            GuiGraphicsExtractor graphics, Layout layout, ReturnGauge.Mark mark, CockpitLook look) {
        Gauge gauge = Meter.FUEL.bar(layout);
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        OptionalInt at = returnMarkAt(gauge, mark, width, height);
        if (at.isEmpty()) {
            return;
        }
        int color = beyondTheTank(mark) || ReturnChime.flashLit() ? look.lowColor() : look.returnColor();
        int left = gauge.area().left(width);
        int top = gauge.area().top(height);
        int line = at.getAsInt();
        switch (gauge.kind()) {
            case ACROSS ->
                graphics.fill(line, top - 1, line + 1, top + gauge.area().height() + 1, color);
            case UP -> graphics.fill(left - 1, line, left + gauge.area().width() + 1, line + 1, color);
        }
    }

    /**
     * Where the return mark sits on {@code gauge}: the GUI x of its line on a bar that fills across, the GUI y on one
     * that fills up. Empty with no gauge in the pack, and at or above the pad, where the climb takes nothing.
     */
    public static OptionalInt returnMarkAt(Gauge gauge, ReturnGauge.Mark mark, int guiWidth, int guiHeight) {
        if (!gauge.on() || (mark.climbs() && !(mark.percent() > 0f))) {
            return OptionalInt.empty();
        }
        double share = beyondTheTank(mark)
                ? 1.0
                : mark.percent() / PodTuning.DEFAULT.shell().fullFuel();
        int left = gauge.area().left(guiWidth);
        int top = gauge.area().top(guiHeight);
        return switch (gauge.kind()) {
            case ACROSS ->
                OptionalInt.of(left + (int) Math.round(share * gauge.area().width()) - 1);
            case UP ->
                OptionalInt.of(top
                        + gauge.area().height()
                        - (int) Math.round(share * gauge.area().height()));
        };
    }

    /**
     * Whether no tank pays the climb: it takes more than a full one, or the rotor cannot climb with the load at all.
     */
    public static boolean beyondTheTank(ReturnGauge.Mark mark) {
        return !mark.climbs() || mark.percent() > PodTuning.DEFAULT.shell().fullFuel();
    }

    /**
     * The x of the brake limit's mark on the load gauge (#1971): where the brake limit falls on the bar, in the SINK
     * readout's warning colour, since it is the load past which a fall lands hard. -1 when the limit is past the bar's
     * end, or on the climb limit's own mark.
     */
    public static int brakeMark(Gauge gauge, Layout layout, CockpitReading reading, int left) {
        int width = gauge.area().width();
        int at = left + (int) Math.round(reading.brake() * layout.loadLimit() * width / gauge.segments()) - 1;
        int climb = left + layout.loadLimit() * width / gauge.segments() - 1;
        return at > climb && at < left + width ? at : -1;
    }

    /**
     * Where {@code gauge}'s title tab is: its icon, {@link CockpitLook#iconGap} and its title in the game's font (the
     * terminal font's 6 pixels read as "I NAD" at GUI scale 1), as tall as the font's capitals
     * ({@link CockpitLook#titleTextHeight}), and {@link CockpitLook#titleGap} under them the row of its value in the
     * pixel digits (#1625), as wide as the widest of the two, {@link CockpitLook#titleGap} inside the tab sprite's
     * border; centred under the bar and {@link Layout#titleY} under the band's top, so it rides the band's lower edge
     * (on a narrow GUI, the joint of the band and the scanner's bezel).
     */
    public static Box titleBox(Font font, Layout layout, CockpitLook look, Meter gauge, int guiWidth, int guiHeight) {
        GuiSpriteScaling.NineSlice.Border border = spriteBorder(layout.sprite("tab"));
        int content = Math.max(
                look.iconWidth() + look.iconGap() + titleWidth(font, gauge),
                PixelDigits.width(gauge.widest(), look.digits()));
        int width = border.left() + border.right() + 2 * look.titleGap() + content;
        int height = border.top() + border.bottom() + 2 * look.titleGap() + look.titleTextHeight() + valueRow(look);
        Decal area = gauge.bar(layout).area();
        int left = area.left(guiWidth) + Math.floorDiv(area.width() - width, 2);
        return new Box(left, layout.band().top(guiHeight) + layout.titleY(), width, height);
    }

    /**
     * The title on {@code gauge}'s tab for {@code pod}: the gauge's word, except that the FUEL tab names what the
     * engine burns (#1438), as {@link PodStatusHud#fuelLine} does: the short name of the solid fuel still in the tank,
     * "PUMP" for pump fuel, and the plain "FUEL" for an empty tank, where nothing burns.
     */
    public static Component title(Meter gauge, PodEntity pod) {
        if (gauge != Meter.FUEL || !(pod.fuel() > 0f)) {
            return gauge.title();
        }
        return EngineSoot.solidLeft(pod)
                .map(EngineSoot.Solid::shortName)
                .orElseGet(() -> Component.translatable(PUMP_TITLE));
    }

    /**
     * The width of the text of {@code gauge}'s tab: the FUEL tab's is that of the widest title it can show, so it keeps
     * its size as the title changes.
     */
    private static int titleWidth(Font font, Meter gauge) {
        return (gauge == Meter.FUEL ? fuelTitles() : List.of(gauge.title()))
                .stream().mapToInt(font::width).max().orElseThrow();
    }

    /** Every title the FUEL tab can show. */
    public static List<Component> fuelTitles() {
        return Stream.concat(Stream.of(Meter.FUEL.title()), SHORT_KEYS.stream().map(Component::translatable))
                .toList();
    }

    /** The height of a tab's value row under its title: {@link CockpitLook#titleGap} and the pixel digits. */
    private static int valueRow(CockpitLook look) {
        return look.titleGap() + look.digits().height();
    }

    /**
     * Each gauge's title and its value under it. The titles are the cab's labels, not the signal's, so they stay when a
     * gauge goes dark; a value is the signal's, so it goes with a dark gauge and its digits jump with a jumping one. A
     * value is in the low colour when its gauge is.
     */
    private static void titles(
            GuiGraphicsExtractor graphics,
            Font font,
            Layout layout,
            CockpitLook look,
            PodEntity pod,
            CockpitReading reading,
            CockpitDecay decay) {
        GuiSpriteScaling.NineSlice.Border border = spriteBorder(layout.sprite("tab"));
        for (Meter gauge : Meter.values()) {
            if (!gauge.bar(layout).on()) {
                continue;
            }
            Component title = title(gauge, pod);
            Box box = titleBox(font, layout, look, gauge, graphics.guiWidth(), graphics.guiHeight());
            CrtDraw.sprite(graphics, layout.sprite("tab"), box.left(), box.top(), box.width(), box.height());
            int x = box.left() + border.left() + look.titleGap();
            int y = box.top() + border.top() + look.titleGap();
            int color = gauge.color(look);
            icon(graphics, layout, look, gauge.icon(), x, y, color);
            graphics.text(font, title, x + look.iconWidth() + look.iconGap(), y, color);
            if (decay.fault(gauge.part()) != Fault.DROP) {
                valueDigits(
                        graphics,
                        look,
                        box,
                        border,
                        decay.garbled(gauge.part(), value(gauge, pod, reading)),
                        y + look.titleTextHeight() + look.titleGap(),
                        low(gauge, pod, reading, look) ? look.lowColor() : color);
            }
        }
    }

    /**
     * Whether {@code gauge} reads in warning, as its bar does: fuel at the low-fuel beep, the hull under its low share,
     * a load the rotor cannot climb with.
     */
    private static boolean low(Meter gauge, PodEntity pod, CockpitReading reading, CockpitLook look) {
        return switch (gauge) {
            case FUEL -> PodFuel.isLow(pod.fuel());
            case HULL -> reading.hull() <= look.hullLowFraction() || BeatFeel.flashes(pod);
            case CARGO -> reading.overloaded();
            case DEPTH, HEAT -> false;
        };
    }

    /**
     * {@code gauge}'s value for {@code pod} (#1625), as its tab shows it under the title: fuel in litres to two
     * decimals over the tank, the hull in HP over its most, the load over the climb limit in the ore tooltips' unitless
     * mass (#1538, #1541), the depth in metres over the deepest floor (#1604), and the heat a share. The units are the
     * upgrade terminal's and the spec sheets' (#1494). Not a lang key: the pixel digits hold only these glyphs, and a
     * translation with another would be refused.
     */
    public static String value(Meter gauge, PodEntity pod, CockpitReading reading) {
        return switch (gauge) {
            case FUEL -> fuelValue(FuelPump.litres(pod), PodStats.of(pod).tankLitres());
            case HULL -> hullValue(pod.hull(), pod.maxHull());
            case CARGO -> {
                PodLoad load = PodLoad.of(pod);
                yield loadValue(load.load(), load.climbLimit());
            }
            case DEPTH -> depthValue(Depth.of(pod.level(), pod.getBlockY()), LayerChain.deepestDepth(pod.level()));
            case HEAT -> heatValue(reading.heat());
        };
    }

    /** Litres to two decimals over the tank in whole litres: {@code 2.83/10L}. */
    public static String fuelValue(float litres, float tank) {
        return String.format(Locale.ROOT, "%.2f/%dL", litres, Math.round(tank));
    }

    /** Hull points over the most, whole: {@code 87/120HP}. */
    public static String hullValue(float hull, float most) {
        return Math.round(hull) + "/" + Math.round(most) + "HP";
    }

    /** The load over the climb limit, whole and unitless, as an ore's mass and an engine's lift read: {@code 13/50}. */
    public static String loadValue(float load, float climbLimit) {
        return Math.round(load) + "/" + Math.round(climbLimit);
    }

    /** The depth in metres over the deepest floor, 0 above sea level as the bar is empty there: {@code 87/480m}. */
    public static String depthValue(int depth, int deepest) {
        return Math.max(0, depth) + "/" + deepest + "m";
    }

    /** The heat, 0 to 1, as a whole share: {@code 45%}. */
    public static String heatValue(double heat) {
        return Math.round(heat * 100) + "%";
    }

    /** A sink of {@code blocksPerTick} in whole metres a second, a block a metre: {@code 12m/s}. */
    public static String sinkValue(double blocksPerTick) {
        return Math.round(blocksPerTick * TICKS_PER_SECOND) + "m/s";
    }

    /** {@code icon} at ({@code x}, {@code y}), its white tinted {@code color}. */
    private static void icon(
            GuiGraphicsExtractor graphics, Layout layout, CockpitLook look, Icon icon, int x, int y, int color) {
        graphics.blitSprite(
                RenderPipelines.GUI_TEXTURED,
                layout.sprite(icon.sprite()),
                x,
                y,
                look.iconWidth(),
                look.titleTextHeight(),
                color);
    }

    /** Whether the SINK plate is up: the pod is airborne and sank past the show share within the plate's hold time. */
    public static boolean sinkShown(PodEntity pod) {
        return sinkHold > 0 && !pod.onGround();
    }

    /**
     * The beat of layer 7 (#2813) for a pod that stands in it: its plate is the SINK plate's place, which a pod needs
     * only in the air.
     */
    public static Optional<Beat> beat(PodEntity pod) {
        return pod.onGround() ? Beat.at(pod.level(), pod.getBlockY()) : Optional.empty();
    }

    private static Component beatTitleText() {
        return Component.translatable("hud.deepcharter.cockpit.beat");
    }

    /** Where the BEAT plate is: as {@link #sinkBox}, for its own title. */
    public static Box beatBox(Font font, Layout layout, CockpitLook look, int guiWidth, int guiHeight) {
        return tabBox(font, layout, look, beatTitleText(), guiWidth, guiHeight);
    }

    /** The ticks to the next beat in seconds, to a tenth: {@code 3.4s}. */
    public static String beatValue(Beat beat) {
        return beat.strikes() ? "0.0s" : String.format(Locale.ROOT, "%.1fs", beat.until() / (double) TICKS_PER_SECOND);
    }

    /** Where the beat's four bars are: over the crosshair, where a pilot who drills looks. */
    public static Box beatBarsBox(CockpitLook look, int guiWidth, int guiHeight) {
        CockpitLook.BeatLook beat = look.beat();
        return new Box(
                (guiWidth - beat.barsWidth()) / 2 - 1,
                guiHeight / 2 - beat.barsAbove() - beat.barsHeight() - 1,
                beat.barsWidth() + 1,
                beat.barsHeight() + 2);
    }

    /** The four bars: one more each half second of the swell, as the knocks fall, and all of them red on the stroke. */
    private static void beatBars(GuiGraphicsExtractor graphics, CockpitLook look, Beat beat) {
        if (beat.swell() <= 0) {
            return;
        }
        Box box = beatBarsBox(look, graphics.guiWidth(), graphics.guiHeight());
        graphics.fill(
                box.left(),
                box.top(),
                box.left() + box.width(),
                box.top() + box.height(),
                look.beat().backColor());
        int color = beat.strikes() ? look.lowColor() : look.sink().warnColor();
        int lit = (int) Math.ceil(beat.swell() * BEAT_BARS - 1e-9);
        for (int i = 0; i < BEAT_BARS; i++) {
            int from = box.left() + 1 + i * look.beat().barsWidth() / BEAT_BARS;
            int to = box.left() + (i + 1) * look.beat().barsWidth() / BEAT_BARS;
            graphics.fill(from, box.top() + 1, to, box.top() + box.height() - 1, i < lit ? color : look.offColor());
        }
    }

    /** The BEAT plate: its bar fills as the beat swells, and all of it is in the warning colour while it is on. */
    private static void beatReadout(
            GuiGraphicsExtractor graphics, Font font, Layout layout, CockpitLook look, Beat beat) {
        int color = beat.strikes()
                ? look.lowColor()
                : beat.swell() > 0 ? look.sink().warnColor() : look.hullColor();
        tab(
                graphics,
                font,
                layout,
                look,
                beatBox(font, layout, look, graphics.guiWidth(), graphics.guiHeight()),
                beatTitleText(),
                beat.swell(),
                beatValue(beat),
                color);
    }

    private static Component sinkTitleText() {
        return Component.translatable("hud.deepcharter.cockpit.sink");
    }

    /**
     * Where the SINK plate is: the title and the bar side by side on a tab, and under them the sink's value row
     * (#1625), {@link CockpitLook#titleGap} past the tab sprite's border, as tall as the taller of the font's capitals
     * and the bar and the value row, centred under the band (so under the altimeter's recess) and hung from its lower
     * edge.
     */
    public static Box sinkBox(Font font, Layout layout, CockpitLook look, int guiWidth, int guiHeight) {
        return tabBox(font, layout, look, sinkTitleText(), guiWidth, guiHeight);
    }

    private static Box tabBox(
            Font font, Layout layout, CockpitLook look, Component title, int guiWidth, int guiHeight) {
        GuiSpriteScaling.NineSlice.Border border = spriteBorder(layout.sprite("tab"));
        CockpitLook.SinkLook sink = look.sink();
        int width = Math.max(
                        font.width(title) + sink.barGap() + sink.barWidth(),
                        PixelDigits.width(SINK_WIDEST, look.digits()))
                + border.left()
                + border.right()
                + 2 * look.titleGap();
        int height = Math.max(look.titleTextHeight(), sink.barHeight())
                + valueRow(look)
                + border.top()
                + border.bottom()
                + 2 * look.titleGap();
        Decal band = layout.band();
        return new Box(
                band.left(guiWidth) + (band.width() - width) / 2, band.top(guiHeight) + band.height(), width, height);
    }

    /**
     * The SINK readout's colour at a sink of {@code share} of the buffer: the hull gauge's, {@code ribbonWarn} from the
     * warning share, the warning colour past 1.
     */
    public static int sinkColor(double share, CockpitLook look) {
        if (share > 1.0) {
            return look.lowColor();
        }
        return share >= look.sink().warnShare() ? look.sink().warnColor() : look.hullColor();
    }

    /**
     * The SINK plate with its bar at {@code bar} (0 to 1, the full bar {@code segments / limit} of the buffer): its
     * title, its bar lit to it with the buffer marked in the warning colour, and under them {@code value}, centred.
     */
    private static void sinkReadout(
            GuiGraphicsExtractor graphics, Font font, Layout layout, CockpitLook look, double bar, String value) {
        CockpitLook.SinkLook sink = look.sink();
        Box box = sinkBox(font, layout, look, graphics.guiWidth(), graphics.guiHeight());
        int color = sinkColor(bar * sink.segments() / sink.limit(), look);
        int left = tab(graphics, font, layout, look, box, sinkTitleText(), bar, value, color);
        int top = tabBarTop(layout, look, box);
        int mark = left + sink.limit() * sink.barWidth() / sink.segments() - 1;
        graphics.fill(mark, top - 1, mark + 1, top + sink.barHeight() + 1, look.lowColor());
    }

    private static int tabBarTop(Layout layout, CockpitLook look, Box box) {
        int barHeight = look.sink().barHeight();
        return box.top()
                + spriteBorder(layout.sprite("tab")).top()
                + look.titleGap()
                + (Math.max(look.titleTextHeight(), barHeight) - barHeight) / 2;
    }

    /** A plate under the band: {@code title}, a bar lit to {@code bar}, {@code value} under both. The bar's left. */
    private static int tab(
            GuiGraphicsExtractor graphics,
            Font font,
            Layout layout,
            CockpitLook look,
            Box box,
            Component title,
            double bar,
            String value,
            int color) {
        CrtDraw.sprite(graphics, layout.sprite("tab"), box.left(), box.top(), box.width(), box.height());
        GuiSpriteScaling.NineSlice.Border border = spriteBorder(layout.sprite("tab"));
        CockpitLook.SinkLook sink = look.sink();
        int x = box.left() + border.left() + look.titleGap();
        int y = box.top() + border.top() + look.titleGap();
        int content = Math.max(look.titleTextHeight(), sink.barHeight());
        graphics.text(font, title, x, y + (content - look.titleTextHeight()) / 2, color);
        int left = x + font.width(title) + sink.barGap();
        int top = tabBarTop(layout, look, box);
        int lit = (int) Math.ceil(bar * sink.segments() - 1e-9);
        for (int i = 0; i < sink.segments(); i++) {
            int from = left + i * sink.barWidth() / sink.segments();
            int to = left + (i + 1) * sink.barWidth() / sink.segments() - 1;
            graphics.fill(from, top, to, top + sink.barHeight(), i < lit ? color : look.offColor());
        }
        valueDigits(graphics, look, box, border, value, y + content + look.titleGap(), color);
        return left;
    }

    /** {@code value} in the pixel digits at {@code y}, centred between {@code box}'s borders. */
    private static void valueDigits(
            GuiGraphicsExtractor graphics,
            CockpitLook look,
            Box box,
            GuiSpriteScaling.NineSlice.Border border,
            String value,
            int y,
            int color) {
        int inside = box.width() - border.left() - border.right() - 2 * look.titleGap();
        int x = box.left() + border.left() + look.titleGap() + (inside - PixelDigits.width(value, look.digits())) / 2;
        CrtDraw.pixelDigits(graphics, value, x, y, color, look.digits());
    }

    /** The warning lamps: {@link #LAMPS} squares in a row (a slot wider than it is tall) or a column, each lit in its colour or off. */
    private static void lamps(
            GuiGraphicsExtractor graphics, Decal slot, boolean[] lit, int[] colors, CockpitLook look) {
        if (!slot.on()) {
            return;
        }
        boolean row = slot.width() >= slot.height();
        int size = ((row ? slot.width() : slot.height()) - look.lampGap() * (LAMPS - 1)) / LAMPS;
        int left = slot.left(graphics.guiWidth());
        int top = slot.top(graphics.guiHeight());
        for (int k = 0; k < LAMPS; k++) {
            int offset = k * (size + look.lampGap());
            int x = row ? left + offset : left;
            int y = row ? top : top + offset;
            graphics.fill(
                    x,
                    y,
                    row ? x + size : left + slot.width(),
                    row ? top + slot.height() : y + size,
                    lit[k] ? colors[k] : look.offColor());
        }
    }

    /** One cell of a plate's row: its line, after {@code icon} when it has one, both in the line's colour. */
    public record Cell(Line line, @Nullable Icon icon) {
        int width(Font font, CockpitLook look) {
            return font.width(line.text()) + (icon == null ? 0 : look.iconWidth() + look.iconGap());
        }
    }

    /**
     * One row of the plate: cells drawn side by side, {@link #gap} apart. Only the tally's cells carry icons; a full
     * plate puts short warnings side by side ({@link #fitting}).
     */
    public record Row(List<Cell> cells) {
        public static Row of(Line line) {
            return new Row(List.of(new Cell(line, null)));
        }

        /** The first cell's line, whose kind is the row's. */
        public Line first() {
            return cells.getFirst().line();
        }

        /** The space between two cells of this row. */
        int gap(CockpitLook look) {
            return cells.getFirst().icon() == null ? look.warningGap() : look.tallyGap();
        }

        public int width(Font font, CockpitLook look) {
            int width = gap(look) * (cells.size() - 1);
            for (Cell cell : cells) {
                width += cell.width(font, look);
            }
            return width;
        }
    }

    /**
     * The rows of the plate: the tally, which since each gauge shows its own value (#1625) holds only what no gauge
     * shows, the bay's ore count over its slots in the cargo colour after the {@link Icon#CART}, and under it every
     * other line of the readout, so the count stays where it is as lines come and go.
     */
    public static List<Row> rows(PodEntity pod, CockpitLook look, List<Line> readout) {
        List<Row> rows = new ArrayList<>(List.of(new Row(List.of(new Cell(
                new Line(
                        Component.translatable(
                                TALLY, pod.cargoUsed(), PodStats.of(pod).cargoSlots()),
                        look.cargoColor()),
                Icon.CART)))));
        readout.stream().filter(line -> line.kind() != Kind.BASE).map(Row::of).forEach(rows::add);
        return rows;
    }

    /**
     * The rows that fit in {@code maxRows}. When there are more, the calm ones give first: the notes
     * ({@link Kind#INFO}) from the last up, then the tally. Then short warnings share rows, none wider than the widest
     * was. Then the least urgent warning goes, one at a time ({@link PodStatusHud#URGENCY}), and the last row counts
     * those gone, as {@code +2 MORE}. So the warning that says what to do about the worst danger is the last to go, and
     * everything comes back as soon as there is room.
     *
     * <p>The plain readout gives way by the same rule beside chat ({@link PodStatusHud}). Its standing values are rows
     * too: they share rows like short warnings. Fuel, cargo and depth go before any warning. The hull, which no gauge
     * shows there, goes only after what merely slows the pod ({@link #removalRank}).
     */
    public static List<Row> fitting(List<Row> rows, int maxRows, Font font, CockpitLook look) {
        return fitting(rows, maxRows, font, look, row -> Integer.MAX_VALUE);
    }

    /**
     * {@link #fitting}, with cells side by side on row {@code i} no wider than {@code room.applyAsInt(i)} pixels. While
     * the row that counts those gone is wider than its room, one more goes; the last cell always stays.
     */
    public static List<Row> fitting(List<Row> rows, int maxRows, Font font, CockpitLook look, IntUnaryOperator room) {
        List<Row> kept = new ArrayList<>(rows);
        for (int i = kept.size() - 1; i > 0 && kept.size() > maxRows; i--) {
            if (kept.get(i).first().kind() == Kind.INFO) {
                kept.remove(i);
            }
        }
        if (kept.size() > maxRows && kept.getFirst().first().hasKey(TALLY)) {
            kept.removeFirst();
        }
        if (kept.size() <= maxRows) {
            return kept;
        }
        int widest = kept.stream().mapToInt(row -> row.width(font, look)).max().orElse(0);
        List<Cell> cells =
                new ArrayList<>(kept.stream().map(row -> row.cells().getFirst()).toList());
        List<Row> packed = packed(cells, maxRows, widest, font, look, room);
        int gone = 0;
        while (cells.size() > 1 && (packed.size() > maxRows || countedRowTooWide(packed, gone, font, look, room))) {
            // Of two that rank alike, standing values all of them, the later one goes.
            Cell least = cells.stream()
                    .reduce((a, b) -> removalRank(b.line()) >= removalRank(a.line()) ? b : a)
                    .orElseThrow();
            cells.remove(least);
            gone++;
            packed = packed(cells, maxRows, widest, font, look, room);
        }
        if (gone > 0) {
            packed.set(packed.size() - 1, counted(packed.getLast(), gone));
        }
        return packed;
    }

    /** Whether the row that counts the {@code gone} lines is wider than its room; false while none are counted. */
    private static boolean countedRowTooWide(
            List<Row> packed, int gone, Font font, CockpitLook look, IntUnaryOperator room) {
        return gone > 0 && counted(packed.getLast(), gone).width(font, look) > room.applyAsInt(packed.size() - 1);
    }

    /** {@code row} with the count of the {@code gone} lines after it. */
    private static Row counted(Row row, int gone) {
        List<Cell> cells = new ArrayList<>(row.cells());
        Component more = Component.translatable("hud.deepcharter.pod.more", gone);
        cells.add(new Cell(new Line(more, HudLook.current().podStatusColor()), null));
        return new Row(cells);
    }

    /**
     * The order lines leave in, the highest first: {@link Line#urgencyRank}, doubled to leave a place between two
     * warnings for the plain readout's hull line, just above the overload. The plate has no hull line: its gauge shows
     * the hull.
     */
    private static int removalRank(Line line) {
        return line.hasKey(HULL) ? 2 * PodStatusHud.URGENCY.indexOf(OVERLOADED_FALLS) - 1 : 2 * line.urgencyRank();
    }

    /** A row for each of {@code cells}; the shortest then share rows until no more than {@code maxRows} are left. */
    private static List<Row> packed(
            List<Cell> cells, int maxRows, int widest, Font font, CockpitLook look, IntUnaryOperator room) {
        List<Row> rows = new ArrayList<>(
                cells.stream().map(cell -> new Row(List.of(cell))).toList());
        while (rows.size() > maxRows) {
            List<Row> shortest = rows.stream()
                    .filter(row -> row.cells().size() == 1)
                    .sorted(Comparator.comparingInt((Row row) -> row.width(font, look)))
                    .toList();
            if (!shareOne(rows, shortest, widest, font, look, room)) {
                break;
            }
        }
        return rows;
    }

    /** Moves the first of {@code movable} that fits beside another row there; false when none does. */
    private static boolean shareOne(
            List<Row> rows, List<Row> movable, int widest, Font font, CockpitLook look, IntUnaryOperator room) {
        for (Row moved : movable) {
            for (int i = 0; i < rows.size(); i++) {
                Row host = rows.get(i);
                if (host == moved) {
                    continue;
                }
                List<Cell> both = new ArrayList<>(host.cells());
                both.addAll(moved.cells());
                Row shared = new Row(both);
                // The host moves up a row when the row it takes from stood above it.
                int lands = rows.indexOf(moved) < i ? i - 1 : i;
                if (shared.width(font, look) <= Math.min(widest, room.applyAsInt(lands))) {
                    rows.set(i, shared);
                    rows.remove(moved);
                    return true;
                }
            }
        }
        return false;
    }

    /** Where the plate is on the screen. */
    public record Box(int left, int top, int width, int height) {
        public HudKeepClear.Rect rect(String what) {
            return new HudKeepClear.Rect(what, left, top, width, height);
        }
    }

    /**
     * The space from the plate's edge to its text: the plate sprite's nine-slice border on each side, which the sprite's own metadata gives (so a pack that draws a
     * thicker border keeps its text clear of it), and {@link CockpitLook#plateGap} past it. A sprite that is not cut in nine has no border.
     */
    public static GuiSpriteScaling.NineSlice.Border plateInset(Layout layout, CockpitLook look) {
        GuiSpriteScaling.NineSlice.Border border = spriteBorder(layout.sprite("plate"));
        int gap = look.plateGap();
        return new GuiSpriteScaling.NineSlice.Border(
                border.left() + gap, border.top() + gap, border.right() + gap, border.bottom() + gap);
    }

    /** A GUI sprite's nine-slice border, from the sprite's own metadata; none for a sprite that is not cut in nine. */
    public static GuiSpriteScaling.NineSlice.Border spriteBorder(Identifier sprite) {
        GuiSpriteScaling scaling = Minecraft.getInstance()
                .getAtlasManager()
                .getAtlasOrThrow(AtlasIds.GUI)
                .getSprite(sprite)
                .contents()
                .getAdditionalMetadata(GuiMetadataSection.TYPE)
                .orElse(GuiMetadataSection.DEFAULT)
                .scaling();
        return scaling instanceof GuiSpriteScaling.NineSlice nine
                ? nine.border()
                : new GuiSpriteScaling.NineSlice.Border(0, 0, 0, 0);
    }

    /** The plate that holds {@code rows}, as big as its longest row and the number of rows, hung from the layout's readout anchor. */
    public static Box plateBox(
            Font font, Layout layout, CockpitLook look, List<Row> rows, int guiWidth, int guiHeight) {
        int widest = 0;
        for (Row row : rows) {
            widest = Math.max(widest, row.width(font, look));
        }
        GuiSpriteScaling.NineSlice.Border inset = plateInset(layout, look);
        int width = widest + inset.left() + inset.right();
        int height = rows.size() * rowPitch(font) - HudLook.current().podStatusLineGap() + inset.top() + inset.bottom();
        return new Box(layout.readout().left(guiWidth, width), layout.readout().top(guiHeight, height), width, height);
    }

    /**
     * The rows of {@code all} the plate shows on a GUI {@code guiWidth} x {@code guiHeight}: as many as fit under its anchor ({@link #fitting}), and fewer when the plate
     * would then reach down into one of {@code hotbar}, what vanilla draws along the bottom edge ({@link SeatedHotbar#slots}), which a narrow GUI puts under the plate's
     * columns (#1457). The plate never runs off the screen or under the bar: what has no room gives way
     * ({@link #fitting}).
     */
    public static List<Row> plateRows(
            Font font,
            Layout layout,
            CockpitLook look,
            List<Row> all,
            List<HudKeepClear.Rect> hotbar,
            int guiWidth,
            int guiHeight) {
        List<Row> rows = fitting(all, roomForRows(font, layout, look, guiHeight, guiHeight), font, look);
        HudKeepClear.Rect plate =
                plateBox(font, layout, look, rows, guiWidth, guiHeight).rect("plate");
        OptionalInt floor = hotbar.stream()
                .filter(plate::overlaps)
                .mapToInt(HudKeepClear.Rect::y)
                .min();
        return floor.isEmpty()
                ? rows
                : fitting(all, roomForRows(font, layout, look, guiHeight, floor.getAsInt()), font, look);
    }

    /** How many rows the plate has room for between its anchor on a GUI {@code guiHeight} high and {@code bottom}. */
    private static int roomForRows(Font font, Layout layout, CockpitLook look, int guiHeight, int bottom) {
        GuiSpriteScaling.NineSlice.Border inset = plateInset(layout, look);
        int room = bottom
                - layout.readout().top(guiHeight, 0)
                - inset.top()
                - inset.bottom()
                + HudLook.current().podStatusLineGap();
        return Math.max(1, room / rowPitch(font));
    }

    static int rowPitch(Font font) {
        return font.lineHeight + HudLook.current().podStatusLineGap();
    }

    /**
     * The readout, on a plate that is as big as its longest row and the number of rows. In the signal decay a plate that is dark is a one-row tag that says why
     * ({@link #tag}), and one that jumps shows its numbers wrong.
     */
    private static void plate(
            GuiGraphicsExtractor graphics,
            Minecraft client,
            Layout layout,
            CockpitLook look,
            CockpitDecay decay,
            List<Row> all) {
        Font font = client.font;
        List<Row> rows = decay.fault(Part.PLATE) == Fault.DROP
                ? List.of(tag(decay, look))
                : jumped(
                        decay,
                        plateRows(
                                font,
                                layout,
                                look,
                                all,
                                SeatedHotbar.slots(client, graphics.guiWidth(), graphics.guiHeight()),
                                graphics.guiWidth(),
                                graphics.guiHeight()));
        Box box = plateBox(font, layout, look, rows, graphics.guiWidth(), graphics.guiHeight());
        CrtDraw.sprite(graphics, layout.sprite("plate"), box.left(), box.top(), box.width(), box.height());
        GuiSpriteScaling.NineSlice.Border inset = plateInset(layout, look);
        int y = box.top() + inset.top();
        for (Row row : rows) {
            int x = box.left() + inset.left();
            for (Cell cell : row.cells()) {
                Line line = cell.line();
                Icon icon = cell.icon();
                if (icon != null) {
                    icon(graphics, layout, look, icon, x, y, line.color());
                    x += look.iconWidth() + look.iconGap();
                }
                graphics.text(font, line.text(), x, y, line.color());
                x += font.width(line.text()) + row.gap(look);
            }
            y += rowPitch(font);
        }
    }

    /** The one line that stands in for a dark plate: the signal is failing, or in the blackout that something is on the line. Not a fault of its own: it is always drawn. */
    public static Row tag(CockpitDecay decay, CockpitLook look) {
        return decay.blackout()
                ? Row.of(new Line(
                        Component.translatable("hud.deepcharter.pod.signal_lost"),
                        look.decay().lostColor()))
                : Row.of(new Line(
                        Component.translatable("hud.deepcharter.pod.signal_failing"),
                        look.decay().tagColor()));
    }

    private static List<Row> jumped(CockpitDecay decay, List<Row> rows) {
        if (decay.fault(Part.PLATE) != Fault.JUMP) {
            return rows;
        }
        return rows.stream()
                .map(row -> new Row(row.cells().stream()
                        .map(cell -> new Cell(
                                new Line(
                                        decay.garbled(Part.PLATE, cell.line().text()),
                                        cell.line().color()),
                                cell.icon()))
                        .toList()))
                .toList();
    }
}
