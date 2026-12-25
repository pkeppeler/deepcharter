package io.github.pkeppeler.deepcharter.test;

import com.google.common.base.Splitter;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterTuning;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.outpost.IncidentReportScreen;
import io.github.pkeppeler.deepcharter.client.theme.CatalogueLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.outpost.IncidentReportPayload;
import io.github.pkeppeler.deepcharter.outpost.VisitCause;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;

/** #1559: every lang key of a family in {@code lang-fit.txt} fits the panel that draws it; the list says how. */
public class LangFitClientTest implements FabricClientGameTest {
    private static final String LIST = "/lang-fit.txt";
    private static final String TRUNCATE_OK = "truncate-ok";
    private static final Splitter FIELDS = Splitter.on(Pattern.compile("\\s+")).omitEmptyStrings();

    /** A GUI size, named by the window and GUI scale it comes from. */
    private record Size(String name, int width, int height) {
        static Size of(int windowWidth, int windowHeight, int scale) {
            return new Size(
                    windowWidth + " x " + windowHeight + " at GUI scale " + scale,
                    Math.ceilDiv(windowWidth, scale),
                    Math.ceilDiv(windowHeight, scale));
        }
    }

    /**
     * The smallest GUI scale of the default window (the widest GUI a player of it sees), the default window, and the
     * largest GUI scale, whose 320 x 240 GUI is the narrowest any scale reaches: the automatic scale is the largest
     * that leaves the GUI at least that big.
     */
    private static final List<Size> SIZES = List.of(Size.of(854, 480, 1), Size.of(854, 480, 2), Size.of(1280, 960, 4));

    /** A step of a shipped chapter: the chapter's number and the step's id. */
    private record Step(int chapter, Identifier id) {}

    /**
     * What a panel needs to measure a line: the font, the size, the handbook laid out at it, the shipped steps, and the
     * number of the chapter each title and map note is of.
     */
    private record Room(
            Font font,
            Size size,
            HandbookScreen handbook,
            Map<String, Step> steps,
            Map<String, Integer> chapterKeys,
            int lastChapter) {}

