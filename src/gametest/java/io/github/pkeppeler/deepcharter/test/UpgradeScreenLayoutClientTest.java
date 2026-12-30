package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.requireNone;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HotRock;
import io.github.pkeppeler.deepcharter.pod.HotRockTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;

/**
 * Client GameTest for the layout of the upgrade screen at the default window (854 x 480, GUI scale 2, so 427 x 240)
 * and at the narrowest screen a GUI scale gives (320 x 240): with a button for every track that fits (the list
 * scrolls, and each track in {@code ComponentTrack} is scrolled to in turn), and whichever track is chosen, every
 * button lies inside the screen, holds its whole label, overlaps no other, and the Close button is among them. The
 * list scrolls at both sizes, and the right column, its drawn lines with their halo and its buttons, sits as far from
 * the scroll bar as the bar sits from the tracks (#1791).
 *
 * <p>Then with a Prospector holding tier 2 of each track, whose next rows are the longest (price, trade-in, credit and,
 * for the engine, lift), at both sizes.
 *
 * <p>Kept beside {@code ScreenLayoutClientTest} (#381), which checks the same fit for every screen, because this one also holds the screen to an 8 pixel
 * bottom margin and counts one button per track.
 */
public class UpgradeScreenLayoutClientTest implements FabricClientGameTest {
    private static final int WIDTH = 427;
    private static final int HEIGHT = 240;
    /** The narrowest screen a GUI scale gives (#1440): GUI scale 3 of a 960 wide window, the rows' least room. */
    private static final int NARROW = 320;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            ClientWait.until(
                    context,
                    "the charter account",
                    client -> ClientCharter.view().isPresent(),
                    client -> "charter " + ClientCharter.view());
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            require(
                    screen.width == WIDTH && screen.height == HEIGHT,
                    "the test window is 854 x 480 at GUI scale 2, a screen of " + WIDTH + " x " + HEIGHT + ", got "
                            + screen.width + " x " + screen.height);
            ClientWait.until(
                    context,
                    "the track list",
                    client -> screen.upgrade().flatMap(view -> view.pod()).isPresent()
                            && ClientChecks.buttons(screen).size() > screen.visibleTracks());

            for (ComponentTrack track : ComponentTrack.values()) {
                context.runOnClient(client -> UpgradeShown.reveal(screen, track));
                String name = context.computeOnClient(
                        client -> Component.translatable("deepcharter.upgrade.track." + track.id())
                                .getString());
                // A track the Mole cannot take (the passive listener, #1028) reads "NAME  --" and still opens its
                // column, which says why.
                context.clickScreenButton(name + (Chassis.MOLE.takes(track) ? "  T0" : "  --"));
                ClientWait.until(context, "the track " + track.id(), client -> UpgradeShown.isChosen(screen, track));
                context.runOnClient(client -> checkLayout(screen, track));
                context.runOnClient(client -> screen.resize(NARROW, HEIGHT));
                context.runOnClient(client -> checkLayout(screen, track));
                if (track == ComponentTrack.LOCATOR) {
                    context.waitTicks(2);
                    context.runOnClient(client -> checkRangeKeepsItsUnit(screen));
                }
                context.runOnClient(client -> screen.resize(WIDTH, HEIGHT));
            }
            context.runOnClient(client -> checkScrolling(screen));

