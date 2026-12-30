package io.github.pkeppeler.deepcharter.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.CharterView;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitDecay;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitReading;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.pod.SeatedHotbar;
import io.github.pkeppeler.deepcharter.client.theme.BreachLook;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PixelDigits;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.Altimeter;
import io.github.pkeppeler.deepcharter.pod.HullAlarm;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.PodBraceTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSprint;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
import io.github.pkeppeler.deepcharter.pod.SignalDecay;
import io.github.pkeppeler.deepcharter.pod.SignalDecay.Fault;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import io.github.pkeppeler.deepcharter.pod.VoidBelowTuning;
import io.github.pkeppeler.deepcharter.test.support.ChatLines;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import io.github.pkeppeler.deepcharter.test.support.VanillaHudRows;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.metadata.gui.GuiMetadataSection;
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling;
import net.minecraft.core.BlockPos;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the cockpit HUD (#247, the Ribbon): a seated pilot gets the Ribbon by default and the vanilla hearts, food and experience are not drawn (read from
 * pixels, against a shot of the game with its HUD switched off) while the hotbar (#1457) and the action bar stay; on foot, with a pack that turns the cockpit off, and on a GUI too small for the
 * Ribbon the vanilla HUD is back; the gauges read the pod's real fuel, hull and depth; every line of the plain readout is on the plate; and the Ribbon fits the GUI at every
 * GUI scale (1 to 4 and Auto) of every common window, with the longest warnings.
 */
public class CockpitHudClientTest implements FabricClientGameTest {
    private static final int FEET_Y = TestLayers.worldY(1, 150);
    private static final int ROOM_RADIUS = 8;
    private static final int ROOM_HEIGHT = 30;
    private static final int RISE = 20;
    /** The pod's feet this high over the floor of layer 1 are inside the signal decay's blackout band, above the breach crust. */
    private static final int BLACKOUT_FEET_Y = TestLayers.worldY(1, 4);
    /** The rows of the hearts, the food, the armour and the experience bar at GUI scale 2 (427 x 240), between the hotbar and the held item name, clear of every console. */
    private static final int[] STATUS_BOX = {126, 189, 298, 217};
    /** The hotbar at GUI scale 2, inside its 182 x 22 sprite. */
    private static final int[] HOTBAR_BOX = {126, 219, 298, 238};
    /** The rows of the held item name and the action bar (the dismount hint), over the hotbar and the hearts: a leaked line of text is a few percent of the box above but most of this strip. */
    private static final int[] TEXT_STRIP = {126, 170, 298, 190};

    private static final int GUI_SCALE = 2;
    /**
     * How much of a vanilla box may differ between a shot of the cockpit and a shot of the bare game (the pod's idle pose moves a few pixels between shots:
     * 1.5 % measured), and how much must differ when the vanilla HUD is drawn there (the hotbar fills most of its box, the hearts, food and experience bar half of theirs).
     */
    private static final double SAME = 0.03;

    private static final double DIFFERENT = 0.10;
    private static final String MESSAGE = "Press Left Shift to dismount";
    /** The windows players have, in pixels. A GUI scale gives a window's GUI its size ({@link #guiSize}). */
    static final int[][] WINDOWS = {
        {854, 480}, {1024, 768}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1440}, {3840, 2160}
    };
    /** The GUI scale settings: 0 is Auto. */
    static final int[] GUI_SCALES = {0, 1, 2, 3, 4};
    /** The width of the altimeter's recess in the ribbon sprite (tools/cockpit_ribbon.py), which its longest reading must fit. */
    private static final int ALTIMETER_RECESS_WIDTH = 40;

    /** The widest account line: the longest charter name and a balance in the millions (#1642). */
    private static final String LONGEST_NAME = "W".repeat(CharterTuning.DEFAULT.maxNameLength());

    private static final long WIDEST_BALANCE = 9_999_999;

    /** The recess's top from the band's top, and its height. */
    private static final int ALTIMETER_RECESS_TOP = 2;

    private static final int ALTIMETER_RECESS_HEIGHT = 7;

    /**
     * How far past its bar a gauge's title may hang under the band, each side: #1449's LOAD title is 4 pixels wider
     * than its bar. The SINK plate stays out of every gauge's column, so it never meets a title.
     */
    private static final int TITLE_OVERHANG = 4;
    /** The pod rises this far over the floor before it is let sink, for the SINK plate. */
    private static final int SINK_DROP = 20;
    /** A sink share well past the buffer, which the 20-block drop passes with blocks to spare. */
    private static final double SINK_PAST_BUFFER = 1.2;
    /** How much of the strip the action bar line takes when it is drawn: a few lines of text. */
    private static final double MESSAGE_DRAWN = 0.02;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            EvidencePins.lightFlickerOff = true;
            EvidencePins.handsHidden = true;
            try {
                PodEntity[] made = {null};
                singleplayer.getServer().runOnServer(server -> {
                    ServerLevel one = TestLayers.level(server, 1);
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    player.setGameMode(GameType.SURVIVAL);
                    player.getInventory().setItem(1, new ItemStack(Items.GOLDEN_APPLE));
                    player.getInventory().setSelectedSlot(1);
                    RoomCarver.carve(
                            one,
                            -ROOM_RADIUS,
                            ROOM_RADIUS,
                            FEET_Y - 1,
                            FEET_Y + ROOM_HEIGHT,
                            -ROOM_RADIUS,
                            ROOM_RADIUS,
                            Blocks.AIR);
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
                    ScannerPods.fit(server, player, pod, 1);
                    if (!player.startRiding(pod)) {
                        throw new AssertionError("the player could not mount the pod");
                    }
                    made[0] = pod;
                });
                PodEntity pod = made[0];
                ClientWait.until(
                        context,
                        "the pilot seated in the pod in layer 1",
                        client -> client.player != null
                                && client.player.getVehicle() instanceof PodEntity
                                && TestLayers.clientIsIn(client, 1));
                context.waitTicks(
                        40); // tick-wait: the charter's first transmission arrives a moment after the mount, and is
                // cleared below

                expectTheCockpitHidesExactlyTheVanillaBars();
                expectEveryReadoutLineHasAKindAndTheWarningsAreTheAlerts();
                expectTheAccountLineIsNotOnThePlate(context);
                expectTheAccountMoneyReadsTheSameInBothForms(context);
                expectTheAccountLineKeepsItsSpotSeated(context);
                expectTheRibbonFitsEveryGuiScaleOfEveryWindow(context);
                expectTheAltimeterIsSmallPixelDigitsInItsRecessAtGuiScales(context);
                expectEveryPlateMessageIsAPlateCase();
                expectTheCrackLineSuitsItsReader();
                expectThePlateHoldsEveryLineClearOfItsBorder(context);
                expectThePlateStopsAboveTheOffHandSlot(context);
                expectTheRibbonIsTheDefaultSeatedHud(context);
                ChatLines.clearTheJobOffer(context);
                expectCockpitHidesTheVanillaHud(context, singleplayer, pod);
                expectCockpitHidesTheVanillaHudInTheChaseViewToo(context, singleplayer, pod);
                expectTheActionBarStaysForTheMessagesOfTheGame(context);
                expectGaugesReadThePod(context, singleplayer, pod);
                expectEveryReadoutLineIsOnThePlate(context);
                expectThePlateKeepsEveryReadout(context, singleplayer, pod);
                expectTheSignalDecayDarkensTheCockpitAndKeepsTheFairChannels(context, singleplayer, pod);
                expectAPackCanTurnTheCockpitOff(context);
                expectASmallGuiGivesBackThePlainHud(context);
                expectTheAccountLineClearsVanillaOnFootOnEveryGui(context);
                expectTheSinkPlateShowsWhileThePodSinks(context, singleplayer, pod);
            } finally {
                EvidencePins.reset();
            }
        }
    }

    private static void expectTheCockpitHidesExactlyTheVanillaBars() {
        Set<Identifier> expected = Set.of(
                VanillaHudElements.ARMOR_BAR,
                VanillaHudElements.HEALTH_BAR,
                VanillaHudElements.FOOD_BAR,
                VanillaHudElements.AIR_BAR,
                VanillaHudElements.MOUNT_HEALTH,
                VanillaHudElements.INFO_BAR,
                VanillaHudElements.EXPERIENCE_LEVEL);
        if (!Set.copyOf(CockpitHud.HIDDEN_WHILE_SEATED).equals(expected)
                || CockpitHud.HIDDEN_WHILE_SEATED.size() != expected.size()) {
            throw new AssertionError(
                    "The cockpit hides health, armour, food, air, mount health and the experience bar and level, and"
                            + " leaves the hotbar, the held item name and the action bar, got "
                            + CockpitHud.HIDDEN_WHILE_SEATED);
        }
    }

    /**
     * The fourth lamp lights for a line of kind ALERT, so the set of alerts is pinned: every readout line the mod has (the lang keys under {@code hud.deepcharter.pod.} that are
     * lines) has a kind, and the alerts are the warnings. A new readout line fails this until it says what it is.
     */
    private static void expectEveryReadoutLineHasAKindAndTheWarningsAreTheAlerts() {
        JsonObject lang;
        try (Reader reader = new InputStreamReader(
                CockpitHudClientTest.class.getResourceAsStream("/assets/deepcharter/lang/en_us.json"),
                StandardCharsets.UTF_8)) {
            lang = JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Set<String> lines = lang.keySet().stream()
                .filter(key -> key.startsWith("hud.deepcharter.pod.")
                        && !key.startsWith("hud.deepcharter.pod.seepage_side.")
                        && !key.startsWith("hud.deepcharter.pod.camera")
                        && !key.startsWith("hud.deepcharter.pod.signal_"))
                .collect(Collectors.toSet());
        if (!lines.equals(PodStatusHud.KINDS.keySet())) {
            throw new AssertionError(
                    "Every line of the pod's readout has a kind and every kind is a line: lines without a kind "
                            + difference(lines, PodStatusHud.KINDS.keySet()) + ", kinds without a line "
                            + difference(PodStatusHud.KINDS.keySet(), lines));
        }
        Set<String> alerts = PodStatusHud.KINDS.entrySet().stream()
                .filter(entry -> entry.getValue() == PodStatusHud.Kind.ALERT)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        Set<String> expected = Stream.of(
                        "burning",
                        "overloaded",
                        "overloaded_falls",
                        "stranded",
                        "crust_ahead",
                        "crust_in",
                        "crust_ahead_drop",
                        "crust_in_drop",
                        "lava_above",
                        "void_below",
                        "void_below_heavy",
                        "brace_waits",
                        "brace_dry",
                        "brace_dear",
                        "seepage",
                        "seepage_beside",
                        "seepage_bleeding",
                        "lining_dry",
                        "lining_cracks",
                        "lining_cracks_dry",
                        "lining_cracks_seen",
                        "lining_cracks_alone",
                        "lining_cracks_ask",
                        "lining_cracks_watch",
                        "lining_weeps",
                        "lining_weeps_dry",
                        "lining_weeps_seen",
                        "lining_weeps_alone",
                        "lining_weeps_ask",
                        "lining_weeps_watch",
                        "hard_landing",
                        "glaze_holding",
                        "glaze_spent",
                        "coolant_dry",
                        "coolant_low",
                        "coolant_low_one",
                        "coolant_priming",
                        "drifter_alarm",
                        "lattice_alarm",
                        "lava_alarm",
                        "soot_limp",
                        "undertow_stirs",
                        "undertow_drifts",
                        "undertow_pulls",
                        "undertow_coils",
                        "undertow_crushes",
                        "undertow_dry",
                        "undertow_gathers",
                        "undertow_throws",
                        "loose",
                        "leak_depth",
                        "leak_hull",
                        "leak_too_deep",
                        "air_left",
                        "low_fuel_carried",
                        "no_fuel_carried",
                        "low_fuel_can",
                        "no_fuel_can",
                        "no_fuel_bring",
                        "drowning",
                        "limpets_crack",
                        "limpets_hold",
                        "limpets_eaten",
                        "limpets_next",
                        "leak_limpets",
                        "limpets_press",
                        "limpets_dry",
                        "limpets_heating",
                        "limpets_fix_arm",
                        "limpets_fix_hot",
                        "limpets_fix_dry",
                        "limpets_fix_hand",
                        "limpets_fix_room",
                        "limpets_fix_refuel",
                        "scab_shut",
                        "scab_overhead",
                        "scab_aside",
                        "scab_push",
                        "scab_push_back",
                        "scab_drill",
                        "scab_turn",
                        "scab_pushing",
                        "scab_too_heavy",
                        "scab_no_fuel")
                .map(name -> "hud.deepcharter.pod." + name)
                .collect(Collectors.toSet());
        if (!alerts.equals(expected)) {
            throw new AssertionError(
                    "The warnings that light the fourth lamp are the burning hull, overloaded (and with falls landing hard),"
                            + " the glaze that holds or"
                            + " is spent, the coolant priming, low or dry, stranded, the crust, the brace that cannot work, the seepage, no brick, a cracked one, a hard"
                            + " landing, lava left open over the pod, the hollows' alarm, loose ore in a pack, a leaking cab, limpets on the hull, the Undertow, a bore the Scabs shut and fuel to put in: got "
                            + alerts);
        }
        PodStatusHud.Line note = new PodStatusHud.Line(Component.translatable("hud.deepcharter.pod.spoil", 0, 0), 0);
        PodStatusHud.Line warning = new PodStatusHud.Line(Component.translatable("hud.deepcharter.pod.burning"), 0);
        if (CockpitHud.lampsLit(false, false, false, false, List.of(note))[3]
                || !CockpitHud.lampsLit(false, false, false, false, List.of(note, warning))[3]) {
            throw new AssertionError("The fourth lamp is lit by a warning and not by a note");
        }
        boolean[] lit = CockpitHud.lampsLit(true, false, true, true, List.of());
        if (!lit[0] || lit[1] || !lit[2] || lit[3] || !lit[4]) {
            throw new AssertionError("The lamps are low fuel, low hull, burning, any other warning and overloaded, got "
                    + Arrays.toString(lit));
        }
    }

    /**
     * The charter's account line is not a row of the plate (#1642): it is drawn by the account HUD at the left edge, in
     * the spot it has on foot, so the plate holds the tally and the pod's lines only.
     */
    private static void expectTheAccountLineIsNotOnThePlate(ClientGameTestContext context) {
        boolean onPlate = context.computeOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            PodEntity shown = TestEntities.vehicle(player, PodEntity.class);
            return CockpitHud.rows(shown, CockpitLook.current(), PodStatusHud.readout(player, shown)).stream()
                    .flatMap(row -> row.cells().stream())
                    .map(cell -> cell.line().text().getContents())
                    .anyMatch(contents -> contents instanceof TranslatableContents translatable
                            && translatable.getKey().equals(AccountHud.KEY));
        });
        if (onPlate) {
            throw new AssertionError("The account line is drawn at the left edge, not as a row of the plate");
        }
    }

    /**
     * The whole line and the balance alone group the money the same way, so it does not change as the line shortens.
     */
    private static void expectTheAccountMoneyReadsTheSameInBothForms(ClientGameTestContext context) {
        List<String> whole = context.computeOnClient(client ->
                AccountHud.place(client.font, "Scanner Player0", 12_345, 0, 640, 360, List.of()).rows().stream()
                        .map(Component::getString)
                        .toList());
        String money = AccountHud.money(12_345).getString();
        if (!whole.equals(List.of("Scanner Player0  $12,345")) || !money.equals("$12,345")) {
            throw new AssertionError("the account line reads 'Scanner Player0  $12,345' and '$12,345', got " + whole
                    + " and '" + money + "'");
        }
    }

    /**
     * Seated with the cockpit up, the account line is drawn where and as it is on foot (#1642): the left edge, under
     * chat's lowest line (#1919), one line of the font, the same box, so the same form. The pod's charter is founded
     * by {@link ScannerPods#fit}.
     */
    private static void expectTheAccountLineKeepsItsSpotSeated(ClientGameTestContext context) {
        ClientWait.until(
                context,
                "the charter's account on the client",
                client -> ClientCharter.view().isPresent());
        String problem = context.computeOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            if (!CockpitHud.showsReadout(client, width, height)) {
                return "the cockpit's plate is not up, so this does not test the seated HUD";
            }
            CharterView charter = ClientCharter.view().orElseThrow();
            HudKeepClear.Rect onFoot = AccountHud.place(
                            client.font,
                            charter.name(),
                            charter.balance(),
                            charter.debt(),
                            width,
                            height,
                            List.of(AccountHud.crosshair(width, height)))
                    .box();
            List<HudKeepClear.Rect> drawn = HudKeepClear.rects(client, width, height).stream()
                    .filter(rect -> rect.what().equals(onFoot.what()))
                    .toList();
            return drawn.equals(List.of(onFoot))
                    ? ""
                    : "seated, the account line is drawn at " + drawn + ", not where it is on foot, " + onFoot;
        });
        if (!problem.isEmpty()) {
            throw new AssertionError(problem);
        }
    }

    private static Set<String> difference(Set<String> a, Set<String> b) {
        Set<String> only = new TreeSet<>(a);
        only.removeAll(b);
        return only;
    }

    private static void expectTheRibbonIsTheDefaultSeatedHud(ClientGameTestContext context) {
        boolean seated =
                context.computeOnClient(client -> CockpitHud.seated(client).isPresent());
        if (!seated) {
            throw new AssertionError("The mod ships the Ribbon: a seated pilot gets it with no pack");
        }
    }

    private void expectCockpitHidesTheVanillaHud(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        BufferedImage bare = shotOfBareGame(context);
        BufferedImage cockpit = shot(context, "cockpit-seated", false);
        double seated = differing(bare, cockpit, STATUS_BOX);
        if (seated > SAME) {
            throw new AssertionError(
                    "Seated under the cockpit, the vanilla hearts, food and experience must not be drawn: " + seated
                            + " of their rows differs from the game with no HUD");
        }
        double hotbar = differing(bare, cockpit, HOTBAR_BOX);
        if (hotbar < DIFFERENT) {
            throw new AssertionError("Seated under the cockpit, the vanilla hotbar is drawn (#1457), but only " + hotbar
                    + " of its box differs from the game with no HUD");
        }
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
        ClientWait.until(
                context,
                "the pilot on foot",
                client -> ClientSession.player(client).getVehicle() == null);
        ClientWait.until(
                context,
                "the cockpit gone on foot",
                client -> CockpitHud.seated(client).isEmpty());
        BufferedImage onFoot = shot(context, "cockpit-on-foot", true);
        double back = differing(bare, onFoot, STATUS_BOX);
        if (back < DIFFERENT) {
            throw new AssertionError(
                    "On foot the vanilla hearts and food are back: their rows should differ from the bare game, but"
                            + " only "
                            + back + " of them does");
        }
        singleplayer.getServer().runOnServer(server -> {
            if (!server.getPlayerList().getPlayers().getFirst().startRiding(pod)) {
                throw new AssertionError("the pilot could not board the pod again");
            }
        });
        ClientWait.until(
                context,
                "the pilot seated again",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
    }

    /**
     * The shipped default (#1281): taking the pilot seat switches to the third-person chase view, so the Ribbon must
     * stand, the hearts stay hidden and the hotbar shown there too. The test turns the chase on, boards again, and puts the
     * first-person view back.
     */
    private void expectCockpitHidesTheVanillaHudInTheChaseViewToo(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        PodChase.setAutomatic(true);
        try {
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            ClientWait.until(
                    context,
                    "the pilot on foot",
                    client -> ClientSession.player(client).getVehicle() == null);
            singleplayer.getServer().runOnServer(server -> {
                if (!server.getPlayerList().getPlayers().getFirst().startRiding(pod)) {
                    throw new AssertionError("the pilot could not board the pod for the chase view");
                }
            });
            ClientWait.until(
                    context,
                    "the pilot seated in the chase view",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                            && client.options.getCameraType() == CameraType.THIRD_PERSON_BACK);
            context.waitTicks(10); // tick-wait: the mount's first frames settle
            if (!context.computeOnClient(client -> CockpitHud.seated(client).isPresent())) {
                throw new AssertionError("A pilot in the chase view still gets the Ribbon");
            }
            BufferedImage bare = shotOfBareGame(context);
            BufferedImage chase = shot(context, "cockpit-chase-view", false);
            double seated = differing(bare, chase, STATUS_BOX);
            if (seated > SAME) {
                throw new AssertionError("In the chase view the vanilla hearts must not be drawn either: " + seated
                        + " of their rows differs from the game with no HUD");
            }
            double hotbar = differing(bare, chase, HOTBAR_BOX);
            if (hotbar < DIFFERENT) {
                throw new AssertionError("In the chase view the vanilla hotbar is drawn too, but only " + hotbar
                        + " of its box differs from the game with no HUD");
            }
        } finally {
            PodChase.setAutomatic(false);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        }
    }

    /** A shot with the whole HUD switched off, which is what a vanilla box shows when nothing is drawn in it. */
    private BufferedImage shotOfBareGame(ClientGameTestContext context) {
        BufferedImage[] bare = {null};
        ClientChecks.withHudHidden(context, () -> bare[0] = shot(context, "cockpit-bare", false));
        return bare[0];
    }

    /** A shot of the game, with the held item name up, as when a pilot has just changed the slot, and with an action bar message when {@code message} is set. */
    private BufferedImage shot(ClientGameTestContext context, String name, boolean message) {
        context.runOnClient(client -> {
            client.gui.hud.setOverlayMessage(message ? Component.literal(MESSAGE) : Component.empty(), false);
            ClientSession.player(client).setYRot(0f);
            ClientSession.player(client).setXRot(0f);
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
            // A chat line (founding the charter can send one, #1957) is drawn over the status rows and is not the HUD
            // under test; the bare shot hides it with the HUD, so clear it from both.
            client.gui.hud.getChat().clearMessages(false);
        });
        ClientWait.worldDrawn(context);
        context.waitTicks(5); // tick-wait: the pod and the view settle for a few frames
        // A toast queued during the settle must not land in the frame (#1023).
        context.runOnClient(client -> client.gui.toastManager().clear());
        Path file = context.takeScreenshot(name);
        try {
            return ImageIO.read(file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The share of the pixels of {@code box} that differ by more than a few levels between two shots. */
    private static double differing(BufferedImage a, BufferedImage b, int[] box) {
        int scale = GUI_SCALE;
        int differing = 0;
        int total = 0;
        for (int y = box[1] * scale; y < box[3] * scale; y++) {
            for (int x = box[0] * scale; x < box[2] * scale; x++) {
                total++;
                int pa = a.getRGB(x, y);
                int pb = b.getRGB(x, y);
                int delta = Math.abs((pa >> 16 & 0xFF) - (pb >> 16 & 0xFF))
                        + Math.abs((pa >> 8 & 0xFF) - (pb >> 8 & 0xFF))
                        + Math.abs((pa & 0xFF) - (pb & 0xFF));
                if (delta > 12) {
                    differing++;
                }
            }
        }
        return (double) differing / total;
    }

    private void expectGaugesReadThePod(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        singleplayer.getServer().runOnServer(server -> {
            pod.setFuel(50f);
            pod.setHull(pod.maxHull() / 2f);
            pod.setPos(0.5, FEET_Y, 0.5);
        });
        ClientWait.until(
                context,
                "the pod's fuel and hull on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && shown.fuel() == 50f
                        && Math.abs(shown.hull() - shown.maxHull() / 2f) < 0.01f);
        CockpitReading reading = context.computeOnClient(
                client -> CockpitReading.of(TestEntities.vehicle(ClientSession.player(client), PodEntity.class), 0.25));
        if (Math.abs(reading.fuel() - 0.5) > 1e-6 || Math.abs(reading.hull() - 0.5) > 1e-3 || reading.heat() != 0.25) {
            throw new AssertionError(
                    "A pod with half a tank and half its hull reads 0.5 and 0.5, and the heat it was given: "
                            + reading);
        }
        if (!(reading.depth() > 0.0 && reading.depth() < 1.0)) {
            throw new AssertionError(
                    "A pod in layer 1 reads a depth between the surface and the deepest floor: " + reading);
        }
        singleplayer.getServer().runOnServer(server -> pod.setPos(0.5, FEET_Y + RISE, 0.5));
        ClientWait.until(
                context,
                RISE + " blocks higher on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && shown.getBlockY() >= FEET_Y + RISE);
        CockpitReading higher = context.computeOnClient(
                client -> CockpitReading.of(TestEntities.vehicle(ClientSession.player(client), PodEntity.class), 0));
        if (!(higher.depth() < reading.depth())) {
            throw new AssertionError(
                    "A pod " + RISE + " blocks higher reads shallower: " + reading.depth() + " then " + higher.depth());
        }
        singleplayer.getServer().runOnServer(server -> pod.setPos(0.5, FEET_Y, 0.5));
    }

    /**
     * The plate keeps every value and line of the plain readout reachable: hull, fuel and depth are on their gauges'
     * tabs (#1625), the bay's count over its slots is the tally, and every other line of the readout (a warning, the
     * slag) is a row of its own under it.
     */
    private void expectThePlateKeepsEveryReadout(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        singleplayer.getServer().runOnServer(server -> {
            pod.setFuel(0f);
            pod.setStranded(true);
            pod.setHull(pod.maxHull() / 2f);
            pod.setCargoUsed(PodStats.of(pod).cargoSlots());
        });
        ClientWait.until(
                context,
                "the stranded pod with a full bay on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && shown.stranded()
                        && shown.cargoUsed() == PodStats.of(shown).cargoSlots());
        List<List<String>> rows = context.computeOnClient(client -> {
            PodEntity shown = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            CockpitLook look = CockpitLook.current();
            List<PodStatusHud.Line> readout = PodStatusHud.readout(ClientSession.player(client), shown);
            if (!CockpitHud.lampsLit(false, false, false, false, readout)[3]) {
                throw new AssertionError("A stranded pod's warning lights the fourth lamp, the readout is " + readout);
            }
            return CockpitHud.rows(shown, look, readout).stream()
                    .map(row -> row.cells().stream()
                            .map(cell ->
                                    ((TranslatableContents) cell.line().text().getContents()).getKey())
                            .toList())
                    .toList();
        });
        if (!rows.getFirst().equals(List.of("hud.deepcharter.pod.tally_cargo"))) {
            throw new AssertionError("The plate's first row is the tally, the bay's count alone, got " + rows);
        }
        if (!rows.contains(List.of("hud.deepcharter.pod.stranded"))) {
            throw new AssertionError("A stranded pod's warning is a row of the plate, got " + rows);
        }
        if (rows.stream()
                .anyMatch(row -> row.contains("hud.deepcharter.pod.hull")
                        || row.contains("hud.deepcharter.pod.fuel")
                        || row.contains("hud.deepcharter.pod.burns_pump")
                        || row.contains("hud.deepcharter.pod.burns_solid"))) {
            throw new AssertionError("The four values are on the tabs and the tally, not listed again, got " + rows);
        }
        singleplayer.getServer().runOnServer(server -> {
            pod.setStranded(false);
            pod.setFuel(50f);
            pod.setHull(pod.maxHull());
            pod.setCargoUsed(0);
        });
        ClientWait.until(
                context,
                "the pod ready again on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && !shown.stranded()
                        && shown.cargoUsed() == 0
                        && shown.fuel() == 50f);
    }

    /** Long enough for several whoops at a tenth of the hull. */
    private static final int ALARM_WINDOW_TICKS = 120;

    /**
     * #1664: in the blackout with a tenth of its hull the pod's alarm whoops once per {@link HullAlarm} interval, not
     * twice: the signal decay's own cue no longer plays it.
     */
    private static void expectOneHullAlarmPerInterval(ClientGameTestContext context) {
        Identifier alarm = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "alarm.hull_critical");
        int interval = context.computeOnClient(client -> {
            PodEntity shown = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            if (SignalDecay.intensity(shown) < 1) {
                throw new AssertionError("the pod left the blackout before the alarm was counted");
            }
            return HullAlarm.intervalTicks(
                            shown.hull(), shown.maxHull(), CockpitLook.current().hullLowFraction())
                    .orElseThrow(() -> new AssertionError("a tenth of the hull is not low"));
        });
        int whoops;
        try (HeardSounds heard = HeardSounds.listen(context, sound -> alarm.equals(sound.getIdentifier()))) {
            context.waitTicks(ALARM_WINDOW_TICKS); // tick-wait: a pace is whoops per fixed span
            whoops = heard.started().size();
        }
        int expected = ALARM_WINDOW_TICKS / interval;
        if (whoops < expected - 1 || whoops > expected + 1) {
            throw new AssertionError("In the blackout the hull alarm whoops once every " + interval + " ticks, about "
                    + expected + " times in " + ALARM_WINDOW_TICKS + ", got " + whoops);
        }
    }

    /**
     * The signal decay (#502) in the last slabs of layer 1: the gauges and the scanner's window are the dead colour, the fuel lamp and the alert lamp that the stranded pod would
     * light are dark, the plate is the one tag line that says something is on the line, and the altimeter is gone; and the hull lamp, the pod's real hull state, is still lit in
     * its colour. A console part, read from the synced parts, pushes the decay back, and the pod rising out of the band gets its gauges back.
     */
    private void expectTheSignalDecayDarkensTheCockpitAndKeepsTheFairChannels(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        int floorFeetY = BLACKOUT_FEET_Y;
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            RoomCarver.carve(
                    one,
                    -ROOM_RADIUS,
                    ROOM_RADIUS,
                    floorFeetY - 1,
                    floorFeetY + ROOM_RADIUS,
                    -ROOM_RADIUS,
                    ROOM_RADIUS,
                    Blocks.AIR);
            pod.setHull(pod.maxHull() / 10f);
            pod.setStranded(true);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROOM_RADIUS);
        singleplayer.getServer().runOnServer(server -> pod.setPos(0.5, floorFeetY, 0.5));
        ClientWait.until(
                context,
                "the pod in the blackout band on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && shown.getBlockY() <= floorFeetY
                        && shown.stranded()
                        && SignalDecay.intensity(shown) >= 1);
        // The Claim floor completes a directive whose toast the server queues some ticks after arrival, over the lamps.
        // Await its sync so the shot's clear removes it (#1023).
        ClientWait.until(
                context,
                "the Deep Claim directive synced to the client",
                client -> ClientHandbook.completed()
                        .contains(Identifier.fromNamespaceAndPath(
                                DeepCharter.MOD_ID, "handbook/staying_safe/reach_deep_claim")),
                client -> "completed directives " + ClientHandbook.completed());
        context.runOnClient(client -> {
            CockpitDecay decay = CockpitDecay.of(
                    client, TestEntities.vehicle(ClientSession.player(client), PodEntity.class), CockpitLook.current());
            for (CockpitHud.Part part : CockpitHud.Part.values()) {
                if (decay.fault(part) != Fault.DROP) {
                    throw new AssertionError("In the blackout every part of the Ribbon is dark, and " + part + " is "
                            + decay.fault(part));
                }
            }
            boolean[] truth = {true, true, true, true, true};
            if (!Arrays.equals(CockpitHud.decayedLamps(decay, truth), new boolean[] {false, true, true, false, true})) {
                throw new AssertionError(
                        "In the blackout the fuel lamp and the alert lamp are dark and the hull, burning and"
                                + " overloaded lamps stay lit, got "
                                + Arrays.toString(CockpitHud.decayedLamps(decay, truth)));
            }
            if (CockpitHud.altimeter(
                            client,
                            client.getWindow().getGuiScaledWidth(),
                            client.getWindow().getGuiScaledHeight(),
                            Component.literal("-1,200 m"))
                    .isPresent()) {
                throw new AssertionError("In the blackout the altimeter is dark with the depth gauge");
            }
            CockpitHud.Row tag = CockpitHud.tag(decay, CockpitLook.current());
            if (!(tag.first().text().getContents() instanceof TranslatableContents contents)
                    || !contents.getKey().equals("hud.deepcharter.pod.signal_lost")) {
                throw new AssertionError(
                        "In the blackout the plate is the tag that says something is on the line, got " + tag);
            }
        });
        BufferedImage dark = shot(context, "cockpit-decay-blackout", false);
        CockpitLook look = CockpitLook.current();
        CockpitLook.Layout layout = look.ribbon();
        int deadColor = look.decay().deadColor() & 0xFFFFFF;
        for (Map.Entry<String, CockpitLook.Gauge> gauge : Map.of(
                        "fuel", layout.fuel(), "hull", layout.hull(), "depth", layout.depth())
                .entrySet()) {
            int[] area = box(gauge.getValue().area(), 427, 240);
            int at = dark.getRGB((area[0] + area[2]) / 2 * GUI_SCALE, (area[1] + area[3]) / 2 * GUI_SCALE) & 0xFFFFFF;
            if (at != deadColor) {
                throw new AssertionError("In the blackout the " + gauge.getKey() + " gauge is the dead colour "
                        + Integer.toHexString(deadColor) + " at its middle, got " + Integer.toHexString(at));
            }
        }
        int[] lamps = box(layout.lamps(), 427, 240);
        int lampPitch = (lamps[2] - lamps[0] + look.lampGap()) / CockpitHud.LAMPS;
        int[] lampColors = new int[CockpitHud.LAMPS];
        for (int k = 0; k < CockpitHud.LAMPS; k++) {
            lampColors[k] = dark.getRGB(
                            (lamps[0] + k * lampPitch + (lampPitch - look.lampGap()) / 2) * GUI_SCALE,
                            (lamps[1] + lamps[3]) / 2 * GUI_SCALE)
                    & 0xFFFFFF;
        }
        if (lampColors[1] != (look.lowColor() & 0xFFFFFF)
                || lampColors[0] != (look.offColor() & 0xFFFFFF)
                || lampColors[3] != (look.offColor() & 0xFFFFFF)) {
            throw new AssertionError("In the blackout a pod with a tenth of its hull lights the hull lamp in "
                    + Integer.toHexString(look.lowColor() & 0xFFFFFF)
                    + " and the stranded warning is dark on the alert lamp (off colour "
                    + Integer.toHexString(look.offColor() & 0xFFFFFF) + "), got the lamps "
                    + Arrays.stream(lampColors).mapToObj(Integer::toHexString).toList());
        }
        expectOneHullAlarmPerInterval(context);
        // A console of tier 2 is read from the synced parts: the pod climbs to the edge of its band and reads less
        // decay than the stock console does there.
        double stock = context.computeOnClient(
                client -> SignalDecay.intensity(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)));
        singleplayer
                .getServer()
                .runOnServer(server -> ScannerPods.fit(
                        server, server.getPlayerList().getPlayers().getFirst(), pod, ComponentTrack.CONSOLE, 2));
        ClientWait.until(
                context,
                "the console part on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && SignalDecay.intensity(shown) < stock);
        double[] fitted = context.computeOnClient(client -> {
            PodEntity shown = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            return new double[] {
                SignalDecay.intensity(shown),
                SignalDecay.intensity(
                        1,
                        Math.floor(shown.getY() + 1e-3)
                                - TestLayers.band(ClientLight.clientLevel(client), 1)
                                        .minY(),
                        2)
            };
        });
        if (Math.abs(fitted[0] - fitted[1]) > 1e-6) {
            throw new AssertionError("The client reads the decay of a tier 2 console at the pod's height: " + fitted[1]
                    + ", got " + fitted[0]);
        }
        singleplayer.getServer().runOnServer(server -> {
            pod.setStranded(false);
            pod.setHull(pod.maxHull());
            pod.setPos(0.5, FEET_Y, 0.5);
        });
        ClientWait.until(
                context,
                "the pod out of the band on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && !shown.stranded()
                        && SignalDecay.intensity(shown) == 0);
        BufferedImage clear = shot(context, "cockpit-decay-clear", false);
        int[] fuel = box(layout.fuel().area(), 427, 240);
        int first = clear.getRGB(
                        (fuel[0] + (fuel[2] - fuel[0]) / layout.fuel().segments() / 2) * GUI_SCALE,
                        (fuel[1] + fuel[3]) / 2 * GUI_SCALE)
                & 0xFFFFFF;
        if (first == deadColor) {
            throw new AssertionError(
                    "Out of the band the fuel gauge reads again, but its first segment is still the dead colour");
        }
    }

    /** The game's messages (a grab on the hull, a refusal) arrive on the action bar, which the Ribbon leaves alone: a message set while seated is drawn. */
    private void expectTheActionBarStaysForTheMessagesOfTheGame(ClientGameTestContext context) {
        BufferedImage bare = shotOfBareGame(context);
        BufferedImage withMessage = shot(context, "cockpit-message", true);
        double drawn = differing(bare, withMessage, TEXT_STRIP);
        if (drawn < MESSAGE_DRAWN) {
            throw new AssertionError("Seated under the Ribbon, an action bar message is drawn, but only " + drawn
                    + " of the text rows differs from the game with no HUD");
        }
    }

    /** A pack that sets {@code enabled} to 0 gives the plain HUD back while seated, with the vanilla hearts and food. */
    private void expectAPackCanTurnTheCockpitOff(ClientGameTestContext context) {
        ClientPacks.enable(context, TestPacks.COCKPIT_OFF);
        try {
            boolean seated = context.computeOnClient(
                    client -> CockpitHud.seated(client).isPresent() || CockpitHud.showsReadout(client));
            if (seated) {
                throw new AssertionError("With the cockpit turned off, a seated pilot gets the plain HUD");
            }
            BufferedImage bare = shotOfBareGame(context);
            double back = differing(bare, shot(context, "cockpit-off", true), STATUS_BOX);
            if (back < DIFFERENT) {
                throw new AssertionError("With the cockpit turned off the vanilla HUD is drawn while seated, but only "
                        + back + " of the bottom differs from the bare game");
            }
        } finally {
            ClientPacks.disable(context, TestPacks.COCKPIT_OFF);
        }
    }

    /** A GUI smaller than the Ribbon needs (a forced-unicode scale on a window, GUI scale 4 on this 854 x 480 window set by hand) gives the plain HUD back. */
    private void expectASmallGuiGivesBackThePlainHud(ClientGameTestContext context) {
        context.runOnClient(client -> client.getWindow().setGuiScale(4));
        try {
            boolean seated = context.computeOnClient(
                    client -> CockpitHud.seated(client).isPresent() || CockpitHud.showsReadout(client));
            if (seated) {
                throw new AssertionError("On a GUI of 213 x 120 the Ribbon does not fit, so the plain HUD is drawn");
            }
        } finally {
            context.runOnClient(client -> client.getWindow().setGuiScale(GUI_SCALE));
        }
    }

    /**
     * On foot, the account line clears vanilla's hotbar, status rows and crosshair on every window at every GUI scale,
     * the smallest plain-HUD GUI (854 x 480 at GUI scale 4, 213 x 120) included, where it rises above the status rows
     * and gives way to the balance alone rather than cross the crosshair (#1642). On a GUI 240 or more high it also
     * clears the title, subtitle, held item name and action bar, and on one of 320 x 240 or more chat (#1919).
     */
    private void expectTheAccountLineClearsVanillaOnFootOnEveryGui(ClientGameTestContext context) {
        List<String> problems = context.computeOnClient(client -> {
            List<String> found = new ArrayList<>();
            List<int[]> guis = new ArrayList<>(List.of(new int[] {213, 120}));
            for (int[] window : WINDOWS) {
                for (int requested : GUI_SCALES) {
                    guis.add(guiSize(window[0], window[1], requested));
                }
            }
            for (int[] gui : guis) {
                HudKeepClear.Rect crosshair = AccountHud.crosshair(gui[0], gui[1]);
                HudKeepClear.Rect box = AccountHud.place(
                                client.font, "Scanner Player0", 12_345, 0, gui[0], gui[1], List.of(crosshair))
                        .box();
                if (box.overlaps(crosshair)) {
                    found.add(gui[0] + " x " + gui[1] + ": the account line " + box + " crosses the crosshair");
                }
                // Every real GUI (320 x 240 or more) has the line under chat (#1919): clear of a chat page as tall as
                // the GUI and of the open chat's input box.
                if (gui[0] >= 320 && gui[1] >= 240) {
                    HudKeepClear.Rect chat = VanillaHudRows.chat(
                            gui[1],
                            ChatComponent.getWidth(client.options.chatWidth().get()),
                            client.options.chatScale().get(),
                            gui[1],
                            9);
                    HudKeepClear.Rect input = VanillaHudRows.chatInput(gui[0], gui[1]);
                    if (box.overlaps(chat) || box.overlaps(input)) {
                        found.add(gui[0] + " x " + gui[1] + ": the account line " + box + " is on chat " + chat
                                + " or its input box " + input);
                    }
                }
                for (HudKeepClear.Rect row : VanillaHudRows.rects(gui[0], gui[1])) {
                    boolean always = row.what().equals("hotbar") || row.what().equals("status rows");
                    if ((always || gui[1] >= 240) && box.overlaps(row)) {
                        found.add(gui[0] + " x " + gui[1] + ": the account line " + box + " is in vanilla's "
                                + row.what() + " " + row);
                    }
                }
            }
            return found;
        });
        if (!problems.isEmpty()) {
            throw new AssertionError("The account line must clear vanilla's HUD on foot: " + problems);
        }
    }

    /** The GUI the game makes of a window at a GUI Scale setting (0 is Auto), as vanilla's {@code Window.calculateScale} does it: never under 320 x 240 while the window is that big. */
    static int[] guiSize(int windowWidth, int windowHeight, int requested) {
        int scale = 1;
        while (scale != requested
                && scale < windowWidth
                && scale < windowHeight
                && windowWidth / (scale + 1) >= 320
                && windowHeight / (scale + 1) >= 240) {
            scale++;
        }
        return new int[] {
            (int) Math.ceil((double) windowWidth / scale), (int) Math.ceil((double) windowHeight / scale), scale
        };
    }

    /**
     * The Ribbon at every GUI scale of every common window, and on this client's own window at each scale it can set: the pieces are on the screen, the gauges on the band,
     * the scanner in its bezel, nothing overlaps, the altimeter fits its recess, and the plate with the longest warnings (all the alerts a pilot can see at once) is on the
     * screen under the bezel with no warning dropped.
     */
    private void expectTheRibbonFitsEveryGuiScaleOfEveryWindow(ClientGameTestContext context) {
        List<String> problems = new ArrayList<>(context.computeOnClient(client -> {
            List<String> found = new ArrayList<>();
            for (int[] window : WINDOWS) {
                for (int requested : GUI_SCALES) {
                    int[] gui = guiSize(window[0], window[1], requested);
                    found.addAll(ribbonProblems(
                            client.font, gui[0], gui[1], window[0] + "x" + window[1] + " at GUI scale " + requested));
                }
            }
            for (int requested : GUI_SCALES) {
                int scale = client.getWindow().calculateScale(requested, false);
                client.getWindow().setGuiScale(scale);
                try {
                    int width = client.getWindow().getGuiScaledWidth();
                    int height = client.getWindow().getGuiScaledHeight();
                    if (!CockpitLook.current().fits(width, height)) {
                        found.add("this client's window at GUI scale " + requested + " (a GUI of " + width + " x "
                                + height + ") does not fit the Ribbon");
                    }
                    found.addAll(ribbonProblems(
                            client.font, width, height, "this client's window at GUI scale " + requested));
                } finally {
                    client.getWindow().setGuiScale(GUI_SCALE);
                }
            }
            return found;
        }));
        if (!problems.isEmpty()) {
            throw new AssertionError("The Ribbon must fit every GUI scale: " + problems);
        }
    }

    /**
     * The altimeter's readout (#1539) is the cockpit's pixel digits, not the game's font: on the 1920 x 1080 window at GUI scale 1, 2 and 4 (all fit the Ribbon)
     * it is as wide as the pixel digits make its reading and as tall as a glyph, centred on the screen (so on the band's recess) with its top {@code ribbonAltimeterY}
     * under the screen's, inside the band and inside the recess (a pixel clear of its sides), drawn from a sheet it takes cell for cell (so a GUI pixel to a texel, never
     * scaled), and smaller than the font's line was, so the readout stays inside the status budget. What the HUD keeps clear is that box
     * grown by the breach's jitter.
     */
    private void expectTheAltimeterIsSmallPixelDigitsInItsRecessAtGuiScales(ClientGameTestContext context) {
        List<String> problems = context.computeOnClient(client -> {
            List<String> found = new ArrayList<>();
            CockpitLook look = CockpitLook.current();
            CockpitLook.Layout layout = look.ribbon();
            String reading = Altimeter.reading(
                            ClientLight.clientLevel(client),
                            ClientSession.player(client).getBlockY())
                    .getString();
            int width = PixelDigits.width(reading, look.digits());
            int height = look.digits().height();
            int jitter = BreachLook.current().jitterPixels();
            for (int requested : new int[] {1, 2, 4}) {
                int[] gui = guiSize(1920, 1080, requested);
                String where = "GUI scale " + requested + " (" + gui[0] + " x " + gui[1] + ")";
                List<HudKeepClear.Rect> altimeters = HudKeepClear.rects(client, gui[0], gui[1]).stream()
                        .filter(rect -> rect.what().equals("altimeter"))
                        .toList();
                if (altimeters.size() != 1) {
                    found.add(where + ": the HUD keeps clear " + altimeters.size() + " altimeters, not one");
                    continue;
                }
                HudKeepClear.Rect drawn = altimeters.getFirst().grow(-jitter);
                int[] size = {drawn.width(), drawn.height()};
                if (size[0] != width || size[1] != height) {
                    found.add(where + ": the readout is " + size[0] + " x " + size[1] + ", the pixel digits make \""
                            + reading + "\" " + width + " x " + height);
                }
                if (Math.abs(drawn.x() + drawn.right() - gui[0]) > 1) {
                    found.add(where + ": the readout is not centred, it spans " + drawn.x() + " to " + drawn.right());
                }
                int[] band = box(layout.band(), gui[0], gui[1]);
                if (drawn.y() != layout.altimeterY() || !inside(box(drawn), band)) {
                    found.add(where + ": the readout's top is " + drawn.y() + ", not " + layout.altimeterY()
                            + " inside the band " + Arrays.toString(band));
                }
                int middle = (band[0] + band[2]) / 2;
                int[] recess = {
                    middle - ALTIMETER_RECESS_WIDTH / 2,
                    band[1] + ALTIMETER_RECESS_TOP,
                    middle + ALTIMETER_RECESS_WIDTH / 2,
                    band[1] + ALTIMETER_RECESS_TOP + ALTIMETER_RECESS_HEIGHT
                };
                if (drawn.x() - recess[0] < 1
                        || recess[2] - drawn.right() < 1
                        || drawn.y() - recess[1] < 1
                        || recess[3] - drawn.bottom() < 1) {
                    found.add(where + ": the readout " + Arrays.toString(box(drawn))
                            + " is not a pixel clear inside the recess " + Arrays.toString(recess));
                }
                if (size[0] >= client.font.width(reading) || size[1] >= client.font.lineHeight) {
                    found.add(where + ": the readout is no smaller than the game's font drew it, "
                            + client.font.width(reading) + " x " + client.font.lineHeight);
                }
            }
            found.addAll(digitSheetProblems(reading, look.digits()));
            return found;
        });
        if (!problems.isEmpty()) {
            throw new AssertionError("The altimeter must be small pixel digits in its recess: " + problems);
        }
    }

    /** The glyph sheet is as big as the theme's glyphs make it, and each glyph of {@code reading} is cut from it whole: drawn at its own size, so a GUI pixel to a texel. */
    private static List<String> digitSheetProblems(String reading, CockpitLook.Digits digits) {
        List<String> found = new ArrayList<>();
        try (InputStream in = CockpitHudClientTest.class.getResourceAsStream(
                "/assets/" + DeepCharter.MOD_ID + "/textures/gui/cockpit/digits.png")) {
            BufferedImage sheet = ImageIO.read(Objects.requireNonNull(in, "the digit sheet is not shipped"));
            if (sheet.getWidth() != PixelDigits.sheetWidth(digits) || sheet.getHeight() != digits.height()) {
                found.add("the digit sheet is " + sheet.getWidth() + " x " + sheet.getHeight()
                        + ", the theme's glyphs make it " + PixelDigits.sheetWidth(digits) + " x " + digits.height());
            }
            for (PixelDigits.Cell cell : PixelDigits.layout(reading, digits)) {
                if (cell.u() + cell.width() > sheet.getWidth()) {
                    found.add("a glyph at " + cell.u() + " of width " + cell.width() + " is cut from past the sheet");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return found;
    }

    /** The key and the brick count are for the one whose press lays the brick (#715). */
    private static void expectTheCrackLineSuitsItsReader() {
        String[][] rows = {
            {"HAIRLINE", ""}, {"WARNING", "lining_cracks"}, {"WEEPING", "lining_weeps"},
        };
        for (String[] row : rows) {
            LiningStrain.Phase phase = LiningStrain.Phase.valueOf(row[0]);
            LiningStrain.Sign stocked = new LiningStrain.Sign(BlockPos.ZERO, phase, false, true, false);
            LiningStrain.Sign dry = new LiningStrain.Sign(BlockPos.ZERO, phase, false, false, false);
            LiningStrain.Sign fitters = new LiningStrain.Sign(BlockPos.ZERO, phase, false, false, true);
            List<String> shown = Stream.of(
                            PodStatusHud.crackLine(stocked, PodStatusHud.CrackReader.PILOT),
                            PodStatusHud.crackLine(dry, PodStatusHud.CrackReader.PILOT),
                            PodStatusHud.crackLine(stocked, PodStatusHud.CrackReader.RIDER),
                            PodStatusHud.crackLine(stocked, PodStatusHud.CrackReader.WITHOUT_PILOT),
                            PodStatusHud.crackLine(fitters, PodStatusHud.CrackReader.PILOT),
                            PodStatusHud.crackLine(fitters, PodStatusHud.CrackReader.RIDER),
                            PodStatusHud.crackLine(fitters, PodStatusHud.CrackReader.WITHOUT_PILOT),
                            PodStatusHud.crackLine(fitters, PodStatusHud.CrackReader.FITTER),
                            PodStatusHud.crackLine(stocked, PodStatusHud.CrackReader.UNDER_WATCH))
                    .map(line -> line.map(text -> ((TranslatableContents) text.getContents())
                                    .getKey()
                                    .replace("hud.deepcharter.pod.", ""))
                            .orElse(""))
                    .toList();
            List<String> expected = Stream.of("", "_dry", "_seen", "_alone", "_ask", "_ask", "_ask", "", "_watch")
                    .map(ending -> row[1].isEmpty() ? "" : row[1] + ending)
                    .toList();
            if (!shown.equals(expected)) {
                throw new AssertionError(
                        "The pilot with brick, the pilot without, another rider and one with no pilot; the pilot, a"
                                + " rider and one with no pilot while only the fitter has brick; the fitter; and"
                                + " anybody under a watch read " + shown
                                + " of a crack that is " + phase);
            }
        }
    }

    /**
     * The plate cases cover every message the plate can show: the lang keys of their lines are the readout's lines ({@link PodStatusHud#KINDS}, less the four the plain HUD
     * shows and the plate shows as its tally instead) and the two tags, so a new readout line is not silently left out of the fit checks.
     */
    private static void expectEveryPlateMessageIsAPlateCase() {
        Set<String> covered = drawnPlates().stream()
                .flatMap(List::stream)
                .flatMap(row -> row.cells().stream())
                .map(cell -> cell.line().text().getContents())
                .filter(TranslatableContents.class::isInstance)
                .map(contents -> ((TranslatableContents) contents).getKey())
                .collect(Collectors.toSet());
        Set<String> expected = new TreeSet<>(PodStatusHud.KINDS.keySet());
        // The plain HUD's four lines; the gauges' tabs show hull, fuel and depth (#1625), the plate's tally the bay's
        // count (tally_cargo), and the FUEL tab what the fuel line says burns (#1438).
        expected.removeAll(Set.of(
                "hud.deepcharter.pod.hull",
                "hud.deepcharter.pod.fuel",
                "hud.deepcharter.pod.burns_pump",
                "hud.deepcharter.pod.burns_solid",
                "hud.deepcharter.pod.cargo",
                "hud.deepcharter.pod.depth"));
        expected.add("hud.deepcharter.pod.signal_failing");
        expected.add("hud.deepcharter.pod.signal_lost");
        if (!covered.equals(expected)) {
            throw new AssertionError("The plate cases cover every message of the plate: missing "
                    + difference(expected, covered) + ", not a plate message " + difference(covered, expected));
        }
    }

    /**
     * The drawn text of every plate case clears the live plate sprite's nine-slice border by {@link CockpitLook#plateGap} on all four sides (#673: the text touched the
     * border). The border is read from the sprite's own metadata in the GUI atlas, and the text's box is the plate's box less the inset the plate draws it at, so a
     * plate sprite with a thicker border, or a drift between the box and the text's origin, fails here.
     */
    private void expectThePlateHoldsEveryLineClearOfItsBorder(ClientGameTestContext context) {
        List<String> problems = context.computeOnClient(client -> {
            CockpitLook look = CockpitLook.current();
            CockpitLook.Layout layout = look.ribbon();
            GuiSpriteScaling.NineSlice nine = (GuiSpriteScaling.NineSlice) client.getAtlasManager()
                    .getAtlasOrThrow(AtlasIds.GUI)
                    .getSprite(layout.sprite("plate"))
                    .contents()
                    .getAdditionalMetadata(GuiMetadataSection.TYPE)
                    .orElseThrow(() -> new AssertionError("the plate sprite has no GUI metadata"))
                    .scaling();
            GuiSpriteScaling.NineSlice.Border border = nine.border();
            List<String> found = new ArrayList<>();
            for (List<CockpitHud.Row> rows : drawnPlates()) {
                CockpitHud.Box box = CockpitHud.plateBox(client.font, layout, look, rows, 427, 240);
                GuiSpriteScaling.NineSlice.Border inset = CockpitHud.plateInset(layout, look);
                int widest = 0;
                for (CockpitHud.Row row : rows) {
                    widest = Math.max(widest, row.width(client.font, look));
                }
                int textLeft = box.left() + inset.left();
                int textTop = box.top() + inset.top();
                int textRight = textLeft + widest;
                int textBottom = textTop
                        + rows.size()
                                * (client.font.lineHeight + HudLook.current().podStatusLineGap())
                        - HudLook.current().podStatusLineGap();
                int[] clear = {
                    textLeft - (box.left() + border.left()),
                    textTop - (box.top() + border.top()),
                    box.left() + box.width() - border.right() - textRight,
                    box.top() + box.height() - border.bottom() - textBottom
                };
                if (Arrays.stream(clear).anyMatch(side -> side < look.plateGap())) {
                    found.add(rows.getLast().first().text().getString() + ": clear by (left, top, right,"
                            + " bottom) " + Arrays.toString(clear) + " in a plate " + box.width() + " x "
                            + box.height() + ", the gap is " + look.plateGap());
                }
            }
            return found;
        });
        if (!problems.isEmpty()) {
            throw new AssertionError("The plate's text must clear its border: " + problems);
        }
    }

    private static List<String> ribbonProblems(Font font, int guiWidth, int guiHeight, String where) {
        List<String> problems = new ArrayList<>();
        CockpitLook look = CockpitLook.current();
        CockpitLook.Layout layout = look.ribbon();
        if (!look.fits(guiWidth, guiHeight)) {
            problems.add(where + ": a GUI of " + guiWidth + " x " + guiHeight + " does not fit the Ribbon");
            return problems;
        }
        int[] screen = {0, 0, guiWidth, guiHeight};
        Map<String, int[]> pieces = new LinkedHashMap<>();
        pieces.put("band", box(layout.band(), guiWidth, guiHeight));
        pieces.put("bezel", box(layout.cap(), guiWidth, guiHeight));
        pieces.put("scanner", box(layout.scanner(), guiWidth, guiHeight));
        // Vanilla's hotbar, which a seated pilot keeps (#1457): it must not cover the band, the bezel, the scanner or
        // the plate.
        pieces.put("hotbar", box(SeatedHotbar.bar(guiWidth, guiHeight)));
        for (String piece : List.of("band", "bezel", "scanner")) {
            if (overlap(pieces.get("hotbar"), Objects.requireNonNull(pieces.get(piece), "a piece of the Ribbon"))) {
                problems.add(where + ": the hotbar covers the " + piece);
            }
        }
        Map<String, CockpitLook.Gauge> gauges = Map.of(
                "fuel",
                layout.fuel(),
                "hull",
                layout.hull(),
                "cargo",
                layout.cargo(),
                "depth",
                layout.depth(),
                "heat",
                layout.heat());
        Map<String, int[]> bars = new LinkedHashMap<>();
        gauges.forEach((name, gauge) -> bars.put(name, box(gauge.area(), guiWidth, guiHeight)));
        bars.put("lamps", box(layout.lamps(), guiWidth, guiHeight));
        for (Map.Entry<String, int[]> piece : bars.entrySet()) {
            if (!inside(piece.getValue(), pieces.get("band"))) {
                problems.add(where + ": the " + piece.getKey() + " is off the band");
            }
            for (Map.Entry<String, int[]> other : bars.entrySet()) {
                if (piece.getKey().compareTo(other.getKey()) < 0 && overlap(piece.getValue(), other.getValue())) {
                    problems.add(where + ": the " + piece.getKey() + " and the " + other.getKey() + " overlap");
                }
            }
        }
        for (Map.Entry<String, int[]> piece : pieces.entrySet()) {
            if (!inside(piece.getValue(), screen)) {
                problems.add(where + ": the " + piece.getKey() + " leaves the screen");
            }
        }
        if (!inside(pieces.get("scanner"), pieces.get("bezel"))) {
            problems.add(where + ": the scanner window is not in its bezel");
        }
        if (overlap(pieces.get("band"), pieces.get("bezel"))) {
            problems.add(where + ": the bezel covers the band");
        }
        problems.addAll(titleProblems(font, look, guiWidth, guiHeight, where, bars, pieces));
        if (PixelDigits.width(PixelDigits.LONGEST_READING, look.digits()) > ALTIMETER_RECESS_WIDTH
                || layout.altimeterY() + look.digits().height() > layout.band().height()) {
            problems.add(where + ": the altimeter reading does not fit its recess in the band");
        }
        problems.addAll(sinkProblems(font, layout, look, pieces, gauges, guiWidth, guiHeight, where));
        List<HudKeepClear.Rect> fixed = new ArrayList<>();
        pieces.forEach((name, piece) ->
                fixed.add(new HudKeepClear.Rect(name, piece[0], piece[1], piece[2] - piece[0], piece[3] - piece[1])));
        fixed.add(CockpitHud.sinkBox(font, layout, look, guiWidth, guiHeight).rect("sink plate"));
        for (List<CockpitHud.Row> rows : plateCases()) {
            long alerts = rows.stream()
                    .filter(row -> row.first().kind() == PodStatusHud.Kind.ALERT)
                    .count();
            // Every set of what vanilla draws along the bottom edge: either main arm, with and without an off-hand
            // item and the hotbar's attack indicator.
            for (List<HudKeepClear.Rect> slots : slotSets(guiWidth, guiHeight)) {
                List<CockpitHud.Row> kept = CockpitHud.plateRows(font, layout, look, rows, slots, guiWidth, guiHeight);
                CockpitHud.Box plate = CockpitHud.plateBox(font, layout, look, kept, guiWidth, guiHeight);
                int[] plateBox = {plate.left(), plate.top(), plate.left() + plate.width(), plate.top() + plate.height()
                };
                if (!inside(plateBox, screen)) {
                    problems.add(where + ": the plate with " + kept.size() + " rows leaves the screen: "
                            + Arrays.toString(plateBox));
                }
                for (Map.Entry<String, int[]> piece : pieces.entrySet()) {
                    if (!piece.getKey().equals("scanner")
                            && !piece.getKey().equals("hotbar")
                            && overlap(plateBox, piece.getValue())) {
                        problems.add(where + ": the plate with " + kept.size() + " rows covers the " + piece.getKey());
                    }
                }
                problems.addAll(accountProblems(font, guiWidth, guiHeight, fixed, plate, slots, where));
                for (HudKeepClear.Rect slot : slots) {
                    if (overlap(plateBox, box(slot))) {
                        problems.add(where + ": the plate with " + kept.size() + " rows covers the " + slot.what()
                                + " of "
                                + slots.stream().map(HudKeepClear.Rect::what).toList());
                    }
                }
                long keptAlerts = kept.stream()
                        .filter(row -> row.first().kind() == PodStatusHud.Kind.ALERT)
                        .count();
                if (alerts != keptAlerts) {
                    problems.add(where + ": the plate dropped a warning, " + keptAlerts + " of " + alerts + " kept");
                }
            }
        }
        return problems;
    }

    /**
     * The account line with the longest name and balance, as {@link AccountHud#place} draws it beside a plate of
     * {@code plate}: at the left edge, one line, clear of the cockpit's pieces, the plate and the hotbar's slots, so a
     * name too long for the room gives way to the balance alone (#1642).
     */
    private static List<String> accountProblems(
            Font font,
            int guiWidth,
            int guiHeight,
            List<HudKeepClear.Rect> fixed,
            CockpitHud.Box plate,
            List<HudKeepClear.Rect> slots,
            String where) {
        List<HudKeepClear.Rect> covered = new ArrayList<>(fixed);
        covered.add(plate.rect("plate"));
        covered.addAll(slots);
        HudKeepClear.Rect line = AccountHud.place(font, LONGEST_NAME, WIDEST_BALANCE, 0, guiWidth, guiHeight, covered)
                .box();
        List<String> problems = new ArrayList<>();
        if (line.x() != HudLook.current().accountMargin() || line.height() != font.lineHeight) {
            problems.add(where + ": the account line is not one line at the left edge: " + line);
        }
        covered.stream()
                .filter(line::overlaps)
                .forEach(piece -> problems.add(where + ": the account line covers the " + piece.what()));
        // Under chat (#1919) and below the action bar and held item name, so a title, a subtitle or an action-bar line
        // never lands on it and the left column above it stays whole for a step popup.
        VanillaHudRows.rects(guiWidth, guiHeight).stream()
                .filter(line::overlaps)
                .forEach(row -> problems.add(where + ": the account line is in vanilla's " + row.what() + " row"));
        return problems;
    }

    /** What vanilla can draw along the bottom edge of the GUI: for either main arm, with and without an off-hand item and the hotbar's attack indicator. */
    private static List<List<HudKeepClear.Rect>> slotSets(int guiWidth, int guiHeight) {
        List<List<HudKeepClear.Rect>> sets = new ArrayList<>();
        for (HumanoidArm arm : HumanoidArm.values()) {
            for (boolean offhand : new boolean[] {false, true}) {
                for (boolean indicator : new boolean[] {false, true}) {
                    sets.add(SeatedHotbar.slots(arm, offhand, indicator, guiWidth, guiHeight));
                }
            }
        }
        return sets;
    }

    /**
     * A left-handed pilot with an off-hand item has the off-hand slot right of the bar, under the plate's columns: a plate narrow enough to miss the bar but wide enough to
     * reach over the off-hand slot stops above it. Each GUI has such a plate (a column of notes of one width, found by trying widths), so the check is not vacuous: the
     * same plate fitted against the bar alone covers the off-hand slot.
     */
    private void expectThePlateStopsAboveTheOffHandSlot(ClientGameTestContext context) {
        List<String> problems = context.computeOnClient(client -> {
            Font font = client.font;
            CockpitLook look = CockpitLook.current();
            CockpitLook.Layout layout = look.ribbon();
            List<String> found = new ArrayList<>();
            for (int[] gui : new int[][] {{320, 240}, {427, 240}}) {
                int width = gui[0];
                int height = gui[1];
                List<HudKeepClear.Rect> slots = SeatedHotbar.slots(HumanoidArm.LEFT, true, false, width, height);
                HudKeepClear.Rect bar = slots.getFirst();
                HudKeepClear.Rect offhand = slots.getLast();
                int cases = 0;
                for (int letters = 1; letters <= 40; letters++) {
                    Component text = Component.literal("M".repeat(letters));
                    List<CockpitHud.Row> rows =
                            Collections.nCopies(20, CockpitHud.Row.of(new PodStatusHud.Line(text, 0)));
                    HudKeepClear.Rect barOnly = plateRect(font, layout, look, rows, List.of(bar), width, height);
                    if (barOnly.overlaps(bar) || !barOnly.overlaps(offhand)) {
                        continue;
                    }
                    cases++;
                    HudKeepClear.Rect plate = plateRect(font, layout, look, rows, slots, width, height);
                    if (plate.overlaps(offhand) || plate.overlaps(bar)) {
                        found.add(width + " x " + height + ": the plate " + plate + " covers the off-hand slot "
                                + offhand + " or the bar " + bar);
                    }
                }
                if (cases == 0) {
                    found.add(width + " x " + height + ": no plate width misses the bar and meets the off-hand slot "
                            + offhand);
                }
            }
            return found;
        });
        if (!problems.isEmpty()) {
            throw new AssertionError("The plate must stop above a left-handed pilot's off-hand slot: " + problems);
        }
    }

    private static HudKeepClear.Rect plateRect(
            Font font,
            CockpitLook.Layout layout,
            CockpitLook look,
            List<CockpitHud.Row> rows,
            List<HudKeepClear.Rect> slots,
            int guiWidth,
            int guiHeight) {
        List<CockpitHud.Row> kept = CockpitHud.plateRows(font, layout, look, rows, slots, guiWidth, guiHeight);
        return CockpitHud.plateBox(font, layout, look, kept, guiWidth, guiHeight)
                .rect("plate");
    }

    /**
     * The SINK plate (#1432) on the screen, under the band and touching it, out of every gauge's column (where a
     * gauge's title hangs), clear of the bezel, of every gauge's title and of vanilla's rows.
     */
    private static List<String> sinkProblems(
            Font font,
            CockpitLook.Layout layout,
            CockpitLook look,
            Map<String, int[]> pieces,
            Map<String, CockpitLook.Gauge> gauges,
            int guiWidth,
            int guiHeight,
            String where) {
        List<String> problems = new ArrayList<>();
        CockpitHud.Box box = CockpitHud.sinkBox(font, layout, look, guiWidth, guiHeight);
        int[] sink = {box.left(), box.top(), box.left() + box.width(), box.top() + box.height()};
        int[] band = Objects.requireNonNull(pieces.get("band"), "the band is a piece");
        if (!inside(sink, new int[] {0, 0, guiWidth, guiHeight}) || sink[1] != band[3]) {
            problems.add(where + ": the SINK plate " + Arrays.toString(sink) + " is not hung on screen from the band "
                    + Arrays.toString(band));
        }
        for (Map.Entry<String, int[]> piece : pieces.entrySet()) {
            if (!piece.getKey().equals("band") && !piece.getKey().equals("hotbar") && overlap(sink, piece.getValue())) {
                problems.add(where + ": the SINK plate covers the " + piece.getKey());
            }
        }
        gauges.forEach((name, gauge) -> {
            int[] bar = box(gauge.area(), guiWidth, guiHeight);
            int[] column = {bar[0] - TITLE_OVERHANG, sink[1], bar[2] + TITLE_OVERHANG, sink[3]};
            if (overlap(sink, column)) {
                problems.add(where + ": the SINK plate " + Arrays.toString(sink) + " is under the " + name
                        + " gauge, where its title hangs");
            }
        });
        HudKeepClear.Rect rect = new HudKeepClear.Rect("sink", box.left(), box.top(), box.width(), box.height());
        for (HudKeepClear.Rect row : VanillaHudRows.rects(guiWidth, guiHeight)) {
            if (rect.overlaps(row)) {
                problems.add(where + ": the SINK plate runs into vanilla's " + row.what());
            }
        }
        return problems;
    }

    /**
     * The SINK plate draws while the pod sinks, in the hull gauge's colour, {@code ribbonWarn} near the buffer or the
     * warning colour past it, and is gone once the pod has landed. The pod rises {@link #SINK_DROP} blocks and is let
     * fall onto the floor. Then a drop of one block, as a block bored straight down gives, never puts it up.
     */
    private void expectTheSinkPlateShowsWhileThePodSinks(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        CockpitLook look = CockpitLook.current();
        if (CockpitHud.sinkColor(0.5, look) != look.hullColor()
                || CockpitHud.sinkColor(look.sink().warnShare(), look)
                        != look.sink().warnColor()
                || CockpitHud.sinkColor(1.0, look) != look.sink().warnColor()
                || CockpitHud.sinkColor(1.01, look) != look.lowColor()) {
            throw new AssertionError(
                    "The SINK plate is in the hull colour under " + look.sink().warnShare()
                            + " of the buffer, ribbonWarn up to the buffer and the warning colour past it");
        }
        singleplayer.getServer().runOnServer(server -> {
            pod.setNoGravity(false);
            pod.setPos(0.5, FEET_Y + SINK_DROP, 0.5);
            pod.setDeltaMovement(0, 0, 0);
        });
        ClientWait.until(
                context,
                "the SINK plate up while the pod sinks",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && CockpitHud.sinkShown(shown)
                        && CockpitReading.of(shown, 0).sink() > 0);
        int[] probe = context.computeOnClient(client -> {
            CockpitHud.Box box = CockpitHud.sinkBox(client.font, look.ribbon(), look, 427, 240);
            // The first segment of the bar, which any sink lights: the bar ends at the tab sprite's right border.
            int border = CockpitHud.spriteBorder(look.ribbon().sprite("tab")).right();
            int x = box.left()
                    + box.width()
                    - border
                    - look.titleGap()
                    - look.sink().barWidth();
            // The middle of the title's row: under it is the sink's value (#1625).
            int row = Math.max(look.titleTextHeight(), look.sink().barHeight());
            int top = CockpitHud.spriteBorder(look.ribbon().sprite("tab")).top() + look.titleGap();
            return new int[] {x, box.top() + top + row / 2};
        });
        // Shot at once: the pod lands in about a second.
        int lit = pixel(context, "cockpit-sink", probe);
        Set<Integer> stateColors =
                Set.of(look.hullColor() & 0xFFFFFF, look.sink().warnColor() & 0xFFFFFF, look.lowColor() & 0xFFFFFF);
        if (!stateColors.contains(lit)) {
            throw new AssertionError("While the pod sinks the SINK bar's first segment is lit in a state colour, got "
                    + Integer.toHexString(lit));
        }
        ClientWait.until(
                context,
                "the pod sinking past " + SINK_PAST_BUFFER + " of the buffer",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && CockpitReading.of(shown, 0).sink() > SINK_PAST_BUFFER);
        int past = pixel(context, "cockpit-sink-past", probe);
        if (past != (look.lowColor() & 0xFFFFFF)) {
            throw new AssertionError("Past the buffer the SINK bar is in the warning colour "
                    + Integer.toHexString(look.lowColor() & 0xFFFFFF) + ", got " + Integer.toHexString(past));
        }
        ClientWait.until(
                context,
                "the pod landed and the SINK plate gone",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && shown.onGround()
                        && !CockpitHud.sinkShown(shown));
        expectAOneBlockDropKeepsTheSinkPlateDown(context, singleplayer, pod);
        singleplayer.getServer().runOnServer(server -> {
            pod.setNoGravity(true);
            pod.setPos(0.5, FEET_Y, 0.5);
        });
    }

    /**
     * A pod held one block over the floor and let go never shows the SINK plate on its way down: a drill-down step
     * drops the pod a block, and the plate would blink at every block bored.
     */
    private static void expectAOneBlockDropKeepsTheSinkPlateDown(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        double floor = singleplayer.getServer().computeOnServer(server -> {
            pod.setNoGravity(true);
            pod.setDeltaMovement(0, 0, 0);
            pod.setPos(0.5, pod.getY() + 1, 0.5);
            return pod.getY() - 1;
        });
        ClientWait.until(
                context,
                "the pod held a block over the floor",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && !shown.onGround()
                        && shown.getY() > floor + 0.9);
        singleplayer.getServer().runOnServer(server -> pod.setNoGravity(false));
        boolean[] shownOnTheWay = {false};
        ClientWait.until(context, "the pod down the one block", client -> {
            if (!(ClientSession.player(client).getVehicle() instanceof PodEntity shown)) {
                return false;
            }
            shownOnTheWay[0] |= CockpitHud.sinkShown(shown);
            return shown.onGround() && shown.getY() < floor + 0.1;
        });
        if (shownOnTheWay[0]) {
            throw new AssertionError("A drop of one block put the SINK plate up; it should wait for a sink of "
                    + CockpitLook.current().sink().showShare() + " of the buffer");
        }
    }

    /** The colour of the GUI pixel {@code at} in a screenshot taken now. */
    private static int pixel(ClientGameTestContext context, String name, int[] at) {
        try {
            BufferedImage shot = ImageIO.read(context.takeScreenshot(name).toFile());
            return shot.getRGB(at[0] * GUI_SCALE, at[1] * GUI_SCALE) & 0xFFFFFF;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Each gauge's title (#1436) on a GUI {@code guiWidth} x {@code guiHeight}, with the real font: on the screen, centred under its bar and clear of it, riding the
     * band's lower edge, a pixel or more from the next title, clear of the scanner window and its black gasket, and out of the room under the altimeter's recess,
     * which is the altimeter's (#1432). Each title is added to {@code pieces}, which the plate must keep clear of.
     */
    private static List<String> titleProblems(
            Font font,
            CockpitLook look,
            int guiWidth,
            int guiHeight,
            String where,
            Map<String, int[]> bars,
            Map<String, int[]> pieces) {
        List<String> problems = new ArrayList<>();
        CockpitLook.Layout layout = look.ribbon();
        int[] band = box(layout.band(), guiWidth, guiHeight);
        int[] window = box(layout.scanner(), guiWidth, guiHeight);
        int middle = (band[0] + band[2]) / 2;
        int[] recess = {middle - ALTIMETER_RECESS_WIDTH / 2, band[1], middle + ALTIMETER_RECESS_WIDTH / 2, guiHeight};
        int[] gasket = {window[0] - 1, window[1] - 1, window[2] + 1, window[3] + 1};
        List<int[]> placed = new ArrayList<>();
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            String name = gauge.name().toLowerCase(Locale.ROOT);
            CockpitHud.Box box = CockpitHud.titleBox(font, layout, look, gauge, guiWidth, guiHeight);
            int[] title = {box.left(), box.top(), box.left() + box.width(), box.top() + box.height()};
            int[] bar = Objects.requireNonNull(bars.get(name), () -> "no bar for " + name);
            if (!inside(title, new int[] {0, 0, guiWidth, guiHeight})) {
                problems.add(where + ": the " + name + " title leaves the screen: " + Arrays.toString(title));
            }
            if (Math.abs(title[0] + title[2] - bar[0] - bar[2]) > 1) {
                problems.add(where + ": the " + name + " title is not centred under its bar");
            }
            if (title[1] <= bar[3] || title[1] >= band[3] || title[3] <= band[3]) {
                problems.add(where + ": the " + name + " title " + Arrays.toString(title)
                        + " does not ride the band's lower edge clear of its bar " + Arrays.toString(bar));
            }
            if (overlap(title, gasket) || overlap(title, recess)) {
                problems.add(where + ": the " + name + " title " + Arrays.toString(title)
                        + " covers the scanner window or the room under the altimeter's recess");
            }
            // The value row under the title (#1625) holds the widest value the gauge shows.
            int inset = 2 * (CockpitHud.spriteBorder(layout.sprite("tab")).left() + look.titleGap());
            if (box.width() - inset < PixelDigits.width(gauge.widest(), look.digits())
                    || box.height() - inset
                            < look.titleTextHeight()
                                    + look.titleGap()
                                    + look.digits().height()) {
                problems.add(where + ": the " + name + " tab " + Arrays.toString(title)
                        + " does not hold its title and under it the value " + gauge.widest());
            }
            // The FUEL tab names what burns (#1438): it must hold the widest of the titles it can show.
            List<Component> titles = gauge == CockpitHud.Meter.FUEL ? CockpitHud.fuelTitles() : List.of(gauge.title());
            for (Component text : titles) {
                if (box.width() - font.width(text) < look.iconWidth() + look.iconGap()
                        || box.height() < look.titleTextHeight()) {
                    problems.add(where + ": the " + name + " title's tab does not hold its icon and '"
                            + text.getString() + "'");
                }
            }
            for (int[] other : placed) {
                if (overlap(new int[] {title[0] - 1, title[1], title[2] + 1, title[3]}, other)) {
                    problems.add(where + ": the " + name + " title touches another title");
                }
            }
            placed.add(title);
            pieces.put(name + " title", title);
        }
        return problems;
    }

    /** The plates to fit: each warning alone, and every warning a pilot can have at once with every note too. */
    static List<List<CockpitHud.Row>> plateCases() {
        // The longest drop line: the farthest slabs, a three-figure hull and the deepest drop the probe prices.
        int reach = PodBraceTuning.DEFAULT.warnSlabs();
        int deepest = Math.round(VoidBelow.dropCost(PodStats.base(), VoidBelowTuning.DEFAULT.scanBlocks()));
        // The longest soot line: just short of limp mode, where it loses and burns the most.
        float soot = FuelTuning.DEFAULT.soot().limpLitres() - 0.01f;
        // The longest alarm: a fresh kill's whole ring, in seconds as the readout rounds them.
        int alarmSeconds = Math.ceilDiv(DrifterTuning.DEFAULT.alarm().ticks(), 20);
        PodLiningTuning lining = PodLiningTuning.DEFAULT;
        PodLimpetTuning limpetTuning = PodLimpetTuning.DEFAULT;
        int limpets = limpetTuning.most();
        int hot = limpetTuning.heatSeconds().get(1);
        ScabTuning scabs = ScabTuning.DEFAULT;
        List<PodStatusHud.Line> alerts = List.of(
                line("burning"),
                line("overloaded"),
                line("overloaded_falls"),
                line("loose"),
                line("stranded"),
                line("crust_ahead", reach, 24, 24),
                line("crust_in", 24, 24),
                line("brace_waits"),
                line("brace_dry"),
                line("brace_dear"),
                line("seepage", 3),
                line("seepage_beside", "N E S W"),
                line("seepage_bleeding"),
                line("lining_dry"),
                line("lava_above"),
                line("hard_landing"),
                line("glaze_holding", 12),
                line("glaze_spent"),
                line("drifter_alarm", alarmSeconds),
                line("lattice_alarm", alarmSeconds),
                line("soot_limp"),
                line("undertow_stirs", 10),
                line("undertow_drifts", 3),
                line("undertow_pulls", "Left Control", "W"),
                // A rebound drill key with a long name.
                line("undertow_coils", 3, "Right Control"),
                line("undertow_crushes", 3, "Right Control"),
                line("undertow_dry"),
                line("undertow_gathers", 3),
                line("undertow_throws"),
                line("crust_ahead_drop", reach, 136, 24, deepest),
                line("crust_in_drop", 136, 24, deepest),
                // The widest cavity line: the deepest fall the probe prices.
                line("void_below", VoidBelowTuning.DEFAULT.scanBlocks(), deepest),
                line("void_below_heavy", VoidBelowTuning.DEFAULT.scanBlocks(), deepest),
                line("coolant_dry"),
                line("coolant_low", "0.5", 3),
                line("coolant_low_one", "0.5", 1),
                line("coolant_priming"),
                // The widest tier and share the seals name (#2163).
                line("leak_depth", ComponentTrack.HULL.maxTier()),
                line("leak_hull", Math.round(PodWaterTuning.DEFAULT.leakHullShare() * 100)),
                line("leak_too_deep"),
                // A full breath at the leak's rate: the most seconds the air line shows.
                line("air_left", 30),
                line("drowning"),
                // A rebound inventory key with a long name.
                line("low_fuel_carried", "Right Shift"),
                line("no_fuel_carried", "Right Shift"),
                line("low_fuel_can", "Right Shift"),
                line("no_fuel_can", "Right Shift"),
                line("no_fuel_bring"),
                // Every spot of the hull taken (#921), and the longest wait for each.
                line("limpets_crack", limpets, limpetTuning.firstCrackSeconds()),
                line("limpets_hold", limpets),
                line("limpets_eaten", limpets, limpetTuning.pressSeconds()),
                line("limpets_next", limpets, limpetTuning.firstCrackSeconds()),
                line("leak_limpets"),
                line("limpets_press", limpets),
                line("limpets_dry", limpetTuning.drySeconds()),
                line("limpets_heating", hot, hot),
                line("limpets_fix_arm"),
                line("limpets_fix_hot", hot, "Right Shift", "W"),
                line("limpets_fix_dry", limpetTuning.airRows()),
                line("limpets_fix_hand", "Right Shift"),
                line("limpets_fix_room"),
                line("limpets_fix_refuel"),
                // A lid as far off as one is looked for, every row of it hot (#931), and rebound keys with long names.
                line(
                        "scab_shut",
                        scabs.place().boreBlocks(),
                        scabs.place().mostClosed(),
                        scabs.place().mostClosed()),
                line(
                        "scab_aside",
                        Component.translatable("hud.deepcharter.scab_side.behind"),
                        31,
                        scabs.place().mostClosed(),
                        scabs.place().mostClosed()),
                line("scab_overhead", 5, 5),
                line("scab_push", "Right Shift"),
                line("scab_push_back", "Right Shift"),
                line("scab_drill", "Right Shift"),
                line("scab_turn", "Right Shift"),
                line("scab_pushing", 99),
                line("scab_too_heavy"),
                line("scab_no_fuel"),
                line("lava_alarm", alarmSeconds));
        List<PodStatusHud.Line> notes = List.of(
                line("spoil", lining.spoilCapacity(), lining.spoilCapacity()),
                line("limpets_still", limpets),
                line("undertow_sheltered"),
                line("liner", 3),
                line("lining_lava", PodLining.rackSize(0)),
                line("fitter_covers", 999),
                line("fitter_watches"),
                line("brace_working"),
                line(
                        "soot",
                        Math.round(soot),
                        Math.round((1 - EngineSoot.output(soot)) * 100),
                        Math.round((EngineSoot.burn(soot) - 1) * 100)),
                line("sprint", PodSprint.boostPercent()),
                line("coolant", "1.5", 3),
                line("coolant_one", "1.0", 1),
                line("water_drag", Math.round(PodWaterTuning.DEFAULT.driveShare() * 100)),
                // The count of the warnings a short plate has no room for, at its widest (#2557).
                line("more", PodStatusHud.URGENCY.size()));
        // The tally as the cockpit draws it: the bay's count over its slots after the cart.
        List<CockpitHud.Row> head = List.of(
                new CockpitHud.Row(List.of(new CockpitHud.Cell(line("tally_cargo", 24, 24), CockpitHud.Icon.CART))));
        List<List<CockpitHud.Row>> cases = new ArrayList<>();
        for (PodStatusHud.Line alert : alerts) {
            cases.add(rowsOf(head, List.of(alert)));
        }
        for (PodStatusHud.Line note : notes) {
            cases.add(rowsOf(head, List.of(note)));
        }
        // The lining shows one part at a time (#1673): the lava line stands for it among the notes, and the lid and the
        // ring are fitted alone.
        // A cracked brick (#715), by the widest key a player binds, by none, and with no brick aboard.
        for (String key : List.of("Right Control", "Not Bound")) {
            cases.add(rowsOf(head, List.of(line("lining_cracks", key))));
            cases.add(rowsOf(head, List.of(line("burning"), line("lining_weeps", key))));
        }
        cases.add(rowsOf(head, List.of(line("lining_cracks_dry"))));
        cases.add(rowsOf(head, List.of(line("lining_cracks_seen"))));
        cases.add(rowsOf(head, List.of(line("lining_cracks_alone"))));
        cases.add(rowsOf(head, List.of(line("lining_cracks_ask"))));
        cases.add(rowsOf(head, List.of(line("lining_cracks_watch"))));
        cases.add(rowsOf(head, List.of(line("burning"), line("lining_weeps_ask"))));
        cases.add(rowsOf(head, List.of(line("burning"), line("lining_weeps_watch"))));
        cases.add(rowsOf(head, List.of(line("burning"), line("lining_weeps_seen"))));
        cases.add(rowsOf(head, List.of(line("burning"), line("lining_weeps_alone"))));
        cases.add(rowsOf(head, List.of(line("burning"), line("lining_weeps_dry"))));
        cases.add(rowsOf(head, List.of(line("lining_crack", 1))));
        cases.add(rowsOf(head, List.of(line("lining_lid", 4))));
        cases.add(rowsOf(head, List.of(line("lining_ring", PodLining.rackSize(0)))));
        cases.add(rowsOf(head, List.of(line("lining_mouth", 4, 4))));
        // The brick press never works while the pod lines (#2508).
        int batch = PodPressTuning.DEFAULT.batch();
        cases.add(rowsOf(head, List.of(line("pressing", batch - 1, batch))));
        cases.add(rowsOf(
                head,
                Stream.concat(
                                Stream.of(
                                        alerts.get(0),
                                        alerts.get(12),
                                        alerts.get(18),
                                        alerts.get(4),
                                        alerts.get(8),
                                        alerts.get(11)),
                                notes.stream())
                        .toList()));
        // A pod the Undertow crushes (#922), with all that goes wrong beside it in the Basin.
        cases.add(rowsOf(
                head,
                Stream.concat(
                                Stream.of(
                                        line("undertow_crushes", 3, "Right Control"),
                                        line("leak_depth", ComponentTrack.HULL.maxTier()),
                                        line("air_left", 30),
                                        line("low_fuel_carried", "Right Shift"),
                                        line("limpets_still", limpets)),
                                notes.stream()
                                        .filter(note -> !note.text()
                                                .equals(line("limpets_still", limpets)
                                                        .text())))
                        .toList()));
        return cases;
    }

    /** The plates that can be drawn: the readout's {@link #plateCases} and the one-row tags that stand in for a dark plate (they are not readout lines and have no kind). */
    private static List<List<CockpitHud.Row>> drawnPlates() {
        return Stream.concat(
                        plateCases().stream(),
                        Stream.of(
                                List.of(CockpitHud.Row.of(line("signal_failing"))),
                                List.of(CockpitHud.Row.of(line("signal_lost")))))
                .toList();
    }

    private static List<CockpitHud.Row> rowsOf(List<CockpitHud.Row> head, List<PodStatusHud.Line> lines) {
        List<CockpitHud.Row> rows = new ArrayList<>(head);
        lines.forEach(line -> rows.add(CockpitHud.Row.of(line)));
        return rows;
    }

    private static PodStatusHud.Line line(String name, Object... args) {
        return new PodStatusHud.Line(Component.translatable("hud.deepcharter.pod." + name, args), 0);
    }

    private static int[] box(HudKeepClear.Rect rect) {
        return new int[] {rect.x(), rect.y(), rect.right(), rect.bottom()};
    }

    private static int[] box(PanelLook.Decal decal, int guiWidth, int guiHeight) {
        int left = decal.left(guiWidth);
        int top = decal.top(guiHeight);
        return new int[] {left, top, left + decal.width(), top + decal.height()};
    }

    private static boolean inside(int[] inner, int[] outer) {
        return outer[0] <= inner[0] && outer[1] <= inner[1] && inner[2] <= outer[2] && inner[3] <= outer[3];
    }

    private static boolean overlap(int[] a, int[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }

    private void expectEveryReadoutLineIsOnThePlate(ClientGameTestContext context) {
        List<String> keys = context.computeOnClient(client -> PodStatusHud.readout(
                        ClientSession.player(client),
                        TestEntities.vehicle(ClientSession.player(client), PodEntity.class))
                .stream()
                .map(line -> ((TranslatableContents) line.text().getContents()).getKey())
                .toList());
        // The fuel line with fuel in the tank also says what burns (#1438): pump fuel here.
        for (String key : Stream.of("hull", "burns_pump", "cargo", "depth")
                .map(name -> "hud.deepcharter.pod." + name)
                .toList()) {
            if (!keys.contains(key)) {
                throw new AssertionError("The cockpit's plate shows the readout's " + key + " line, got " + keys);
            }
        }
        if (!context.computeOnClient(CockpitHud::showsReadout)) {
            throw new AssertionError(
                    "The pilot's seat shows the readout on the plate, so the plain readout stays quiet");
        }
    }
}