    /** A key a panel cannot measure: the data its screen reads has nothing it draws the key for. */
    private static final class Unmeasurable extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Unmeasurable(String message) {
            super(message);
        }
    }

    @FunctionalInterface
    private interface Measure {
        TextFit of(Room room, String key);
    }

    /** A panel: how a line is measured in it, and what to do when one does not fit. */
    private record Panel(Measure measure, String fix) {}

    /** How much of a line a failure quotes. */
    private static final int QUOTED = 100;

    private static final String SHORTEN =
            "shorten the line in its fragment under src/lang/en_us/, keeping what it says";

    /** The longest player name Mojang gives, in the widest letter a name can have. */
    private static final String WIDEST_PLAYER = "W".repeat(16);

    /** The longest charter name, in a wide letter. */
    private static final String WIDEST_CHARTER = "W".repeat(CharterTuning.DEFAULT.maxNameLength());

    /** The panels, by the name {@code lang-fit.txt} and the {@code // lang-fit:} marker at each draw site use. */
    private static final Map<String, Panel> PANELS = panels();

    private static Map<String, Panel> panels() {
        Map<String, Panel> panels = new LinkedHashMap<>();
        panels.put(
                "contents_row",
                new Panel(
                        (room, key) -> room.handbook().contentsRowFit(room.lastChapter(), Component.translatable(key)),
                        SHORTEN));
        panels.put(
                "front_matter",
                new Panel(
                        (room, key) -> room.handbook().pageFit(key, WIDEST_PLAYER, Component.literal(WIDEST_CHARTER)),
                        SHORTEN));
        panels.put("book_button", new Panel((room, key) -> room.handbook().buttonFit(key), SHORTEN));
        panels.put("chapter_map", new Panel(LangFitClientTest::chapterMap, SHORTEN));
        panels.put("pencil_box", new Panel((room, key) -> room.handbook().pencilFit(key), SHORTEN));
        panels.put("contract_screen", new Panel(LangFitClientTest::contractLine, SHORTEN));
        panels.put("incident_report", new Panel(LangFitClientTest::incidentReport, SHORTEN));
        panels.put("tooltip", new Panel(LangFitClientTest::tooltip, SHORTEN));
        panels.put("note_row", new Panel(LangFitClientTest::noteRow, SHORTEN));
        panels.put(
                "margin_note",
                new Panel((room, key) -> room.handbook().marginFit(Component.translatable(key)), SHORTEN));
        panels.put(
                "quest_step",
                new Panel(
                        (room, key) -> room.handbook().stepFit(Component.translatable(key)),
                        "a step box cuts on purpose: name where the player reads the step whole in a " + TRUNCATE_OK
                                + " line"));
        panels.put("index_card", new Panel(LangFitClientTest::indexCard, SHORTEN));
        panels.put(
                "step_popup",
                new Panel(
                        (room, key) -> StepToast.fit(
                                Component.translatable(key),
                                room.size().width(),
                                room.size().height()),
                        SHORTEN));
        panels.put(
                "objective_line",
                new Panel(
                        (room, key) -> ObjectiveHud.fit(
                                // The widest thing a %s takes: a bound key's name in brackets.
                                Component.translatable(
                                        key, "[Left Control]", "[Left Control]", "[Left Control]", "[Left Control]"),
                                room.size().width()),
                        SHORTEN));
        panels.put("catalogue_name", new Panel(LangFitClientTest::catalogueName, SHORTEN));
        panels.put("upgrade_track", new Panel(LangFitClientTest::upgradeTrack, SHORTEN));
        return panels;
    }

    /** One line of the list: a panel and its key globs. */
    private record Family(String panel, List<String> globs) {}

    /** A {@code truncate-ok} line: the keys of a panel it cuts on purpose, a key or a glob. */
    private record Truncates(String panel, String keys, Pattern pattern) {
        boolean covers(String panel, String key) {
            return this.panel.equals(panel) && pattern.matcher(key).matches();
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        // The world is only here for the chapter registry it syncs: the steps' cards come from it.
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context,
                    "the player and the synced chapters",
                    client -> client.player != null && client.getConnection() != null);
            List<String> problems = context.computeOnClient(LangFitClientTest::problems);
            if (!problems.isEmpty()) {
                throw new AssertionError(problems.size() + " lang-fit problems (#1559):\n  "
                        + String.join("\n  ", problems)
                        + "\nA line the screen cuts on purpose takes `" + TRUNCATE_OK
                        + " <panel> <key or glob>  <where the player reads it whole>` in src/gametest/resources" + LIST
                        + ".");
            }
        }
    }

    private static List<String> problems(Minecraft client) {
        JsonObject lang = lang(client);
        List<String> problems = new ArrayList<>();
        List<Family> families = new ArrayList<>();
        List<Truncates> truncates = new ArrayList<>();
        for (String line : listLines()) {
            List<String> fields = FIELDS.splitToList(line);
            // tools/tests/test_lang_fit.py holds the screens with no panel.
            if (fields.getFirst().equals("no-panel")) {
                continue;
            }
            if (fields.getFirst().equals(TRUNCATE_OK)) {
                if (fields.size() < 4) {
                    problems.add(LIST + ": `" + line + "` needs a panel, a key or glob and a reason");
                    continue;
                }
                truncates.add(new Truncates(fields.get(1), fields.get(2), globPattern(fields.get(2))));
            } else {
                families.add(new Family(fields.getFirst(), fields.subList(1, fields.size())));
            }
        }
        for (Family family : families) {
            if (!PANELS.containsKey(family.panel())) {
                problems.add(
                        LIST + ": " + family.panel() + " is no panel this test measures; it knows " + PANELS.keySet());
            }
        }
        for (String panel : PANELS.keySet()) {
            if (families.stream().noneMatch(family -> family.panel().equals(panel))) {
                problems.add(LIST + ": the " + panel + " panel has no line of key families");
            }
        }
        List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
        Map<String, Step> steps = new HashMap<>();
        Map<String, Integer> chapterKeys = new HashMap<>();
        int lastChapter = 0;
        for (HandbookPage page : pages) {
            if (page instanceof HandbookPage.Chapter chapter) {
                lastChapter = Math.max(lastChapter, chapter.number());
                chapterKeys.put(HandbookScreen.marginKey(chapter.id()), chapter.number());
                if (chapter.chapter().title().getContents() instanceof TranslatableContents title) {
                    chapterKeys.put(title.getKey(), chapter.number());
                }
                for (HandbookChapter.Entry entry : chapter.chapter().directives()) {
                    if (entry.text().getContents() instanceof TranslatableContents text) {
                        steps.put(text.getKey(), new Step(chapter.number(), entry.id()));
                    }
                }
            }
        }
        List<Room> rooms = new ArrayList<>();
        for (Size size : SIZES) {
            HandbookScreen screen = new HandbookScreen(pages, id -> true, id -> {}, List.of(), new HandbookMemory());
            screen.init(size.width(), size.height());
            rooms.add(new Room(client.font, size, screen, steps, chapterKeys, lastChapter));
        }
        Set<Truncates> marking = new HashSet<>();
        Set<Truncates> cutting = new HashSet<>();
        Map<String, Set<String>> fixes = new LinkedHashMap<>();
        for (Family family : families) {
            Panel panel = PANELS.get(family.panel());
            if (panel == null) {
                continue;
            }
            for (String key : keys(lang, family, problems)) {
                Optional<Truncates> marker = truncates.stream()
                        .filter(truncate -> truncate.covers(family.panel(), key))
                        .findFirst();
                marker.ifPresent(marking::add);
                List<String> over = new ArrayList<>();
                String worst = "";
                int most = 0;
                try {
                    for (Room room : rooms) {
                        TextFit fit = panel.measure().of(room, key);
                        if (fit.over() > 0) {
                            over.add(fit.over() + " px at " + room.size().name());
                            if (fit.over() > most) {
                                most = fit.over();
                                worst = fit.room();
                            }
                        }
                    }
                } catch (Unmeasurable e) {
                    problems.add(key + " in " + family.panel() + ": " + e.getMessage());
                    continue;
                }
                if (over.isEmpty()) {
                    continue;
                }
                marker.ifPresent(cutting::add);
                if (marker.isEmpty()) {
                    problems.add(key + " overflows " + family.panel() + " by " + String.join(", ", over) + " (" + worst
                            + "): \"" + quoted(Component.translatable(key).getString()) + "\"");
                    fixes.computeIfAbsent(panel.fix(), fix -> new LinkedHashSet<>())
                            .add(family.panel());
                }
            }
        }
        // The frame's font (#2167): the default window draws the machine panel and the narrowest GUI does not, so a
        // track name measured the same at both was measured in the default font.
        String track = "deepcharter.upgrade.track." + ComponentTrack.values()[0].id();
        if (upgradeTrack(rooms.get(1), track).over()
                == upgradeTrack(rooms.getLast(), track).over()) {
            problems.add(track + " measures the same in the machine panel's font and without it: the screen under"
                    + " test was not the open one");
        }
        for (Room room : rooms) {
            depths(room).forEach((what, fit) -> {
                if (fit.over() > 0) {
                    problems.add(what + " is " + fit.over() + " px too tall at "
                            + room.size().name() + " (" + fit.room() + "): shorten one of its lines");
                }
            });
        }
        client.gui.setScreen(null);
        for (Truncates truncate : truncates) {
            String line = TRUNCATE_OK + " " + truncate.panel() + " " + truncate.keys();
            if (!marking.contains(truncate)) {
                problems.add(LIST + ": " + line + " names no key of a family of that panel");
            } else if (!cutting.contains(truncate)) {
                problems.add(LIST + ": every key of " + line + " fits at every size; remove the stale line");
            }
        }
        fixes.forEach((fix, panels) -> problems.add("To fix " + String.join(", ", panels) + ": " + fix));
        return problems;
    }

    /** {@code text}, cut after {@link #QUOTED} characters: enough to find the line. */
    private static String quoted(String text) {
        return text.length() <= QUOTED ? text : text.substring(0, QUOTED) + "[...]";
    }

    /** The lang keys a family's globs match, sorted; a glob that matches none is a problem. */
    private static List<String> keys(JsonObject lang, Family family, List<String> problems) {
        List<String> keys = new ArrayList<>();
        for (String glob : family.globs()) {
            Pattern pattern = globPattern(glob);
            List<String> matched = lang.keySet().stream()
                    .filter(key -> pattern.matcher(key).matches())
                    .sorted()
                    .toList();
            if (matched.isEmpty()) {
                problems.add(LIST + ": " + family.panel() + " " + glob + " matches no lang key");
            }
            keys.addAll(matched);
        }
        return keys;
    }

    /** A glob: {@code *} is one dot-free segment of a key, {@code **} any run of them. */
    private static Pattern globPattern(String glob) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*' && i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                regex.append(".+");
                i++;
            } else if (c == '*') {
                regex.append("[^.]+");
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(regex.toString());
    }

    /** The Notes row of the Note whose title {@code key} is, with that Note's own label. */
    private static TextFit noteRow(Room room, String key) {
        Identifier note = Stream.concat(
                        IntStream.rangeClosed(1, Notes.MAX_NUMBER).mapToObj(Notes::id),
                        Arrays.stream(FindKind.values()).map(Notes::setNote))
                .filter(id -> Notes.titleKey(id).equals(key))
                .findFirst()
                .orElseThrow(() -> new Unmeasurable("the title of no Note the handbook knows"));
        return room.handbook().noteRowFit(note, Component.translatable(key));
    }

    /** The words of the heading or the map note {@code key} is, on its chapter's map. */
    private static TextFit chapterMap(Room room, String key) {
        Integer number = room.chapterKeys().get(key);
        if (number == null) {
            throw new Unmeasurable("the title or map note of no shipped chapter");
        }
        return room.handbook().chapterWordFit(number);
    }

    /**
     * How deep the pages and reports whose height is theirs as a whole reach: a page too tall is one problem, not one a
     * line.
     */
    private static Map<String, TextFit> depths(Room room) {
        Map<String, TextFit> depths = new LinkedHashMap<>();
        room.handbook()
                .pageDepths(WIDEST_PLAYER, Component.literal(WIDEST_CHARTER))
                .forEach((page, fit) -> depths.put("the handbook's " + page, fit));
        for (int number = 1; number <= room.lastChapter(); number++) {
            depths.put("the quest map of chapter " + number, room.handbook().chapterDepthFit(number));
        }
        for (String variant : REPORTS) {
            depths.put(
                    "the incident report, " + variant,
                    incidentScreen(room, variant).depthFit());
        }
        return depths;
    }

    /**
     * {@code screen} opened as the game opens it, at {@code room}'s size: a terminal screen measures in the font and
     * the frame of the open screen.
     */
    private static <T extends Screen> T open(Room room, T screen) {
        Minecraft.getInstance().gui.setScreen(screen);
        screen.resize(room.size().width(), room.size().height());
        return screen;
    }

    private static TextFit contractLine(Room room, String key) {
        TerminalView view = new TerminalView(
                BlockPos.ZERO, ContractTerminal.TYPE.id(), Optional.empty(), List.of(), PodChoice.NONE);
        return open(room, new ContractScreen(view)).lineFit(key, WIDEST_CHARTER, WIDEST_PLAYER);
    }

    /** The reports that between them hold every line of the incident report, each at its longest. */
    private static final List<String> REPORTS = List.of("broken", "fuel", "ore", "visits.one", "more.one", "none");

    /**
     * The incident report that shows the line {@code name}: every cause, every line the report holds, of the longest
     * item's name, and the heaps.
     */
    private static IncidentReportScreen incidentScreen(Room room, String name) {
        IncidentReportPayload.Kind kind = name.equals("fuel")
                ? IncidentReportPayload.Kind.FUEL
                : name.equals("ore") ? IncidentReportPayload.Kind.ORE : IncidentReportPayload.Kind.BROKEN;
        boolean none = name.equals("none");
        // The longest name of what such a line counts: a fuel, an ore, or anything of ours that a visit breaks.
        Identifier item = BuiltInRegistries.ITEM.stream()
                .filter(candidate ->
                        BuiltInRegistries.ITEM.getKey(candidate).getNamespace().equals(DeepCharter.MOD_ID))
                .filter(candidate -> switch (kind) {
                    case FUEL -> new ItemStack(candidate).is(PodFuelItems.TAG);
                    case ORE -> OreRegistry.typeOf(new ItemStack(candidate)).isPresent();
                    case BROKEN -> true;
                })
                .max(Comparator.comparingInt(candidate -> room.font().width(new ItemStack(candidate).getHoverName())))
                .map(BuiltInRegistries.ITEM::getKey)
                .orElseThrow();
        IncidentReportPayload report = new IncidentReportPayload(
                9,
                name.equals("visits.one") ? 1 : 99,
                none
                        ? List.of()
                        : Collections.nCopies(
                                IncidentReportPayload.MAX_LINES, new IncidentReportPayload.Line(item, 9999, kind)),
                none ? 0 : name.equals("more.one") ? 1 : 99,
                none ? 0 : 99,
                List.of(VisitCause.values()));
        return open(room, new IncidentReportScreen(report, null));
    }

    /** The width of the report's title and of its button; the lines of its body wrap. */
    private static TextFit incidentReport(Room room, String key) {
        String name = key.substring("screen.deepcharter.incident_report.".length());
        IncidentReportScreen screen = incidentScreen(room, REPORTS.contains(name) ? name : "broken");
        return screen.widthFit(key);
    }

    /** The tooltip line {@code key} is, with the widest figures and names the game gives it. */
    private static TextFit tooltip(Room room, String key) {
        String price = Money.format(999_999);
        Object[] args = switch (key) {
            case "deepcharter.market.tooltip.price" -> new Object[] {price, price};
            case "deepcharter.phonograph.label" ->
                new Object[] {Component.translatable("deepcharter.recording.edison_around_the_world"), 1889};
            case "effect.deepcharter.overburdened.load" -> new Object[] {"9999.9", 100};
            case "item.deepcharter.part.serial" -> new Object[] {"PROSPECTOR-9999"};
            case "spec.deepcharter.ratings" -> new Object[] {99, 99, 99, 99};
            // Every other figure these lines take is short.
            default -> new Object[] {9999, 9999, 9999};
        };
        Component line = key.startsWith("deepcharter.recording.")
                ? Component.translatable("deepcharter.phonograph.label", Component.translatable(key), 1889)
                : Component.translatable(key, args);
        return TextFit.tooltip(room.font(), line, room.size().width());
    }

    /** The index card of the step whose text {@code key} is: the one place a step not yet done shows whole. */
    private static TextFit indexCard(Room room, String key) {
        Step step = room.steps().get(key);
        if (step == null) {
            throw new Unmeasurable("the text of no step of a shipped chapter");
        }
        return room.handbook().indexCardFit(step.chapter(), step.id());
    }

    /** The catalogue's name strip. The catalogue is hidden, not clipped, on a GUI too small for it. */
    private static TextFit catalogueName(Room room, String key) {
        CatalogueLayout layout = CatalogueLayout.of(
                room.size().width(),
                room.size().height(),
                CatalogueLook.current(),
                CrtTuning.current(),
                room.font().lineHeight,
                true);
        if (layout == null) {
            return TextFit.NOT_DRAWN;
        }
        return CataloguePanel.nameStripFit(
                room.font(), Component.translatable(key).getString(), layout.catalogueGlass());
    }

    private static final Map<String, ComponentTrack> TRACKS = Arrays.stream(ComponentTrack.values())
            .collect(Collectors.toMap(track -> "deepcharter.upgrade.track." + track.id(), track -> track));

    /** A row of the upgrade terminal's track list, at its track's highest tier. */
    private static TextFit upgradeTrack(Room room, String key) {
        ComponentTrack track = TRACKS.get(key);
        if (track == null) {
            throw new Unmeasurable("the name of no upgrade track");
        }
        TerminalView view = new TerminalView(
                BlockPos.ZERO, TerminalTypes.UPGRADE_TERMINAL.id(), Optional.empty(), List.of(), PodChoice.NONE);
        return open(room, new UpgradeScreen(view)).trackLabelFit(track);
    }

    private static List<String> listLines() {
        try (InputStream in = Objects.requireNonNull(
                LangFitClientTest.class.getResourceAsStream(LIST), LIST + " on the gametest classpath")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        } catch (IOException e) {
            throw new AssertionError("cannot read " + LIST, e);
        }
    }

    /** The merged lang file the client loaded, as {@code ActionBarFitClientTest} reads it: every key shipped. */
    private static JsonObject lang(Minecraft client) {
        Resource resource = client.getResourceManager()
                .getResource(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lang/en_us.json"))
                .orElseThrow(() -> new AssertionError("the mod's en_us lang file is not loaded"));
        try (Reader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException e) {
            throw new AssertionError("cannot read the mod's en_us lang file", e);
        }
    }
}
