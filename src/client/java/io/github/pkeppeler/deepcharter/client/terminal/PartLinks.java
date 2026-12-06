package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The parts a terminal's repair or the hangar's Mole takes, named on the screen before any press (#1944): each name is
 * marked with what the player has of it, and a click shows its recipe on the recipe console over the screen, which
 * comes back when the console closes. A window too small for the console leaves the names as text that cannot be
 * pressed, with no underline, and the tip, or the screen's own line, points to the parts catalogue.
 */
public final class PartLinks {
    /** What the player has of a part, which its mark says. */
    public enum Have {
        /** Neither in the pack nor fitted: to craft. */
        MISSING("missing"),
        /** In the player's inventory. */
        HELD("held"),
        /** Already in its slot of the terminal being repaired. */
        FITTED("fitted");

        private final String key;

        Have(String key) {
            this.key = key;
        }
    }

    private PartLinks() {}

    /**
     * A link for {@code part} at ({@code x}, {@code y}), as wide as its widest label and one line high, over {@code
     * screen}.
     */
    public static CrtButton link(Screen screen, Font font, Item part, Have have, int x, int y) {
        int width = Arrays.stream(Have.values())
                .mapToInt(each -> CrtText.width(font, label(part, each).getString()))
                .max()
                .orElseThrow();
        CrtButton link = new CrtButton(
                        x,
                        y,
                        width,
                        height(font),
                        label(part, have),
                        button -> Minecraft.getInstance()
                                .gui
                                .setScreen(new RecipeConsoleScreen(screen, part, CatalogueState.Mode.RECIPES)))
                .link();
        link.active = roomForRecipes(screen);
        return show(link, part, have);
    }

    /** Sets {@code link}'s label, narration and tip for what the player has of {@code part}; returns it. */
    public static CrtButton show(CrtButton link, Item part, Have have) {
        link.setMessage(label(part, have));
        return link.narration(
                        Component.translatable("screen.deepcharter.terminal.part.narration." + have.key, name(part)))
                .about(Component.translatable(
                        "screen.deepcharter.terminal.about.part_" + have.key + (link.active ? "" : "_no_room")));
    }

    /** Whether {@code screen} has room for the recipe console over it, which is when the links can be pressed. */
    public static boolean roomForRecipes(Screen screen) {
        return RecipeConsoleScreen.fits(screen.width, screen.height);
    }

    /** One line of the screen's font: the height of a link. */
    public static int height(Font font) {
        return font.lineHeight + 2;
    }

    /** Whether the player at this client holds {@code part} anywhere in their inventory, as the server counts it. */
    public static boolean held(Item part) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.getInventory().countItem(part) > 0;
    }

    private static Component label(Item part, Have have) {
        return Component.translatable(
                "screen.deepcharter.terminal.part." + have.key, name(part).toUpperCase(Locale.ROOT));
    }

    private static String name(Item part) {
        return new ItemStack(part).getHoverName().getString();
    }
}
