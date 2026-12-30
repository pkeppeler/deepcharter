package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.beam.PodBeams;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoAnimatable;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderState;
import io.github.pkeppeler.deepcharter.client.pod.PodGeoRenderer;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodMovedPayload;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContainerScreenFields;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.LightsButton;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #1270: the pod screen, driven with the real keyboard and cursor. The pilot presses the pod screen
 * key in the seat; the screen shows the hold's ore and mass; a shift-clicked drill unit is fitted and shows its tier; a
 * hull unit dropped on the scanner slot is refused on screen; dirt dropped on a hold slot lands in it and shift-clicks
 * back; shift-clicked coal fills the fuel slot and the gauge rises as it feeds the tank; the readouts show the brick
 * rack (#1649); torches move into and out of the offhand slot by click, shift-click and the swap-hands key (#1670); the
 * LIGHTS switch is turned off and on (#2820), with the beam and the readout's LIGHTS OFF following it, a pod with no
 * power says so and takes no press, and every label it can have fits it at both GUI widths; and Escape closes the
 * screen.
 */
public class PodScreenClientTest implements FabricClientGameTest {
    /** A goldium (10) and an einsteinium (20) in the hold, in tenths. */
    private static final int GOLDIUM_AND_EINSTEINIUM_TENTHS = 300;

    /** Bricks in the pod's rack, which the screen shows against the rack's size (#1649). */
    private static final int RACKED = 5;
    /** Torches the test moves through the offhand (#1670). */
    private static final int TORCHES = 4;

    private static final Item DRILL_UNIT = PartUnits.unit(ComponentTrack.DRILL);
    private static final Item HULL_UNIT = PartUnits.unit(ComponentTrack.HULL);

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UUID pod = singleplayer.getServer().computeOnServer(PodScreenClientTest::setUp);
            int[] at = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                return new int[] {player.getBlockX(), player.getBlockZ()};
            });
            ClientWait.chunksAround(context, at[0], at[1], 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity entity = (PodEntity) player.level().getEntity(pod);
                require(entity != null && player.startRiding(entity, true, false), "the pilot should board");
            });
            ClientWait.until(
                    context,
                    "the pilot in the pod on the client",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);

            context.getInput().pressKey(options -> options.keyInventory);
            ClientWait.screen(context, PodScreen.class);
            PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
            ClientWait.until(
                    context,
                    "the hold's two ore and their mass",
                    client -> screen.getMenu().holdSlot(0).getItem().is(OreRegistry.item(OreType.GOLDIUM))
                            && screen.getMenu().holdSlot(1).getItem().is(OreRegistry.item(OreType.EINSTEINIUM))
                            && screen.getMenu().massTenths()
                                    == GOLDIUM_AND_EINSTEINIUM_TENTHS
                                            + OreEncumbrance.tenths(RACKED * PodLiningTuning.DEFAULT.brickMass()),
                    client -> "hold " + screen.getMenu().holdSlot(0).getItem() + ", "
                            + screen.getMenu().holdSlot(1).getItem() + ", mass "
                            + screen.getMenu().massTenths());

            saysAFittedPartStays(context, screen);
            showsNoSlotThatRefusesAll(context, screen);
            fitsAUnit(context, singleplayer, screen);
            refusesAWrongUnit(context, singleplayer, screen);
            movesDirtThroughTheHold(context, singleplayer, screen, pod);
            feedsCoal(context, screen);
            showsTheRack(context, screen);
            marksARackOverItsSize(context, singleplayer, screen);
            weighsTheStrongbox(context, singleplayer, screen);
            movesThroughTheOffhand(context, singleplayer, screen);
            movesDirtThroughTheHopper(context, singleplayer, screen);
            switchesTheLamps(context, singleplayer, screen);
            context.takeScreenshot("pod-screen-client");

            RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
            ClientWait.until(
                    context,
                    "the screen closed and the pack menu back",
                    client -> client.gui.screen() == null
                            && ClientSession.player(client).containerMenu
                                    == ClientSession.player(client).inventoryMenu);
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            ClientWait.until(
                    context,
                    "the pilot out of the pod",
                    client -> ClientSession.player(client).getVehicle() == null);
            int badger = FittedPods.stage(context, singleplayer, PodRegistry.BADGER);
            PodScreen badgerScreen = FittedPods.openScreen(context, singleplayer, badger);
            scrollsToEveryPart(context, singleplayer, badgerScreen, badger);
            theFramedArrowSaysWhy(context, singleplayer, badgerScreen, badger);
            PodScreenLayoutClientTest.close(context);
        }
    }

    private static void switchesTheLamps(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen) {
        // A pod switched off stays dark with no lights part in it, as it does once its part is pulled.
        require(context.computeOnClient(client -> glows(client)), "a pod with power should glow");
        singleplayer
                .getServer()
                .runOnServer(
                        server -> pod(server).setAttached(PodLights.SWITCH, Versioned.of(new PodLights.Switch(true))));
        ClientWait.until(context, "the switched-off pod with no part to stop glowing", client -> !glows(client));
        singleplayer
                .getServer()
                .runOnServer(server -> pod(server).setAttached(PodLights.SWITCH, Versioned.of(PodLights.Switch.ON)));
        ClientWait.until(context, "it to glow again", client -> glows(client));
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = pod(server);
            CharterId charter = PodComponents.registration(pod).orElseThrow().owner();
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.LIGHTS, 2, charter));
        });
        expectSwitch(context, screen, PodLights.Lamps.ON, true);
        switchLabelsFit(context, screen);
        require(context.computeOnClient(client -> beam(client) > 0), "a lit pod should have a beam");
        require(!context.computeOnClient(client -> readoutSaysOff(client)), "a lit pod should not say LIGHTS OFF");

        LightsButton.click(context, screen);
        expectSwitch(context, screen, PodLights.Lamps.OFF, true);
        require(context.computeOnClient(client -> beam(client) == 0), "the beam should be out");
        require(context.computeOnClient(client -> readoutSaysOff(client)), "the readout should say LIGHTS OFF");
        require(!context.computeOnClient(client -> glows(client)), "the lamp lenses should be dark");

        LightsButton.click(context, screen);
        expectSwitch(context, screen, PodLights.Lamps.ON, true);
        require(context.computeOnClient(client -> beam(client) > 0), "the beam should be back");
        require(context.computeOnClient(client -> glows(client)), "the lamp lenses should be lit again");

        singleplayer.getServer().runOnServer(server -> pod(server).setStranded(true));
        expectSwitch(context, screen, PodLights.Lamps.NO_POWER, false);
        singleplayer.getServer().runOnServer(server -> pod(server).setStranded(false));
        expectSwitch(context, screen, PodLights.Lamps.ON, true);
    }

    /** Whether the pod the player rides is drawn with its lamps on. */
    private static boolean glows(Minecraft client) {
        PodEntity pod = vehicle(client);
        PodGeoRenderer renderer =
                (PodGeoRenderer) (Object) client.getEntityRenderDispatcher().getRenderer(pod);
        PodGeoRenderState state = renderer.createRenderState(new PodGeoAnimatable(), pod);
        renderer.addRenderData(new PodGeoAnimatable(), pod, state, 0f);
        return state.lit;
    }

    private static double beam(Minecraft client) {
        return PodBeams.reach(vehicle(client));
    }

    private static PodEntity vehicle(Minecraft client) {
        if (ClientSession.player(client).getVehicle() instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("the pilot is in no pod");
    }

    private static boolean readoutSaysOff(Minecraft client) {
        String off = Component.translatable("hud.deepcharter.pod.lights_off").getString();
        return PodStatusHud.readout(ClientSession.player(client), vehicle(client)).stream()
                .anyMatch(line -> line.text().getString().equals(off));
    }

    private static void expectSwitch(
            ClientGameTestContext context, PodScreen screen, PodLights.Lamps lamps, boolean active) {
        ClientWait.until(
                context,
                "the lights switch to read " + lamps,
                client -> LightsButton.of(screen).getMessage().getString().equals(LightsButton.label(lamps))
                        && LightsButton.of(screen).active == active,
                client -> "it reads " + LightsButton.of(screen).getMessage().getString() + ", active "
                        + LightsButton.of(screen).active);
    }

    private static void switchLabelsFit(ClientGameTestContext context, PodScreen screen) {
        context.runOnClient(client -> {
            int width = screen.width;
            int height = screen.height;
            for (int gui : new int[] {427, 320}) {
                screen.resize(gui, 240);
                AbstractWidget button = LightsButton.of(screen);
                PanelLook panel = PanelLook.current();
                for (PodLights.Lamps lamps : PodLights.Lamps.values()) {
                    String label = LightsButton.label(lamps);
                    // On the panel the label is in the terminal font, and a knob that no longer fits one button
                    // leaves every button of the screen.
                    int wide = panel.fits(gui, 240) ? CrtText.width(client.font, label) : client.font.width(label);
                    require(
                            wide + 2 * panel.buttonPad() <= button.getWidth(),
                            "'" + label + "' is " + wide + " wide, the switch " + button.getWidth() + " at " + gui);
                    require(
                            gui < 427 || panel.showsPip(button.getWidth(), wide),
                            "'" + label + "' leaves no room for the panel's knob at " + gui);
                }
            }
            screen.resize(width, height);
        });
    }

    /**
     * The player founds a charter, a pod of theirs with two ore and an empty tank stands beside them, and they carry
     * what the test moves.
     */
    private static UUID setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), "Pod Screen Charter").isEmpty(), "founding should succeed");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        pod.setPos(player.position().add(2, 0, 0));
        player.level().addFreshEntity(pod);
        PodComponents.register(pod, charter);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
        pod.setFuel(0f);
        player.getInventory().add(new ItemStack(DRILL_UNIT));
        player.getInventory().add(new ItemStack(HULL_UNIT));
        player.getInventory().add(new ItemStack(Items.DIRT, 20));
        player.getInventory().add(new ItemStack(Items.COAL, 16));
        player.getInventory().add(new ItemStack(Items.TORCH, TORCHES));
        PodLining.modify(pod, state -> state.fused(0, RACKED));
        return pod.getUUID();
    }

    private static PodEntity pod(MinecraftServer server) {
        return TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
    }

    /**
     * #1878: a fitted strongbox's row of four shows, and a goldium put in it adds its mass to the MASS readout, as it
     * adds to what the pod lifts.
     */
    private static void weighsTheStrongbox(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen) {
        int before = context.computeOnClient(client -> screen.getMenu().massTenths());
        ItemStack goldium = OreRegistry.stack(OreType.GOLDIUM);
        int added = OreEncumbrance.tenths(OreEncumbrance.massOf(goldium));
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = pod(server);
            CharterId charter = PodComponents.registration(pod).orElseThrow().owner();
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.STRONGBOX, 1, charter));
            pod.setAttached(PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(0, goldium)));
        });
        ClientWait.until(
                context,
                "the strongbox's goldium in its row and in the mass",
                client -> screen.getMenu().strongboxShown()
                        && screen.getMenu().strongboxSlot(0).getItem().is(OreRegistry.item(OreType.GOLDIUM))
                        && screen.getMenu().massTenths() == before + added,
                client -> "strongbox " + screen.getMenu().strongboxSlot(0).getItem() + ", mass "
                        + screen.getMenu().massTenths() + ", expected " + (before + added));
        // The strongbox's ghost line is long: its tooltip wraps to more than one line, each within the wrap width,
        // so it fits the narrowest GUI.
        List<Integer> widths =
                context.computeOnClient(client -> PodScreen.ghostTooltip(
                                client.font,
                                screen.getMenu()
                                        .strongboxSlot(0)
                                        .rule()
                                        .ghost()
                                        .orElseThrow()
                                        .label())
                        .stream()
                        .map(client.font::width)
                        .toList());
        require(
                widths.size() > 1 && widths.stream().allMatch(width -> width <= PodScreen.GHOST_TOOLTIP_WIDTH),
                "the strongbox's ghost tooltip should wrap within " + PodScreen.GHOST_TOOLTIP_WIDTH
                        + " px, its lines are " + widths + " px");
    }

    /**
     * An empty part slot says that a fitted part stays, and so does a unit in the pack, which a shift-click fits
     * without the cursor reaching a slot (#2217). Read from what the screen draws under the cursor.
     */
    private static void saysAFittedPartStays(ClientGameTestContext context, PodScreen screen) {
        expectStaysUnder(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().partSlot(ComponentTrack.DRILL)),
                "the empty drill slot");
        expectStaysUnder(context, screen, SlotClicks.inventorySlot(context, screen, DRILL_UNIT), "a drill unit");
    }

    private static void expectStaysUnder(ClientGameTestContext context, PodScreen screen, Slot slot, String what) {
        SlotClicks.hover(context, screen, slot);
        context.waitTicks(2);
        String drawn = context.computeOnClient(client ->
                DrawnText.atCursor(screen).stream().map(DrawnText.Drawn::text).collect(Collectors.joining(" ")));
        String stays = context.computeOnClient(
                client -> Component.translatable("deepcharter.pod.screen.refusal.fitted_for_good")
                        .getString());
        require(
                drawn.replace(" ", "").contains(stays.replace(" ", "")),
                what + " should say '" + stays + "', the screen draws '" + drawn + "'");
    }

    /** A Mole has no navigator's seat (#928): its screen has no slot for that seat's parts, so its rows need no bar. */
    private static void showsNoSlotThatRefusesAll(ClientGameTestContext context, PodScreen screen) {
        require(
                context.computeOnClient(client -> screen.scrollBar().isEmpty()
                        && !screen.shows(screen.getMenu().partSlot(ComponentTrack.SONAR_BURST))
                        && screen.shows(screen.getMenu().partSlot(ComponentTrack.MAP_XRAY))),
                "a Mole's screen should show every part it takes, without a bar, and no slot for the sonar burst");
    }

    /**
     * A Badger takes more parts than the screen has rows for (#928), and the map's are the last: the wheel over them
     * shows the last and hides the first, a click on the bar's arrow brings the first back, and the last comes by
     * itself for a part of it on the cursor and for one that a shift-click has put there.
     */
    private static void scrollsToEveryPart(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, int id) {
        ComponentTrack track = ComponentTrack.MAP_XRAY;
        Slot first = context.computeOnClient(client -> screen.getMenu().partSlot(ComponentTrack.DRILL));
        Slot last = context.computeOnClient(client -> screen.getMenu().partSlot(track));
        showsOneOf(context, screen, first, last, "as it opens");
        require(
                context.computeOnClient(client -> screen.shows(screen.getMenu().partSlot(ComponentTrack.SONAR_BURST))),
                "the sonar burst should be in view as the screen opens");

        SlotClicks.hover(context, screen, first);
        RealInput.scroll(context, -1);
        showsOneOf(context, screen, last, first, "after a turn of the wheel");

        upTheBar(context, screen);
        showsOneOf(context, screen, first, last, "after a click on the bar's arrow");

        Item part = ComponentItems.item(track);
        singleplayer.getServer().runOnServer(server -> {
            CharterId charter = PodComponents.registration(PodScreenLayoutClientTest.pod(
                            server.getPlayerList().getPlayers().getFirst(), id))
                    .orElseThrow()
                    .owner();
            server.getPlayerList()
                    .getPlayers()
                    .getFirst()
                    .getInventory()
                    .add(ComponentItems.mint(server, track, 1, charter));
        });
        ClientWait.until(
                context,
                "the last track's part in the pack",
                client -> ClientSession.player(client).getInventory().countItem(part) == 1);
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, part));
        showsOneOf(context, screen, last, first, "with a part of the last track on the cursor");
        upTheBar(context, screen);
        showsOneOf(context, screen, first, last, "after a click on the arrow with that part on the cursor");
        dragsTheBarOffTheScreen(context, screen);
        showsOneOf(context, screen, last, first, "after a drag of the thumb with it");
        String carried =
                context.computeOnClient(client -> screen.getMenu().getCarried().toString());
        require(
                context.computeOnClient(client -> screen.getMenu().getCarried().is(part)),
                "a thumb let go off the content should leave the cursor its part, it holds " + carried);
        forgetsAPressAnotherScreenTook(context, screen, part);
        endsADragOverAResize(context, screen, part);
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.AIR));
        upTheBar(context, screen);

        // The last track's part is fitted already, so the server says it as it would of a new one.
        Component line = Component.literal("fitted out of sight");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerPlayNetworking.send(player, new PodMovedPayload(player.containerMenu.containerId, last.index, line));
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                if (player.getInventory().getItem(i).is(part)) {
                    player.getInventory().setItem(i, ItemStack.EMPTY);
                }
            }
        });
        showsOneOf(context, screen, last, first, "after a shift-click into it");
        String said = context.computeOnClient(client -> PodScreenLayoutClientTest.said(screen));
        require(!said.contains("OUT OF SIGHT"), "a part put in a row now in view is not said, the screen says " + said);
        upTheBar(context, screen);
        ClientWait.until(
                context,
                "the part out of the pack",
                client -> ClientSession.player(client).getInventory().countItem(part) == 0);
    }

    /**
     * #2770: the pointer on a framed arrow of the bar names each part out of view on that side that does not work, a
     * line or more each in the order of their places, with the fault as its own slot says it; the narrator says the
     * same. An arrow with no frame says nothing. A Badger hides one row, at the foot or at the top.
     */
    private static void theFramedArrowSaysWhy(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, int id) {
        ComponentTrack last = ComponentTrack.MAP_XRAY;
        List<ComponentTrack> faulty = List.of(ComponentTrack.DRILL, ComponentTrack.HULL, last);
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = PodScreenLayoutClientTest.pod(
                    server.getPlayerList().getPlayers().getFirst(), id);
            // Another charter's parts, which work for no one else.
            for (ComponentTrack track : faulty) {
                PodComponents.install(pod, ComponentItems.mint(server, track, 1, CharterId.random()));
            }
        });
        ClientWait.until(
                context,
                "the parts of another charter, void on the screen",
                client -> faulty.stream()
                        .allMatch(track -> screen.getMenu()
                                .condition(track)
                                .filter(PodMenu.Condition.VOID::equals)
                                .isPresent()));
        upTheBar(context, screen);
        String fault = context.computeOnClient(client ->
                spaceless(screen.getMenu().conditionLines(last).getFirst().getString()));
        List<String> names = context.computeOnClient(client -> faulty.stream()
                .map(track -> spaceless(screen.getMenu()
                        .partSlot(track)
                        .getItem()
                        .getHoverName()
                        .getString()))
                .toList());
        String drill = names.get(0);
        String hull = names.get(1);
        String xray = names.get(2);

        context.getInput().resizeWindow(640, 480);
        context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
        hoverArrow(context, screen, false);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
        String below = hoverArrow(context, screen, false);
        require(
                below.contains(xray + fault) && !below.contains(drill),
                "the framed arrow down names the x-ray and '" + fault + "' alone, drew " + below);
        String unframed = hoverArrow(context, screen, true);
        require(!unframed.contains(xray), "the arrow up has no frame and says nothing, drew " + unframed);
        String narrated = context.computeOnClient(
                client -> spaceless(screen.getNarrationMessage().getString()));
        require(
                narrated.contains(xray) && narrated.contains(fault),
                "the narrator says which part out of view is faulty and why, says " + narrated);

        hoverArrow(context, screen, false);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        ClientWait.until(
                context,
                "the first row out of view",
                client -> !screen.shows(screen.getMenu().partSlot(ComponentTrack.DRILL)));
        String above = hoverArrow(context, screen, true);
        int drillAt = above.indexOf(drill + fault);
        require(
                drillAt >= 0 && above.indexOf(hull + fault) > drillAt,
                "the framed arrow up names the drill, then the hull, each with '" + fault + "', drew " + above);
        upTheBar(context, screen);
    }

    private static String spaceless(String text) {
        return text.replace(" ", "");
    }

    /** What is drawn with the pointer on the bar's arrow toward the rows above or below. */
    private static String hoverArrow(ClientGameTestContext context, PodScreen screen, boolean above) {
        int[] arrow = context.computeOnClient(client -> screen.scrollBar()
                .map(bar -> new int[] {
                    (bar.left() + bar.right()) / 2,
                    above ? (bar.top() + bar.trackTop()) / 2 : (bar.trackBottom() + bar.bottom()) / 2
                })
                .orElseThrow(() -> new AssertionError("the rows of parts should have a bar")));
        ClientCursor.moveTo(context, arrow[0], arrow[1]);
        context.waitTicks(2);
        context.takeScreenshot("pod-screen-arrow-" + (above ? "up-" : "down-")
                + context.computeOnClient(client -> client.getWindow().getGuiScaledWidth()));
        return context.computeOnClient(client -> spaceless(
                DrawnText.atCursor(screen).stream().map(DrawnText.Drawn::text).collect(Collectors.joining(" "))));
    }

    /**
     * Drags the thumb to the bar's foot and lets it go left of the content, where a click would drop what is carried.
     */
    private static void dragsTheBarOffTheScreen(ClientGameTestContext context, PodScreen screen) {
        int[] bar = context.computeOnClient(client -> screen.scrollBar()
                .map(at ->
                        new int[] {(at.left() + at.right()) / 2, (at.thumbTop() + at.thumbBottom()) / 2, at.bottom()})
                .orElseThrow(() -> new AssertionError("the rows of parts should have a bar")));
        ClientCursor.moveTo(context, bar[0], bar[1]);
        RealInput.press(context, InputConstants.MOUSE_BUTTON_LEFT);
        ClientCursor.moveTo(context, bar[0], bar[2]);
        ClientCursor.moveTo(context, 2, bar[2]);
        RealInput.release(context, InputConstants.MOUSE_BUTTON_LEFT);
    }

    /** A press is over once another screen takes its release, so the bar's next press is judged on its own. */
    private static void forgetsAPressAnotherScreenTook(ClientGameTestContext context, PodScreen screen, Item part) {
        int left = ContainerScreenFields.intField(screen, "leftPos");
        int top = ContainerScreenFields.intField(screen, "topPos");
        ClientCursor.moveTo(context, left + 1, top + 1);
        RealInput.press(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.setScreen(() -> new Screen(Component.empty()) {});
        context.waitTicks(1);
        RealInput.release(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.setScreen(() -> screen);
        context.waitTicks(1);
        dragsTheBarOffTheScreen(context, screen);
        require(
                context.computeOnClient(client -> screen.getMenu().getCarried().is(part)),
                "a thumb let go off the content after a press another screen took should leave the cursor its part");
    }

    /** A resize lays the screen out again while a button is down, and its release still ends the drag. */
    private static void endsADragOverAResize(ClientGameTestContext context, PodScreen screen, Item part) {
        Slot slot = SlotClicks.inventorySlot(context, screen, Items.AIR);
        int[] window = context.computeOnClient(client -> new int[] {
            client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight()
        });
        SlotClicks.hover(context, screen, slot);
        RealInput.press(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().resizeWindow(window[0] + 8, window[1] + 8);
        ClientWait.until(
                context, "the wider window", client -> client.getWindow().getScreenWidth() == window[0] + 8);
        SlotClicks.hover(context, screen, slot);
        RealInput.release(context, InputConstants.MOUSE_BUTTON_LEFT);
        ClientWait.until(
                context,
                "the part put down by the release",
                client -> screen.getMenu().getCarried().isEmpty()
                        && slot.getItem().is(part));
        context.getInput().resizeWindow(window[0], window[1]);
        ClientWait.until(
                context, "the window as it was", client -> client.getWindow().getScreenWidth() == window[0]);
        SlotClicks.click(context, screen, slot);
    }

    private static void upTheBar(ClientGameTestContext context, PodScreen screen) {
        int[] arrow = context.computeOnClient(client -> screen.scrollBar()
                .map(bar -> new int[] {(bar.left() + bar.right()) / 2, (bar.top() + bar.trackTop()) / 2})
                .orElseThrow(() -> new AssertionError("the rows of parts should have a bar")));
        ClientCursor.moveTo(context, arrow[0], arrow[1]);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static void showsOneOf(
            ClientGameTestContext context, PodScreen screen, Slot shown, Slot hidden, String when) {
        ClientWait.until(
                context,
                "slot " + shown.index + " in view and slot " + hidden.index + " not, " + when,
                client -> screen.shows(shown) && !screen.shows(hidden));
    }

    private static void fitsAUnit(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen) {
        SlotClicks.shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, DRILL_UNIT));
        ClientWait.until(
                context,
                "the drill fitted on the server and shown in its slot",
                () -> singleplayer
                                .getServer()
                                .computeOnServer(server -> PodComponents.partOf(pod(server), ComponentTrack.DRILL)
                                        .isPresent())
                        && context.computeOnClient(client -> ComponentItems.labelOf(screen.getMenu()
                                        .partSlot(ComponentTrack.DRILL)
                                        .getItem())
                                .isPresent()),
                () -> context.computeOnClient(client -> "drill slot "
                        + screen.getMenu().partSlot(ComponentTrack.DRILL).getItem()));
    }

    private static void refusesAWrongUnit(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen) {
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, HULL_UNIT));
        SlotClicks.click(context, screen, screen.getMenu().partSlot(ComponentTrack.SCANNER));
        ClientWait.until(
                context,
                "the refusal on screen",
                client -> screen.getMenu().refusal().isPresent(),
                client -> "refusal " + screen.getMenu().refusal());
        require(
                singleplayer
                        .getServer()
                        .computeOnServer(server -> PodComponents.partOf(pod(server), ComponentTrack.SCANNER)
                                .isEmpty()),
                "the server fitted nothing on the scanner track");
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.AIR));
    }

    private static void movesDirtThroughTheHold(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, UUID pod) {
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.DIRT));
        SlotClicks.click(context, screen, screen.getMenu().holdSlot(4));
        ClientWait.until(
                context,
                "the dirt in hold slot 4 on the server",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(
                                server -> pod(server).cargo().stackAt(4).getCount() == 20),
                () -> "slot 4 "
                        + singleplayer
                                .getServer()
                                .computeOnServer(server -> pod(server).cargo().stackAt(4)));
        SlotClicks.shiftClick(context, screen, screen.getMenu().holdSlot(4));
        ClientWait.until(
                context,
                "the dirt back in the pack",
                () -> singleplayer
                                .getServer()
                                .computeOnServer(
                                        server -> pod(server).cargo().stackAt(4).isEmpty())
                        && context.computeOnClient(client ->
                                ClientSession.player(client).getInventory().countItem(Items.DIRT) == 20),
                () -> "pod " + pod + " slot 4 "
                        + singleplayer
                                .getServer()
                                .computeOnServer(server -> pod(server).cargo().stackAt(4)));
    }

    private static void feedsCoal(ClientGameTestContext context, PodScreen screen) {
        SlotClicks.shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, Items.COAL));
        ClientWait.until(
                context,
                "coal in the fuel slot and the gauge rising",
                client -> screen.getMenu().fuelSlot().getItem().is(Items.COAL)
                        && screen.getMenu().fuelTenths() > 0,
                client -> "fuel slot " + screen.getMenu().fuelSlot().getItem() + ", gauge "
                        + screen.getMenu().fuelTenths() + "/" + screen.getMenu().tankTenths());
    }

    /**
     * #2274: with a hopper fitted, a click drags dirt from the pack into a hopper slot, a shift-click sends it back,
     * and a shift-click from the pack puts it in the hopper again, all with the real cursor.
     */
    private static void movesDirtThroughTheHopper(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = pod(server);
            CharterId charter = PodComponents.registration(pod).orElseThrow().owner();
            PodComponents.installAndDropReplaced(
                    pod, ComponentItems.mint(server, ComponentTrack.SPOIL_HOPPER, 1, charter));
        });
        ClientWait.until(
                context,
                "the hopper's slots",
                client -> screen.getMenu().hopperSlot(0).isActive()
                        && screen.readouts().contains("SPOIL 0/" + PodLiningTuning.DEFAULT.spoilCapacity()));
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.DIRT));
        SlotClicks.click(context, screen, screen.getMenu().hopperSlot(0));
        awaitHopper(context, singleplayer, 20, "a click puts the dirt in the hopper");
        SlotClicks.shiftClick(context, screen, screen.getMenu().hopperSlot(0));
        awaitHopper(context, singleplayer, 0, "a shift-click sends it back to the pack");
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.AIR));
        SlotClicks.shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, Items.DIRT));
        awaitHopper(context, singleplayer, 20, "a shift-click from the pack puts it in the hopper");
    }

    private static void awaitHopper(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, int blocks, String what) {
        ClientWait.until(
                context,
                what,
                () -> singleplayer
                                .getServer()
                                .computeOnServer(
                                        server -> PodLining.of(pod(server)).spoil())
                        == blocks,
                () -> "hopper "
                        + singleplayer
                                .getServer()
                                .computeOnServer(
                                        server -> PodLining.of(pod(server)).spoil()));
    }

    /** #1649: the readouts name the brick rack and its size, so a fused brick has a place on screen. */
    private static void showsTheRack(ClientGameTestContext context, PodScreen screen) {
        String rack = "SLAG RACK " + RACKED + "/" + PodLining.rackSize(0);
        ClientWait.until(
                context,
                "the rack line '" + rack + "' and the hopper line",
                client -> screen.readouts().contains(rack) && screen.readouts().contains("NO HOPPER"),
                client -> "readouts " + screen.readouts());
    }

    /** #2311: a rack that holds more than it takes has its line in the refusals' colour, and one that fits has not. */
    private static void marksARackOverItsSize(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen) {
        int over = PodLining.rackSize(0) + 1;
        for (int bricks : new int[] {over, RACKED}) {
            singleplayer
                    .getServer()
                    .runOnServer(
                            server -> PodLining.modify(pod(server), state -> PodLining.State.EMPTY.racking(bricks)));
            String line = "SLAG RACK " + bricks + "/" + PodLining.rackSize(0);
            ClientWait.until(
                    context,
                    "the line '" + line + "'",
                    client -> screen.readouts().contains(line),
                    client -> "readouts " + screen.readouts());
            context.runOnClient(client -> {
                int refusal = CrtTuning.current().refusalColor();
                boolean marked = DrawnText.of(screen).stream()
                        .anyMatch(text -> text.text().equals(line) && text.color() == refusal);
                require(marked == (bricks == over), "'" + line + "' in the refusals' colour: " + marked);
            });
        }
    }

    /**
     * #1670: the torches go into the offhand by a click, come back to the pack by a shift-click, and go in again by the
     * swap-hands key over their pack slot, all with the real cursor and keyboard.
     */
    private static void movesThroughTheOffhand(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen) {
        Slot offhand = context.computeOnClient(client -> screen.getMenu().offhandSlot());
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.TORCH));
        SlotClicks.click(context, screen, offhand);
        awaitOffhand(context, singleplayer, TORCHES, "a click puts the torches in the offhand");
        // A click elsewhere first: a shift-click on the slot just clicked is vanilla's shift-double-click, which moves
        // every torch of the pack on into the hold.
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.AIR));
        SlotClicks.shiftClick(context, screen, offhand);
        awaitOffhand(context, singleplayer, 0, "a shift-click sends them back to the pack");
        SlotClicks.hover(context, screen, SlotClicks.inventorySlot(context, screen, Items.TORCH));
        context.getInput().pressKey(options -> options.keySwapOffhand);
        awaitOffhand(context, singleplayer, TORCHES, "the swap-hands key over their slot moves them to the offhand");
    }

    /** Waits for the player's offhand to hold {@code torches} torches on the server and in the screen's slot. */
    private static void awaitOffhand(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, int torches, String what) {
        ClientWait.until(
                context,
                what,
                () -> singleplayer
                                        .getServer()
                                        .computeOnServer(server -> torchesIn(server.getPlayerList()
                                                .getPlayers()
                                                .getFirst()
                                                .getOffhandItem()))
                                == torches
                        && context.computeOnClient(client ->
                                        torchesIn(ClientSession.player(client).getOffhandItem()))
                                == torches,
                () -> "offhand on the server "
                        + singleplayer
                                .getServer()
                                .computeOnServer(server -> server.getPlayerList()
                                        .getPlayers()
                                        .getFirst()
                                        .getOffhandItem()));
    }

    private static int torchesIn(ItemStack stack) {
        return stack.is(Items.TORCH) ? stack.getCount() : 0;
    }
}
