package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.theme.BreachLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrtDemoScreen;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Client GameTest for #226: the UI theme loads with the client's resources, today's look is the default, and a resource pack that names
 * one colour changes that colour on the next reload (which is what F3+T does) and nothing else, on screen as well as in the record.
 */
public class UiThemeClientTest implements FabricClientGameTest {
    private static final int GREEN = 0x7CFC9A;
    private static final int AMBER = 0xFFB000;
    private static final int BLUE_INK = 0x1B2A4E;
    private static final int RED_INK = 0xB00020;
    /** How far inside the glass the background pixel is sampled with the panel on. */
    private static final int PANEL_GLASS_CLEAR = 30;
    /** The black CI's screenshot showed on the glass after a fixed two-tick wait (#2007); the cause is not known. */
    private static final int CLEAR = 0x000000;
    /**
     * How long a screenshot wait polls. A timeout ends the class, so at most one wait runs out, inside the class's own
     * 180 s limit ({@link io.github.pkeppeler.deepcharter.test.support.ClientTestWatchdog}).
     */
    private static final int SHOT_WAIT_SECONDS = 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);

        // The default asset is today's look. The values are written out here, not read from the asset, so a changed
        // default fails.
        CrtTuning crt = context.computeOnClient(client -> CrtTuning.current());
        expect("default phosphor", 0xFF7CFC9A, crt.phosphorColor());
        expect("default dim", 0xFF2E7A45, crt.dimColor());
        expect("default background", 0xFF050A06, crt.backgroundColor());
        expect("default scanline", 0x58000000, crt.scanlineColor());
        expect("default glow", 0x307CFC9A, crt.glowColor());
        expect("default letters per second", 40.0, crt.lettersPerSecond());
        HandbookScreenTuning handbook = context.computeOnClient(client -> HandbookScreenTuning.current());
        expect("default paper", 0xFFF1E4C3, handbook.paperColor());
        expect("default flip ticks", 6, handbook.flipTicks());
        expect(
                "default scanner gold",
                0xFFFFD21E,
                context.computeOnClient(client -> ScannerLook.current()).goldOreColor());
        expect(
                "default pod status colour",
                0xFFFFFFFF,
                context.computeOnClient(client -> HudLook.current()).podStatusColor());
        expect(
                "default relay colour",
                0xFFFFC857,
                context.computeOnClient(client -> TransmissionLook.current()).relayColor());
        expect(
                "default fade ticks",
                20,
                context.computeOnClient(client -> BreachLook.current()).fadeTicks());
        expect("default screen background pixel", 0x050A06, backgroundPixel(context, "ui-theme-default"));

        // A pack that names six keys of one area.
        ClientPacks.enable(context, TestPacks.AMBER_CRT);
        try {
            CrtTuning amber = context.computeOnClient(client -> CrtTuning.current());
            expect("pack phosphor", 0xFFFFB000, amber.phosphorColor());
            expect("pack background", 0xFF0A0600, amber.backgroundColor());
            expect("pack glow keeps its alpha", 0x30FFB000, amber.glowColor());
            expect("a key the pack leaves out keeps the mod's value", 40.0, amber.lettersPerSecond());
            expect("so does a number", 6, amber.padding());
            expect("so does a colour", 0x58000000, amber.scanlineColor());
            expect(
                    "another area is untouched",
                    0xFFF1E4C3,
                    context.computeOnClient(client -> HandbookScreenTuning.current())
                            .paperColor());
            expect(
                    "the screen is drawn with the pack's background",
                    0x0A0600,
                    backgroundPixel(context, "ui-theme-amber"));
        } finally {
            ClientPacks.disable(context, TestPacks.AMBER_CRT);
        }

        // Off again, back to the default, on screen too.
        expect(
                "phosphor after the pack is off",
                0xFF7CFC9A,
                context.computeOnClient(client -> CrtTuning.current()).phosphorColor());
        expect(
                "screen background pixel after the pack is off",
                0x050A06,
                backgroundPixel(context, "ui-theme-restored"));

        aScreenThatIsOpenFollowsAReload(context);
        theHandbookThatIsOpenFollowsAReload(context);
        aBrokenPackFailsTheReloadAndLeavesTheThemeAlone(context);
    }

    /** The body text, the field text, the header and the buttons of an open CRT screen all turn amber, none stays green. */
    private static void aScreenThatIsOpenFollowsAReload(ClientGameTestContext context) {
        context.setScreen(CrtDemoScreen::new);
        ClientWait.screen(context, CrtDemoScreen.class);
        CrtDemoScreen screen = context.computeOnClient(client -> ClientSession.screen(client, CrtDemoScreen.class));
        ClientWait.until(
                context,
                "the demo screen finished typing",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        RealInput.type(context, "RIGGS");
        inkUntil(
                context,
                "ui-theme-open-before",
                GREEN,
                AMBER,
                "the open screen drawing green text and no amber before the pack (default colour > 0, pack's == 0)",
                Ink::onlyOld);
        ClientPacks.enable(context, TestPacks.AMBER_CRT);
        try {
            inkUntil(
                    context,
                    "ui-theme-open-after",
                    GREEN,
                    AMBER,
                    "the open screen drawing amber and no green after the reload (default colour == 0, pack's > 0)",
                    Ink::onlyPack);
        } finally {
            ClientPacks.disable(context, TestPacks.AMBER_CRT);
            context.setScreen(() -> null);
        }
    }

    /** The handbook's ink turns red on an open sheet. */
    private static void theHandbookThatIsOpenFollowsAReload(ClientGameTestContext context) {
        context.setScreen(() -> new HandbookScreen(List.of(new HandbookPage.Cover()), id -> true, id -> {}, List.of()));
        ClientWait.screen(context, HandbookScreen.class);
        inkUntil(
                context,
                "ui-theme-handbook-before",
                BLUE_INK,
                RED_INK,
                "the handbook drawing blue ink and no red before the pack (default colour > 0, pack's == 0)",
                Ink::onlyOld);
        ClientPacks.enable(context, TestPacks.RED_INK);
        try {
            inkUntil(
                    context,
                    "ui-theme-handbook-after",
                    BLUE_INK,
                    RED_INK,
                    "the open handbook drawing red ink and no blue after the reload (default colour == 0, pack's > 0)",
                    Ink::onlyPack);
        } finally {
            ClientPacks.disable(context, TestPacks.RED_INK);
            context.setScreen(() -> null);
        }
    }

    /** A pack with a bad colour fails the reload, the log names the pack, and the theme in force is the one from before. */
    private static void aBrokenPackFailsTheReloadAndLeavesTheThemeAlone(ClientGameTestContext context) {
        CrtTuning before = context.computeOnClient(client -> CrtTuning.current());
        LogCapture log = LogCapture.start(TestPacks.BAD_CRT);
        ClientPacks.enableExpectingFailure(context, TestPacks.BAD_CRT);
        try {
            List<String> errors = log.errors();
            require(
                    !errors.isEmpty(),
                    "A pack with a bad colour should fail the reload with a log line that names the pack");
            require(
                    errors.getFirst().contains("phosphorColor"),
                    "The log line should name the key, was: " + errors.getFirst());
            expect("the theme after the failed reload", before, context.computeOnClient(client -> CrtTuning.current()));
        } finally {
            ClientPacks.disable(context, TestPacks.BAD_CRT);
        }
    }

    /**
     * How many pixels of one screenshot are exactly the default theme's colour and exactly the pack's: {@link #onlyOld}
     * before a pack, {@link #onlyPack} after it.
     */
    private record Ink(int old, int pack) {
        boolean onlyOld() {
            return old != 0 && pack == 0;
        }

        boolean onlyPack() {
            return old == 0 && pack != 0;
        }

        @Override
        public String toString() {
            return "a last screenshot with " + old + " pixels of the default colour and " + pack + " of the pack's";
        }
    }

    /** Takes screenshots until one shows the ink {@code ready} accepts; {@code what} names it in the failure. */
    private static void inkUntil(
            ClientGameTestContext context,
            String shotName,
            int oldRgb,
            int packRgb,
            String what,
            Predicate<Ink> ready) {
        shotUntil(context, shotName, what, image -> new Ink(pixels(image, oldRgb), pixels(image, packRgb)), ready);
    }

    /** How many pixels of a screenshot are exactly {@code rgb}. */
    private static int pixels(BufferedImage image, int rgb) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFFFFFF) == rgb) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Takes screenshots named {@code shotName} until what {@code read} finds in one satisfies {@code ready}, and
     * returns it. CI once read the wrong colour after a fixed tick wait under lag (#2007); each screenshot renders a
     * fresh frame first, so polling them waits on exactly what the check reads. The deadline's failure names what
     * it waited for and the last screenshot's reading.
     */
    private static <T> T shotUntil(
            ClientGameTestContext context,
            String shotName,
            String what,
            Function<BufferedImage, T> read,
            Predicate<T> ready) {
        AtomicReference<T> reading = new AtomicReference<>();
        ClientWait.until(
                context,
                what,
                SHOT_WAIT_SECONDS,
                () -> {
                    Path shot = context.takeScreenshot(shotName);
                    try {
                        reading.set(read.apply(ImageIO.read(shot.toFile())));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    return ready.test(reading.get());
                },
                () -> String.valueOf(reading.get()));
        return reading.get();
    }

    /**
     * The RGB of a pixel at the right edge, halfway down, on a row that is not a scanline, of the CRT demo screen: the
     * screen background, which neither the bloom (top and bottom edges) nor the text (top left) reaches. It waits until
     * the screen it opened is the one shown, then until two screenshots in a row read the same pixel and it is not the
     * black CI saw ({@link #CLEAR}), so one frame caught mid-change is not taken for the background.
     */
    private static int backgroundPixel(ClientGameTestContext context, String shotName) {
        AtomicReference<CrtDemoScreen> opened = new AtomicReference<>();
        context.setScreen(() -> {
            CrtDemoScreen screen = new CrtDemoScreen();
            opened.set(screen);
            return screen;
        });
        ClientWait.until(context, "the CRT demo screen just opened", client -> client.gui.screen() == opened.get());
        int[] gui = context.computeOnClient(client -> new int[] {
            client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()
        });
        // The pixel is on the CRT glass, clear of the machine panel's frame at the right edge and of its glass vignette
        // (which stops 10 pixels in); the demo has no widget there.
        int fromRight = context.computeOnClient(
                client -> PanelLook.drawn() ? PanelLook.current().glass().right() + PANEL_GLASS_CLEAR : 2);
        int[] previous = {CLEAR};
        try {
            return shotUntil(
                            context,
                            shotName,
                            "two screenshots in a row with the same CRT glass pixel, not 0x%06X".formatted(CLEAR),
                            image -> {
                                int scale = image.getWidth() / gui[0];
                                int guiY = (gui[1] / 2) | 1;
                                return new Pixel(
                                        image.getRGB(image.getWidth() - fromRight * scale, guiY * scale + scale / 2)
                                                & 0xFFFFFF);
                            },
                            pixel -> {
                                boolean steady = pixel.rgb() != CLEAR && pixel.rgb() == previous[0];
                                previous[0] = pixel.rgb();
                                return steady;
                            })
                    .rgb();
        } finally {
            context.setScreen(() -> null);
        }
    }

    /** A screen pixel's RGB, shown in hex in a failure. */
    private record Pixel(int rgb) {
        @Override
        public String toString() {
            return "a last screenshot with pixel 0x%06X".formatted(rgb);
        }
    }

    private static void expect(String what, Object expected, Object actual) {
        require(expected.equals(actual), "%s: expected %s, got %s".formatted(what, hex(expected), hex(actual)));
    }

    private static String hex(Object value) {
        return value instanceof Integer number ? "0x%08X".formatted(number) : String.valueOf(value);
    }
}
