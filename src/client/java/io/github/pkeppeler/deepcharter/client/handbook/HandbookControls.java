package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarKeys;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueKeys;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.pod.SonarKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.client.wreck.WreckLocatorKeys;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The controls of the handbook, bound behind the chapters (#2202): each sheet arrives with the step, or the thing met,
 * that it covers, so a new book holds only the one about itself. Every key a line names is read from the player's own
 * binding when the line is built, so a rebind shows on the next draw and no key letter is written into the language
 * file. A key the game does not let the player rebind (Ctrl+F, the arrow keys) is written out in the line.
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

    /**
     * One sheet of controls: its name, which keys its language keys, its lines, and the step (or thing met) that binds
     * it into the book; none for the sheet the book opens with.
     */
    record Sheet(String name, Optional<Identifier> after, List<Row> rows) {}

    private static final int TICKS_PER_SECOND = 20;

    private static final List<Sheet> SHEETS = List.of(
            new Sheet(
                    "handbook",
                    Optional.empty(),
                    List.of(
                            new Row("open", List.of(options -> HandbookKeys.OPEN, options -> options.keyAdvancements)),
                            new Row("waypoints", List.of(options -> ScannerViewKeys.OPEN)))),
            new Sheet(
                    "comms",
                    step("welcome/join_charter"),
                    List.of(
                            new Row("log", List.of(options -> TransmissionLogKeys.OPEN)),
                            new Row("dismiss", List.of(options -> TransmissionDismissKeys.DISMISS)))),
            new Sheet("cards", step("welcome/join_charter"), List.of(new Row("card"))),
            new Sheet(
                    "flying",
                    step("meet_the_mole/board_mole"),
                    List.of(
                            new Row("board", List.of(options -> options.keyUse, options -> options.keyShift)),
                            new Row(
                                    "drive",
                                    List.of(
                                            options -> options.keyUp,
                                            options -> options.keyDown,
                                            options -> options.keyLeft,
                                            options -> options.keyRight,
                                            options -> options.keyJump)),
                            new Row("dig", List.of(options -> options.keySprint)),
                            new Row("sprint", List.of(options -> options.keySprint, options -> options.keyUp)),
                            new Row("view", List.of(options -> options.keyTogglePerspective)),
                            new Row(
                                    "crew",
                                    List.of(
                                            options -> LiningKeys.LINE,
                                            options -> SonarKeys.PING,
                                            options -> SonarKeys.MARK)))),
            new Sheet("cockpit", step("meet_the_mole/board_mole"), List.of(new Row("readouts"))),
            new Sheet(
                    "pod_screen",
                    step("fuel_is_life/drill_down"),
                    List.of(
                            new Row(
                                    "open",
                                    List.of(
                                            options -> options.keyShift,
                                            options -> options.keyUse,
                                            options -> options.keyInventory)),
                            new Row("dump_stack", List.of(options -> options.keyDrop)))),
            new Sheet(
                    "accounts",
                    step("every_sale_counts/sell_ore"),
                    List.of(new Row("toggle", List.of(options -> CharterSidebarKeys.TOGGLE)))),
            new Sheet(
                    "charges",
                    step("every_sale_counts/buy_component"),
                    List.of(
                            new Row("set", List.of(options -> options.keyUse)),
                            new Row("loose", List.of(options -> options.keyUse, options -> options.keyUse)),
                            new Row("operator", List.of(options -> options.keyUse)),
                            new Row("arm", List.of(options -> options.keyAttack)))),
            new Sheet(
                    "catalogue",
                    step("every_sale_counts/buy_component"),
                    List.of(
                            new Row("open", List.of(options -> options.keyInventory, options -> CatalogueKeys.TOGGLE)),
                            new Row(
                                    "look",
                                    List.of(
                                            options -> CatalogueKeys.RECIPES,
                                            options -> CatalogueKeys.USES,
                                            options -> CatalogueKeys.FAVOURITE)),
                            new Row(
                                    "more",
                                    List.of(
                                            options -> CatalogueKeys.MATERIALS,
                                            options -> CatalogueKeys.BACK,
                                            options -> CatalogueKeys.SPEC_SHEET)))),
            new Sheet(
                    "scanner",
                    step("seeing_below/install_scanner"),
                    List.of(
                            new Row("view", List.of(options -> ScannerViewKeys.OPEN)),
                            new Row("land"),
                            new Row("move"),
                            new Row("map"),
                            new Row("marks"),
                            new Row("views"),
                            new Row("levels"),
                            new Row("waypoints"),
                            new Row("crew"),
                            new Row("xray"))),
            new Sheet(
                    "tow",
                    step("met/recovery"),
                    List.of(
                            new Row("hook", List.of(options -> options.keyUse)),
                            // The window and the reach are the tuned ones, read when the line is built.
                            new Row(
                                    "limits",
                                    List.of(),
                                    List.of(
                                            () -> TowTuning.DEFAULT.pickTicks() / TICKS_PER_SECOND,
                                            PodTowing::reachBlocks)),
                            new Row("free", List.of(options -> options.keyUse)))),
            new Sheet(
                    "locator",
                    step("met/recovery"),
                    List.of(new Row("toggle", List.of(options -> WreckLocatorKeys.TOGGLE)))));

    private HandbookControls() {}

    /** The numbers (from 1) of the sheets a book with {@code completed} holds, in the order they are bound. */
    public static List<Integer> bound(Set<Identifier> completed) {
        return IntStream.rangeClosed(1, SHEETS.size())
                .filter(sheet -> sheet(sheet).after().map(completed::contains).orElse(true))
                .boxed()
                .toList();
    }

    /** How many sheets there are, bound or not. */
    // test-seam: the controls test walks every sheet, which no draw path does at once
    public static int sheets() {
        return SHEETS.size();
    }

    /** The lang key of the title of sheet {@code sheet}, counted from 1. */
    public static String titleKey(int sheet) {
        return keyOf(sheet(sheet).name(), "title");
    }

    /** The lines of sheet {@code sheet}, counted from 1, with each key named as {@code options} binds it now. */
    static List<Component> lines(int sheet, Options options) {
        Sheet found = sheet(sheet);
        return found.rows().stream().map(row -> line(found, row, options)).toList();
    }

    /** Every binding a line of any sheet names, as {@code options} binds them now. */
    // test-seam: the keys-are-all-listed guard reads the sheets' bindings, which no draw path needs as a set
    public static Set<KeyMapping> mappings(Options options) {
        Set<KeyMapping> mappings = new LinkedHashSet<>();
        for (Sheet sheet : SHEETS) {
            for (Row row : sheet.rows()) {
                row.keys().forEach(key -> mappings.add(key.apply(options)));
            }
        }
        return mappings;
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

    private static Optional<Identifier> step(String path) {
        return Optional.of(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/" + path));
    }

    private static String keyOf(String sheet, String row) {
        return "deepcharter.handbook.controls." + sheet + "." + row;
    }
}
