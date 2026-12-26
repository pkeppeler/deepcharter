package io.github.pkeppeler.deepcharter.client.handbook.catalogue;

import static io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueHardware.ICON;
import static io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueHardware.dim;
import static io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueHardware.fit;
import static io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueHardware.glow;
import static io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueHardware.termWidth;

import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Card;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Rect;
import io.github.pkeppeler.deepcharter.client.theme.CatalogueLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import org.jspecify.annotations.Nullable;

/**
 * The recipe console: the recipes or uses {@link CatalogueState} has looked up, or the shown recipe's total materials (M), the back knob
 * and the SPEC SHEET switch on its deck, the fill switch under them, and a star at the end of the title for the favourite of the item it
 * is titled with. {@link CataloguePanel} stands it beside the inventory and {@link RecipeConsoleScreen} puts it on a screen of its own
 * over a container that has no catalogue; both ask it where a thing is and what a click does, and it keeps what the charter knows and the
 * player's favourites for both, so the two behave alike.
 */
final class RecipeConsole {
    /** The rows of the largest recipe grid, which the card keeps room for. */
    private static final int GRID_ROWS = 3;

    /** An item under the mouse and the cell it is in. */
    record Hit(Item item, Rect cell) {}

    /** What a click on the console's controls does. */
    enum Control {
        /** The back knob: the recipe looked at before. */
        BACK,
        /** The star: star the item the console is titled with, or take its star off. */
        STAR,
        /** The SPEC SHEET switch. */
        SPEC,
        /** The fill switch. */
        FILL,
        /** The title: put the console away. */
        TITLE,
        NONE
    }

    /** How the fill switch is drawn: its legend, whether its lever is thrown, and whether a press does anything. */
    record FillSwitch(String legend, boolean on, boolean active) {}

    /** The rows of the total materials that fit, from the one scrolled to, and how many more there are below them. */
    private record MaterialsPage(List<MaterialsTree.Material> shown, int more) {}

    private final CatalogueState state;
    private final Font font;
    private PartsCatalogue catalogue = PartsCatalogue.of(List.of(), ContextMap.EMPTY);
    /** The recipe book's collections {@link #catalogue} was built from: the book makes a new list when it changes. */
    private @Nullable List<RecipeCollection> builtFrom;

    private List<Item> favourites = List.of();

    // The last tree built, and what it was built from: hit tests and the draw each ask for it every frame.
    private @Nullable MaterialsTree tree;
    private @Nullable KnownRecipe treeRecipe;
    private @Nullable PartsCatalogue treeCatalogue;
    private Map<Item, Integer> treeStock = Map.of();

    // The last unlock worked out, and what it was worked out for: the draw and the hit tests each ask every frame.
    private RecipeUnlocks.@Nullable Unlock unlock;
    private CatalogueState.@Nullable Lookup unlockLookup;
    private @Nullable PartsCatalogue unlockCatalogue;
    private int unlockVersion;

    RecipeConsole(CatalogueState state, Font font) {
        this.state = state;
        this.font = font;
    }