            // The longest rows (#1661, #1672): a Prospector holding tier 2 of every track it can, so each track's next
            // row names its price, the part it trades in and its credit, and the engine's its lift too; then the same
            // at the smallest GUI.
            int prospectorId = singleplayer.getServer().computeOnServer(server -> {
                PodEntity mole = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
                CharterId charter =
                        PodComponents.registration(mole).orElseThrow().owner();
                PodEntity prospector = TestEntities.create(PodRegistry.PROSPECTOR, server.overworld());
                prospector.setPos(mole.position());
                mole.discard();
                server.overworld().addFreshEntity(prospector);
                PodComponents.register(prospector, charter);
                for (ComponentTrack track : ComponentTrack.values()) {
                    PodComponents.install(
                            prospector, ComponentItems.mint(server, track, Math.min(2, track.maxTier()), charter));
                }
                return prospector.getId();
            });
            for (int[] size : new int[][] {{WIDTH, HEIGHT}, {NARROW, HEIGHT}}) {
                context.setScreen(() -> null);
                context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
                ClientWait.screen(context, UpgradeScreen.class);
                UpgradeScreen held =
                        context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
                ClientWait.until(
                        context,
                        "the Prospector's cap in the view",
                        client -> held.upgrade()
                                .flatMap(view -> view.pod())
                                .map(pod -> pod.cap() == 3)
                                .orElse(false));
                context.runOnClient(client -> held.resize(size[0], size[1]));
                require(held.width == size[0], "the screen is " + size[0] + " wide, got " + held.width);
                for (ComponentTrack track : ComponentTrack.values()) {
                    context.runOnClient(client -> UpgradeShown.reveal(held, track));
                    String name = context.computeOnClient(
                            client -> Component.translatable("deepcharter.upgrade.track." + track.id())
                                    .getString());
                    context.clickScreenButton(name + "  T" + Math.min(2, track.maxTier()));
                    ClientWait.until(context, "the track " + track.id(), client -> UpgradeShown.isChosen(held, track));
                    context.runOnClient(client -> checkLayout(held, track));
                    if (track == ComponentTrack.DRILL) {
                        require(
                                !context.computeOnClient(client -> says(client, "HORNFELS")),
                                "a Prospector, two tiers short of the drill for it, is told of hornfels");
                    }
                    if (track == ComponentTrack.RADIATOR) {
                        require(
                                context.computeOnClient(client -> says(client, "HOT ROCK:")),
                                "a Prospector, a tier short of the drill for scoria, is not told that it is hot");
                    }
                }
            }
            int badgerId =
                    isToldWhatTheTierFiveDrillIsFor(context, singleplayer, scene, prospectorId, PodRegistry.BADGER, 4);
            int haulerId =
                    isToldWhatTheTierFiveDrillIsFor(context, singleplayer, scene, badgerId, PodRegistry.HAULER, 5);
            // Heat takes less of its hull, and the page says what the rock takes (#713).
            isToldWhatTheTierFiveDrillIsFor(context, singleplayer, scene, haulerId, PodRegistry.CRAWLER, 5);
            context.setScreen(() -> null);
        }
    }

    /**
     * #2563: a pod that takes the drill hornfels asks for, or stops one tier short of it, reads about it, and the note
     * fits at both sizes. Parks a new {@code type} in the place of the pod {@code parked} and answers its id.
     */
    private static int isToldWhatTheTierFiveDrillIsFor(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            UpgradeTerminalClientTest.Scene scene,
            int parked,
            EntityType<PodEntity> type,
            int cap) {
        int id = singleplayer.getServer().computeOnServer(server -> {
            PodEntity last = TestEntities.require(server.overworld(), parked, PodEntity.class);
            CharterId charter = PodComponents.registration(last).orElseThrow().owner();
            PodEntity next = TestEntities.create(type, server.overworld());
            next.setPos(last.position());
            last.discard();
            server.overworld().addFreshEntity(next);
            PodComponents.register(next, charter);
            PodComponents.install(next, ComponentItems.mint(server, ComponentTrack.DRILL, 4, charter));
            PodComponents.install(next, ComponentItems.mint(server, ComponentTrack.RADIATOR, 4, charter));
            PodComponents.install(next, ComponentItems.mint(server, ComponentTrack.HULL, 4, charter));
            return next.getId();
        });
        float hull = singleplayer
                .getServer()
                .computeOnServer(server -> TestEntities.require(server.overworld(), id, PodEntity.class)
                        .maxHull());
        float bored = singleplayer
                .getServer()
                .computeOnServer(server -> HotRock.hullPerSlab(
                        TestEntities.require(server.overworld(), id, PodEntity.class),
                        LayerBlocks.SCORIA.defaultBlockState()));
        float share = bored / HotRockTuning.DEFAULT.cost(4, hull);
        String chassis = PodRegistry.chassisOf(type).id();
        for (int width : new int[] {WIDTH, NARROW}) {
            context.setScreen(() -> null);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            ClientWait.until(
                    context,
                    "the cap " + cap + " in the view",
                    client -> screen.upgrade()
                            .flatMap(view -> view.pod())
                            .map(pod -> pod.cap() == cap && pod.chassis().equals(chassis))
                            .orElse(false));
            context.runOnClient(client -> screen.resize(width, HEIGHT));
            context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.DRILL));
            context.clickScreenButton("DRILL  T4");
            ClientWait.until(context, "the drill track", client -> UpgradeShown.isChosen(screen, ComponentTrack.DRILL));
            context.runOnClient(client -> checkLayout(screen, ComponentTrack.DRILL));
            require(
                    context.computeOnClient(client -> says(client, "HORNFELS")),
                    "the drill page of a pod with cap " + cap + " does not say what the tier 5 drill is for, " + width
                            + " wide");
            // #2717: and of what a radiator is for in layer 6.
            context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.RADIATOR));
            context.clickScreenButton("RADIATOR  T4");
            ClientWait.until(
                    context, "the radiator track", client -> UpgradeShown.isChosen(screen, ComponentTrack.RADIATOR));
            context.runOnClient(client -> checkLayout(screen, ComponentTrack.RADIATOR));
            require(
                    context.computeOnClient(client -> says(client, "HOT ROCK: " + Mth.ceil(bored) + " HULL"))
                            // A Badger takes no better radiator than it has, so nothing is said of the next.
                            && context.computeOnClient(client -> says(client, "T5: " + slab(hull, share) + "."))
                                    == (cap == 5)
                            && context.computeOnClient(
                                    client -> says(client, cap == 5 ? "14X FASTER" : "14X AS FAST AS ABOVE")),
                    "the radiator page of a pod with cap " + cap + " does not say what hot rock costs it, " + width
                            + " wide: " + context.computeOnClient(client -> drawn(client)));
        }
        return id;
    }

    /** What a slab of hot rock costs {@code hull} behind the best radiator, where the chassis takes {@code share}. */
    private static int slab(float hull, float share) {
        return Mth.ceil(HotRockTuning.DEFAULT.cost(5, hull) * share);
    }

    private static List<String> drawn(Minecraft client) {
        return DrawnText.of(ClientSession.screen(client, UpgradeScreen.class)).stream()
                .map(DrawnText.Drawn::text)
                .toList();
    }

    /** Whether the page says {@code words}, which may run on over a line: the smallest GUI wraps the longer notes. */
    private static boolean says(Minecraft client, String words) {
        return String.join(" ", drawn(client)).contains(words);
    }

    /** The locator's range and its unit stay on one line of the narrow window (#2736): "128 / M" reads as nothing. */
    private static void checkRangeKeepsItsUnit(UpgradeScreen screen) {
        List<String> drawn =
                DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
        require(
                drawn.stream().anyMatch(line -> line.matches(".*\\d\\u00a0M.*"))
                        && drawn.stream()
                                .noneMatch(line -> line.strip().startsWith("M ")
                                        || line.strip().equals("M")),
                "the locator's range should keep its unit on its line, drew " + drawn);
    }

    /** The list scrolls to its ends with the wheel: the first track leaves the screen when the last one comes in, and the hint says which tracks are shown. */
    private static void checkScrolling(UpgradeScreen screen) {
        int total = ComponentTrack.values().length;
        require(
                screen.visibleTracks() < total || screen.visibleTracks() == total,
                "the screen shows at most all " + total + " tracks");
        if (screen.visibleTracks() == total) {
            return;
        }
        ScreenScroll.scrollTo(screen, 0);
        require(screen.mouseScrolled(0, 0, 0, -1), "the wheel scrolls the list");
        require(
                ClientChecks.buttons(screen).stream()
                        .noneMatch(button -> button.getMessage().getString().startsWith("DRILL  T")),
                "one wheel notch down moves the list one track: the first is gone");
        ScreenScroll.scrollTo(screen, total);
        // The name alone: the last track may be one this Mole cannot take, which reads "NAME  --" (#1028).
        String last = Component.translatable("deepcharter.upgrade.track." + ComponentTrack.values()[total - 1].id())
                        .getString()
                + "  ";
        String first =
                Component.translatable("deepcharter.upgrade.track." + ComponentTrack.values()[0].id())
                                .getString() + "  T";
        List<String> labels = ClientChecks.buttons(screen).stream()
                .map(button -> button.getMessage().getString())
                .toList();
        require(
                labels.stream().anyMatch(label -> label.contains(last)),
                "scrolled to the end, the last track is shown: " + labels);
        require(
                labels.stream().noneMatch(label -> label.contains(first)),
                "scrolled to the end, the first track is gone: " + labels);
        ScreenScroll.scrollTo(screen, 0);
        require(
                ClientChecks.buttons(screen).stream()
                        .anyMatch(button -> button.getMessage().getString().contains(first)),
                "scrolled back, the first track is shown again");
        require(
                screen.getNarrationMessage().getString().contains("OF " + total),
                "the narration tells which tracks are shown: "
                        + screen.getNarrationMessage().getString());
    }

    /**
     * #1791: the bar stands between the tracks and the right column, and the column's nearest ink (a line's halo or a
     * button's edge) is at least as far from the bar as the tracks are.
     */
    private static void checkColumnClearsBar(UpgradeScreen screen, ComponentTrack track, List<Button> buttons) {
        String when = "with " + track.id() + " chosen, at " + screen.width + " x " + screen.height;
        Optional<ScrollList.Bar> placed = screen.scrollBar();
        require(placed.isPresent(), when + ": the track list scrolls, so it has a bar");
        ScrollList.Bar bar = placed.orElseThrow();
        int trackRight = buttons.stream()
                .filter(button -> button.getMessage().getString().matches("(> )?.*  T\\d+"))
                .mapToInt(button -> ClientChecks.Box.of(button).right())
                .max()
                .orElseThrow(() -> new AssertionError(
                        when + ": no track button (a label ending in '  T<tier>') to measure the bar's gap from"));
        int listGap = bar.left() - trackRight;
        require(listGap > 0, when + ": the bar at " + bar.left() + " clears the tracks, which end at " + trackRight);
        OptionalInt textLeft = screen.columnTextLeft();
        require(textLeft.isPresent(), when + ": the right column has lines");
        require(
                textLeft.getAsInt() - bar.right() >= listGap,
                when + ": the column's lines are drawn from " + textLeft.getAsInt() + ", "
                        + (textLeft.getAsInt() - bar.right()) + " from the bar that ends at " + bar.right()
                        + ", nearer than the " + listGap
                        + " between the tracks and the bar");
        for (Button button : buttons) {
            int x = ClientChecks.Box.of(button).x();
            if (x >= bar.left()) {
                require(
                        x - bar.right() >= listGap,
                        when + ": " + ClientChecks.labelOf(button) + " starts at " + x + ", " + (x - bar.right())
                                + " from the bar that ends at " + bar.right() + ", nearer than the " + listGap
                                + " between the tracks and the bar");
            }
        }
    }

    private static void checkLayout(UpgradeScreen screen, ComponentTrack track) {
        List<Button> buttons = ClientChecks.buttons(screen);
        // A track the pod cannot take reads "NAME  --" (the passive listener on a Mole, #1028), and is a button too.
        int trackButtons = (int) buttons.stream()
                .filter(button -> button.getMessage().getString().matches("(> )?.*  (T\\d+|--)"))
                .count();
        require(
                trackButtons == screen.visibleTracks(),
                "a button for each of the " + screen.visibleTracks() + " tracks that fit, found " + trackButtons);
        require(
                buttons.stream()
                        .anyMatch(button -> button.getMessage()
                                .getString()
                                .equals(Component.translatable("screen.deepcharter.terminal.close")
                                        .getString())),
                "a Close button");
        checkColumnClearsBar(screen, track, buttons);
        for (DrawnText.Drawn text : DrawnText.of(screen)) {
            require(
                    text.box().right() <= screen.width,
                    "with " + track.id() + " chosen, '" + text.text() + "' ends at "
                            + text.box().right() + " on a screen " + screen.width + " wide");
        }
        for (Button button : buttons) {
            String when = "with " + track.id() + " chosen, at " + screen.width + " x " + screen.height;
            requireNone(when, ClientChecks.buttonLeavesScreen(screen, button));
            requireNone(when, ClientChecks.labelClipped(button));
            requireNone(when, ClientChecks.widgetOverlaps(button, buttons));
            require(
                    ClientChecks.Box.of(button).bottom() <= HEIGHT - 8,
                    when + ": " + ClientChecks.labelOf(button) + " ends at "
                            + ClientChecks.Box.of(button).bottom() + ", under the 8 pixel margin of the " + HEIGHT
                            + " pixel screen");
        }
    }
}
