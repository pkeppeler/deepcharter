package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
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
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Client GameTest for #1260's controls pages: they follow the first contents page, every key a line names is the
 * player's binding read at draw time (a rebind changes what the page shows), every named key is on a sheet, and each
 * page fits the default window and the smallest GUI. The Mole's cockpit sheet names each gauge by its title (#1436).
 */
public class HandbookControlsClientTest implements FabricClientGameTest {
    private static final int WIDTH = 427;
    private static final int HEIGHT = 240;
    private static final int SMALL_WIDTH = 213;
    private static final int SMALL_HEIGHT = 120;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(client -> {
            theControlsPagesFollowTheContents();
            aRebindChangesWhatThePageShows(client.options);
            theBoardingSheetNamesTheSprintBoost();
            everyControlsPageFitsTheDefaultWindowAndTheSmallestGui();
            everyModKeyAndEveryPodInputKeyIsOnASheet(client.options);
            noModKeyDefaultsToAKeyAnotherKeyHas(client.options);
            theMolesSheetNamesEveryCockpitTitle();
            theFuelTabSheetListsTheAbbreviations();
        });
    }

    private static List<HandbookPage> pages() {
        Map<Identifier, HandbookChapter> chapters = new LinkedHashMap<>();
        Identifier id = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "welcome");
        chapters.put(
                id,
                new HandbookChapter(
                        1,
                        Component.literal("Title 1"),
                        List.of(new HandbookChapter.Entry(
                                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/test/d1"),
                                Component.literal("Do thing"),
                                List.of()))));
        return HandbookPages.of(chapters, Set.of());
    }

    private static int controlsPage(int part) {
        List<HandbookPage> pages = pages();
        for (int index = 0; index < pages.size(); index++) {
            if (pages.get(index) instanceof HandbookPage.Controls controls && controls.part() == part) {
                return index;
            }
        }
        throw new AssertionError("no controls page " + part);
    }

    private static HandbookScreen screenOn(int part, int width, int height) {
        HandbookScreen screen = new HandbookScreen(pages(), id -> true, id -> {}, List.of(), new HandbookMemory());
        screen.init(width, height);
        screen.goTo(controlsPage(part));
        for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
            screen.tick();
        }
        return screen;
    }

    private static List<String> texts(HandbookScreen screen) {
        return DrawnText.of(screen).stream().map(Drawn::text).toList();
    }

    private static void theControlsPagesFollowTheContents() {
        List<HandbookPage> pages = pages();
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
                pages.get(contents + HandbookControls.sheets() + 1) instanceof HandbookPage.ChapterText
                        || pages.get(contents + HandbookControls.sheets() + 1) instanceof HandbookPage.Chapter,
                "chapter 1 follows the controls pages");
    }

    /**
     * The handbook's own key, the catalogue's spec sheet and materials keys, and vanilla keys are each rebound: the
     * page names the new key, not the old.
     */
    private static void aRebindChangesWhatThePageShows(Options options) {
        rebind(HandbookKeys.OPEN, InputConstants.KEY_J, 1, "[H]", "[J]");
        rebind(options.keyUp, InputConstants.KEY_I, controlsPartOf("drive"), "[W]", "[I]");
        rebind(options.keySprint, InputConstants.KEY_O, controlsPartOf("dig"), "[Left Control]", "[O]");
        rebind(CatalogueKeys.SPEC_SHEET, InputConstants.KEY_K, controlsPartOf("spec"), "[J]", "[K]");
        rebind(CatalogueKeys.MATERIALS, InputConstants.KEY_N, controlsPartOf("materials"), "[M]", "[N]");
    }

    /** Pod sprint (#1276) is on a Mole sheet: one line names sprint held with W, the keys that boost the pod. */
    private static void theBoardingSheetNamesTheSprintBoost() {
        List<String> shown = texts(screenOn(controlsPartOf("board"), WIDTH, HEIGHT));
        require(
                shown.stream().anyMatch(text -> text.contains("[Left Control]") && text.contains("[W]")),
                "the boarding sheet should name sprint with W: " + shown);
    }

    private static int controlsPartOf(String sheet) {
        for (int part = 1; part <= HandbookControls.sheets(); part++) {
            if (HandbookControls.titleKey(part).contains("." + sheet + ".")) {
                return part;
            }
        }
        throw new AssertionError("no controls sheet " + sheet);
    }

    private static void rebind(KeyMapping mapping, int newKey, int part, String before, String after) {
        try {
            List<String> shown = texts(screenOn(part, WIDTH, HEIGHT));
            require(
                    shown.stream().anyMatch(text -> text.contains(before)),
                    mapping.getName() + " shows as " + before + " by default: " + shown);
            mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(newKey));
            KeyMapping.resetMapping();
            List<String> rebound = texts(screenOn(part, WIDTH, HEIGHT));
            require(
                    rebound.stream().anyMatch(text -> text.contains(after)),
                    mapping.getName() + " shows as " + after + " once rebound: " + rebound);
            require(
                    rebound.stream().noneMatch(text -> text.contains(before)),
                    mapping.getName() + " no longer shows as " + before + " once rebound: " + rebound);
        } finally {
            mapping.setKey(mapping.getDefaultKey());
            KeyMapping.resetMapping();
        }
    }

    /**
     * At the default window and at the smallest real GUI, 213 x 120 (854 x 480 at scale 4), every line of every page is
     * on the screen.
     */
    private static void everyControlsPageFitsTheDefaultWindowAndTheSmallestGui() {
        int[][] windows = {{WIDTH, HEIGHT}, {SMALL_WIDTH, SMALL_HEIGHT}};
        for (int[] window : windows) {
            for (int part = 1; part <= HandbookControls.sheets(); part++) {
                HandbookScreen screen = screenOn(part, window[0], window[1]);
                for (Drawn drawn : DrawnText.of(screen)) {
                    require(
                            DrawnText.leavesScreen(screen, drawn).isEmpty(),
                            "controls page " + part + " at " + window[0] + " x " + window[1] + ": "
                                    + DrawnText.leavesScreen(screen, drawn).orElse(""));
                }
            }
        }
    }

    /**
     * The legend of the cockpit's readouts on the Mole's cockpit sheet names every gauge by the title its tab shows, and
     * names the plate's cart as the ore in the bay: that number carries no gauge's icon, since it is not the LOAD
     * gauge's weight.
     */
    private static void theMolesSheetNamesEveryCockpitTitle() {
        String page = String.join(" ", texts(screenOn(controlsPartOf("cockpit"), WIDTH, HEIGHT)));
        for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
            require(
                    page.contains(gauge.title().getString()),
                    "the Mole's cockpit sheet names the " + gauge.title().getString() + " gauge: " + page);
        }
        require(
                page.contains("cart is the ore in the bay"),
                "the Mole's cockpit sheet says the plate's cart is the ore in the bay: " + page);
    }

    /**
     * Pairs of the mod's keys that share a default on purpose: the catalogue's R acts on a hovered item in a screen,
     * where the lining key does nothing.
     */
    private static final Set<Set<String>> SHARED_DEFAULTS =
            Set.of(Set.of("key.deepcharter.catalogue.recipes", "key.deepcharter.line_slab"));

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
     * The sheet after the cockpit's says the FUEL tab names the burning fuel and lists the abbreviations, each with
     * what it stands for (#1438); the cockpit's own sheet has no room for them at the smallest GUI.
     */
    private static void theFuelTabSheetListsTheAbbreviations() {
        String page = String.join(" ", texts(screenOn(controlsPartOf("fuel_tab"), WIDTH, HEIGHT)));
        require(
                controlsPartOf("fuel_tab") == controlsPartOf("cockpit") + 1,
                "the fuel tab's sheet comes right after the cockpit's");
        require(
                page.contains("FUEL tab names the burning fuel"),
                "the fuel tab's sheet says the FUEL tab names the burning fuel: " + page);
        for (String key : CockpitHud.SHORT_KEYS) {
            String name = Component.translatable(key).getString();
            require(page.contains(name + ":"), "the fuel tab's sheet lists '" + name + ":' (" + key + "): " + page);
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
}
