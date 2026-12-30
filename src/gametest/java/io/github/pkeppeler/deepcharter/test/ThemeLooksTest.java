package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.theme.BeamLook;
import io.github.pkeppeler.deepcharter.client.theme.BeamStyle;
import io.github.pkeppeler.deepcharter.client.theme.BreachLook;
import io.github.pkeppeler.deepcharter.client.theme.CatalogueLook;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.ContinuityLook;
import io.github.pkeppeler.deepcharter.client.theme.GreatListenerLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.HushLook;
import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import io.github.pkeppeler.deepcharter.client.theme.MoleLampLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.theme.PlinthLook;
import io.github.pkeppeler.deepcharter.client.theme.PodPaintLook;
import io.github.pkeppeler.deepcharter.client.theme.ReadoutLook;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.theme.SuitLook;
import io.github.pkeppeler.deepcharter.client.theme.TowChainLook;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.theme.UiTheme;
import io.github.pkeppeler.deepcharter.client.theme.UndertowLook;
import io.github.pkeppeler.deepcharter.client.theme.WaypointLook;
import io.github.pkeppeler.deepcharter.client.theme.WreckMarkerLook;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.PixelDigits;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.test.support.Colours;
import io.github.pkeppeler.deepcharter.theme.ThemeData;
import io.github.pkeppeler.deepcharter.theme.ThemeData.Layer;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #226. The default theme files hold exactly the look the UI had when its values were constants in Java, and the
 * range checks that keep a pack from stalling or blacking out the HUD name the pack that broke them. Written against the records'
 * {@code of} factories, which are plain Java, so no client is needed.
 */
public class ThemeLooksTest {
    /** The least CIE76 distance between two shipped paints in full light. */
    private static final double PAINTS_APART = 25;
    /** The least distance at {@link #DARK_LIGHT} of the light. */
    private static final double PAINTS_APART_DARK = 15;
    /** The share of light a pod in the dark layers is seen in, under another pod's lamp. */
    private static final double DARK_LIGHT = 0.25;
    /** WCAG's least contrast for a graphic that carries meaning. */
    private static final double CHIP_CONTRAST = 3.0;

    private static final String AREA_DIR = "/assets/deepcharter/theme/";

    /** The default file of an area, then {@code override} on top of it as a pack would be. */
    private static ThemeData area(String name, @Nullable String override) {
        return ThemeData.parse(
                name,
                override == null
                        ? List.of(new Layer("the mod", defaultJson(name)))
                        : List.of(new Layer("the mod", defaultJson(name)), new Layer("test pack", override)));
    }

