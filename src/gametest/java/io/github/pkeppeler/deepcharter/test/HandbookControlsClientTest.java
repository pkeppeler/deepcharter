package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookControls;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueKeys;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for the handbook's controls (#1260, #1414), on the shipped handbook with every chapter full. The
 * controls pages follow the contents and hold what a player needs before the Mole. What the Mole brings is bound into
 * the chapter where the player meets it ({@link #CHAPTER_OF_SHEET}). Every control line of the language file is drawn
 * once in the whole book, in the section its sheet belongs to, with each {@code %s} filled by a bound key in brackets.
 * A rebind changes the key a page names. Every controls sheet fits the default window and the smallest GUI. Every key
 * of the mod, and every vanilla key the pod's input path reads, is named on a sheet, and no two of the mod's keys share
 * a default. The cockpit sheet names each gauge by its title (#1436), and the fuel tab's lists the abbreviations
 * (#1438). A world is loaded only for the synced chapter registry; the screens are built by hand and read from the
 * text they draw.
 */
public class HandbookControlsClientTest implements FabricClientGameTest {
    private static final String CONTROLS = "deepcharter.handbook.controls.";
    /** The section of the book the controls pages make; a chapter's section is its id's path. */
    private static final String FRONT = "the controls pages";

    /**
     * Where each sheet bound into a chapter belongs (#1414): the sheet's name, as its language keys name it, to the
     * chapter's id path. A sheet not listed belongs on the controls pages. This mirrors {@code
     * HandbookControls.CHAPTER_SHEETS} on purpose: the test states where each sheet should be and checks the book
     * against it, so a sheet bound into the wrong chapter, or a new one bound with no line here, fails.
     */
    private static final Map<String, String> CHAPTER_OF_SHEET = Map.of(
            "flying", "meet_the_mole",
            "pod_screen", "meet_the_mole",
            "cockpit", "meet_the_mole",
            "fuel_tab", "fuel_is_life",
            "tow", "fuel_is_life",
            "cargo", "every_sale_counts",
            "blast", "every_sale_counts",
            "loose", "every_sale_counts",
            "scanner", "seeing_below",
            "locator", "seeing_below");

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
                theControlsPagesFollowTheContents(pages);
                everyChapterWithControlsIsInTheBook(pages);
                everyControlLineIsDrawnOnceWhereItsKeySays(pages);
                aRebindChangesWhatThePageShows(pages, client.options);
                theFlyingSheetNamesTheSprintBoost(pages);
                everyControlsSheetFitsTheDefaultWindowAndTheSmallestGui(pages);
                everyModKeyAndEveryPodInputKeyIsOnASheet(client.options);
                noModKeyDefaultsToAKeyAnotherKeyHas(client.options);
                theCockpitSheetNamesEveryCockpitTitle(pages);
                theFuelTabSheetListsTheAbbreviations(pages);
            });
        }
    }

    private static void theControlsPagesFollowTheContents(List<HandbookPage> pages) {
        int contents = -1;
        for (int index = 0; index < pages.size(); index++) {
            if (pages.get(index) instanceof HandbookPage.Contents) {
                contents = index;
            }
        }
        for (int part = 1; part <= HandbookControls.sheets(); part++) {
            require(
                    pages.get(contents + part) instanceof HandbookPage.Controls controls
                            && controls.part() == part
                            && controls.parts() == HandbookControls.sheets(),
                    "controls page " + part + " follows the contents, got " + pages.get(contents + part));
        }
        require(
                HandbookPage.chapterNumber(pages.get(contents + HandbookControls.sheets() + 1)) == 1,
                "chapter 1 follows the controls pages");
    }

    /**
     * Each control line of the language file (a key under {@code deepcharter.handbook.controls.} that is not a title or
     * the page label) is drawn exactly once in the book, with every {@code %s} filled by a key in brackets, and in the
     * section {@link #CHAPTER_OF_SHEET} puts it. So a line dropped from the sheets, or left on the controls pages after
     * it moved, fails.
     */
    private static void everyControlLineIsDrawnOnceWhereItsKeySays(List<HandbookPage> pages) {
        Map<String, String> sections = sectionTexts(pages, walk(pages, WIDTH, HEIGHT));
        Map<String, String> lines = controlLines();
        require(!lines.isEmpty(), "the language file has control lines");
        for (Map.Entry<String, String> line : lines.entrySet()) {
            String section = sectionOf(line.getKey());
            Pattern drawn = filled(line.getValue());
            int count = 0;
            for (String text : sections.values()) {
                Matcher matcher = drawn.matcher(text);
                while (matcher.find()) {
                    count++;
                }
            }
            require(
                    count == 1,
                    line.getKey() + " ('" + line.getValue() + "') should be drawn once in the book, was " + count);
            require(
                    drawn.matcher(sections.getOrDefault(section, "")).find(),
                    line.getKey() + " should be drawn in " + section + ": " + sections.get(section));
        }
    }

    /** Every chapter {@link #CHAPTER_OF_SHEET} binds a sheet into is in the shipped handbook. */
    private static void everyChapterWithControlsIsInTheBook(List<HandbookPage> pages) {
        Set<String> chapters = sectionTexts(pages, List.of()).keySet();
        for (String chapter : Set.copyOf(CHAPTER_OF_SHEET.values())) {
            require(chapters.contains(chapter), "setup: the shipped handbook has the chapter " + chapter);
        }
    }

    /**
     * The handbook's own key, the catalogue's spec sheet and materials keys and two vanilla keys of the Mole are each
     * rebound: the section that names them shows the new key, not the old.
     */
    private static void aRebindChangesWhatThePageShows(List<HandbookPage> pages, Options options) {
        rebind(pages, HandbookKeys.OPEN, InputConstants.KEY_J, FRONT, "[H]", "[J]");
        rebind(pages, CatalogueKeys.SPEC_SHEET, InputConstants.KEY_K, FRONT, "[J]", "[K]");
        rebind(pages, CatalogueKeys.MATERIALS, InputConstants.KEY_N, FRONT, "[M]", "[N]");
        rebind(pages, options.keyUp, InputConstants.KEY_I, "meet_the_mole", "[W]", "[I]");
        rebind(pages, options.keySprint, InputConstants.KEY_O, "meet_the_mole", "[Left Control]", "[O]");
    }

    private static void rebind(
            List<HandbookPage> pages, KeyMapping mapping, int newKey, String section, String before, String after) {
        try {
            String shown = sectionTexts(pages, walk(pages, WIDTH, HEIGHT)).getOrDefault(section, "");
            require(
                    shown.contains(before),
                    mapping.getName() + " shows as " + before + " in " + section + ": " + shown);
            mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(newKey));
            KeyMapping.resetMapping();
            String rebound = sectionTexts(pages, walk(pages, WIDTH, HEIGHT)).getOrDefault(section, "");
            require(
                    rebound.contains(after),
                    mapping.getName() + " shows as " + after + " in " + section + " once rebound: " + rebound);
            require(
                    !rebound.contains(before),
                    mapping.getName() + " no longer shows as " + before + " in " + section + " once rebound: "
                            + rebound);
        } finally {
            mapping.setKey(mapping.getDefaultKey());
            KeyMapping.resetMapping();
        }
    }

    /**
     * At the default window and at the smallest real GUI, 213 x 120 (854 x 480 at scale 4), every line of every sheet
     * of controls, on the controls pages or in a chapter, is on the screen.
     */
    private static void everyControlsSheetFitsTheDefaultWindowAndTheSmallestGui(List<HandbookPage> pages) {
        int[][] windows = {{WIDTH, HEIGHT}, {SMALL_WIDTH, SMALL_HEIGHT}};
        for (int[] window : windows) {
            for (Stop stop : walk(pages, window[0], window[1])) {
                if (!isControls(stop.page())) {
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

    /** A page of controls: one of the controls pages, or a chapter's page that is neither its text nor its map. */
    private static boolean isControls(HandbookPage page) {
        return page instanceof HandbookPage.Controls
                || (HandbookPage.chapterNumber(page) > 0
                        && !(page instanceof HandbookPage.ChapterText)
                        && !(page instanceof HandbookPage.Chapter));
    }

    /** Pod sprint (#1276) is on the flying sheet: it names sprint held with W, the keys that boost the pod. */
    private static void theFlyingSheetNamesTheSprintBoost(List<HandbookPage> pages) {
        String sheet = sheetText(pages, "flying");
        require(
                sheet.contains("[Left Control]") && sheet.contains("with [W] to sprint"),
                "the flying sheet should name sprint with W: " + sheet);
    }

    /**
     * The legend of the cockpit's readouts on the Mole's cockpit sheet names every gauge by the title its tab shows, and
     * names the plate's cart as the ore in the bay: that number carries no gauge's icon, since it is not the LOAD
     * gauge's weight. It also says which values turn red, and why (#1794).
     */
    private static void theCockpitSheetNamesEveryCockpitTitle(List<HandbookPage> pages) {
        String sheet = sheetText(pages, "cockpit");
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            require(
                    sheet.contains(gauge.title().getString()),
                    "the Mole's cockpit sheet names the " + gauge.title().getString() + " gauge: " + sheet);
        }
        require(
                sheet.contains("cart is the ore in the bay"),
                "the Mole's cockpit sheet says the plate's cart is the ore in the bay: " + sheet);
        require(
                sheet.contains("turns red when FUEL or HULL runs low, or when LOAD reaches lift"),
                "the Mole's cockpit sheet says which values turn red and why: " + sheet);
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

    /** The fuel tab's sheet says the FUEL tab names the burning fuel and lists the abbreviations (#1438). */
    private static void theFuelTabSheetListsTheAbbreviations(List<HandbookPage> pages) {
        String sheet = sheetText(pages, "fuel_tab");
        require(
                sheet.contains("FUEL tab names the burning fuel"),
                "the fuel tab's sheet says the FUEL tab names the burning fuel: " + sheet);
        for (String key : CockpitHud.SHORT_KEYS) {
            String name = Component.translatable(key).getString();
            require(sheet.contains(name + ":"), "the fuel tab's sheet lists '" + name + ":' (" + key + "): " + sheet);
        }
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

    /** Where a control line belongs: the chapter its key's sheet is bound into, or else the controls pages. */
    private static String sectionOf(String key) {
        return CHAPTER_OF_SHEET.getOrDefault(sheetOf(key), FRONT);
    }

    /** The sheet a language key under {@link #CONTROLS} belongs to. */
    private static String sheetOf(String key) {
        return key.substring(CONTROLS.length(), key.indexOf('.', CONTROLS.length()));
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
            if (isControls(stop.page()) && drawn.contains(title)) {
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

    /**
     * The text drawn in each section, sheets joined in order: {@link #FRONT} for the controls pages, a chapter's id
     * path for its pages. Every chapter of {@code pages} has an entry, empty if {@code stops} drew nothing of it.
     */
    private static Map<String, String> sectionTexts(List<HandbookPage> pages, List<Stop> stops) {
        Map<Integer, String> chapters = new HashMap<>();
        for (HandbookPage page : pages) {
            if (page instanceof HandbookPage.Chapter chapter) {
                chapters.put(chapter.number(), chapter.id().getPath());
            }
        }
        Map<String, List<String>> drawnIn = new HashMap<>();
        chapters.values().forEach(path -> drawnIn.put(path, new ArrayList<>()));
        // A page that runs on draws its heading again on each sheet of paper; only its first sheet's copy counts, so a
        // line split across two sheets reads whole.
        Map<HandbookPage, Set<String>> seenOnPage = new HashMap<>();
        for (Stop stop : stops) {
            String section = stop.page() instanceof HandbookPage.Controls
                    ? FRONT
                    : chapters.get(HandbookPage.chapterNumber(stop.page()));
            if (section == null) {
                continue;
            }
            Set<String> seen = seenOnPage.computeIfAbsent(stop.page(), _ -> new HashSet<>());
            List<String> drawn = stop.drawn().stream()
                    .map(Drawn::text)
                    .filter(text -> !COUNTER.matcher(text).matches())
                    .toList();
            drawn.stream()
                    .filter(text -> !seen.contains(text))
                    .forEach(drawnIn.computeIfAbsent(section, _ -> new ArrayList<>())::add);
            seen.addAll(drawn);
        }
        Map<String, String> texts = new HashMap<>();
        drawnIn.forEach((section, drawn) -> texts.put(section, normal(String.join(" ", drawn))));
        return texts;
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
