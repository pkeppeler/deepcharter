package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookControls;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueKeys;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Client GameTest for the handbook's controls (#1260, #2202), on the shipped handbook with everything done and met. The
 * controls pages come behind the chapters. Every control line of the language file is drawn once in them, with each
 * {@code %s} filled by a bound key in brackets or a tuned value. A rebind changes the key a page names. Every controls
 * sheet fits the default window and the smallest GUI. Every key of the mod, and every vanilla key the pod's input path
 * reads, is named on a sheet, and no two of the mod's keys share a default. The cockpit sheet names each gauge by its
 * title (#1436). A world is loaded only for the synced chapter registry; the screens are built by hand and read from
 * the text they draw.
 */
public class HandbookControlsClientTest implements FabricClientGameTest {
    private static final String CONTROLS = "deepcharter.handbook.controls.";
    private static final int WIDTH = 427;
    private static final int HEIGHT = 240;
    private static final int SMALL_WIDTH = 213;
    private static final int SMALL_HEIGHT = 120;
    private static final Pattern COUNTER = Pattern.compile("(\\d+) / (\\d+)");

    /** A sheet the walk stopped on: the screen, the page the sheet is part of, and the text drawn. */
    private record Stop(HandbookScreen screen, HandbookPage page, List<Drawn> drawn) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        // The world is only here for the chapter registry it syncs; the screens do not touch it.
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context,
                    "the player and the synced chapters",
                    client -> client.player != null && client.getConnection() != null);
            context.runOnClient(client -> {
                List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
                theControlsPagesFollowTheChapters(pages);
                eachStepBindsItsOwnPagesAndNoMoreThanTwo(client);
                everyControlLineIsDrawnOnce(pages);
                aRebindChangesWhatThePageShows(pages, client.options);
                theFlyingSheetNamesTheSprintBoost(pages);
                everyControlsSheetFitsTheDefaultWindowAndTheSmallestGui(pages);
                everyModKeyAndEveryPodInputKeyIsOnASheet(client.options);
                noModKeyDefaultsToAKeyAnotherKeyHas(client.options);
                theCockpitSheetNamesEveryCockpitTitle(pages);
            });
        }
    }

    private static void theControlsPagesFollowTheChapters(List<HandbookPage> pages) {
        int lastMap = -1;
        for (int index = 0; index < pages.size(); index++) {
            if (pages.get(index) instanceof HandbookPage.Chapter) {
                lastMap = index;
            }
        }
        for (int part = 1; part <= HandbookControls.sheets(); part++) {
            require(
                    pages.get(lastMap + part) instanceof HandbookPage.Controls controls
                            && controls.part() == part
                            && controls.parts() == HandbookControls.sheets(),
                    "controls page " + part + " follows the chapters, got " + pages.get(lastMap + part));
        }
    }

    /**
     * The book gains pages a little at a time: doing each step, or meeting each thing, adds exactly the chapter pages
     * its chapter files bind to it, at most two, and a controls page only with the step it covers.
     */
    private static void eachStepBindsItsOwnPagesAndNoMoreThanTwo(Minecraft client) {
        Map<Identifier, HandbookChapter> chapters = new LinkedHashMap<>();
        HandbookChapters.all(ClientSession.connection(client).registryAccess()).stream()
                .filter(entry -> !entry.key().identifier().getPath().equals("sample"))
                .forEach(entry -> chapters.put(entry.key().identifier(), entry.value()));
        Set<Identifier> events = new LinkedHashSet<>();
        chapters.values().forEach(chapter -> {
            chapter.directives().forEach(entry -> events.add(entry.id()));
            events.addAll(chapter.pages());
        });
        Set<Identifier> done = new HashSet<>();
        long before = chapterPages(HandbookPages.of(chapters, done));
        require(before == 0, "a new book holds no chapter page, got " + before);
        for (Identifier event : events) {
            long bound = chapters.values().stream()
                    .flatMap(chapter -> chapter.pages().stream())
                    .filter(event::equals)
                    .count();
            done.add(event);
            long after = chapterPages(HandbookPages.of(chapters, done));
            require(
                    after - before == bound && bound <= 2,
                    event + " should add its " + bound + " pages, at most two, added " + (after - before));
            before = after;
        }
    }

    private static long chapterPages(List<HandbookPage> pages) {
        return pages.stream().filter(HandbookPage.ChapterText.class::isInstance).count();
    }

    /**
     * Each control line of the language file (a key under {@code deepcharter.handbook.controls.} that is not a title or
     * the page label) is drawn exactly once on the controls pages, with every {@code %s} filled.
     */
    private static void everyControlLineIsDrawnOnce(List<HandbookPage> pages) {
        String drawnText = controlsText(pages);
        Map<String, String> lines = controlLines();
        require(!lines.isEmpty(), "the language file has control lines");
        for (Map.Entry<String, String> line : lines.entrySet()) {
            Matcher matcher = filled(line.getValue()).matcher(drawnText);
            int count = 0;
            while (matcher.find()) {
                count++;
            }
            require(
                    count == 1,
                    line.getKey() + " ('" + line.getValue() + "') should be drawn once, was " + count + ": "
                            + drawnText);
        }
    }

    /**
     * The handbook's own key, the catalogue's spec sheet and materials keys and two vanilla keys of the Mole are each
     * rebound: the section that names them shows the new key, not the old.
     */
    private static void aRebindChangesWhatThePageShows(List<HandbookPage> pages, Options options) {
        rebind(pages, HandbookKeys.OPEN, InputConstants.KEY_J, "[H]", "[J]");
        rebind(pages, CatalogueKeys.SPEC_SHEET, InputConstants.KEY_K, "[J]", "[K]");
        rebind(pages, CatalogueKeys.MATERIALS, InputConstants.KEY_N, "[M]", "[N]");
        rebind(pages, options.keyUp, InputConstants.KEY_I, "[W]", "[I]");
        rebind(pages, options.keySprint, InputConstants.KEY_O, "[Left Control]", "[O]");
    }

    private static void rebind(List<HandbookPage> pages, KeyMapping mapping, int newKey, String before, String after) {
        try {
            String shown = controlsText(pages);
            require(shown.contains(before), mapping.getName() + " shows as " + before + ": " + shown);
            mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(newKey));
            KeyMapping.resetMapping();
            String rebound = controlsText(pages);
            require(rebound.contains(after), mapping.getName() + " shows as " + after + " once rebound: " + rebound);
        } finally {
            mapping.setKey(mapping.getDefaultKey());
            KeyMapping.resetMapping();
        }
    }

    /**
     * At the default window and at the smallest real GUI, 213 x 120 (854 x 480 at scale 4), every line of every sheet
     * of controls is on the screen.
     */
    private static void everyControlsSheetFitsTheDefaultWindowAndTheSmallestGui(List<HandbookPage> pages) {
        int[][] windows = {{WIDTH, HEIGHT}, {SMALL_WIDTH, SMALL_HEIGHT}};
        for (int[] window : windows) {
            for (Stop stop : walk(pages, window[0], window[1])) {
                if (!(stop.page() instanceof HandbookPage.Controls)) {
                    continue;
                }
                for (Drawn drawn : stop.drawn()) {
                    require(
                            DrawnText.leavesScreen(stop.screen(), drawn).isEmpty(),
                            stop.page() + " at " + window[0] + " x " + window[1] + ": "
                                    + DrawnText.leavesScreen(stop.screen(), drawn)
                                            .orElse(""));
                }
            }
        }
    }

    /** Pod sprint (#1276) is on the flying sheet: it names sprint held with W, the keys that boost the pod. */
    private static void theFlyingSheetNamesTheSprintBoost(List<HandbookPage> pages) {
        String sheet = sheetText(pages, "flying");
        require(
                sheet.contains("[Left Control] drills down; with [W] it sprints"),
                "the flying sheet should name sprint with W: " + sheet);
    }

    /** The legend of the cockpit names every gauge by the title its tab shows, and says what red means (#1794). */
    private static void theCockpitSheetNamesEveryCockpitTitle(List<HandbookPage> pages) {
        String sheet = sheetText(pages, "cockpit");
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            require(
                    sheet.contains(gauge.title().getString()),
                    "the Mole's cockpit sheet names the " + gauge.title().getString() + " gauge: " + sheet);
        }
        require(sheet.contains("Red means act"), "the cockpit sheet says what red means: " + sheet);
    }

    /**
     * Pairs of the mod's keys that share a default on purpose: the catalogue's R acts on a hovered item in a screen,
     * where the lining key does nothing; its M acts on the recipe console, a screen, and the scanner's full view opens
     * only with no screen open (#1507).
     */
    private static final Set<Set<String>> SHARED_DEFAULTS = Set.of(
            Set.of("key.deepcharter.catalogue.recipes", "key.deepcharter.line_slab"),
            Set.of("key.deepcharter.catalogue.materials", "key.deepcharter.scanner_view"));

    /**
     * #1712: no two keys of the mod default to the same key, unless the pair is in {@link #SHARED_DEFAULTS}: a clash
     * makes one press do two things (the comms log on J opened over the spec sheet's J). The comms log, which works
     * anywhere in the world, also shares its default with no vanilla key. Vanilla's own overlaps with the mod's keys
     * (its F3 combinations, O and G) are not checked here.
     */
    private static void noModKeyDefaultsToAKeyAnotherKeyHas(Options options) {
        List<String> clashes = new ArrayList<>();
        KeyMapping[] all = options.keyMappings;
        for (int i = 0; i < all.length; i++) {
            for (int j = i + 1; j < all.length; j++) {
                KeyMapping a = all[i];
                KeyMapping b = all[j];
                boolean bothMod = a.getName().startsWith("key.deepcharter.")
                        && b.getName().startsWith("key.deepcharter.");
                boolean log = a == TransmissionLogKeys.OPEN || b == TransmissionLogKeys.OPEN;
                if ((bothMod || log)
                        && !a.getDefaultKey().equals(InputConstants.UNKNOWN)
                        && a.getDefaultKey().equals(b.getDefaultKey())
                        && !SHARED_DEFAULTS.contains(Set.of(a.getName(), b.getName()))) {
                    clashes.add(a.getName() + " and " + b.getName() + " both default to "
                            + a.getDefaultKey().getName());
                }
            }
        }
        require(clashes.isEmpty(), "keys share a default: " + clashes);
    }

    /**
     * Every key of the mod, and every vanilla key the pod's input path reads (driving, climbing and drilling down), is
     * named on some sheet, so a new key cannot go unlisted.
     */
    private static void everyModKeyAndEveryPodInputKeyIsOnASheet(Options options) {
        Set<KeyMapping> named = HandbookControls.mappings(options);
        for (KeyMapping mapping : options.keyMappings) {
            if (mapping.getCategory().equals(HandbookKeys.OPEN.getCategory())) {
                require(
                        named.contains(mapping),
                        mapping.getName() + " is a key of the mod but is on no controls sheet");
            }
        }
        for (KeyMapping mapping : List.of(
                options.keyUp,
                options.keyDown,
                options.keyLeft,
                options.keyRight,
                options.keyJump,
                options.keySprint)) {
            require(named.contains(mapping), mapping.getName() + " drives the pod but is on no controls sheet");
        }
    }

    /** The language file's control lines, key to text: each key under {@link #CONTROLS} but titles and the label. */
    private static Map<String, String> controlLines() {
        Map<String, String> lines = new HashMap<>();
        HandbookChaptersOneToFiveTest.lang().entrySet().stream()
                .filter(entry -> entry.getKey().startsWith(CONTROLS)
                        && !entry.getKey().endsWith(".title")
                        && !entry.getKey().equals(CONTROLS + "label"))
                .forEach(entry -> lines.put(entry.getKey(), entry.getValue().getAsString()));
        return lines;
    }

    /**
     * The text drawn on the sheets of controls named {@code sheet}, joined in order: each sheet of paper of it draws
     * its title.
     */
    private static String sheetText(List<HandbookPage> pages, String sheet) {
        String title = Component.translatable(CONTROLS + sheet + ".title").getString();
        List<String> texts = new ArrayList<>();
        for (Stop stop : walk(pages, WIDTH, HEIGHT)) {
            List<String> drawn = stop.drawn().stream().map(Drawn::text).toList();
            if (stop.page() instanceof HandbookPage.Controls && drawn.contains(title)) {
                texts.addAll(drawn);
            }
        }
        require(!texts.isEmpty(), "the book draws the " + sheet + " sheet, titled '" + title + "'");
        return normal(String.join(" ", texts));
    }

    /**
     * {@code template} as drawn: each slot ({@code %s} or {@code %1$s}) a bound key's name in brackets or a tuned value
     * with no space in it, any run of spaces one space.
     */
    private static Pattern filled(String template) {
        List<String> parts = new ArrayList<>();
        for (String part : normal(template).split("%(\\d+\\$)?s", -1)) {
            parts.add(Pattern.quote(part));
        }
        return Pattern.compile(String.join("(?:\\[[^\\]]+\\]|[^\\s\\[]+)", parts));
    }

    /** The text of every controls page, joined in order, less each sheet's page counter. */
    private static String controlsText(List<HandbookPage> pages) {
        List<String> texts = new ArrayList<>();
        for (Stop stop : walk(pages, WIDTH, HEIGHT)) {
            if (stop.page() instanceof HandbookPage.Controls) {
                stop.drawn().stream()
                        .map(Drawn::text)
                        .filter(text -> !COUNTER.matcher(text).matches())
                        .forEach(texts::add);
            }
        }
        return normal(String.join(" ", texts));
    }

    /** From the cover, turns every sheet with the right arrow to the last, stopping on each. */
    private static List<Stop> walk(List<HandbookPage> pages, int width, int height) {
        HandbookScreen screen = new HandbookScreen(pages, id -> true, id -> {}, List.of(), new HandbookMemory());
        screen.init(width, height);
        List<Stop> stops = new ArrayList<>();
        while (true) {
            settle(screen);
            List<Drawn> drawn = DrawnText.of(screen);
            stops.add(new Stop(screen, pages.get(screen.page()), drawn));
            int[] counter = counter(drawn);
            require(stops.size() == counter[0], "the walk stops on every sheet once, at sheet " + counter[0]);
            if (counter[0] == counter[1]) {
                return stops;
            }
            require(screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)), "the right arrow is taken");
        }
    }

    /** The page counter's number and total. */
    private static int[] counter(List<Drawn> drawn) {
        for (Drawn text : drawn) {
            Matcher matcher = COUNTER.matcher(text.text());
            if (matcher.matches()) {
                return new int[] {Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))};
            }
        }
        throw new AssertionError("the screen draws no page counter: "
                + drawn.stream().map(Drawn::text).toList());
    }

    private static String normal(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    private static void settle(HandbookScreen screen) {
        for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
            screen.tick();
        }
    }
}
