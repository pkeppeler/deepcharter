package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitReading;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for what the engine burns (#1438). The plain readout's fuel line always says it, in the FUEL tab's
 * short names: pump fuel, or the solid fuel still in the tank and its litres, and it changes back when that has burned;
 * an empty tank's line says only the percentage. It adds no line, so with the widest one the readout still fits the two
 * smallest GUIs clear of vanilla's rows. The cockpit's FUEL tab names the fuel, read from the pixels at GUI scales 2
 * and 1, so the plate gets no row for it.
 */
public class BurningFuelHudClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    private static final String PUMP = "hud.deepcharter.pod.burns_pump";
    private static final String SOLID = "hud.deepcharter.pod.burns_solid";
    private static final List<String> FUEL_KEYS = List.of("hud.deepcharter.pod.fuel", PUMP, SOLID);
    private static final Identifier CHARCOAL = Identifier.withDefaultNamespace("charcoal");
    private static final Identifier COAL = Identifier.withDefaultNamespace("coal");
    private static final Identifier BIOFUEL = Identifier.fromNamespaceAndPath("deepcharter", "biofuel");
    /** A fuel a datapack added: no short name of its own. */
    private static final Identifier PEAT = Identifier.fromNamespaceAndPath("somepack", "peat");

    private static final int[] GUI_SCALES = {2, 1};
    private static final int[][] SMALL_GUIS = {{320, 240}, {427, 240}};
    /** The carved room's half-width, whose chunks' light settles before the pilot is seated. */
    private static final int ROOM_RADIUS = 4;

    /**
     * A short name in the game's font is 25 to 35 GUI pixels of ink (MIX is the least); half of that is the least a
     * drawn one has.
     */
    private static final int TAB_INK = 12;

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
                pod.setNoGravity(true);
                one.addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            List<String> problems = new ArrayList<>();
            try {
                expectBurning(context, singleplayer, 60f, EngineSoot.State.CLEAN, "Fuel 60% (PUMP)");
                problems.addAll(context.computeOnClient(BurningFuelHudClientTest::plateProblems));
                problems.addAll(tabProblems(context, "PUMP", "burning-pump-tab"));
                problems.addAll(context.computeOnClient(BurningFuelHudClientTest::tabSizedForEveryFuel));

                expectBurning(
                        context,
                        singleplayer,
                        60f,
                        new EngineSoot.State(0f, 3f, 3f, Optional.of(CHARCOAL)),
                        "Fuel 60% (CHAR 3 L)");
                for (int scale : GUI_SCALES) {
                    context.runOnClient(client -> client.options.guiScale().set(scale));
                    ClientWait.until(
                            context,
                            "the GUI at scale " + scale,
                            client -> client.getWindow().getGuiScale() == scale && CockpitHud.showsReadout(client));
                    BufferedImage shot = ScreenInk.shot(context, "burning-charcoal-gui" + scale);
                    problems.addAll(context.computeOnClient(BurningFuelHudClientTest::plateProblems));
                    problems.addAll(context.computeOnClient(client -> tabInkProblems(client, shot, scale, "CHAR")));
                }
                context.runOnClient(client -> client.options.guiScale().set(2));

                // The FUEL tab names each solid fuel: coal, biofuel, a fuel with no short name of its own and a mix are
                // told apart from charcoal and from the pump.
                for (Object[] fuel : new Object[][] {
                    {COAL, "COAL"}, {BIOFUEL, "BIO"}, {PEAT, "MIX"},
                }) {
                    setTank(singleplayer, 60f, new EngineSoot.State(0f, 3f, 3f, Optional.of((Identifier) fuel[0])));
                    problems.addAll(tabProblems(context, (String) fuel[1], "burning-" + fuel[1] + "-tab"));
                }
                setTank(singleplayer, 60f, new EngineSoot.State(1f, 3f, 3f, Optional.empty()));
                problems.addAll(tabProblems(context, "MIX", "burning-mix-tab"));

                // The widest fuel line: a full tank, a four-letter name, double figures (never more than the stock
                // tank's 10 L), and the soot line under it.
                expectBurning(
                        context,
                        singleplayer,
                        100f,
                        new EngineSoot.State(11f, 12f, 12f, Optional.of(COAL)),
                        "Fuel 100% (COAL 10 L)");
                problems.addAll(context.computeOnClient(BurningFuelHudClientTest::fitProblems));

                // The charcoal has burned: pump fuel again, and the tab reads PUMP again.
                expectBurning(context, singleplayer, 60f, EngineSoot.State.CLEAN, "Fuel 60% (PUMP)");
                problems.addAll(context.computeOnClient(BurningFuelHudClientTest::plateProblems));
                for (int scale : GUI_SCALES) {
                    context.runOnClient(client -> client.options.guiScale().set(scale));
                    ClientWait.until(
                            context,
                            "the GUI at scale " + scale,
                            client -> client.getWindow().getGuiScale() == scale && CockpitHud.showsReadout(client));
                    problems.addAll(tabProblems(context, "PUMP", "burned-out-tab-gui" + scale));
                }
                context.runOnClient(client -> client.options.guiScale().set(2));

                // An empty tank burns nothing: the tab is the plain FUEL.
                setTank(singleplayer, 0f, new EngineSoot.State(0f, 3f, 3f, Optional.of(CHARCOAL)));
                problems.addAll(tabProblems(context, "FUEL", "empty-tab"));
                ClientWait.until(
                        context,
                        "a fuel line that names no fuel for an empty tank",
                        client -> pod(client).fuel() == 0f
                                && burningLines(client).isEmpty()
                                && fuelLines(client).size() == 1);
            } finally {
                context.runOnClient(client -> client.options.guiScale().set(2));
            }
            if (!problems.isEmpty()) {
                throw new AssertionError("The line of what the engine burns: " + problems);
            }
        }
    }

    private static PodEntity pod(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    private static void setTank(TestSingleplayerContext singleplayer, float fuel, EngineSoot.State state) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setFuel(fuel);
            pod.setAttached(EngineSoot.STATE, Versioned.of(state));
        });
    }

    /** The readout's fuel lines, whether or not they say what burns. */
    private static List<PodStatusHud.Line> fuelLines(Minecraft client) {
        return PodStatusHud.readout(ClientSession.player(client), pod(client)).stream()
                .filter(line -> FUEL_KEYS.contains(key(line.text())))
                .toList();
    }

    /** The readout's lines that say what burns. */
    private static List<PodStatusHud.Line> burningLines(Minecraft client) {
        return PodStatusHud.readout(ClientSession.player(client), pod(client)).stream()
                .filter(line ->
                        key(line.text()).equals(PUMP) || key(line.text()).equals(SOLID))
                .toList();
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }

    /**
     * Sets the tank, then waits until the readout's one fuel line, second after the hull's as it always was, reads
     * {@code text}: what burns is on that line, not one of its own.
     */
    private static void expectBurning(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            float fuel,
            EngineSoot.State state,
            String text) {
        setTank(singleplayer, fuel, state);
        ClientWait.until(context, "the readout says " + text, client -> {
            List<PodStatusHud.Line> readout = PodStatusHud.readout(ClientSession.player(client), pod(client));
            List<PodStatusHud.Line> lines = fuelLines(client);
            return lines.size() == 1
                    && burningLines(client).size() == 1
                    && lines.getFirst().text().getString().equals(text)
                    && readout.indexOf(lines.getFirst()) == 1;
        });
    }

    private static List<CockpitHud.Row> rows(Minecraft client) {
        PodEntity pod = pod(client);
        return CockpitHud.rows(
                pod,
                CockpitReading.of(pod, CockpitHud.heat()),
                CockpitLook.current(),
                PodStatusHud.readout(ClientSession.player(client), pod));
    }

    /** The plate never has a row of what burns: the FUEL tab names it, and a row would push the plate over the hotbar. */
    private static List<String> plateProblems(Minecraft client) {
        List<CockpitHud.Row> rows = rows(client);
        return rows.stream().anyMatch(row -> FUEL_KEYS.contains(key(row.first().text())))
                ? List.of("the plate leaves what burns to the FUEL tab, got " + rows)
                : List.of();
    }

    /** Every pod fuel's short name is one the FUEL tab is sized for, so a new fuel cannot outgrow it unseen. */
    private static List<String> tabSizedForEveryFuel(Minecraft client) {
        List<String> sized =
                CockpitHud.fuelTitles().stream().map(Component::getString).toList();
        List<String> problems = new ArrayList<>();
        BuiltInRegistries.ITEM.stream()
                .filter(item -> item.getDefaultInstance().is(PodFuelItems.TAG))
                .forEach(item -> {
                    Identifier id = BuiltInRegistries.ITEM.getKey(item);
                    String name = new EngineSoot.Solid(Optional.of(id), 1f)
                            .shortName()
                            .getString();
                    if (!sized.contains(name)) {
                        problems.add(id + " is a solid fuel whose short name '" + name
                                + "' is not among the FUEL tab's titles " + sized);
                    }
                });
        return problems;
    }

    /** Waits until the FUEL tab reads {@code want}, then checks its ink. */
    private static List<String> tabProblems(ClientGameTestContext context, String want, String shotName) {
        ClientWait.until(
                context,
                "the FUEL tab reads " + want + " (" + shotName + ")",
                client -> CockpitHud.title(CockpitHud.Meter.FUEL, pod(client))
                        .getString()
                        .equals(want));
        BufferedImage shot = ScreenInk.shot(context, shotName);
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        return context.computeOnClient(client -> tabInkProblems(client, shot, scale, want));
    }

    /**
     * The FUEL tab's title is {@code want}, as the HUD computes it, and it is drawn: ink in the fuel's colour after the
     * icon, and nothing after the title's own width in the tab, which keeps the size of the widest title it can show.
     */
    private static List<String> tabInkProblems(Minecraft client, BufferedImage shot, int scale, String want) {
        CockpitLook look = CockpitLook.current();
        Component title = CockpitHud.title(CockpitHud.Meter.FUEL, pod(client));
        if (!title.getString().equals(want)) {
            return List.of("the FUEL tab reads '" + title.getString() + "', not '" + want + "'");
        }
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        CockpitHud.Box box =
                CockpitHud.titleBox(client.font, look.ribbon(), look, CockpitHud.Meter.FUEL, width, height);
        int inset = CockpitHud.spriteBorder(look.ribbon().sprite("tab")).left() + look.titleGap();
        int textLeft = box.left() + inset + look.iconWidth() + look.iconGap();
        int top = box.top() + inset;
        int color = CockpitHud.Meter.FUEL.color(look);
        int ink = ScreenInk.count(
                shot, scale, color, textLeft, top, box.left() + box.width() - inset - textLeft, look.titleTextHeight());
        // The tab keeps the size of its widest title, so a title that is not the one it should be shows as ink past the
        // end of the one it should.
        int past = textLeft + client.font.width(title);
        int room = box.left() + box.width() - inset - past;
        int beside = room > 0 ? ScreenInk.count(shot, scale, color, past, top, room, look.titleTextHeight()) : 0;
        List<String> problems = new ArrayList<>();
        if (ink < TAB_INK * scale * scale) {
            problems.add(
                    "at GUI scale " + scale + " the FUEL tab '" + want + "' has " + ink + " screen pixels of title");
        }
        if (beside > 0) {
            problems.add("at GUI scale " + scale + " the FUEL tab '" + want + "' has " + beside
                    + " screen pixels of ink past its title: another title is drawn");
        }
        return problems;
    }

    /**
     * With the widest fuel line the plain readout fits the two smallest GUIs, clear of vanilla's rows.
     */
    private static List<String> fitProblems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        HudLook hud = HudLook.current();
        List<PodStatusHud.Line> readout = PodStatusHud.readout(ClientSession.player(client), pod(client));
        int widest = readout.stream()
                .mapToInt(line -> client.font.width(line.text()))
                .max()
                .orElse(0);
        HudKeepClear.Rect box = new HudKeepClear.Rect(
                "pod readout",
                hud.podStatusMargin(),
                hud.podStatusMargin(),
                widest,
                readout.size() * (client.font.lineHeight + hud.podStatusLineGap()) - hud.podStatusLineGap());
        for (int[] gui : SMALL_GUIS) {
            if (box.right() > gui[0] || box.bottom() > gui[1]) {
                problems.add("the readout " + box + " leaves the GUI " + gui[0] + " x " + gui[1]);
            }
            for (HudKeepClear.Rect row : VanillaHudRows.rects(gui[0], gui[1])) {
                if (box.overlaps(row)) {
                    problems.add("the readout " + box + " runs into vanilla's " + row.what() + " on " + gui[0] + " x "
                            + gui[1]);
                }
            }
        }
        return problems;
    }
}