    private static String defaultJson(String name) {
        try (InputStream stream = ThemeLooksTest.class.getResourceAsStream(AREA_DIR + name + ".json")) {
            if (stream == null) {
                throw new AssertionError("missing " + AREA_DIR + name + ".json");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    // The expected values below are the literals the Java held before #226, written out, and the values added since
    // (#1265 added the ghost veil, 0xA8050A06; #1616 the scroll bar's width, 7). Do not read them from the files.

    @GameTest
    public void theDefaultCrtLookIsTheOldOne(GameTestHelper helper) {
        expect(
                helper,
                "crt",
                new CrtTuning(
                        40,
                        10,
                        2,
                        0x58000000,
                        0x307CFC9A,
                        24,
                        0x2878FF9A,
                        0xFF050A06,
                        0xFF7CFC9A,
                        0xFF2E7A45,
                        0xFF123D20,
                        0xFFFFB000,
                        0xA8050A06,
                        6,
                        2,
                        1,
                        6,
                        4,
                        7),
                CrtTuning.of(area("crt", null)));
        helper.succeed();
    }

    @GameTest
    public void theDefaultHandbookLookIsTheOldOne(GameTestHelper helper) {
        expect(
                helper,
                "handbook",
                new HandbookScreenTuning(
                        320,
                        200,
                        8,
                        8,
                        70,
                        56,
                        13,
                        46,
                        13,
                        6,
                        3,
                        10,
                        0x40,
                        0x80,
                        14,
                        14,
                        8,
                        4,
                        5,
                        3,
                        4,
                        0x66000000,
                        0xFFF1E4C3,
                        0xFFC9B48A,
                        0xFF6B2D2D,
                        0xFF1B2A4E,
                        0xFF4A6A3A,
                        0xFFB3261E,
                        0xFF111111,
                        0xFF7A7058,
                        0xFFFFF4D6,
                        0xFF9A9078),
                HandbookScreenTuning.of(area("handbook", null)));
        helper.succeed();
    }

    @GameTest
    public void theDefaultHudLooksAreTheOldOnes(GameTestHelper helper) {
        expect(
                helper,
                "scanner",
                new ScannerLook(
                        3,
                        4,
                        0xFFFFFFFF,
                        0xFF101820,
                        0xFF0A0F14,
                        0xFF1A2631,
                        0xFF5C5248,
                        0xFFE8E8F0,
                        0xFFFFD21E,
                        0xFFFF2A10,
                        0xFF78463A,
                        0xFFE040E0,
                        0x20000000,
                        0x38FFFFFF,
                        0x30FFD21E,
                        0x00FFFFFF,
                        0x00FFD21E,
                        4,
                        0x99FF1800,
                        0x99000000,
                        0x99E040E0,
                        0xFF38F06E,
                        0xFF000000,
                        // #1685: flat marks below 6 px cells, where 4 was.
                        6,
                        0x50000000,
                        Map.ofEntries(
                                Map.entry(OreType.IRONIUM, 0xFF7C8594),
                                Map.entry(OreType.BRONZIUM, 0xFFC2702C),
                                Map.entry(OreType.SILVERIUM, 0xFFB4C0D0),
                                Map.entry(OreType.GOLDIUM, 0xFFFFD21E),
                                Map.entry(OreType.PLATINIUM, 0xFFD8C0FF),
                                Map.entry(OreType.EINSTEINIUM, 0xFF2EF0C8),
                                Map.entry(OreType.CICATRIUM, 0xFFC8243E),
                                Map.entry(OreType.COBALTIUM, 0xFF4A7CFF),
                                Map.entry(OreType.FERMIUM, 0xFFFF58B4),
                                Map.entry(OreType.MENDELEVIUM, 0xFFC4FF3A),
                                // #2162: the marks the ore looks were approved with (docs/design/ore-looks/).
                                Map.entry(OreType.NOBELIUM, 0xFFAC6CFF),
                                Map.entry(OreType.LAWRENCIUM, 0xFFFF7444),
                                Map.entry(OreType.EMERALD, 0xFF12B850),
                                Map.entry(OreType.RUBY, 0xFFFF2A4A),
                                Map.entry(OreType.RUTHERFORDIUM, 0xFFA6F6FF),
                                Map.entry(OreType.DUBNIUM, 0xFFFF50F6)),
                        5,
                        10,
                        20,
                        2,
                        4,
                        5,
                        0xC0C8D4E0,
                        0xFFE0E8F0,
                        0xC0101820,
                        0xFF38F06E,
                        6,
                        new ScannerLook.Locator(
                                15,
                                2,
                                3,
                                // #1625: 8 to 14, so the panel hangs under the gauge tabs, which grew a value row.
                                14,
                                0xC0081018,
                                0xFF000000,
                                0xFF7CE0FF,
                                0xFFE0E8F0,
                                0xFF9FB0AB,
                                0x60FFFFFF,
                                0xFF38F06E,
                                0xFFFF6A4A),
                        new ScannerLook.Finds(
                                0xA09B30FF,
                                0xFFFFFFFF,
                                Map.of(
                                        FindKind.CLAIM_TOOLS,
                                        0xFF5FBF8F,
                                        FindKind.COLONY_RELICS,
                                        0xFFA060C0,
                                        FindKind.FOSSILS,
                                        0xFFF0E6D0),
                                0xFF7FE0FF,
                                0xA07FE0FF,
                                0xFFFF8AD8,
                                0xFF66F0D0,
                                0xFF66F0D0),
                        new ScannerLook.Cavity(0x60FFB020, 0xFFFFB020, 0xFFFFB020, 0x40C0C8D4, 0xC0C0C8D4),
                        new ScannerLook.Explored(
                                0xFFFFC857,
                                10,
                                5,
                                0xFFF4E8F0,
                                0xFFC06CE0,
                                0xFF4A6CFF,
                                0x48000000,
                                0xC07CE0FF,
                                0xA838F06E,
                                0xFFFFA34D,
                                0x70FFA34D,
                                8)),
                ScannerLook.of(area("scanner", null)));
        expect(
                helper,
                "hud",
                new HudLook(
                        4,
                        2,
                        0xFFFFFFFF,
                        0xFFFF5522,
                        0xFFE8C170,
                        0xFFFF9A2E,
                        0xFFC9B8F0,
                        0xFFE060E0,
                        0xFFFFB020,
                        0xFF7FE8FF,
                        4,
                        0xFFFFFFFF,
                        // #2272: 3, not 4, so a five-figure "owes" row stays left of the status rows at 320 wide.
                        3,
                        // #1919: under chat's lowest line.
                        2,
                        // #1642: lowered from 0.5; only for a GUI too narrow for the line under chat since #1919.
                        0.645,
                        0xFF7CFC9A,
                        4,
                        3,
                        0xFFFFE9A8,
                        0xA0000000,
                        // #2251: the band under the margin slider, and its edge.
                        0x70FFB000,
                        0xFFFFE9A8,
                        // #2557: the backing of the line above the item bar where it is moved.
                        0xFF101010,
                        0xFF8A8060),
                HudLook.of(area("hud", null)));
        expect(
                helper,
                "transmission",
                new TransmissionLook(
                        0xEA050A06,
                        0xFF7CFC9A,
                        0xFF7CFC9A,
                        0xFFFFC857,
                        0xFFFF5A4F,
                        320,
                        200,
                        16,
                        0.4,
                        6,
                        100,
                        2,
                        260,
                        0.14,
                        70,
                        240,
                        60),
                TransmissionLook.of(area("transmission", null)));
        expect(helper, "breach", new BreachLook(20, 8, 4, 10, 3, 0xFF000000), BreachLook.of(area("breach", null)));
        expect(
                helper,
                "tow",
                new TowChainLook(0.28, 0.2, 1.35, 0xFFFFFFFF, 7, 0xFFFFC857, 2.5),
                TowChainLook.of(area("tow", null)));
        expect(
                helper,
                "beam",
                new BeamLook(
                        14,
                        96,
                        new BeamStyle(0xFFFFF0D2, 26, 0.12, 2.6, 0.03, 0.35, 0.1, 6, 0.9, 1.5),
                        new BeamStyle(0xFFFFCF6E, 30, 0.25, 5.0, 0.015, 0.35, 0.05, 24, 0.4, 0.55)),
                BeamLook.of(area("beam", null)));
        expect(
                helper,
                "readout",
                new ReadoutLook(77, 2, 1.0, 0xFF7CFC9A, 0xFFE8C170, 4, 6, 2),
                ReadoutLook.of(area("readout", null)));
        expect(
                helper,
                "sonar",
                new SonarLook(
                        81,
                        4,
                        0xFF7CE0FF,
                        0xC0081018,
                        0xFF000000,
                        0x40FFFFFF,
                        0xFF38F06E,
                        0xFFE8E8F0,
                        0xFFE040E0,
                        0xFF7A8896,
                        0xFFFF7A2A,
                        0xFFF2E14C,
                        0xFF66F0D0,
                        0xFF7CE0FF,
                        0x80000000,
                        0xFFB0B0B0,
                        60,
                        0xFFFFFFFF,
                        9,
                        14),
                SonarLook.of(area("sonar", null)));
        expect(
                helper,
                "undertow",
                new UndertowLook(0xFFFF7A2A, 0x80FF7A2A, 0x60FF7A2A, 0xFFFFE45C, 0xFFC9D2B4, 24, 11),
                UndertowLook.of(area("undertow", null)));
        expect(helper, "plinth", new PlinthLook(0xFFF0D184, 0xFFFFF4C8, 0.0145), PlinthLook.of(area("plinth", null)));
        expect(
                helper,
                "hush",
                new HushLook(0xFFEDFFFF, 0.66, 0.8, 0.5, 0.035, 0xFFC2E6FF, 0.3, 0.2),
                HushLook.of(area("hush", null)));
        expect(
                helper,
                "great_listener",
                new GreatListenerLook(0xF0FF6A1E, 0.35, 0xF0FFC04A, 0.2, 0xD0FFE2B0, 6),
                GreatListenerLook.of(area("great_listener", null)));
        expect(
                helper,
                "suit",
                new SuitLook(6, 20, 96, 5, 16, 1, 2, 0xFF7CFC9A, 0xFFFFB000, 0xFFFF4A3A, 0xFF2E7A45, 5),
                SuitLook.of(area("suit", null)));
        expect(
                helper,
                "continuity",
                new ContinuityLook(
                        0.35,
                        0.45,
                        0.3,
                        0.88,
                        3,
                        0.94,
                        0.08,
                        0.8,
                        0.12,
                        3.0,
                        0.5,
                        0.4,
                        47,
                        0.92,
                        0.57,
                        1.75,
                        0.35,
                        16,
                        0.06,
                        4,
                        1,
                        0x0C7CFC9A,
                        0.5,
                        9,
                        14,
                        0.5,
                        0.03,
                        90,
                        40,
                        0x1C7CFC9A,
                        0xFF53A967,
                        0x592E7A45,
                        0xFF2E7A45,
                        120,
                        20,
                        72,
                        14,
                        8,
                        10.0),
                ContinuityLook.of(area("continuity", null)));
        expect(
                helper,
                "marker",
                new MarkerLook(9, 2, 0xFFE8E8F0, 0xFF000000, 64, 1000, 160),
                MarkerLook.of(area("marker", null)));
        expect(
                helper,
                "waypoint",
                new WaypointLook(
                        Map.of(
                                WaypointMark.DIAMOND, 0xFFFFE14D,
                                WaypointMark.SQUARE, 0xFF5AA9FF,
                                WaypointMark.CIRCLE, 0xFF5BE07A,
                                WaypointMark.PLUS, 0xFFFFFFFF,
                                WaypointMark.HOURGLASS, 0xFFC58BFF,
                                WaypointMark.RING, 0xFF4FE3E3,
                                WaypointMark.FRAME, 0xFFFF8AC2,
                                WaypointMark.BARS, 0xFFD2A878),
                        170,
                        0x60000000,
                        48,
                        160,
                        40,
                        24,
                        3,
                        170),
                WaypointLook.of(area("waypoint", null)));
        expect(
                helper,
                "xray",
                new XrayLook(
                        0xFF050A06,
                        0xFF7CFC9A,
                        0xFFFFA34D,
                        0xFFFF4A20,
                        0x705C86B8,
                        0x262E7A45,
                        0x4C5C86B8,
                        100,
                        72,
                        56,
                        40,
                        2,
                        5,
                        200,
                        1.5,
                        6,
                        2.5,
                        25,
                        0xA0B8D8C0,
                        0x80B8D8C0,
                        0x5066C8FF),
                XrayLook.of(area("xray", null)));
        expect(helper, "wreck_marker", new WreckMarkerLook(0xFFFF7A2A), WreckMarkerLook.of(area("wreck_marker", null)));
        expect(
                helper,
                "mole_lamp",
                new MoleLampLook(0xFFFFAA48, 0xFFFFF0C0, 0.16, 0.7, 110, 34),
                MoleLampLook.of(area("mole_lamp", null)));
        helper.succeed();
    }

    @GameTest
    public void everyAreaOfTheDefaultThemeIsReadAndNothingIsLeftOver(GameTestHelper helper) {
        Map<String, ThemeData> areas = defaultAreas();
        UiTheme.of(areas);
        areas.forEach((name, data) -> {
            if (!data.unread().isEmpty()) {
                throw failure(helper, "default area '%s' has keys nothing reads: %s", name, data.unread());
            }
        });
        helper.succeed();
    }

    /**
     * The pods' paints (#383, #1601): one colour per {@link HullPaint}, written out, keyed by the paint's id; a pack
     * recolours one by its key and keeps the rest.
     */
    @GameTest
    public void thePodPaintPaletteIsPinnedAndKeyedByPaint(GameTestHelper helper) {
        PodPaintLook look = PodPaintLook.of(area("pod", null));
        List<Integer> expected = List.of(0xFFBAAC8E, 0xFF9E4634, 0xFF4D74AC, 0xFF7E9F59, 0xFFD2A03A, 0xFF874F79);
        if (!look.paints().equals(expected)) {
            throw failure(helper, "the default paint palette should be %s, is %s", expected, look.paints());
        }
        if (look.colorOf(HullPaint.COBALT) != 0xFF4D74AC || look.swatchBorderColor() != 0xFFB4B4B4) {
            throw failure(
                    helper,
                    "cobalt and the swatch border are read from their own keys, got %s and %s",
                    Integer.toHexString(look.colorOf(HullPaint.COBALT)),
                    Integer.toHexString(look.swatchBorderColor()));
        }
        PodPaintLook restyled = PodPaintLook.of(area("pod", "{ \"plum\": \"#102030\" }"));
        if (restyled.colorOf(HullPaint.PLUM) != 0xFF102030 || restyled.colorOf(HullPaint.SAND) != 0xFFBAAC8E) {
            throw failure(
                    helper, "a pack recolours one paint by its key and keeps the rest, got %s", restyled.paints());
        }
        rejected(helper, () -> PodPaintLook.of(area("pod", "{ \"plum\": \"#12\" }")), "plum");
        helper.succeed();
    }

    /**
     * The shipped paints read apart (#1601): every pair is at least {@value #PAINTS_APART} apart in CIE76 Lab, lit, and
     * {@value #PAINTS_APART_DARK} apart at a quarter of the light, as a pod under another's lamp in the dark layers is;
     * for a deuteranope and a protanope (Machado 2009, severity 1), at least {@value #PAINTS_APART_DARK} lit, the
     * margin normal sight keeps in the dark; and each swatch stands off the terminal's glass by the 3:1 that WCAG asks
     * of a graphic beside text.
     */
    @GameTest
    public void theShippedPaintsReadApartAndAgainstTheGlass(GameTestHelper helper) {
        PodPaintLook look = PodPaintLook.of(area("pod", null));
        CrtTuning crt = CrtTuning.of(area("crt", null));
        HullPaint[] paints = HullPaint.values();
        for (int a = 0; a < paints.length; a++) {
            double contrast = Colours.contrast(look.colorOf(paints[a]), crt.backgroundColor());
            if (contrast < CHIP_CONTRAST) {
                throw failure(
                        helper, "%s stands %.2f:1 off the CRT glass, needs %s:1", paints[a], contrast, CHIP_CONTRAST);
            }
            for (int b = a + 1; b < paints.length; b++) {
                double lit = Colours.deltaE(look.colorOf(paints[a]), look.colorOf(paints[b]), 1.0);
                double dark = Colours.deltaE(look.colorOf(paints[a]), look.colorOf(paints[b]), DARK_LIGHT);
                for (Colours.Deficiency deficiency : Colours.Deficiency.values()) {
                    double seen = Colours.deltaE(
                            deficiency.simulate(look.colorOf(paints[a])),
                            deficiency.simulate(look.colorOf(paints[b])),
                            1.0);
                    if (seen < PAINTS_APART_DARK) {
                        throw failure(
                                helper,
                                "%s and %s are %.1f apart for a %s eye, needs %s",
                                paints[a],
                                paints[b],
                                seen,
                                deficiency,
                                PAINTS_APART_DARK);
                    }
                }
                if (lit < PAINTS_APART || dark < PAINTS_APART_DARK) {
                    throw failure(
                            helper,
                            "%s and %s are too alike: %.1f apart lit (needs %s), %.1f in the dark (needs %s)",
                            paints[a],
                            paints[b],
                            lit,
                            PAINTS_APART,
                            dark,
                            PAINTS_APART_DARK);
                }
            }
        }
        helper.succeed();
    }

    /** The machine panel (#246): the mod ships Hatch, on, with the nameplate, the four decals and the pips in place. */
    @GameTest
    public void thePanelIsOnInTheDefaultTheme(GameTestHelper helper) {
        PanelLook look = PanelLook.of(area("panel", null));
        if (!look.enabled()) {
            throw failure(helper, "the panel must be on in the mod's own theme");
        }
        for (PanelLook.Decal decal :
                List.of(look.nameplate(), look.dressA(), look.dressB(), look.dressC(), look.dressD())) {
            if (!decal.on()) {
                throw failure(helper, "every decal slot is filled in the mod's own theme, got %s", decal);
            }
        }
        if (look.pipSize() != 12) {
            throw failure(helper, "Hatch's pip is 12 pixels, got %s", look.pipSize());
        }
        helper.succeed();
    }

    /** The screens were drawn for 288 x 192 of content: a GUI that leaves less inside the insets (320 x 240 is the game's smallest) draws the plain CRT. */
    @GameTest
    public void thePanelIsDrawnOnlyWhereTheContentFits(GameTestHelper helper) {
        PanelLook look = PanelLook.of(area("panel", null));
        if (!look.fits(427, 240) || !look.fits(854, 480)) {
            throw failure(helper, "the panel fits the default GUI and larger ones");
        }
        if (look.fits(320, 240) || look.fits(427, 200)) {
            throw failure(helper, "the panel does not fit a 320 x 240 GUI, nor one 200 high");
        }
        if (PanelLook.of(area("panel", "{ \"enabled\": 0 }")).fits(854, 480)) {
            throw failure(helper, "a panel that is off fits nowhere");
        }
        helper.succeed();
    }

    /**
     * The glass is cut to the corner of the frame's porthole (#907): the mod ships radius 18, a pack can name another, and a radius out of range is
     * refused. The inset table is the one {@code tools/tests/test_terminal_concepts.py} reads off the frame sprite's own porthole, so the scanlines
     * end where the bezel's curve does.
     */
    @GameTest
    public void theGlassCornerHasTheBezelsRadius(GameTestHelper helper) {
        PanelLook look = PanelLook.of(area("panel", null));
        if (look.glassRadius() != 18) {
            throw failure(helper, "the mod's glass corner is the porthole's 18 pixels, got %s", look.glassRadius());
        }
        List<Integer> insets = new ArrayList<>();
        for (int row = 0; row < 20; row++) {
            insets.add(PanelLook.cornerInset(look.glassRadius(), row));
        }
        List<Integer> porthole = List.of(14, 11, 9, 7, 6, 5, 4, 3, 3, 2, 2, 1, 1, 1, 0, 0, 0, 0, 0, 0);
        if (!insets.equals(porthole)) {
            throw failure(helper, "the corner insets of radius 18 are %s, got %s", porthole, insets);
        }
        if (PanelLook.cornerInset(0, 0) != 0) {
            throw failure(helper, "a radius of 0 is a square corner");
        }
        if (PanelLook.of(area("panel", "{ \"glassRadius\": 24 }")).glassRadius() != 24) {
            throw failure(helper, "a pack names its own glass radius");
        }
        rejected(helper, () -> PanelLook.of(area("panel", "{ \"glassRadius\": 65 }")), "glassRadius");
        rejected(helper, () -> PanelLook.of(area("panel", "{ \"glassRadius\": -1 }")), "glassRadius");
        helper.succeed();
    }

    /** Scanlines stop where the glass does: at the top and the bottom, and on a glass too small for the radius (the radius is cut to half of it). */
    @GameTest
    public void scanlinesStopAtTheGlassCorner(GameTestHelper helper) {
        int[][] cases = {
            // radius, row, width, height, inset
            {18, 0, 300, 200, 14},
            {18, 199, 300, 200, 14},
            {18, 198, 300, 200, 11},
            {18, 100, 300, 200, 0},
            {18, 0, 300, 20, 7},
            {18, 19, 300, 20, 7},
            {18, 5, 300, 20, 1},
            {18, 5, 20, 300, 1},
            {0, 0, 300, 200, 0},
            {0, 199, 300, 200, 0},
        };
        for (int[] c : cases) {
            int inset = PanelLook.scanlineInset(c[0], c[1], c[2], c[3]);
            if (inset != c[4]) {
                throw failure(helper, "scanlineInset%s should be %s, got %s", Arrays.toString(c), c[4], inset);
            }
        }
        helper.succeed();
    }

    /**
     * The mod's own three values agree (#907): {@code glassRadius} is at most the border of the glass sprite's nine-slice, which holds the whole arc, and
     * it is the radius of the frame's porthole, read off the frame's pixels at the top-left and bottom-right corners. A pack's own mismatch is
     * documented in skins.md.
     */
    @GameTest
    public void theGlassRadiusMatchesTheShippedSprites(GameTestHelper helper) throws IOException {
        PanelLook look = PanelLook.of(area("panel", null));
        String sprites = "/assets/deepcharter/textures/gui/sprites/panel/";
        JsonObject border;
        try (InputStream stream = ThemeLooksTest.class.getResourceAsStream(sprites + "glass.png.mcmeta")) {
            border = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject()
                    .getAsJsonObject("gui")
                    .getAsJsonObject("scaling")
                    .getAsJsonObject("border");
        }
        for (String side : List.of("left", "top", "right", "bottom")) {
            if (look.glassRadius() > border.get(side).getAsInt()) {
                throw failure(
                        helper, "glassRadius %s is over the glass border %s %s", look.glassRadius(), side, border);
            }
        }
        BufferedImage frame;
        try (InputStream stream = ThemeLooksTest.class.getResourceAsStream(sprites + "frame.png")) {
            frame = ImageIO.read(stream);
        }
        PanelLook.Insets glass = look.glass();
        int bottom = frame.getHeight() - glass.bottom() - 1;
        int right = frame.getWidth() - glass.right() - 1;
        for (int row = 0; row < look.glassRadius(); row++) {
            int expected = PanelLook.cornerInset(look.glassRadius(), row);
            int topLeft = 0;
            while (frame.getRGB(glass.left() + topLeft, glass.top() + row) >>> 24 != 0) {
                topLeft++;
            }
            int bottomRight = 0;
            while (frame.getRGB(right - bottomRight, bottom - row) >>> 24 != 0) {
                bottomRight++;
            }
            if (topLeft != expected || bottomRight != expected) {
                throw failure(
                        helper,
                        "the porthole's row %s is %s in at the top left and %s at the bottom right, but glassRadius %s"
                                + " says %s",
                        row,
                        topLeft,
                        bottomRight,
                        look.glassRadius(),
                        expected);
            }
        }
        helper.succeed();
    }

    /** A pack switches the panel off by naming one key, and the terminals are the plain CRT again. */
    @GameTest
    public void aPackSwitchesThePanelOff(GameTestHelper helper) {
        if (PanelLook.of(area("panel", "{ \"enabled\": 0 }")).enabled()) {
            throw failure(helper, "a pack that names enabled 0 turns the panel off");
        }
        helper.succeed();
    }

    /** A pack moves the nameplate and a decal (from the right edge and the bottom edge) by naming a few keys, and keeps the mod's other keys. */
    @GameTest
    public void aPackRestylesThePanelKeyByKeyAndAnchorsDecals(GameTestHelper helper) {
        PanelLook look = PanelLook.of(area("panel", """
            { "enabled": 1, "insetTop": 18, "nameplateW": 70, "nameplateH": 14, "nameplateAnchorX": 2, "nameplateAnchorY": 0, "nameplateX": 6, "nameplateY": 0,
              "dressAW": 30, "dressAH": 20, "dressAAnchorX": 1, "dressAAnchorY": 2, "dressAX": -10, "dressAY": 3 }\
            """));
        if (!look.enabled() || look.content().top() != 18 || look.content().left() != 52) {
            throw failure(helper, "a pack names a key and keeps the rest, got %s", look);
        }
        PanelLook.Decal plate = look.nameplate();
        if (plate.left(427) != 427 - 70 - 6 || plate.top(240) != 0) {
            throw failure(
                    helper,
                    "the nameplate sits 6 from the right and at the top, got %s, %s",
                    plate.left(427),
                    plate.top(240));
        }
        PanelLook.Decal strip = look.dressA();
        if (strip.left(427) != (427 - 30) / 2 - 10 || strip.top(240) != 240 - 20 - 3) {
            throw failure(
                    helper,
                    "the strip is centred, 10 left, and 3 above the bottom, got %s, %s",
                    strip.left(427),
                    strip.top(240));
        }
        helper.succeed();
    }

    /**
     * A label has room for its pip when it would not then run past the edge. A screen draws pips on all its buttons or on none, so the label
     * starts after the pip when the screen has them and at the pad when it has not.
     */
    @GameTest
    public void aLabelFitsBesideItsPipOrTheScreenDrawsNone(GameTestHelper helper) {
        PanelLook left = PanelLook.of(area(
                "panel", "{ \"enabled\": 1, \"buttonAlign\": 1, \"buttonPad\": 4, \"pipSize\": 12, \"pipX\": 2 }"));
        if (!left.showsPip(104, 60) || left.labelStart(104, 60, true) != 18) {
            throw failure(
                    helper,
                    "a short label sits after the pip at 18, got %s and %s",
                    left.showsPip(104, 60),
                    left.labelStart(104, 60, true));
        }
        if (left.showsPip(104, 96)) {
            throw failure(helper, "a 96 pixel label does not fit beside the pip in a 104 pixel button");
        }
        if (left.labelStart(104, 60, false) != 4) {
            throw failure(
                    helper,
                    "on a screen with no pips a label starts at the pad, got %s",
                    left.labelStart(104, 60, false));
        }
        PanelLook centred = PanelLook.of(area("panel", "{ \"enabled\": 1, \"buttonAlign\": 0, \"pipSize\": 12 }"));
        if (centred.showsPip(104, 20) || centred.labelStart(104, 60, true) != 22) {
            throw failure(
                    helper,
                    "a centred label has no pip and starts in the middle, got %s and %s",
                    centred.showsPip(104, 20),
                    centred.labelStart(104, 60, true));
        }
        helper.succeed();
    }

    /** The cockpit HUD (#247): the mod ships the Ribbon and no camera, and a pack turns the Ribbon off by naming one key, keeping the mod's other keys. */
    @GameTest
    public void theRibbonIsOnInTheDefaultThemeAndAPackTurnsItOff(GameTestHelper helper) {
        CockpitLook shipped = CockpitLook.of(area("cockpit", null));
        if (!shipped.enabled() || !shipped.fits(320, 240)) {
            throw failure(
                    helper,
                    "the mod's own theme draws the Ribbon on a 320 x 240 GUI, the least vanilla's GUI scale leaves");
        }
        if (shipped.fits(319, 240) || shipped.fits(320, 239)) {
            throw failure(
                    helper,
                    "the Ribbon needs a GUI of at least %s x %s, and falls back to the plain HUD under it",
                    shipped.minGuiWidth(),
                    shipped.minGuiHeight());
        }
        if (shipped.camera().installed()) {
            throw failure(helper, "no pod has the front camera until a build sells the part");
        }
        CockpitLook off = CockpitLook.of(area("cockpit", "{ \"enabled\": 0 }"));
        if (off.enabled() || off.fits(1920, 1080)) {
            throw failure(helper, "a pack that names enabled 0 gets the plain HUD on any GUI");
        }
        if (off.fuelColor() != shipped.fuelColor()) {
            throw failure(helper, "a pack that names only enabled keeps the mod's colours");
        }
        if (!CockpitLook.of(area("cockpit", "{ \"cameraInstalled\": 1 }"))
                .camera()
                .installed()) {
            throw failure(helper, "a pack that names cameraInstalled puts the camera on the pod");
        }
        helper.succeed();
    }

    /**
     * The altimeter's pixel digits (#1539): the shipped theme gives 3 x 5 glyphs a pixel apart, a glyph's sheet column
     * follows the wide glyphs and then the narrow ones, a space takes a narrow glyph's room and draws nothing, the
     * width has no gap after the last glyph, and a character with no glyph is refused. The gauges' values (#1625) add
     * the wide glyphs of their units after the altimeter's: a slash, L, H, P, a percent sign and s.
     */
    @GameTest
    public void theAltimetersDigitsAreLaidOutOnTheirSheet(GameTestHelper helper) {
        CockpitLook.Digits digits = CockpitLook.of(area("cockpit", null)).digits();
        if (digits.width() != 3 || digits.height() != 5 || digits.gap() != 1 || digits.narrowWidth() != 1) {
            throw failure(
                    helper, "the shipped digits are 3 x 5 with a gap of 1 and narrow glyphs of 1, got %s", digits);
        }
        if (PixelDigits.width("", digits) != 0 || PixelDigits.width("7", digits) != 3) {
            throw failure(helper, "no text is 0 wide and one digit is as wide as a digit");
        }
        // "-1,2 m": the minus, the 1, the comma, the 2, a space, the m, each a gap apart.
        List<PixelDigits.Cell> cells = PixelDigits.layout("-1,2 m", digits);
        List<PixelDigits.Cell> expected = List.of(
                new PixelDigits.Cell(0, 10 * 3, 3),
                new PixelDigits.Cell(4, 1 * 3, 3),
                new PixelDigits.Cell(8, 18 * 3, 1),
                new PixelDigits.Cell(10, 2 * 3, 3),
                new PixelDigits.Cell(16, 11 * 3, 3));
        if (!cells.equals(expected)) {
            throw failure(helper, "\"-1,2 m\" is laid out as %s, not %s", cells, expected);
        }
        if (PixelDigits.width("-1,2 m", digits) != 19) {
            throw failure(helper, "\"-1,2 m\" is 19 wide, got %s", PixelDigits.width("-1,2 m", digits));
        }
        // The longest reading is 31 wide: 7 wide glyphs, 2 narrow ones and 8 gaps (#1604: metres).
        if (!PixelDigits.LONGEST_READING.equals("-12,345 m") || PixelDigits.width("-12,345 m", digits) != 31) {
            throw failure(helper, "the longest reading is -12,345 m, 31 wide, got %s", PixelDigits.LONGEST_READING);
        }
        // "2.83/10L": the full stop after the wide glyphs, the slash and the L after the m.
        List<PixelDigits.Cell> fuel = PixelDigits.layout("2.83/10L", digits);
        if (!fuel.get(1).equals(new PixelDigits.Cell(4, 18 * 3 + 1, 1))
                || !fuel.get(4).equals(new PixelDigits.Cell(14, 12 * 3, 3))
                || !fuel.get(7).equals(new PixelDigits.Cell(26, 13 * 3, 3))
                || PixelDigits.width("100/120HP", digits) != 35
                || PixelDigits.width("12m/s", digits) != 19
                || PixelDigits.width("45%", digits) != 11) {
            throw failure(helper, "the gauges' values are laid out on the sheet's unit glyphs, got %s", fuel);
        }
        try {
            PixelDigits.layout("12 ft", digits);
            throw failure(helper, "a letter with no glyph must be refused, not drawn blank");
        } catch (IllegalArgumentException expectedRefusal) {
            // the refusal is the pass
        }
        helper.succeed();
    }

    /** The Ribbon names its five gauges, its lamps and a scanner window that holds the slices of tiers 1 to 3, and finds the sprite of a slot by name. */
    @GameTest
    public void theRibbonHasItsGaugesLampsAndAScannerWindow(GameTestHelper helper) {
        CockpitLook.Layout layout = CockpitLook.of(area("cockpit", null)).ribbon();
        for (CockpitLook.Gauge gauge :
                List.of(layout.fuel(), layout.hull(), layout.depth(), layout.heat(), layout.cargo())) {
            if (!gauge.on()) {
                throw failure(helper, "the Ribbon must have its five gauges, got %s", gauge);
            }
        }
        if (!layout.lamps().on()) {
            throw failure(helper, "the Ribbon must have its warning lamps");
        }
        if (layout.scanner().width() != 98 || layout.scanner().height() != 82) {
            throw failure(
                    helper,
                    "the scanner window holds the slices of tiers 1 to 3 whole, 98 x 82, got %s",
                    layout.scanner());
        }
        if (!layout.sprite("plate").toString().equals("deepcharter:cockpit/ribbon/plate")) {
            throw failure(
                    helper, "the plate sprite is deepcharter:cockpit/ribbon/plate, got %s", layout.sprite("plate"));
        }
        helper.succeed();
    }

    @GameTest
    public void theCockpitRejectsValuesOutOfRange(GameTestHelper helper) {
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"enabled\": 2 }")), "enabled");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"enabled\": -1 }")), "enabled");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"minGuiWidth\": 0 }")), "minGuiWidth");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"hullLowFraction\": 1.5 }")), "hullLowFraction");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"heatRisePerTick\": 0 }")), "heatRisePerTick");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"heatHotSlab\": 2 }")), "heatHotSlab");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"ribbonFuelSegments\": 0 }")), "ribbonFuelSegments");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"ribbonHullKind\": 2 }")), "ribbonHullKind");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"cameraInstalled\": 2 }")), "cameraInstalled");
        rejected(helper, () -> CockpitLook.of(area("cockpit", "{ \"cameraLensRecover\": 1 }")), "cameraLensRecover");
        rejected(
                helper,
                () -> CockpitLook.of(area("cockpit", "{ \"cameraFlickerMinTicks\": 9 }")),
                "cameraFlickerMinTicks");
        helper.succeed();
    }

    @GameTest
    public void thePanelRejectsValuesOutOfRange(GameTestHelper helper) {
        rejected(helper, () -> PanelLook.of(area("panel", "{ \"enabled\": 2 }")), "enabled");
        rejected(helper, () -> PanelLook.of(area("panel", "{ \"nameplateAnchorX\": 3 }")), "nameplateAnchorX");
        rejected(helper, () -> PanelLook.of(area("panel", "{ \"insetTop\": -1 }")), "insetTop");
        rejected(helper, () -> PanelLook.of(area("panel", "{ \"buttonAlign\": 2 }")), "buttonAlign");
        rejected(helper, () -> PanelLook.of(area("panel", "{ \"wallColor\": 5 }")), "wallColor");
        rejected(helper, () -> XrayLook.of(area("xray", "{ \"markFullPixels\": 1.0 }")), "markFullPixels");
        helper.succeed();
    }

    private static Map<String, ThemeData> defaultAreas() {
        Map<String, ThemeData> areas = new LinkedHashMap<>();
        for (String name : List.of(
                "crt",
                "handbook",
                "scanner",
                "hud",
                "transmission",
                "breach",
                "pod",
                "panel",
                "cockpit",
                "tow",
                "beam",
                "catalogue",
                "readout",
                "sonar",
                "undertow",
                "suit",
                "continuity",
                "marker",
                "wreck_marker",
                "mole_lamp",
                "waypoint",
                "plinth",
                "hush",
                "great_listener",
                "xray")) {
            areas.put(name, area(name, null));
        }
        return areas;
    }

    // Range checks: each message names the pack and the key.

    @GameTest
    public void crtTypingSpeedMustBePositive(GameTestHelper helper) {
        rejected(helper, () -> CrtTuning.of(area("crt", "{ \"lettersPerSecond\": 0 }")), "lettersPerSecond");
        rejected(helper, () -> CrtTuning.of(area("crt", "{ \"lettersPerSecond\": -5 }")), "lettersPerSecond");
        rejected(helper, () -> CrtTuning.of(area("crt", "{ \"scanlineSpacing\": 0 }")), "scanlineSpacing");
        helper.succeed();
    }

    @GameTest
    public void theContinuityEventKeepsItsBounds(GameTestHelper helper) {
        rejected(helper, () -> ContinuityLook.of(area("continuity", "{ \"rows\": 4 }")), "rows");
        rejected(helper, () -> ContinuityLook.of(area("continuity", "{ \"skipPasses\": 9 }")), "skipPasses");
        rejected(helper, () -> ContinuityLook.of(area("continuity", "{ \"boneColor\": 5 }")), "boneColor");
        rejected(helper, () -> ContinuityLook.of(area("continuity", "{ \"cellAspect\": 3 }")), "cellAspect");
        rejected(helper, () -> ContinuityLook.of(area("continuity", "{ \"jawSteps\": 0 }")), "jawSteps");
        rejected(helper, () -> ContinuityLook.of(area("continuity", "{ \"bodySolidTicks\": 21 }")), "bodySolidTicks");
        // Gson reads a bare NaN or Infinity leniently as a string, which the number check refuses: a timing that is not
        // a number would hold the button.
        rejected(helper, () -> ContinuityLook.of(area("continuity", "{ \"cutSeconds\": NaN }")), "cutSeconds");
        rejected(
                helper,
                () -> ContinuityLook.of(area("continuity", "{ \"skipPeriodSeconds\": Infinity }")),
                "skipPeriodSeconds");
        rejected(
                helper,
                () -> ContinuityLook.of(
                        area("continuity", "{ \"skipPeriodSeconds\": 0.1, \"skipOverlapSeconds\": 0.2 }")),
                "skipOverlapSeconds");
        // The last pass is the shortest: 0.3 s shrunk by half four times is under 0.02 s, shorter than the overlap.
        rejected(
                helper,
                () -> ContinuityLook.of(area(
                        "continuity",
                        "{ \"skipPeriodSeconds\": 0.3, \"skipShrink\": 0.5, \"skipPasses\": 5,"
                                + " \"skipOverlapSeconds\": 0.08 }")),
                "skipShrink");
        // With no pass to overlap, the overlap is never used.
        Object _ = ContinuityLook.of(
                area("continuity", "{ \"skipPeriodSeconds\": 0.1, \"skipPasses\": 0, \"skipOverlapSeconds\": 0.2 }"));
        helper.succeed();
    }

    @GameTest
    public void theSuitGaugeStaysWithinItsBounds(GameTestHelper helper) {
        rejected(helper, () -> SuitLook.of(area("suit", "{ \"barWidth\": 10 }")), "barWidth");
        rejected(helper, () -> SuitLook.of(area("suit", "{ \"segments\": 1 }")), "segments");
        rejected(helper, () -> SuitLook.of(area("suit", "{ \"blinkTicks\": 0 }")), "blinkTicks");
        rejected(helper, () -> SuitLook.of(area("suit", "{ \"barWidth\": 20, \"segments\": 20 }")), "segments");
        rejected(helper, () -> SuitLook.of(area("suit", "{ \"redColor\": 5 }")), "redColor");
        helper.succeed();
    }

    @GameTest
    public void theCatalogueLooksAreTheMockupsSizesAndKeepTheirBounds(GameTestHelper helper) {
        CatalogueLook look = CatalogueLook.of(area("catalogue", null));
        expect(
                helper,
                "catalogue panel widths",
                List.of(123, 122),
                List.of(look.maxPanelWidth(), look.minPanelWidth()));
        expect(helper, "catalogue console height, the inventory's", List.of(166), List.of(look.consoleHeight()));
        expect(
                helper,
                "catalogue grid",
                List.of(5, 3, 19),
                List.of(look.gridColumns(), look.gridRows(), look.gridCell()));
        rejected(helper, () -> CatalogueLook.of(area("catalogue", "{ \"minPanelWidth\": 200 }")), "minPanelWidth");
        rejected(helper, () -> CatalogueLook.of(area("catalogue", "{ \"gridColumns\": 0 }")), "gridColumns");
        rejected(helper, () -> CatalogueLook.of(area("catalogue", "{ \"cycleMillis\": 5 }")), "cycleMillis");
        helper.succeed();
    }

    @GameTest
    public void theBlockReadoutStaysWithinItsBounds(GameTestHelper helper) {
        rejected(helper, () -> ReadoutLook.of(area("readout", "{ \"scale\": 3 }")), "scale");
        rejected(
                helper,
                () -> ReadoutLook.of(
                        area("readout", "{ \"bottomOffset\": " + (ReadoutLook.CLEAR_OF_VANILLA - 1) + " }")),
                "bottomOffset");
        rejected(helper, () -> ReadoutLook.of(area("readout", "{ \"fadeInTicks\": 0 }")), "fadeInTicks");
        rejected(helper, () -> ReadoutLook.of(area("readout", "{ \"fadeOutTicks\": 41 }")), "fadeOutTicks");
        rejected(helper, () -> ReadoutLook.of(area("readout", "{ \"settleTicks\": -1 }")), "settleTicks");
        rejected(helper, () -> ReadoutLook.of(area("readout", "{ \"hintColor\": 5 }")), "hintColor");
        helper.succeed();
    }

    @GameTest
    public void theSonarScopeStaysWithinItsBounds(GameTestHelper helper) {
        rejected(helper, () -> SonarLook.of(area("sonar", "{ \"scopePixels\": 80 }")), "scopePixels");
        rejected(helper, () -> SonarLook.of(area("sonar", "{ \"scopePixels\": 9 }")), "scopePixels");
        rejected(helper, () -> SonarLook.of(area("sonar", "{ \"minAlpha\": 256 }")), "minAlpha");
        rejected(helper, () -> SonarLook.of(area("sonar", "{ \"markPixels\": 8 }")), "markPixels");
        rejected(helper, () -> SonarLook.of(area("sonar", "{ \"markMargin\": 101 }")), "markMargin");
        rejected(helper, () -> SonarLook.of(area("sonar", "{ \"oreColor\": 5 }")), "oreColor");
        helper.succeed();
    }

    @GameTest
    public void aTowChainLinkStaysWithinItsBounds(GameTestHelper helper) {
        rejected(helper, () -> TowChainLook.of(area("tow", "{ \"linkLength\": 0.01 }")), "linkLength");
        rejected(helper, () -> TowChainLook.of(area("tow", "{ \"linkWidth\": 0.6 }")), "linkWidth");
        rejected(helper, () -> TowChainLook.of(area("tow", "{ \"linkOverlap\": 0.9 }")), "linkOverlap");
        rejected(helper, () -> TowChainLook.of(area("tow", "{ \"minBlockLight\": 16 }")), "minBlockLight");
        helper.succeed();
    }

    @GameTest
    public void aBeamStaysWithinItsBounds(GameTestHelper helper) {
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"sides\": 2 }")), "sides");
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"drawDistance\": 0 }")), "drawDistance");
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"headlampLength\": 0 }")), "headlampLength");
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"floodlightLength\": 500 }")), "floodlightLength");
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"headlampAlpha\": 1.5 }")), "headlampAlpha");
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"headlampCoreScale\": 0 }")), "headlampCoreScale");
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"floodlightPitch\": 95 }")), "floodlightPitch");
        rejected(helper, () -> BeamLook.of(area("beam", "{ \"headlampColor\": 5 }")), "headlampColor");
        helper.succeed();
    }

    @GameTest
    public void aPackRestylesOneBeamKeyAndKeepsTheRest(GameTestHelper helper) {
        BeamLook look = BeamLook.of(area("beam", "{ \"floodlightColor\": \"#FFB347\", \"floodlightLength\": 12 }"));
        if (look.floodlight().color() != 0xFFFFB347 || look.floodlight().length() != 12) {
            throw failure(helper, "the pack's floodlight colour and length should apply, got %s", look.floodlight());
        }
        if (look.headlamp().color() != 0xFFFFF0D2 || look.sides() != 14) {
            throw failure(helper, "the keys the pack did not name should keep the mod's values, got %s", look);
        }
        helper.succeed();
    }

    @GameTest
    public void handbookAlphaStopsAt255(GameTestHelper helper) {
        rejected(helper, () -> HandbookScreenTuning.of(area("handbook", "{ \"ruleAlpha\": 256 }")), "ruleAlpha");
        rejected(
                helper,
                () -> HandbookScreenTuning.of(area("handbook", "{ \"marginRuleAlpha\": -1 }")),
                "marginRuleAlpha");
        rejected(helper, () -> HandbookScreenTuning.of(area("handbook", "{ \"flipTicks\": 0 }")), "flipTicks");
        helper.succeed();
    }

    @GameTest
    public void theBreachFadeMustComeBackAndMustNotStall(GameTestHelper helper) {
        String sum = rejected(
                helper, () -> BreachLook.of(area("breach", "{ \"fadeInTicks\": 12, \"blackTicks\": 8 }")), "fadeTicks");
        requireContains(helper, sum, "fadeInTicks");
        requireContains(helper, sum, "blackTicks");
        rejected(helper, () -> BreachLook.of(area("breach", "{ \"fadeTicks\": 101 }")), "fadeTicks");
        rejected(
                helper,
                () -> BreachLook.of(area("breach", "{ \"fadeTicks\": 1000, \"fadeInTicks\": 8 }")),
                "fadeTicks");
        rejected(helper, () -> BreachLook.of(area("breach", "{ \"jitterTicks\": 101 }")), "jitterTicks");
        rejected(helper, () -> BreachLook.of(area("breach", "{ \"jitterPixels\": 33 }")), "jitterPixels");
        BreachLook.of(area("breach", "{ \"fadeTicks\": 100, \"fadeInTicks\": 40, \"blackTicks\": 20 }"));
        helper.succeed();
    }

    @GameTest
    public void aTransmissionMustNotStayUpLongAndFractionsStayOnTheScreen(GameTestHelper helper) {
        rejected(helper, () -> TransmissionLook.of(area("transmission", "{ \"holdTicks\": 1201 }")), "holdTicks");
        rejected(helper, () -> TransmissionLook.of(area("transmission", "{ \"holdTicks\": 0 }")), "holdTicks");
        rejected(helper, () -> TransmissionLook.of(area("transmission", "{ \"centerY\": 1.5 }")), "centerY");
        rejected(helper, () -> TransmissionLook.of(area("transmission", "{ \"centerY\": -0.1 }")), "centerY");
        rejected(helper, () -> HudLook.of(area("hud", "{ \"accountY\": 2 }")), "accountY");
        TransmissionLook.of(area("transmission", "{ \"holdTicks\": 1200, \"centerY\": 1 }"));
        helper.succeed();
    }

    @GameTest
    public void theTransmissionPanelMustHaveRoomForText(GameTestHelper helper) {
        Map<String, ThemeData> areas = defaultAreas();
        areas.put("crt", area("crt", "{ \"padding\": 200 }"));
        rejected(helper, () -> UiTheme.of(areas), "maxWidth");
        helper.succeed();
    }

    /** Runs {@code action}, which must throw naming {@code key} and the test pack, and returns the message. */
    private static String rejected(GameTestHelper helper, Supplier<?> action, String key) {
        try {
            Object _ = action.get();
        } catch (IllegalArgumentException | IllegalStateException e) {
            String message = String.valueOf(e.getMessage());
            requireContains(helper, message, key);
            requireContains(helper, message, "test pack");
            return message;
        }
        throw failure(helper, "a bad value for '%s' was accepted", key);
    }

    private static void requireContains(GameTestHelper helper, String message, String part) {
        if (!message.contains(part)) {
            throw failure(helper, "message '%s' should name '%s'", message, part);
        }
    }

    private static void expect(GameTestHelper helper, String what, Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw failure(helper, "%s is not the pre-#226 look:%n  expected %s%n  actual   %s", what, expected, actual);
        }
    }
}
