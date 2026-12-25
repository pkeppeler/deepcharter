package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.closeMap;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.current;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.drawn;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.hover;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.openMap;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.see;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.show;
import static io.github.pkeppeler.deepcharter.test.support.XrayMapScene.text;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayFaults;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOre;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOreFile;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.test.support.XrayMapScene;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the explored mine in 3D (#2292) on the map: only with its part, by its key and its buttons, what
 * lies under the pointer, that a click moves the crosshair of the flat views, the drags and the wheel, the ore choice,
 * and a machine that cannot draw it.
 */
public class XrayViewClientTest implements FabricClientGameTest {
    /** A window whose GUI is 320 x 240 at scale 2. */
    private static final int[] SMALL_WINDOW = {640, 480};

    /** The narrowest that shows the small views too: a GUI of 427 x 240 at scale 2. */
    private static final int[] WITH_THREE_VIEWS = {854, 480};

    /** As far off along both axes as gives a place long numbers. */
    private static final int FAR_OFF = -29_000;

    private static final int DRAG = 30;

    /** Low in the campaign world, for a post with several steps of the longest kind. */
    private static final int DEEP = -1990;

    /** GUI pixels between two depths on the post, at the least, and the longest step in blocks. */
    private static final int DEPTHS_APART = 24;

    private static final int LONGEST_STEP = 1000;

    /** More steps of the wheel, and more degrees, than there are from one end to the other. */
    private static final int WHOLE_WAY = 40;

    /** From the farthest to the nearest, and the steps of the wheel between two of them. */
    private static final int DISTANCES = 10;

    private static final int STEPS_NEARER = 3;

    private static final int ALL_DEGREES = 180;

    /** Degrees from a level view to one in which even the longest step has too little room from the farthest. */
    private static final int STEEP = 60;

    /** GUI pixels from a name to the middle of the crewmate under it, and how far from the pod one is looked for. */
    private static final int MATE_UNDER = 8;

    private static final int REACH = 24;

    private static final String REFUSED = "NO 3D ON THIS COMPUTER";

    /** From the pod to a find that lies alone, between {@link #ROCK} that the outline of the surface goes round. */
    private static final Vec3i FAR_FIND = new Vec3i(1500, -20, 0);

    private static final Reading FIND = new Reading(
            Reading.Kind.FIND, FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
    private static final Reading ORE = new Reading(Reading.Kind.ORE, Blocks.GOLD_ORE.defaultBlockState());
    private static final Reading ROCK = new Reading(Reading.Kind.ROCK, Blocks.STONE.defaultBlockState());

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            XrayMapScene scene = XrayMapScene.set(context, singleplayer, true);
            BlockPos ground = scene.ground();
            BlockPos own = scene.own();
            see(singleplayer, own.below(7).offset(-1, -1, -1), own.below(7).offset(1, 1, 1), ORE);
            see(singleplayer, ground.offset(FAR_FIND), ground.offset(FAR_FIND), FIND);
            see(singleplayer, ground.offset(1600, -20, -300), ground.offset(1600, -20, -300), ROCK);
            see(singleplayer, ground.offset(-400, -20, 300), ground.offset(-400, -20, 300), ROCK);
            notWithoutThePart(context, ground);
            XrayMapScene.fitXray(context, singleplayer, true);

            ExploredViewScreen map = openMap(context, ground.below(20));
            show(context, map);
            context.takeScreenshot("xray-view");
            saysWhatItIs(context, map);
            whatIsUnderThePointer(context, map, own, scene.crews());
            oreThatIsNotShownIsNotNamed(context, map, own.below(7));
            aFindShowsFromAnyDistance(context, map, ground.offset(FAR_FIND));
            turnsPansAndZooms(context, map, own);
            theKeysOfTheCutMoveTheCrosshairAlone(context, map, own);
            aWaypointIsMarkedAndTheViewStays(context, map, own);
            aRightClickOnNothingSaysWhereTo(context, map);
            oreIsChosenAndKept(context, map);
            theMapOpensAsItWasLeft(context);
            theMapKeyComesFirst(context);
            anOreFileItCannotReadIsNeverWrittenOver();
            backToTheFlatViews(context, map);
            fitsTheSmallestGui(context, map);
            see(singleplayer, ground.atY(DEEP), ground.atY(DEEP), ROCK);
            theDepthsOnThePostStandApart(context, ground);
            thePodIsNamedBeforeACrewmate(context, singleplayer, scene);
            aRefusalLeavesTheFlatViews(context, map);
        } finally {
            context.runOnClient(client -> {
                XrayOreFile.shared().save(XrayOre.FIRST);
                ExploredXrayProbe.forgetHowItWasLeft();
            });
        }
    }

    private static void notWithoutThePart(ClientGameTestContext context, BlockPos ground) {
        ExploredViewScreen map = openMap(context, ground);
        RealInput.key(context, InputConstants.KEY_X, 0);
        context.waitTicks(3);
        require(triangles(context, map) == 0, "a pod without the part drew the mine in 3D");
        require(!text(context, map).contains("X 3D"), "the map offers a view the pod has no part for");
        closeMap(context);
    }

    private static void saysWhatItIs(ClientGameTestContext context, ExploredViewScreen map) {
        String text = text(context, map);
        require(
                text.contains("3D") && text.contains("FACING NE · REMEMBERED") && text.contains("X FLAT"),
                "the view says that it is 3D and which way it faces, got " + text);
        require(text.contains("Right-drag turns"), "the hints name the controls, got " + text);
        require(text.contains("Orange: crew"), "the hints name the crew's colour, got " + text);
        require(text.contains("Scroll zooms") && text.contains("Right-click marks"), "and all of them, got " + text);
        Collection<String> labels = context.computeOnClient(client -> map.labels());
        require(labels.contains("N"), "north is marked, got " + labels);
        require(labels.stream().anyMatch(label -> label.matches("-?[0-9,]+ M")), "the post has depths, got " + labels);
        require(labels.stream().anyMatch(label -> label.matches("POD -?[0-9,]+ M")), "the pod's own, got " + labels);
    }

    private static void oreThatIsNotShownIsNotNamed(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos ore) {
        String near = hover(context, map, ore);
        require(near.startsWith("Gold"), "the ore by the tunnel, got " + near);
        context.runOnClient(client -> XrayOreFile.shared().save(XrayOre.NONE));
        String none = hover(context, map, ore);
        require(!none.contains("Gold"), "ore that is not shown is named: " + none);
        context.runOnClient(client -> XrayOreFile.shared().save(XrayOre.FIRST));
    }

    private static void aFindShowsFromAnyDistance(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos find) {
        int[] middle = context.computeOnClient(client -> map.middle());
        zoom(context, map, middle, -30);
        // All the names crowd here, and the pod's has its place first.
        Collection<String> labels = context.computeOnClient(client -> map.labels());
        require(labels.stream().anyMatch(label -> label.matches("POD -?[0-9,]+ M")), "no pod's depth in " + labels);
        String name = Component.translatable(FindKind.COLONY_RELICS.nameKey()).getString();
        String far = hover(context, map, find);
        require(far.startsWith(name), "the find from " + look(context, map)[2] + " blocks off, got " + far);
        ScreenRectangle at = pointAt(context, map, find);
        BufferedImage shot = ScreenInk.shot(context, "xray-view-far-find");
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        int colour = context.computeOnClient(client -> ExploredXrayProbe.markColour(FIND));
        int ink = ScreenInk.count(shot, scale, colour, at.left() - 4, at.top() - 4, 9, 9);
        require(ink >= 9, "the find's mark is " + ink + " pixels, and not 3 by 3 at the least");
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        BlockPos crosshair = context.computeOnClient(client -> map.crosshair());
        require(crosshair.equals(find), "a click on the find at " + find + " put the crosshair at " + crosshair);
        zoom(context, map, middle, 30);
        zoom(context, map, middle, -10);
    }

    private static void zoom(ClientGameTestContext context, ExploredViewScreen map, int[] at, int steps) {
        context.runOnClient(client -> {
            for (int i = 0; i < Math.abs(steps); i++) {
                map.mouseScrolled(at[0], at[1], 0, Integer.signum(steps));
            }
        });
        context.waitTicks(3);
    }

    private static void theKeysOfTheCutMoveTheCrosshairAlone(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos own) {
        context.runOnClient(client -> map.moveTo(own));
        ScreenRectangle before = context.computeOnClient(client -> map.onScreen(own));
        RealInput.key(context, InputConstants.KEY_DOWN, 0);
        BlockPos down = context.computeOnClient(client -> map.crosshair());
        require(down.getY() < own.getY(), "Down should move the cut, which stays at " + down);
        RealInput.key(context, InputConstants.KEY_UP, 0);
        BlockPos up = context.computeOnClient(client -> map.crosshair());
        require(up.equals(own), "Up should move it back, and not to " + up);
        RealInput.key(context, InputConstants.KEY_L, 0);
        require(text(context, map).contains("ABOVE · LEVEL"), "L should have the small view show one level");
        RealInput.key(context, InputConstants.KEY_L, 0);
        ScreenRectangle after = context.computeOnClient(client -> map.onScreen(own));
        require(after.equals(before), "the keys of the cut moved the view from " + before + " to " + after);
    }

    private static void aRightClickOnNothingSaysWhereTo(ClientGameTestContext context, ExploredViewScreen map) {
        ClientCursor.moveTo(context, context.computeOnClient(client -> map.middle())[0], 40);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
        require(current(context) == map, "a right click on nothing should open nothing");
        String text = text(context, map);
        require(text.contains("Point at a tunnel to mark"), "it should say what can be marked, got " + text);
    }

    private static void anOreFileItCannotReadIsNeverWrittenOver() {
        try {
            Path directory = Files.createTempDirectory("xray-ore");
            for (String stored : List.of(
                    "{\"version\":1,\"xrayOre\":\"some\"}",
                    "{\"version\":1}",
                    "{\"version\":2,\"xrayOre\":\"all\"}",
                    "{\"version\":1,\"xrayO")) {
                Path file = directory.resolve("map.json");
                Files.writeString(file, stored);
                XrayOreFile kept = XrayOreFile.in(file);
                require(kept.ore() == XrayOre.FIRST, "the first choice stands in for " + stored);
                kept.save(XrayOre.NONE);
                require(kept.ore() == XrayOre.NONE, "the choice lives in memory");
                require(Files.readString(file).equals(stored), "it is not written over: " + Files.readString(file));
                Files.delete(file);
            }
            Path fresh = directory.resolve("fresh.json");
            XrayOreFile.in(fresh).save(XrayOre.ALL);
            require(XrayOreFile.in(fresh).ore() == XrayOre.ALL, "what was saved is read back");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void theMapOpensAsItWasLeft(ClientGameTestContext context) {
        ExploredViewScreen map = current(context);
        context.runOnClient(client -> ExploredXrayProbe.turn(map, 45));
        float[] left = look(context, map);
        closeMap(context);
        require(
                context.computeOnClient(client -> XrayFaults.held()).isEmpty(),
                "with the map closed the drawing holds " + context.computeOnClient(client -> XrayFaults.held()));
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ExploredViewScreen again = current(context);
        drawn(context, again);
        require(text(context, again).contains("X FLAT"), "the map should open in 3D again");
        require(look(context, again)[0] == left[0], "and turned as it was left");
    }

    private static void theMapKeyComesFirst(ClientGameTestContext context) {
        ExploredViewScreen map = current(context);
        for (int key : new int[] {InputConstants.KEY_X, InputConstants.KEY_O}) {
            context.runOnClient(client -> bind(InputConstants.Type.KEYBOARD.getOrCreate(key)));
            RealInput.key(context, key, 0);
            boolean closed = context.computeOnClient(client -> client.gui.screen() == null);
            context.runOnClient(client -> bind(ScannerViewKeys.OPEN.getDefaultKey()));
            require(closed, "a map key on key " + key + " should close the map");
            context.getInput().pressKey(ScannerViewKeys.OPEN);
            ClientWait.screen(context, ExploredViewScreen.class);
        }
        require(current(context) != map, "the map was opened again");
        drawn(context, current(context));
    }

    private static void bind(InputConstants.Key key) {
        ScannerViewKeys.OPEN.setKey(key);
        KeyMapping.resetMapping();
    }

    private static void whatIsUnderThePointer(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos own, BlockPos crews) {
        String mine = hover(context, map, own);
        require(mine.startsWith("Open") && !mine.contains("crew's"), "the player's tunnel, got " + mine);
        String theirs = hover(context, map, crews.west(8));
        require(theirs.startsWith("Open") && theirs.contains("crew's"), "the mate's tunnel, got " + theirs);
        String mate = hover(context, map, crews);
        require(mate.startsWith("Riggs"), "the mate in it, got " + mate);
        require(context.computeOnClient(client -> map.labels()).contains("Riggs"), "the mate's name");
        String nothing = context.computeOnClient(client ->
                map.hover(map.middle()[0], 40).map(Component::getString).orElse("nothing"));
        require(nothing.equals("nothing"), "the dark over the mine, got " + nothing);

        pointAt(context, map, own.west(6));
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        BlockPos crosshair = context.computeOnClient(client -> map.crosshair());
        require(
                Math.abs(crosshair.getX() - own.getX() + 6) <= 2
                        && Math.abs(crosshair.getY() - own.getY()) <= 1
                        && Math.abs(crosshair.getZ() - own.getZ()) <= 1,
                "a click in the tunnel at " + own.west(6) + " put the crosshair at " + crosshair);
    }

    private static void turnsPansAndZooms(ClientGameTestContext context, ExploredViewScreen map, BlockPos own) {
        float[] before = look(context, map);
        BlockPos crosshair = context.computeOnClient(client -> map.crosshair());
        drag(context, map, InputConstants.MOUSE_BUTTON_RIGHT);
        float[] turned = look(context, map);
        require(turned[0] != before[0] && turned[2] == before[2], "a right drag should turn the view and no more");
        require(
                context.computeOnClient(client -> client.gui.screen()) == map,
                "a right drag should not open the waypoint screen");

        int left = context.computeOnClient(client -> map.onScreen(own).left());
        drag(context, map, InputConstants.MOUSE_BUTTON_LEFT);
        int moved = context.computeOnClient(client -> map.onScreen(own).left()) - left;
        require(Math.abs(moved - DRAG) <= DRAG / 3, "a drag of " + DRAG + " should pan by it, not " + moved);
        require(look(context, map)[0] == turned[0], "a drag should not turn the view");
        require(crosshair.equals(context.computeOnClient(client -> map.crosshair())), "a drag moved the crosshair");

        ScreenRectangle at = pointAt(context, map, own);
        RealInput.scroll(context, 1);
        require(look(context, map)[2] < turned[2], "the wheel should go nearer");
        ScreenRectangle after = context.computeOnClient(client -> map.onScreen(own));
        require(
                Math.abs(after.left() - at.left()) <= 4 && Math.abs(after.top() - at.top()) <= 4,
                "the place under the pointer went from " + at + " to " + after);
        RealInput.scroll(context, -1);
    }

    private static void drag(ClientGameTestContext context, ExploredViewScreen map, int button) {
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        int[] middle = context.computeOnClient(client -> map.middle());
        ClientCursor.moveTo(context, middle[0], middle[1]);
        context.getInput().holdMouse(button);
        context.waitTick();
        // A first step past what still counts as a click.
        for (int i = 0; i < DRAG / 5; i++) {
            context.getInput().moveCursor(5 * scale, 0);
            context.waitTick();
        }
        context.getInput().releaseMouse(button);
        context.waitTick();
    }

    private static void aWaypointIsMarkedAndTheViewStays(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos own) {
        float[] before = look(context, map);
        pointAt(context, map, own);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "SAVE");
        ClientWait.screen(context, ExploredViewScreen.class);
        drawn(context, map);
        require(look(context, map)[2] == before[2], "the view should be as it was left");
        String mark = hover(context, map, own);
        require(mark.contains("Waypoint"), "the waypoint under the pointer, got " + mark);
    }

    private static void oreIsChosenAndKept(ClientGameTestContext context, ExploredViewScreen map) {
        require(text(context, map).contains("O ORE: BY TUNNELS"), "the ore near space shows at first");
        RealInput.key(context, InputConstants.KEY_O, 0);
        require(text(context, map).contains("O ORE: NONE"), "O goes on to none");
        clickButton(context, "O ORE: NONE");
        require(text(context, map).contains("O ORE: ALL"), "and the button on to all");
        require(text(context, map).contains("All the ore"), "under the pointer it says what that shows");
        closeMap(context);
        ExploredViewScreen again = openMap(context, BlockPos.ZERO);
        show(context, again);
        require(text(context, again).contains("O ORE: ALL"), "the choice stays for the next visit");
    }

    private static void backToTheFlatViews(ClientGameTestContext context, ExploredViewScreen before) {
        ExploredViewScreen map = current(context);
        require(map != before, "the map was opened again");
        clickButton(context, "X FLAT");
        require(text(context, map).contains("X 3D"), "the button should show the flat view");
        clickButton(context, "X 3D");
        require(text(context, map).contains("X FLAT"), "and the mine in 3D again");
        RealInput.key(context, InputConstants.KEY_2, 0);
        require(context.computeOnClient(client -> map.large()) == 2, "2 is the second flat view");
        require(text(context, map).contains("X 3D"), "a flat view's key should leave 3D");
    }

    private static void fitsTheSmallestGui(ClientGameTestContext context, ExploredViewScreen before) {
        ExploredViewScreen map = current(context);
        require(map != before, "the map was opened again");
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        // With all three views the large one is narrower than the whole of the smallest window.
        for (int[] size : new int[][] {WITH_THREE_VIEWS, SMALL_WINDOW}) {
            context.getInput().resizeWindow(size[0], size[1]);
            context.waitTicks(5); // tick-wait: the window's new size reaches the screen
            for (int view = 1; view <= 3; view++) {
                int now = view;
                context.runOnClient(client -> {
                    map.enlarge(now);
                    map.moveTo(new BlockPos(FAR_OFF, map.crosshair().getY(), FAR_OFF));
                });
                fits(context, map, size[0] + " wide, flat view " + view);
            }
            context.runOnClient(client -> map.show3d(true));
            for (int choice = 0; choice < XrayOre.values().length; choice++) {
                RealInput.key(context, InputConstants.KEY_O, 0);
                for (int turn = 0; turn < 8; turn++) {
                    context.runOnClient(client -> ExploredXrayProbe.turn(map, 45));
                    fits(context, map, size[0] + " wide, 3D, ore choice " + choice + ", turn " + turn);
                }
            }
        }
        context.waitTicks(3);
        context.takeScreenshot("xray-view-small");
        context.getInput().resizeWindow(window[0], window[1]);
        context.waitTicks(5); // tick-wait: as above
    }

    /** At every tilt and distance (#2507), and with the longest step where even that has too little room. */
    private static void theDepthsOnThePostStandApart(ClientGameTestContext context, BlockPos ground) {
        ExploredViewScreen map = current(context);
        context.runOnClient(client -> {
            map.moveTo(ground);
            int[] middle = map.middle();
            for (int i = 0; i < WHOLE_WAY; i++) {
                map.mouseScrolled(middle[0], middle[1], 0, -1);
            }
            ExploredXrayProbe.tilt(map, -ALL_DEGREES);
            ExploredXrayProbe.tilt(map, ALL_DEGREES / 2);
        });
        ClientWait.until(
                context,
                "the deep rock",
                client -> depths(map).values().stream().anyMatch(depth -> metres(depth) >= LONGEST_STEP));
        context.runOnClient(client -> {
            int[] middle = map.middle();
            ExploredXrayProbe.tilt(map, STEEP);
            int step = Math.abs(map.onScreen(ground.below(LONGEST_STEP)).top()
                    - map.onScreen(ground).top());
            require(step < DEPTHS_APART, "from the farthest the longest step should be too short, not " + step);
            Collection<String> far = depths(map).values();
            require(!far.isEmpty(), "from the farthest the post has no depth");
            for (String depth : far) {
                require(
                        metres(depth) % LONGEST_STEP == 0,
                        "from the farthest the post counts by the longest step: " + far);
            }
            for (int zoom = 0; zoom < DISTANCES; zoom++) {
                ExploredXrayProbe.tilt(map, -ALL_DEGREES);
                Set<Integer> last = Set.of();
                for (int tilt = 0; tilt < ALL_DEGREES; tilt++) {
                    Map<ScreenRectangle, String> depths = depths(map);
                    String when = "at " + Arrays.toString(ExploredXrayProbe.look(map));
                    apart(depths, when);
                    Set<Integer> now = depths.values().stream()
                            .map(XrayViewClientTest::metres)
                            .collect(Collectors.toCollection(TreeSet::new));
                    ScreenRectangle foot = map.onScreen(ground.atY(DEEP));
                    boolean whole = map.mapArea().containsPoint(foot.left(), foot.bottom() + DEPTHS_APART);
                    // By one degree some may come or go, and none gives way to another. A lone one may, and all do
                    // where the step changes or the view ends before the post.
                    require(
                            !whole
                                    || step(now) == 0
                                    || step(now) != step(last)
                                    || now.containsAll(last)
                                    || last.containsAll(now),
                            when + " the depths went from " + last + " to " + now);
                    last = now;
                    ExploredXrayProbe.tilt(map, 1);
                }
                for (int i = 0; i < STEPS_NEARER; i++) {
                    map.mouseScrolled(middle[0], middle[1], 0, 1);
                }
            }
        });
    }

    /** The depths on the post in a new frame, with where. Client thread. */
    private static Map<ScreenRectangle, String> depths(ExploredViewScreen map) {
        DrawnText.frame(map, -1, -1);
        return map.placed().entrySet().stream()
                .filter(label -> label.getValue().text().matches("-?[0-9,]+ M"))
                .collect(Collectors.toMap(
                        Map.Entry::getKey, label -> label.getValue().text()));
    }

    private static int metres(String depth) {
        return Integer.parseInt(depth.replaceAll("[^0-9]", ""));
    }

    /** The least metres between two of {@code depths}, 0 for fewer than two. */
    private static int step(Set<Integer> depths) {
        List<Integer> sorted = depths.stream().sorted().toList();
        return IntStream.range(1, sorted.size())
                .map(i -> sorted.get(i) - sorted.get(i - 1))
                .min()
                .orElse(0);
    }

    private static void apart(Map<ScreenRectangle, String> depths, String when) {
        List<ScreenRectangle> boxes = List.copyOf(depths.keySet());
        for (int i = 0; i < boxes.size(); i++) {
            for (ScreenRectangle other : boxes.subList(i + 1, boxes.size())) {
                ScreenRectangle box = boxes.get(i);
                double gap = Math.hypot(box.left() - other.left(), box.top() - other.top());
                require(
                        gap >= DEPTHS_APART,
                        when + " " + depths.get(box) + " and " + depths.get(other) + " are " + gap + " apart");
            }
        }
    }

    /** A mate stands where their name would take the pod's first place (#2507). */
    private static void thePodIsNamedBeforeACrewmate(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, XrayMapScene scene) {
        ExploredViewScreen map = current(context);
        BlockPos pod =
                context.computeOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                        .blockPosition());
        context.runOnClient(client -> {
            map.show3d(false);
            map.moveTo(pod);
            map.show3d(true);
            ExploredXrayProbe.tilt(map, -ALL_DEGREES);
            ExploredXrayProbe.tilt(map, ALL_DEGREES / 2);
        });
        drawn(context, map);
        ScreenRectangle alone = podName(context, map);
        // Their name goes over them: as far under the middle of the pod's as puts one on the other.
        int across = alone.left() + alone.width() / 2;
        int down = alone.bottom() + MATE_UNDER;
        BlockPos spot = context.computeOnClient(client -> BlockPos.betweenClosedStream(new AABB(pod).inflate(REACH))
                .map(BlockPos::immutable)
                .min(Comparator.comparingDouble(pos -> {
                    ScreenRectangle at = map.onScreen(pos);
                    return Math.hypot(at.left() - across, at.top() - down);
                }))
                .orElseThrow());
        singleplayer
                .getServer()
                .runOnServer(server -> scene.mate()
                        .teleportTo(WreckMarkerScene.player(server).level(), Vec3.atBottomCenterOf(spot), 0, 0));
        ClientWait.until(
                context,
                "Riggs at " + spot,
                client -> XrayMapScene.hoverNow(map, spot)
                        .filter(line -> line.getString().startsWith("Riggs"))
                        .isPresent());
        context.takeScreenshot("xray-view-pod-and-mate");
        ScreenRectangle beside = podName(context, map);
        require(beside.equals(alone), "a mate's name sent the pod's from " + alone + " to " + beside);
        require(
                context.computeOnClient(client -> map.placed().entrySet().stream()
                        .filter(label -> label.getValue().text().equals("Riggs"))
                        .noneMatch(label ->
                                label.getKey().bottom() < map.onScreen(spot).top())),
                "the test has the mate's name over them, so it was never in the pod's way");
    }

    private static ScreenRectangle podName(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> map.placed().entrySet().stream()
                .filter(label -> label.getValue().text().startsWith("POD "))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new AssertionError("the pod has no name")));
    }

    private static void fits(ClientGameTestContext context, ExploredViewScreen map, String what) {
        context.computeOnClient(client -> map.lineWidths())
                .forEach(line -> require(line[0] <= line[1], what + ": a line of " + line[0] + " in " + line[1]));
    }

    private static void aRefusalLeavesTheFlatViews(ClientGameTestContext context, ExploredViewScreen before) {
        ExploredViewScreen map = current(context);
        require(map != before, "the map was opened again");
        context.runOnClient(client -> ExploredXrayProbe.refuse(map));
        context.waitTicks(3);
        String text = text(context, map);
        require(text.contains(REFUSED), "the map says that there is no 3D, got " + text);
        require(text.contains("ABOVE ·") && text.contains("X 3D"), "and shows the flat view, got " + text);
        require(!context.computeOnClient(client -> ClientChecks.button(map, "X 3D").active), "the button is off");
        String why = context.computeOnClient(client -> map.labels()).toString();
        require(why.contains("NO SCANNER") || why.contains("JUST BEGUN"), "another line is hidden, got " + why);
        context.takeScreenshot("xray-view-refused");
        RealInput.key(context, InputConstants.KEY_2, 0);
        require(!text(context, map).contains(REFUSED), "the line goes in the flat views");
        RealInput.key(context, InputConstants.KEY_X, 0);
        require(text(context, map).contains(REFUSED), "and comes when 3D is asked for again");
        closeMap(context);
    }

    private static int triangles(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> ExploredXrayProbe.triangles(map));
    }

    private static float[] look(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> ExploredXrayProbe.look(map));
    }

    private static ScreenRectangle pointAt(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        ScreenRectangle at = context.computeOnClient(client -> map.onScreen(pos));
        ClientCursor.moveTo(context, at.left() + 0.5, at.top() + 0.5);
        return at;
    }

    private static void clickButton(ClientGameTestContext context, String label) {
        ClientChecks.Box box = context.computeOnClient(
                client -> ClientChecks.Box.of(ClientChecks.button(ClientSession.screen(client, Screen.class), label)));
        ClientCursor.moveTo(context, box.x() + box.width() / 2.0, box.y() + box.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(1);
    }
}
