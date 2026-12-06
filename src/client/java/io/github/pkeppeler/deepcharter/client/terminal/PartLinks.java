package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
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
 * marked when the player holds the part, and a click shows its recipe on the recipe console over the screen, which
 * comes back when the console closes. A window too small for the console leaves the names as text that cannot be
 * pressed, and the tip says so.
 */
public final class PartLinks {
    private PartLinks() {}

    /**
     * A link for {@code part} at ({@code x}, {@code y}), as wide as its label can be and one line high, over {@code
     * screen}. {@code held} marks it: bright, with a cross in its box.
     */
    public static CrtButton link(Screen screen, Font font, Item part, boolean held, int x, int y) {
        int width = Math.max(
                CrtText.width(font, label(part, true).getString()),
                CrtText.width(font, label(part, false).getString()));
        CrtButton link = new CrtButton(
                        x,
                        y,
                        width,
                        height(font),
                        label(part, held),
                        button -> Minecraft.getInstance()
                                .gui
                                .setScreen(new RecipeConsoleScreen(screen, part, CatalogueState.Mode.RECIPES)))
                .link();
        link.active = RecipeConsoleScreen.fits(screen.width, screen.height);
        return show(link, part, held);
    }

    /** Sets {@code link}'s label, mark and tip for whether the player holds {@code part}; returns it. */
    public static CrtButton show(CrtButton link, Item part, boolean held) {
        link.setMessage(label(part, held));
        String tip = "screen.deepcharter.terminal.about.part_" + (held ? "held" : "missing")
                + (link.active ? "" : "_no_room");
        return link.marked(held).about(Component.translatable(tip));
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

    private static Component label(Item part, boolean held) {
        return Component.translatable(
                "screen.deepcharter.terminal.part." + (held ? "held" : "missing"),
                new ItemStack(part).getHoverName().getString().toUpperCase(Locale.ROOT));
    }
}
