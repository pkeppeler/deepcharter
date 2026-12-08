package io.github.pkeppeler.deepcharter.test;

import com.google.common.base.Splitter;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.QuestMapTuning;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.theme.CatalogueLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * #1559: every lang line of a covered family fits the panel that draws it, at the smallest GUI scale, the default
 * window and the largest GUI scale. Playtesters met clipped text five times (#962, #1258, #1413, #1429, #1452): a
 * name cut with dots, a step cut short, a popup that lost its end. {@code lang-fit.txt} names each panel and the key
 * families it draws, as globs, so a new key in a family is measured with no edit here; {@code
 * tools/tests/test_lang_fit.py} keeps those families equal to what the screens draw. Each line is measured with the
 * game's font against the room the screen itself lays out ({@link HandbookScreen#textPanels}, {@link
 * CataloguePanel#nameLines}, {@link StepToast#place}, {@link UpgradeScreen#trackLabelRoom}), and the test fails listing
 * every key that does not fit, its panel, the size and the overflow in pixels.
 *
 * <p>A line the screen cuts on purpose carries a {@code truncate-ok <panel> <key or glob> <reason>} line in the list;
 * one whose keys all fit everywhere fails as stale, so a marker never outlives its reason. A chapter's text is not
 * here: it runs on to as many sheets as it needs, and {@code HandbookPageFlowClientTest} walks every sheet of it.
 */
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

    /** By how many pixels a line overflows, and the line as drawn. */
    private record Overflow(int pixels, String detail, String text) {}

    /** What a panel needs to measure a line: the font, the size, the screen laid out at it, and the family's keys. */
    private record Room(Font font, Size size, HandbookScreen.TextPanels handbook, List<String> family) {}

    /** Measures one key's line in a panel at one size; empty when it fits, or when the panel is not drawn there. */
    @FunctionalInterface
    private interface Measure {
        Optional<Overflow> of(Room room, String key);
    }

    /** The panels, by the name {@code lang-fit.txt} and the {@code // lang-fit:} marker at each draw site use. */
    private static final Map<String, Measure> PANELS = panels();

    private static Map<String, Measure> panels() {
        Map<String, Measure> panels = new LinkedHashMap<>();
        panels.put("contents_row", LangFitClientTest::contentsRow);
        panels.put("note_row", LangFitClientTest::noteRow);
        panels.put("margin_note", LangFitClientTest::marginNote);
        panels.put("quest_step", LangFitClientTest::questStep);
        panels.put("step_popup", LangFitClientTest::stepPopup);
        panels.put("catalogue_name", LangFitClientTest::catalogueName);
        panels.put("upgrade_track", LangFitClientTest::upgradeTrack);
        return panels;
    }

    /** One line of the list: a panel and its key globs. */
    private record Family(String panel, List<String> globs) {}

    /** A {@code truncate-ok} line: the keys of a panel it cuts on purpose, a key or a glob, and why. */
    private record Truncates(String panel, String keys, Pattern pattern) {
        boolean covers(String panel, String key) {
            return this.panel.equals(panel) && pattern.matcher(key).matches();
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = context.computeOnClient(LangFitClientTest::problems);
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " lang lines do not fit their panels (#1559):\n  "
                    + String.join("\n  ", problems)
                    + "\nShorten the line in its fragment under src/lang/en_us/ (keep what it says). If the screen cuts it"
                    + " on purpose (a tooltip or a card shows it whole), add `" + TRUNCATE_OK
                    + " <panel> <key or glob>  <reason>` to src/gametest/resources" + LIST + ".");
        }
    }

    private static List<String> problems(Minecraft client) {
        JsonObject lang = lang(client);
        List<String> problems = new ArrayList<>();
        List<Family> families = new ArrayList<>();
        List<Truncates> truncates = new ArrayList<>();
        for (String line : listLines()) {
            List<String> fields = FIELDS.splitToList(line);
            if (fields.getFirst().equals(TRUNCATE_OK)) {
                if (fields.size() < 4) {
                    problems.add(LIST + ": `" + line + "` needs a panel, a key and a reason");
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
        List<HandbookScreen.TextPanels> handbook = SIZES.stream()
                .map(size -> {
                    HandbookScreen screen = new HandbookScreen(
                            HandbookPages.of(Map.of(), Set.of()),
                            id -> true,
                            id -> {},
                            List.of(),
                            new HandbookMemory());
                    screen.init(size.width(), size.height());
                    return screen.textPanels();
                })
                .toList();
        Set<Truncates> marking = new HashSet<>();
        Set<Truncates> cutting = new HashSet<>();
        for (Family family : families) {
            Measure measure = PANELS.get(family.panel());
            if (measure == null) {
                continue;
            }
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
            for (String key : keys) {
                Optional<Truncates> marker = truncates.stream()
                        .filter(truncate -> truncate.covers(family.panel(), key))
                        .findFirst();
                marker.ifPresent(marking::add);
                for (int i = 0; i < SIZES.size(); i++) {
                    Room room = new Room(client.font, SIZES.get(i), handbook.get(i), keys);
                    Optional<Overflow> overflow = measure.of(room, key);
                    if (overflow.isEmpty()) {
                        continue;
                    }
                    marker.ifPresent(cutting::add);
                    if (marker.isEmpty()) {
                        problems.add(key + " overflows " + family.panel() + " at "
                                + SIZES.get(i).name() + " by "
                                + overflow.get().pixels() + " px ("
                                + overflow.get().detail() + "): \""
                                + overflow.get().text() + "\"");
                    }
                }
            }
        }
        for (Truncates truncate : truncates) {
            String line = TRUNCATE_OK + " " + truncate.panel() + " " + truncate.keys();
            if (!marking.contains(truncate)) {
                problems.add(LIST + ": " + line + " names no key of a family of that panel");
            } else if (!cutting.contains(truncate)) {
                problems.add(LIST + ": every key of " + line + " fits at every size; remove the stale line");
            }
        }
        return problems;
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

    /** {@code text} in the handbook's ink: the vanilla font in italic, which is what its width is measured in. */
    private static Component ink(Component text) {
        return text.copy().withStyle(style -> style.withItalic(true));
    }

    private static Optional<Overflow> wider(int width, int room, String detail, String text) {
        return width > room ? Optional.of(new Overflow(width - room, detail, text)) : Optional.empty();
    }

    /** The widest of the stamps a row can end in, with the 4 pixels the screen leaves before it. */
    private static int stampRoom(Font font, String... keys) {
        return Arrays.stream(keys)
                .mapToInt(key -> font.width(Component.translatable(key)) + 4)
                .max()
                .orElse(0);
    }

    /** A contents entry, "9. Title", numbered as high as the shipped chapters go, beside its DONE or NEW stamp. */
    private static Optional<Overflow> contentsRow(Room room, String key) {
        Component line = Component.translatable(
                "deepcharter.handbook.contents.entry", room.family().size(), Component.translatable(key));
        int fits = room.handbook().lineWidth()
                - stampRoom(room.font(), "deepcharter.handbook.contents.done", "deepcharter.handbook.contents.new");
        return wider(room.font().width(ink(line)), fits, "a contents entry " + fits + " px wide", line.getString());
    }

    /** A row of the Notes list, "N07. Title" with the Note's own label, beside its NEW stamp. */
    private static Optional<Overflow> noteRow(Room room, String key) {
        String label = Stream.concat(
                        IntStream.rangeClosed(1, Notes.MAX_NUMBER).mapToObj(Notes::id),
                        Arrays.stream(FindKind.values()).map(Notes::setNote))
                .filter(note -> Notes.titleKey(note).equals(key))
                .map(Notes::label)
                .findFirst()
                .orElseThrow(() -> new AssertionError(key + " is the title of no Note the handbook knows"));
        Component line = Component.translatable("deepcharter.handbook.notes.entry", label, Component.translatable(key));
        int fits = room.handbook().lineWidth() - stampRoom(room.font(), "deepcharter.handbook.notes.new");
        return wider(room.font().width(ink(line)), fits, "a Notes row " + fits + " px wide", line.getString());
    }

    /** A margin note, wrapped to the margin column, above Back and Next; a sheet too narrow for the column has none. */
    private static Optional<Overflow> marginNote(Room room, String key) {
        HandbookScreen.TextPanels panels = room.handbook();
        if (panels.marginDepth() <= 0) {
            return Optional.empty();
        }
        Component note = Component.translatable(key);
        int lines = room.font().split(ink(note), panels.marginLineWidth()).size();
        int depth = lines * (room.font().lineHeight + 1) - 1;
        return wider(
                depth,
                panels.marginDepth(),
                lines + " lines in a margin column " + panels.marginLineWidth() + " px wide and " + panels.marginDepth()
                        + " px deep",
                note.getString());
    }

    /** A quest map step, "[  ] Step", wrapped in a clickable step box, in at most the tuned lines. */
    private static Optional<Overflow> questStep(Room room, String key) {
        int maxLines = QuestMapTuning.current().stepMaxLines();
        int lineWidth = room.handbook().stepLineWidth();
        String text = Stream.of(
                        "deepcharter.handbook.chapter.directive.open", "deepcharter.handbook.chapter.directive.done")
                .map(form -> Component.translatable(form, Component.translatable(key))
                        .getString())
                .max((a, b) -> Integer.compare(lines(room.font(), a, lineWidth), lines(room.font(), b, lineWidth)))
                .orElseThrow();
        int lines = lines(room.font(), text, lineWidth);
        return wider(
                lines * (room.font().lineHeight + 1),
                maxLines * (room.font().lineHeight + 1),
                lines + " lines in a step box " + lineWidth + " px wide that shows " + maxLines,
                text);
    }

    private static int lines(Font font, String text, int width) {
        return font.getSplitter()
                .splitLines(Component.literal(text), width, Style.EMPTY)
                .size();
    }

    /** The popup of a finished step: the slip, as tall as its wrapped lines, has a place inside the GUI's margins. */
    private static Optional<Overflow> stepPopup(Room room, String key) {
        StepToast toast = StepToast.of(Component.translatable(key));
        if (StepToast.place(room.size().width(), room.size().height(), toast.width(), toast.height(), List.of())
                .isPresent()) {
            return Optional.empty();
        }
        int margin = QuestMapTuning.current().toastMargin();
        int over = Math.max(
                toast.width() - (room.size().width() - 2 * margin),
                toast.height() - (room.size().height() - 2 * margin));
        return Optional.of(new Overflow(
                Math.max(over, 1),
                "a " + toast.width() + " x " + toast.height() + " popup on a "
                        + room.size().width() + " x " + room.size().height() + " GUI",
                Component.translatable(key).getString()));
    }

    /**
     * The catalogue's name strip: the name in capitals, wrapped to the glass, inside it. The catalogue is hidden,
     * not clipped, on a GUI too small for it.
     */
    private static Optional<Overflow> catalogueName(Room room, String key) {
        CatalogueLook look = CatalogueLook.current();
        CatalogueLayout layout = CatalogueLayout.of(
                room.size().width(), room.size().height(), look, CrtTuning.current(), room.font().lineHeight, true);
        if (layout == null) {
            return Optional.empty();
        }
        CatalogueLayout.Rect glass = layout.catalogueGlass();
        String name = Component.translatable(key).getString();
        List<String> lines = CataloguePanel.nameLines(room.font(), name, glass);
        int depth = lines.size() * room.font().lineHeight + 2 * (look.nameStripPad() + 1);
        int fits = glass.height() - 2 * look.pad();
        return wider(depth, fits, lines.size() + " lines in a strip on a glass " + fits + " px deep", name);
    }

    /** A row of the upgrade terminal's track list, "NAME  T6" at the highest tier, inside the tuned column. */
    private static Optional<Overflow> upgradeTrack(Room room, String key) {
        OptionalInt tier = Arrays.stream(ComponentTrack.values())
                .mapToInt(ComponentTrack::maxTier)
                .max();
        String line = Component.translatable(
                        "screen.deepcharter.upgrade.track", Component.translatable(key), tier.orElseThrow())
                .getString();
        return wider(
                CrtText.width(room.font(), line),
                UpgradeScreen.trackLabelRoom(),
                "a track row whose label has " + UpgradeScreen.trackLabelRoom() + " px",
                line.toUpperCase(Locale.ROOT));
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
