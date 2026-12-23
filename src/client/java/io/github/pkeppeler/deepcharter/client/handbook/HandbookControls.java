package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarKeys;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueKeys;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.pod.SonarKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.client.wreck.WreckLocatorKeys;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The controls of the handbook. The controls pages after the contents (#1260) hold what a player needs before the Mole:
 * the handbook, the quest cards, the parts catalogue, the comms log and the charter accounts. What the Mole brings is
 * bound into a chapter (#1414). A chapter shows its controls only while it is FULL, so each sheet goes to the chapter
 * the player has reached by the time they can first need it: flying her, her screen, her cockpit, her fuel tab and
 * towing in Fuel Is Life (her first flight); her cargo and the charges in Every Sale Counts (the first sale, which pays
 * for a charge); the scanner and the wreck locator, whose panel sits
 * by it, in Seeing Below. Every key a line names is read from the player's own binding when the line is built, so a
 * rebind shows on the next draw and no key letter is written into the language file. A key the game does not let the
 * player rebind (Ctrl+F, the arrow keys) is written out in the line.
 */
public final class HandbookControls {
    /**
     * One line of a sheet: its language key under the sheet's, and the bindings its {@code %s} slots show, in order.
     */
    record Row(String name, List<Function<Options, KeyMapping>> keys, List<Supplier<Object>> values) {
        /** A line that names keys and no tuned value. */
        Row(String name, List<Function<Options, KeyMapping>> keys) {
            this(name, keys, List.of());
        }

        /** A line that names no key. */
        Row(String name) {
            this(name, List.of(), List.of());
        }
    }

    /** One sheet of controls: its name, which keys its language keys, and its lines. */
    record Sheet(String name, List<Row> rows) {}

    private static final int TICKS_PER_SECOND = 20;

    private static final List<Sheet> SHEETS = List.of(
            new Sheet(
                    "handbook",
                    List.of(
                            new Row("open", List.of(options -> HandbookKeys.OPEN, options -> options.keyAdvancements)),
                            new Row("turn"))),
            new Sheet("cards", List.of(new Row("card"), new Row("any"))),
            new Sheet(
                    "catalogue",
                    List.of(
                            new Row("open", List.of(options -> options.keyInventory)),
                            new Row("toggle", List.of(options -> CatalogueKeys.TOGGLE)),
                            new Row("search"))),
            new Sheet(
                    "lookup",
                    List.of(
                            new Row("look", List.of(options -> CatalogueKeys.RECIPES, options -> CatalogueKeys.USES)),
                            new Row("star", List.of(options -> CatalogueKeys.FAVOURITE)))),
            new Sheet("console", List.of(new Row("star"), new Row("back", List.of(options -> CatalogueKeys.BACK)))),
            new Sheet(
                    "materials",
                    List.of(new Row("show", List.of(options -> CatalogueKeys.MATERIALS)), new Row("held"))),
            new Sheet("spec", List.of(new Row("open", List.of(options -> CatalogueKeys.SPEC_SHEET)))),
            new Sheet("shelf", List.of(new Row("craftable"))),
            new Sheet(
                    "comms",
                    List.of(
                            new Row("log", List.of(options -> TransmissionLogKeys.OPEN)),
                            new Row("dismiss", List.of(options -> TransmissionDismissKeys.DISMISS)))),
            new Sheet(
                    "line",
                    List.of(new Row("hide", List.of(options -> TransmissionDismissKeys.DISMISS)), new Row("off"))),
            new Sheet(
                    "accounts",
                    List.of(new Row("reads"), new Row("toggle", List.of(options -> CharterSidebarKeys.TOGGLE)))));

    /** The sheets bound into a chapter: the chapter's id, and its sheets in the order they are bound. */
    record ChapterSheets(Identifier chapter, List<Sheet> sheets) {}

    private static final List<ChapterSheets> CHAPTER_SHEETS = List.of(
            new ChapterSheets(
                    chapter("fuel_is_life"),
                    List.of(
                            new Sheet(
                                    "flying",
                                    List.of(
                                            new Row(
                                                    "board",
                                                    List.of(options -> options.keyUse, options -> options.keyShift)),
                                            new Row(
                                                    "drive",
                                                    List.of(
                                                            options -> options.keyUp,
                                                            options -> options.keyDown,
                                                            options -> options.keyLeft,
                                                            options -> options.keyRight,
                                                            options -> options.keyJump)),
                                            new Row(
                                                    "dig",
                                                    List.of(options -> options.keySprint, options -> options.keyUp)),
                                            new Row("view", List.of(options -> options.keyTogglePerspective)),
                                            new Row(
                                                    "crew",
                                                    List.of(
                                                            options -> LiningKeys.LINE,
                                                            options -> SonarKeys.PING,
                                                            options -> SonarKeys.MARK)))),
                            new Sheet(
                                    "pod_screen",
                                    List.of(
                                            new Row(
                                                    "open",
                                                    List.of(options -> options.keyShift, options -> options.keyUse)),
                                            new Row("seated", List.of(options -> options.keyInventory)),
                                            new Row("terminal", List.of(options -> options.keyUse)))),
                            new Sheet("cockpit", List.of(new Row("readouts"))),
                            new Sheet(
                                    "fuel_tab",
                                    List.of(
                                            new Row("burning"),
                                            new Row(
                                                    "names",
                                                    List.of(),
                                                    CockpitHud.SHORT_KEYS.stream()
                                                            .<Supplier<Object>>map(
                                                                    key -> () -> Component.translatable(key))
                                                            .toList()))),
                            new Sheet(
                                    "tow",
                                    List.of(
                                            new Row("hook", List.of(options -> options.keyUse)),
                                            new Row(
                                                    "switch",
                                                    List.of(options -> options.keyShift, options -> options.keyUse)),
                                            // The window and the reach are the tuned ones, read when the line is built.
                                            new Row(
                                                    "limits",
                                                    List.of(),
                                                    List.of(
                                                            () -> TowTuning.DEFAULT.pickTicks() / TICKS_PER_SECOND,
                                                            PodTowing::reachBlocks)),
                                            new Row("free", List.of(options -> options.keyUse)),
                                            // The tug's price is the tuned one, read when the line is built (#1627).
                                            // money: deepcharter.handbook.controls.tow.tug
                                            new Row(
                                                    "tug",
                                                    List.of(),
                                                    List.of(() -> Money.format(HangarTuning.DEFAULT.tugPrice()))))))),
            new ChapterSheets(
                    chapter("every_sale_counts"),
                    List.of(
                            new Sheet("cargo", List.of(new Row("dump_stack", List.of(options -> options.keyDrop)))),
                            new Sheet(
                                    "blast",
                                    List.of(
                                            new Row("set", List.of(options -> options.keyUse)),
                                            new Row("ahead"),
                                            new Row("clear"))),
                            new Sheet(
                                    "loose",
                                    List.of(
                                            new Row("fly", List.of(options -> options.keyUse)),
                                            new Row("foot", List.of(options -> options.keyUse)),
                                            new Row("throw"))))),
            new ChapterSheets(
                    chapter("seeing_below"),
                    List.of(
                            new Sheet(
                                    "scanner",
                                    List.of(new Row("on"), new Row("view", List.of(options -> ScannerViewKeys.OPEN)))),
                            new Sheet(
                                    "locator",
                                    List.of(
                                            new Row("toggle", List.of(options -> WreckLocatorKeys.TOGGLE)),
                                            new Row("reads"))))));

    private HandbookControls() {}

    /** How many controls pages the handbook binds. */
    public static int sheets() {
        return SHEETS.size();
    }

    /** The lang key of the title of controls page {@code part}, counted from 1. */
    public static String titleKey(int part) {
        return keyOf(sheet(part).name(), "title");
    }

    /** The lines of controls page {@code part}, counted from 1, with each key named as {@code options} binds it now. */
    static List<Component> lines(int part, Options options) {
        return lines(sheet(part), options);
    }

    /** How many sheets of controls are bound into chapter {@code chapter}: 0 when it has none. */
    static int sheets(Identifier chapter) {
        return chapterSheets(chapter).map(List::size).orElse(0);
    }

    /** The lang key of the title of sheet {@code part} (counted from 1) of the controls of chapter {@code chapter}. */
    static String titleKey(Identifier chapter, int part) {
        return keyOf(chapterSheet(chapter, part).name(), "title");
    }

    /**
     * The lines of sheet {@code part} (counted from 1) of the controls of chapter {@code chapter}, each key named as
     * {@code options} binds it now.
     */
    static List<Component> lines(Identifier chapter, int part, Options options) {
        return lines(chapterSheet(chapter, part), options);
    }

    /** Every binding a line of any sheet names, as {@code options} binds them now. */
    // test-seam: the keys-are-all-listed guard reads the sheets' bindings, which no draw path needs as a set
    public static Set<KeyMapping> mappings(Options options) {
        Set<KeyMapping> mappings = new LinkedHashSet<>();
        for (Sheet sheet : Stream.concat(
                        SHEETS.stream(), CHAPTER_SHEETS.stream().flatMap(chapter -> chapter.sheets().stream()))
                .toList()) {
            for (Row row : sheet.rows()) {
                row.keys().forEach(key -> mappings.add(key.apply(options)));
            }
        }
        return mappings;
    }

    private static List<Component> lines(Sheet sheet, Options options) {
        return sheet.rows().stream().map(row -> line(sheet, row, options)).toList();
    }

    private static Component line(Sheet sheet, Row row, Options options) {
        List<Object> args = new ArrayList<>();
        row.keys()
                .forEach(key -> args.add(Component.literal("[")
                        .append(key.apply(options).getTranslatedKeyMessage())
                        .append("]")));
        row.values().forEach(value -> args.add(value.get()));
        return Component.translatable(keyOf(sheet.name(), row.name()), args.toArray());
    }

    private static Sheet sheet(int part) {
        return SHEETS.get(part - 1);
    }

    private static Optional<List<Sheet>> chapterSheets(Identifier chapter) {
        return CHAPTER_SHEETS.stream()
                .filter(sheets -> sheets.chapter().equals(chapter))
                .findFirst()
                .map(ChapterSheets::sheets);
    }

    private static Sheet chapterSheet(Identifier chapter, int part) {
        List<Sheet> sheets = chapterSheets(chapter)
                .orElseThrow(() -> new IllegalArgumentException("chapter " + chapter + " has no controls"));
        return sheets.get(part - 1);
    }

    private static Identifier chapter(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static String keyOf(String sheet, String row) {
        return "deepcharter.handbook.controls." + sheet + "." + row;
    }
}
