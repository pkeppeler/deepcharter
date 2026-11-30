package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitReading;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.pod.SeatedHotbar;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PixelDigits;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PartAxis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the cockpit's titles (#1436), read from the pixels of a seated pilot's screen at GUI scale 2 and
 * at GUI scale 1, where the font is smallest: each gauge's tab holds its icon and its title in the gauge's colour and
 * under them the gauge's value with its unit (#1625), the plate's tally is the bay's count after the cart, and each
 * title is a rectangle a popup keeps clear of. Where the titles sit and that they fit every GUI is
 * {@link CockpitHudClientTest}'s.
 */
public class CockpitTitlesClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    /** The carved room's half-width, whose chunks' light settles before the pilot is seated. */
    private static final int ROOM_RADIUS = 4;

    private static final int[] GUI_SCALES = {2, 1};
    /** A title in the game's font is some 40 GUI pixels of ink; half of that is the least a drawn title has. */
    private static final int TITLE_INK = 20;
    /** The least a drawn icon has: the icons light 12 (the cart) to 26 (hull's shield) of their pixels, so two thirds of the sparsest, and a missing one none. */
    private static final int ICON_INK = 8;
    /**
     * The least a drawn value has: the sparsest, HEAT's "0%", lights 19 of its pixels, so half of that, and a missing
     * one none.
     */
    private static final int VALUE_INK = 9;
    /** The pod's fuel in the test: 78% of the stock 10 L tank. */
    private static final float FUEL = 78f;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                RoomCarver.carve(
                        one, -ROOM_RADIUS, ROOM_RADIUS, FEET_Y, FEET_Y + 8, -ROOM_RADIUS, ROOM_RADIUS, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROOM_RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(one, 0.5, FEET_Y, 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(0.5, FEET_Y, 0.5);
                pod.setFuel(FUEL);
                one.addFreshEntity(pod);
                // A scanner hangs the bezel, which a narrow GUI's right-hand titles ride over.
                ScannerPods.fit(server, player, pod, 1);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            List<String> problems =
                    new ArrayList<>(context.computeOnClient(CockpitTitlesClientTest::valueTextProblems));
            problems.addAll(context.computeOnClient(CockpitTitlesClientTest::topTierProblems));
            try {
                for (int scale : GUI_SCALES) {
                    context.runOnClient(client -> client.options.guiScale().set(scale));
                    ClientWait.until(
                            context,
                            "the GUI at scale " + scale,
                            client -> client.getWindow().getGuiScale() == scale && CockpitHud.showsReadout(client));
                    BufferedImage shot = ScreenInk.shot(context, "cockpit-titles-gui" + scale);
                    problems.addAll(context.computeOnClient(client -> titleProblems(client, shot, scale)));
                    problems.addAll(context.computeOnClient(client -> valueProblems(client, shot, scale)));
                    problems.addAll(context.computeOnClient(client -> tallyProblems(client, shot, scale)));
                    problems.addAll(context.computeOnClient(CockpitTitlesClientTest::keepClearProblems));
                }
            } finally {
                context.runOnClient(client -> client.options.guiScale().set(2));
            }
            if (!problems.isEmpty()) {
                throw new AssertionError("The cockpit's titles and the tally's icons: " + problems);
            }
        }
    }

    /** Each title's tab holds its icon, then its title, both in the gauge's colour. */
    private static List<String> titleProblems(Minecraft client, BufferedImage shot, int scale) {
        List<String> problems = new ArrayList<>();
        CockpitLook look = CockpitLook.current();
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        int inset = CockpitHud.spriteBorder(look.ribbon().sprite("tab")).left() + look.titleGap();
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            CockpitHud.Box box = CockpitHud.titleBox(client.font, look.ribbon(), look, gauge, width, height);
            int color = gauge.color(look);
            int iconLeft = box.left() + inset;
            int top = box.top() + inset;
            int icon = ScreenInk.count(shot, scale, color, iconLeft, top, look.iconWidth(), look.titleTextHeight());
            int textLeft = iconLeft + look.iconWidth() + look.iconGap();
            int title = ScreenInk.count(
                    shot,
                    scale,
                    color,
                    textLeft,
                    top,
                    box.left() + box.width() - inset - textLeft,
                    look.titleTextHeight());
            if (icon < ICON_INK * scale * scale || title < TITLE_INK * scale * scale) {
                problems.add("at GUI scale " + scale + " the " + name(gauge) + " title " + box + " has " + icon
                        + " screen pixels of icon and " + title + " of title in its colour");
            }
        }
        return problems;
    }

    /**
     * The tally is the one number no gauge shows (#1625): the bay's ore count over its slots, which is not the LOAD
     * gauge's weight, after the cart, which no gauge carries, in its colour.
     */
    private static List<String> tallyProblems(Minecraft client, BufferedImage shot, int scale) {
        List<String> problems = new ArrayList<>();
        CockpitLook look = CockpitLook.current();
        CockpitLook.Layout layout = look.ribbon();
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
        List<CockpitHud.Row> rows = CockpitHud.plateRows(
                client.font,
                layout,
                look,
                CockpitHud.rows(pod, look, PodStatusHud.readout(ClientSession.player(client), pod)),
                SeatedHotbar.slots(client, width, height),
                width,
                height);
        CockpitHud.Row tally = rows.getFirst();
        List<Optional<CockpitHud.Icon>> icons = tally.cells().stream()
                .map(cell -> Optional.ofNullable(cell.icon()))
                .toList();
        if (!icons.equals(List.of(Optional.of(CockpitHud.Icon.CART)))) {
            problems.add("the tally is the bay count after the cart, got " + icons);
        }
        String bay = tally.first().text().getString();
        String wantBay = pod.cargoUsed() + "/" + PodStats.of(pod).cargoSlots();
        if (!bay.equals(wantBay)) {
            problems.add("the tally reads the bay's ore over its slots, " + wantBay + ", got " + bay);
        }
        if (Arrays.stream(CockpitHud.Meter.values()).anyMatch(gauge -> gauge.icon() == CockpitHud.Icon.CART)) {
            problems.add("the cart marks the bay's ore count and no gauge");
        }
        CockpitHud.Box plate = CockpitHud.plateBox(client.font, layout, look, rows, width, height);
        GuiSpriteScaling.NineSlice.Border inset = CockpitHud.plateInset(layout, look);
        int x = plate.left() + inset.left();
        int y = plate.top() + inset.top();
        for (CockpitHud.Cell cell : tally.cells()) {
            PodStatusHud.Line part = cell.line();
            int icon = ScreenInk.count(shot, scale, part.color(), x, y, look.iconWidth(), look.titleTextHeight());
            if (icon < ICON_INK * scale * scale) {
                problems.add("at GUI scale " + scale + " the tally's "
                        + part.text().getString() + " has " + icon + " screen pixels of icon before it in its colour");
            }
            x += look.iconWidth() + look.iconGap() + client.font.width(part.text()) + look.tallyGap();
        }
        return problems;
    }

    /**
     * Each tab's value row, under the title: the value in the pixel digits, centred, in the gauge's colour (the pod is
     * calm: nothing reads low).
     */
    private static List<String> valueProblems(Minecraft client, BufferedImage shot, int scale) {
        List<String> problems = new ArrayList<>();
        CockpitLook look = CockpitLook.current();
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        int inset = CockpitHud.spriteBorder(look.ribbon().sprite("tab")).left() + look.titleGap();
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            CockpitHud.Box box = CockpitHud.titleBox(client.font, look.ribbon(), look, gauge, width, height);
            int top = box.top() + inset + look.titleTextHeight() + look.titleGap();
            int ink = ScreenInk.count(
                    shot,
                    scale,
                    gauge.color(look),
                    box.left() + inset,
                    top,
                    box.width() - 2 * inset,
                    look.digits().height());
            if (ink < VALUE_INK * scale * scale) {
                problems.add("at GUI scale " + scale + " the " + name(gauge) + " tab " + box + " has " + ink
                        + " screen pixels of value under its title in its colour");
            }
        }
        return problems;
    }

    /**
     * What each value reads for the calm pod (#1625): current over capacity with its unit, fuel in litres to two
     * decimals and the rest in whole numbers, and heat a share. Each fits the template its tab is sized for.
     */
    private static List<String> valueTextProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
        CockpitReading reading = CockpitReading.of(pod, 0);
        PodStats stats = PodStats.of(pod);
        int depth = Math.round((float) reading.depth() * LayerChain.deepestDepth(pod.level()));
        Map<CockpitHud.Meter, String> want = Map.of(
                CockpitHud.Meter.FUEL, "7.80/10L",
                CockpitHud.Meter.HULL, Math.round(pod.hull()) + "/" + Math.round(pod.maxHull()) + "HP",
                CockpitHud.Meter.CARGO, "0/" + Math.round(PodLoad.of(pod).climbLimit()),
                CockpitHud.Meter.DEPTH, depth + "/" + LayerChain.deepestDepth(pod.level()) + "m",
                CockpitHud.Meter.HEAT, "0%");
        if (Math.round(stats.tankLitres()) != 10) {
            problems.add("the test's pod has the stock 10 L tank, got " + stats.tankLitres());
        }
        CockpitLook.Digits digits = CockpitLook.current().digits();
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            String got = CockpitHud.value(gauge, pod, reading);
            if (!got.equals(want.get(gauge))) {
                problems.add("the " + name(gauge) + " value reads " + want.get(gauge) + ", got " + got);
            }
            if (PixelDigits.width(got, digits) > PixelDigits.width(gauge.widest(), digits)) {
                problems.add("the " + name(gauge) + " value " + got + " is wider than its tab's " + gauge.widest());
            }
        }
        return problems;
    }

    /**
     * The widest value each gauge can show fits the template its tab is sized for: the top tier of the hull, the tank
     * and the engine (and a load of twice its lift, past which the reading stops), the deepest floor, a full heat and a
     * fast sink.
     */
    private static List<String> topTierProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        CockpitLook.Digits digits = CockpitLook.current().digits();
        PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
        float hull = PodComponents.axisAt(ComponentTrack.HULL, PartAxis.MAX_HULL, ComponentTrack.HULL.maxTier());
        float tank = PodComponents.axisAt(
                ComponentTrack.FUEL_TANK, PartAxis.TANK_LITRES, ComponentTrack.FUEL_TANK.maxTier());
        float lift = PodLoad.engineLiftTenths(ComponentTrack.ENGINE.maxTier()) / 10f;
        int deepest = LayerChain.deepestDepth(pod.level());
        Map<CockpitHud.Meter, String> widest = Map.of(
                CockpitHud.Meter.FUEL, CockpitHud.fuelValue(tank, tank),
                CockpitHud.Meter.HULL, CockpitHud.hullValue(hull, hull),
                CockpitHud.Meter.CARGO, CockpitHud.loadValue(2 * lift, lift),
                CockpitHud.Meter.DEPTH, CockpitHud.depthValue(deepest, deepest),
                CockpitHud.Meter.HEAT, CockpitHud.heatValue(1.0));
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            String value = Objects.requireNonNull(widest.get(gauge), gauge::name);
            if (PixelDigits.width(value, digits) > PixelDigits.width(gauge.widest(), digits)) {
                problems.add("the " + name(gauge) + " value " + value + " is wider than its tab's " + gauge.widest());
            }
        }
        // Past 3 blocks a tick (60 m/s) a pod has long since landed hard.
        String sink = CockpitHud.sinkValue(3.0);
        if (PixelDigits.width(sink, digits) > PixelDigits.width(CockpitHud.SINK_WIDEST, digits)) {
            problems.add("the sink value " + sink + " is wider than its tab's " + CockpitHud.SINK_WIDEST);
        }
        return problems;
    }

    /** Each title is a rectangle the HUD's popups keep clear of, the very rectangle it is drawn in. */
    private static List<String> keepClearProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        CockpitLook look = CockpitLook.current();
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        List<HudKeepClear.Rect> rects = HudKeepClear.rects(client, width, height);
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            CockpitHud.Box box = CockpitHud.titleBox(client.font, look.ribbon(), look, gauge, width, height);
            HudKeepClear.Rect want = new HudKeepClear.Rect(
                    "cockpit " + name(gauge) + " title", box.left(), box.top(), box.width(), box.height());
            if (!rects.contains(want)) {
                problems.add("on a GUI " + width + " x " + height + " popups keep clear of " + want + ", got " + rects);
            }
        }
        return problems;
    }

    private static String name(CockpitHud.Meter gauge) {
        return gauge.name().toLowerCase(Locale.ROOT);
    }
}