    /** Builds what the charter knows again when the recipe book changed, and reads the favourites again. Once a tick. */
    void refresh() {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            return;
        }
        List<RecipeCollection> collections = player.getRecipeBook().getCollections();
        if (collections != builtFrom) {
            builtFrom = collections;
            catalogue = PartsCatalogue.of(player.getRecipeBook(), SlotDisplayContext.fromLevel(client.level));
        }
        favourites = CatalogueFavourites.shared().items(player.getUUID());
    }

    /** What the charter knows, as of the last {@link #refresh}. */
    PartsCatalogue catalogue() {
        return catalogue;
    }

    /** The player's favourites, as of the last {@link #refresh} or star. */
    List<Item> favourites() {
        return favourites;
    }

    /** Stars {@code item}, or takes its star off: the favourite key on an item, and the star on what the console is titled with. */
    void toggleFavourite(Item item) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            CatalogueFavourites.shared().toggle(player.getUUID(), item);
            favourites = CatalogueFavourites.shared().items(player.getUUID());
        }
    }

    /** A click on the star: stars what the console is titled with, or takes its star off. */
    void toggleStar() {
        Item titled = titled();
        if (titled != null) {
            toggleFavourite(titled);
        }
    }

    /**
     * The item the console is titled with, whose favourite the star shows and toggles: what the shown recipe makes, or the item looked
     * up while no recipe is shown; null while nothing is looked up. In U the two differ: the uses of iron are titled with what they make.
     */
    private @Nullable Item titled() {
        ItemStack titled = titledStack();
        return titled == null ? null : titled.getItem();
    }

    /** {@link #titled} as a stack, whose name the title shows: the shown recipe's own result, which may carry a name of its own. */
    private @Nullable ItemStack titledStack() {
        CatalogueState.Lookup lookup = state.lookup();
        if (lookup == null) {
            return null;
        }
        KnownRecipe recipe = state.shownRecipe(catalogue);
        return recipe != null ? recipe.results().getFirst() : new ItemStack(lookup.item());
    }

    /** The lines the title draws on {@code base}, short of the star, in capitals; none while nothing is looked up. */
    List<String> titleLines(Card base) {
        ItemStack titled = titledStack();
        return titled == null
                ? List.of()
                : TextWrap.lines(
                        text -> termWidth(font, text),
                        titled.getHoverName().getString().toUpperCase(Locale.ROOT),
                        base.titleRight() - base.left());
    }

    /**
     * {@code base} moved down by each line the title takes beyond the first, and by the lines that say where a known
     * recipe's item is found when they do not fit under its result ({@link #foundTop}).
     */
    Card card(Card base) {
        int lines = Math.max(1, titleLines(base).size());
        KnownRecipe recipe = state.shownRecipe(catalogue);
        if (recipe != null && !state.materials() && !foundFitsTheGrid(base, recipe)) {
            lines += sourceLines(base).size();
        }
        return lines <= 1
                ? base
                : base.lowered(
                        (lines - 1) * font.lineHeight, CatalogueLook.current().needRow());
    }

    /**
     * Each item of the shown recipe and its cell: the grid, the result and the have/need rows. While no recipe is
     * shown, the item that unlocks one, when there is one and room for it.
     */
    List<Hit> hits(Card base) {
        KnownRecipe recipe = state.shownRecipe(catalogue);
        if (recipe == null) {
            Hit unlocker = unlockHit(card(base));
            return unlocker == null ? List.of() : List.of(unlocker);
        }
        CatalogueLook look = CatalogueLook.current();
        Card card = card(base);
        List<Hit> hits = new ArrayList<>();
        if (state.materials()) {
            List<MaterialsTree.Material> shown =
                    materialsPage(card, materials(recipe)).shown();
            for (int i = 0; i < shown.size(); i++) {
                hits.add(new Hit(shown.get(i).item(), materialCell(card, look, i)));
            }
            return hits;
        }
        for (int i = 0; i < recipe.cells().size(); i++) {
            ItemStack stack = cycled(recipe.cells().get(i));
            if (!stack.isEmpty()) {
                hits.add(new Hit(stack.getItem(), recipeCell(card, look, recipe, i)));
            }
        }
        hits.add(new Hit(recipe.results().getFirst().getItem(), resultCell(card, look)));
        List<KnownRecipe.Need> needs = recipe.needs();
        for (int i = 0; i < Math.min(needs.size(), card.needRows()); i++) {
            hits.add(new Hit(
                    cycled(needs.get(i).choices()).getItem(),
                    new Rect(card.left(), card.needTop() + i * look.needRow(), ICON, ICON)));
        }
        return hits;
    }

    /** The item of the shown recipe at ({@code x}, {@code y}), or null. */
    @Nullable
    Hit hitAt(Card base, double x, double y) {
        for (Hit hit : hits(base)) {
            if (hit.cell().contains(x, y)) {
                return hit;
            }
        }
        return null;
    }

    /** The control at ({@code x}, {@code y}) on a console laid out as {@code base}. */
    Control controlAt(Card base, double x, double y) {
        if (state.lookup() == null) {
            return Control.NONE;
        }
        Rect title = new Rect(
                base.left(),
                base.titleY(),
                base.right() - base.left(),
                titleLines(base).size() * font.lineHeight);
        if (base.back().contains(x, y)) {
            return Control.BACK;
        } else if (base.star().contains(x, y)) {
            return Control.STAR;
        } else if (base.spec().contains(x, y)) {
            return Control.SPEC;
        } else if (base.fill().contains(x, y)) {
            return Control.FILL;
        } else if (title.contains(x, y)) {
            return Control.TITLE;
        }
        return Control.NONE;
    }

    /**
     * Draws the console in {@code casing} with its glass, laid out as {@code base}, with {@code hit} under the mouse at ({@code mouseX},
     * {@code mouseY}). {@code specActive} is whether the SPEC SHEET switch does anything here.
     */
    void draw(
            GuiGraphicsExtractor graphics,
            Rect casing,
            Rect glass,
            Card base,
            @Nullable Hit hit,
            int mouseX,
            int mouseY,
            boolean specActive,
            FillSwitch fill) {
        CatalogueState.Lookup lookup = state.lookup();
        if (lookup == null) {
            return;
        }
        CatalogueLook look = CatalogueLook.current();
        CrtTuning crt = CrtTuning.current();
        PanelLook panel = PanelLook.current();
        Card card = card(base);
        KnownRecipe recipe = state.shownRecipe(catalogue);
        Item titled = titled();
        boolean starred = titled != null && favourites.contains(titled);
        int width = card.right() - card.left();
        graphics.nextStratum();
        CatalogueHardware.body(graphics, look, casing, glass, List.of());
        graphics.nextStratum();

        CatalogueHardware.title(graphics, font, titleLines(base), card.left(), card.titleY(), card.right());
        Rect star = base.star();
        int size = Math.min(star.width(), star.height());
        CatalogueHardware.star(
                graphics,
                star.x() + (star.width() - size) / 2,
                star.y() + (star.height() - size) / 2,
                size,
                starred,
                starred || star.contains(mouseX, mouseY));
        if (recipe == null) {
            drawNoRecipe(graphics, card, look, hit, crt);
        } else if (state.materials()) {
            drawMaterials(graphics, card, look, materials(recipe));
        } else {
            drawFound(graphics, card, recipe);
            dim(graphics, font, fit(font, recipe.station(), width), card.left(), card.stationY());
            drawRecipe(graphics, card, look, lookup, recipe, hit, crt);
        }

        graphics.nextStratum();
        CatalogueHardware.glassFront(graphics, look, panel, glass);
        graphics.nextStratum();
        CatalogueHardware.knob(
                graphics,
                font,
                look,
                panel,
                crt,
                base.back(),
                "<",
                state.canGoBack(),
                base.back().contains(mouseX, mouseY));
        Rect spec = base.spec();
        CatalogueHardware.legendSwitch(
                graphics,
                font,
                look,
                panel,
                crt,
                spec,
                text("spec"),
                false,
                specActive && recipe != null,
                recipe != null && spec.contains(mouseX, mouseY));
        CatalogueHardware.legendSwitch(
                graphics,
                font,
                look,
                panel,
                crt,
                base.fill(),
                fill.legend(),
                fill.on(),
                fill.active(),
                recipe != null && base.fill().contains(mouseX, mouseY));
    }

    /** Why the lookup lists recipes yet none is known, worked out once per lookup; null otherwise. */
    private RecipeUnlocks.@Nullable Unlock unlock() {
        CatalogueState.Lookup lookup = state.lookup();
        if (lookup == null || lookup.mode() != CatalogueState.Mode.RECIPES || state.shownRecipe(catalogue) != null) {
            return null;
        }
        if (!lookup.equals(unlockLookup) || catalogue != unlockCatalogue || RecipeUnlocks.version() != unlockVersion) {
            unlockLookup = lookup;
            unlockCatalogue = catalogue;
            unlockVersion = RecipeUnlocks.version();
            unlock = RecipeUnlocks.of(lookup.item(), catalogue);
        }
        return unlock;
    }

    /** The lines that say why no recipe is shown, where the station stands, as many as {@code card}'s width needs. */
    List<String> noRecipeLines(Card card) {
        RecipeUnlocks.Unlock why = unlock();
        String line;
        if (why == null) {
            line = text("none.uses");
        } else {
            line = switch (why) {
                case RecipeUnlocks.Unlock.Carry carry ->
                    Component.translatable(
                                    "deepcharter.catalogue.unlock.carry",
                                    new ItemStack(carry.item()).getHoverName().getString())
                            .getString()
                            .toUpperCase(Locale.ROOT);
                case RecipeUnlocks.Unlock.CarryItself _ -> text("unlock.carry_itself");
                case RecipeUnlocks.Unlock.NotCrafted _ -> text("none.crafted");
                case RecipeUnlocks.Unlock.Found _ -> text("none.recipes");
                case RecipeUnlocks.Unlock.Unsaid _ -> text("none.recipes");
            };
        }
        return TextWrap.lines(text -> termWidth(font, text), line, card.right() - card.left());
    }

    /**
     * Where the item looked up is found, as many lines as {@code card}'s width needs: under {@link #noRecipeLines}, or
     * over the station of its recipe for an item found before it is made (#2443). None when the server named no place.
     */
    private List<String> sourceLines(Card card) {
        CatalogueState.Lookup lookup = state.lookup();
        if (lookup == null || lookup.mode() != CatalogueState.Mode.RECIPES) {
            return List.of();
        }
        List<Component> places = RecipeUnlocks.places(lookup.item());
        if (places.isEmpty()) {
            return List.of();
        }
        return TextWrap.lines(text -> termWidth(font, text), fromLine(places), card.right() - card.left());
    }

    /** "FROM" and the first two places, saying when there are more. */
    private static String fromLine(List<Component> places) {
        Component line = switch (places.size()) {
            case 1 -> Component.translatable("deepcharter.catalogue.from.one", places.getFirst());
            case 2 -> Component.translatable("deepcharter.catalogue.from.two", places.get(0), places.get(1));
            default -> Component.translatable("deepcharter.catalogue.from.more", places.get(0), places.get(1));
        };
        return line.getString().toUpperCase(Locale.ROOT);
    }

    /**
     * The cell of the item that unlocks the recipe looked up, under {@link #noRecipeLines}; null when there is none or
     * no room for it.
     */
    private @Nullable Hit unlockHit(Card card) {
        if (!(unlock() instanceof RecipeUnlocks.Unlock.Carry carry)) {
            return null;
        }
        CatalogueLook look = CatalogueLook.current();
        Rect cell = new Rect(
                card.left(),
                card.stationY() + noRecipeLines(card).size() * font.lineHeight + 1,
                look.slotSize(),
                look.slotSize());
        return cell.bottom() > card.needBottom() ? null : new Hit(carry.item(), cell);
    }

    private void drawNoRecipe(
            GuiGraphicsExtractor graphics, Card card, CatalogueLook look, @Nullable Hit hit, CrtTuning crt) {
        Hit unlocker = unlockHit(card);
        List<String> lines = noRecipeLines(card);
        // What to do glows, as a short have/need figure does; a plain "none" is dim.
        RecipeUnlocks.Unlock why = unlock();
        boolean todo = why instanceof RecipeUnlocks.Unlock.Carry || why instanceof RecipeUnlocks.Unlock.CarryItself;
        for (int i = 0; i < lines.size(); i++) {
            int y = card.stationY() + i * font.lineHeight;
            if (todo) {
                glow(graphics, font, lines.get(i), card.left(), y);
            } else {
                dim(graphics, font, lines.get(i), card.left(), y);
            }
        }
        // Where to fetch an item no recipe makes is what to do next, so it glows under the dim NOT CRAFTED.
        List<String> sources = sourceLines(card);
        for (int i = 0; i < sources.size(); i++) {
            glow(graphics, font, sources.get(i), card.left(), card.stationY() + (lines.size() + i) * font.lineHeight);
        }
        if (unlocker != null) {
            Rect cell = unlocker.cell();
            CatalogueHardware.slot(graphics, cell, hit != null && hit.cell().equals(cell), crt);
            graphics.item(new ItemStack(unlocker.item()), cell.x() + look.iconInset(), cell.y() + look.iconInset());
        }
    }

    /** Whether the lines that say where the shown item is found fit in the grid's last row, with none of it there. */
    private boolean foundFitsTheGrid(Card card, KnownRecipe recipe) {
        int room = card.needTop() - foundTop(card);
        return recipe.rows() < GRID_ROWS && sourceLines(card).size() * font.lineHeight <= room;
    }

    /** The first row of the glass under the result's cell. */
    private static int foundTop(Card card) {
        return resultCell(card, CatalogueLook.current()).bottom();
    }

    /** Where the shown recipe's item is found: under its result, or over its station when the grid takes that room. */
    private void drawFound(GuiGraphicsExtractor graphics, Card card, KnownRecipe recipe) {
        List<String> found = sourceLines(card);
        int top = foundFitsTheGrid(card, recipe) ? foundTop(card) : card.stationY() - found.size() * font.lineHeight;
        for (int i = 0; i < found.size(); i++) {
            dim(graphics, font, found.get(i), card.left(), top + i * font.lineHeight);
        }
    }

    private void drawRecipe(
            GuiGraphicsExtractor graphics,
            Card card,
            CatalogueLook look,
            CatalogueState.Lookup lookup,
            KnownRecipe recipe,
            @Nullable Hit hit,
            CrtTuning crt) {
        for (int i = 0; i < recipe.cells().size(); i++) {
            Rect cell = recipeCell(card, look, recipe, i);
            boolean lit = hit != null && hit.cell().equals(cell);
            CatalogueHardware.slot(graphics, cell, lit, crt);
            ItemStack stack = cycled(recipe.cells().get(i));
            if (!stack.isEmpty()) {
                graphics.item(stack, cell.x() + look.iconInset(), cell.y() + look.iconInset());
            }
        }
        glow(graphics, font, "->", card.left() + look.arrowX(), card.gridY() + look.arrowY());
        Rect result = resultCell(card, look);
        CatalogueHardware.slot(graphics, result, true, crt);
        if (recipe.needsTable()) {
            // Over the result: made only in the crafting table's 3 x 3 grid.
            CatalogueHardware.tableIcon(
                    graphics,
                    look,
                    result.x() + (result.width() - look.tableIconSize()) / 2,
                    result.y() - look.tableIconSize() - 1);
        }
        ItemStack made = recipe.results().getFirst();
        graphics.item(made, result.x() + look.iconInset(), result.y() + look.iconInset());
        graphics.itemDecorations(font, made, result.x() + look.iconInset(), result.y() + look.iconInset());

        List<KnownRecipe> found = state.found(catalogue);
        if (found.size() > 1) {
            String key = lookup.mode() == CatalogueState.Mode.RECIPES ? "counter.recipes" : "counter.uses";
            String counter = Component.translatable("deepcharter.catalogue." + key, lookup.index() + 1, found.size())
                    .getString();
            dim(graphics, font, counter, card.right() - termWidth(font, counter), card.gridY() + look.counterY());
        }

        Map<Item, Integer> stock = stock();
        List<KnownRecipe.Need> needs = recipe.needs();
        int rows = Math.min(needs.size(), card.needRows());
        for (int i = 0; i < rows; i++) {
            KnownRecipe.Need need = needs.get(i);
            int y = card.needTop() + i * look.needRow();
            graphics.item(cycled(need.choices()), card.left(), y);
            int have = held(stock, need);
            String figures = have + "/" + need.count();
            int x = card.left() + look.needTextX();
            if (have < need.count()) {
                glow(graphics, font, figures, x, y + look.needTextY());
            } else {
                dim(graphics, font, figures, x, y + look.needTextY());
            }
        }
        if (needs.size() > rows && rows > 0) {
            int y = card.needTop() + rows * look.needRow() - look.needRow();
            String more = "+" + (needs.size() - rows);
            dim(graphics, font, more, card.right() - termWidth(font, more), y + look.needTextY());
        }
    }

    /**
     * The total materials of one craft of {@code recipe}, less what the player holds: built again only when the recipe, what the charter
     * knows or the stock changed. The stock itself is the key, not {@link Inventory#getTimesChanged}: a slot set by {@code
     * ClientboundSetPlayerInventoryPacket} or a count changed in place does not bump that.
     */
    private MaterialsTree materials(KnownRecipe recipe) {
        Map<Item, Integer> stock = stock();
        MaterialsTree built = tree;
        if (built == null || recipe != treeRecipe || catalogue != treeCatalogue || !stock.equals(treeStock)) {
            built = MaterialsTree.of(recipe, catalogue::recipesFor, stock);
            tree = built;
            treeRecipe = recipe;
            treeCatalogue = catalogue;
            treeStock = stock;
        }
        return built;
    }

    /** What the player holds, by item, as the have/need rows count it: the armour and the offhand left out. */
    private static Map<Item, Integer> stock() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return Map.of();
        }
        Map<Item, Integer> stock = new HashMap<>();
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty()) {
                stock.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        return stock;
    }

    /** How many rows of materials fit on {@code card}: from the top of the recipe grid down to the bottom of the have/need rows. */
    private static int materialRows(Card card, CatalogueLook look) {
        return Math.max(0, (card.needBottom() - card.gridY()) / look.needRow());
    }

    /** The rows of {@code tree} shown: as many as fit from the one scrolled to, the last row saying how many more when some are left. */
    private MaterialsPage materialsPage(Card card, MaterialsTree tree) {
        List<MaterialsTree.Material> all = tree.materials();
        int rows = materialRows(card, CatalogueLook.current());
        int offset = state.materialsOffset(all.size(), rows);
        int end = Math.min(all.size(), offset + rows);
        if (end < all.size()) {
            end--;
        }
        end = Math.max(offset, end);
        return new MaterialsPage(all.subList(offset, end), all.size() - end);
    }

    private static Rect materialCell(Card card, CatalogueLook look, int row) {
        return new Rect(card.left(), card.gridY() + row * look.needRow(), ICON, ICON);
    }

    /**
     * The total materials in place of the recipe: a heading where the station stands (or that the player holds
     * everything), then a row for each item, its icon and have/need, and how many are short at the right, glowing; the
     * last row says how many more the wheel shows. When the tree was cut short ({@link MaterialsTree#cut}), the heading
     * says the totals are partial, each row it did not break down is marked, and no row is dimmed as held.
     */
    private void drawMaterials(GuiGraphicsExtractor graphics, Card card, CatalogueLook look, MaterialsTree tree) {
        int width = card.right() - card.left();
        String heading = fit(font, Component.translatable(tree.headingKey()).getString(), width);
        if (tree.allHeld() || tree.cut()) {
            glow(graphics, font, heading, card.left(), card.stationY());
        } else {
            dim(graphics, font, heading, card.left(), card.stationY());
        }
        MaterialsPage page = materialsPage(card, tree);
        int textX = card.left() + look.needTextX();
        for (int i = 0; i < page.shown().size(); i++) {
            MaterialsTree.Material material = page.shown().get(i);
            Rect cell = materialCell(card, look, i);
            graphics.item(new ItemStack(material.item()), cell.x(), cell.y());
            int y = cell.y() + look.needTextY();
            String figures = material.figures();
            if (material.shortBy() == 0) {
                String fitted = fit(font, figures, card.right() - textX);
                if (tree.held(material)) {
                    dim(graphics, font, fitted, textX, y);
                } else {
                    glow(graphics, font, fitted, textX, y);
                }
                continue;
            }
            String shortBy = "-" + material.shortBy();
            int shortX = card.right() - termWidth(font, shortBy);
            glow(graphics, font, fit(font, figures, shortX - termWidth(font, " ") - textX), textX, y);
            glow(graphics, font, shortBy, shortX, y);
        }
        if (page.more() > 0) {
            String more = Component.translatable("deepcharter.catalogue.materials.more", page.more())
                    .getString();
            int y = card.gridY() + page.shown().size() * look.needRow() + look.needTextY();
            dim(graphics, font, fit(font, more, width), card.left(), y);
        }
    }

    /** The wheel over the console: through the total materials while they are shown, else through the recipes found. */
    void scroll(int direction) {
        if (state.materials()) {
            state.scrollMaterials(direction);
        } else {
            state.step(catalogue, direction);
        }
    }

    /** How many of what {@code need} takes the player holds, any of a tag counted, an older world's too. */
    private static int held(Map<Item, Integer> stock, KnownRecipe.Need need) {
        return Stream.concat(need.choices().stream(), need.older().stream())
                .map(ItemStack::getItem)
                .distinct()
                .mapToInt(item -> stock.getOrDefault(item, 0))
                .sum();
    }

    private static Rect recipeCell(Card card, CatalogueLook look, KnownRecipe recipe, int index) {
        return new Rect(
                card.left() + (index % recipe.columns()) * look.recipeCell(),
                card.gridY() + (index / recipe.columns()) * look.recipeCell(),
                look.slotSize(),
                look.slotSize());
    }

    private static Rect resultCell(Card card, CatalogueLook look) {
        return new Rect(card.left() + look.resultX(), card.gridY() + look.resultY(), look.slotSize(), look.slotSize());
    }

    /** The item of a cell that takes several (a tag) which is shown now: each in turn, so the player sees what a tag allows. */
    static ItemStack cycled(List<ItemStack> choices) {
        if (choices.isEmpty()) {
            return ItemStack.EMPTY;
        }
        List<ItemStack> shown = RecipeUnlocks.nearest(choices);
        long step = Util.getMillis() / CatalogueLook.current().cycleMillis();
        return shown.get((int) (step % shown.size()));
    }

    /** The lines of the name strip of {@code item} on {@code glass}: its whole name, on as many lines as the glass needs. */
    static List<String> stripLines(Font font, Item item, Rect glass) {
        return stripLines(font, new ItemStack(item).getHoverName().getString(), glass);
    }

    /** The lines of the name strip of an item called {@code name} on {@code glass}. */
    // lang-fit: catalogue_name
    static List<String> stripLines(Font font, String name, Rect glass) {
        CatalogueLook look = CatalogueLook.current();
        int inset = look.nameStripPad() + 1;
        return TextWrap.lines(
                text -> termWidth(font, text),
                name.toUpperCase(Locale.ROOT),
                glass.width() - 2 * look.pad() - 2 * inset);
    }

    /** How tall the name strip of {@code lines} is, with its inset above and below. */
    static int stripHeight(Font font, List<String> lines) {
        return lines.size() * font.lineHeight + 2 * (CatalogueLook.current().nameStripPad() + 1);
    }

    /**
     * The name of the hovered item in a strip of its own, where the game's purple tooltip would clash with the console. Over the cell, or
     * under it when there is no room above, and kept inside {@code glass}, off its bezel. A name wider than the glass goes on a second
     * line, and a third: it is never cut.
     */
    static void nameStrip(GuiGraphicsExtractor graphics, Font font, Rect glass, Hit hit) {
        nameStrip(graphics, font, glass, hit, stripLines(font, hit.item(), glass));
    }

    /** {@link #nameStrip} of a greyed cell: its name, and that a click says how to learn its recipe (#2261). */
    static void unknownStrip(GuiGraphicsExtractor graphics, Font font, Rect glass, Hit hit) {
        List<String> lines = new ArrayList<>(stripLines(font, hit.item(), glass));
        lines.addAll(stripLines(font, text("unknown.hover"), glass));
        nameStrip(graphics, font, glass, hit, lines);
    }

    private static void nameStrip(GuiGraphicsExtractor graphics, Font font, Rect glass, Hit hit, List<String> lines) {
        CatalogueLook look = CatalogueLook.current();
        int inset = look.nameStripPad() + 1;
        int width = lines.stream().mapToInt(line -> termWidth(font, line)).max().orElse(0) + 2 * inset;
        int height = stripHeight(font, lines);
        int left = glass.x() + look.pad();
        int x = Math.clamp(hit.cell().x(), left, Math.max(left, glass.right() - look.pad() - width));
        int y = hit.cell().y() - look.nameStripGap() - height;
        if (y < glass.y()) {
            y = hit.cell().bottom() + look.nameStripGap();
        }
        CatalogueHardware.strip(graphics, font, lines, x, y, inset);
    }

    static String text(String key) {
        return Component.translatable("deepcharter.catalogue." + key).getString();
    }
}
