package io.github.pkeppeler.deepcharter.client.ui;

import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * One row of the waypoint list: the player's wrecked Mole, which the game marks (#2262), a place of their own (#2289),
 * or one a crewmate shares (#2290). It says itself what can be done with it.
 *
 * @param name what it is
 * @param colour its icon's colour, ARGB
 * @param shape its icon's shape
 * @param target where it is from the player; empty in a level it cannot be told from
 * @param shown whether it is drawn in the world and on the map
 * @param followed whether it is the one with the line under the objective
 * @param shared whether it is the player's own and their crew sees it
 * @param toggle asks for it to be hidden, or shown again
 * @param follow gives it the line, or takes the line back when it has it
 * @param keep takes a copy of a crewmate's, which is followed only as the player's own; empty for every other row
 * @param edit opens the screen that renames or removes it, over the given one; empty when the player may do neither
 */
public record WaypointRow(
        Component name,
        int colour,
        PlaceMarker.Shape shape,
        Optional<PlaceMarker.Target> target,
        boolean shown,
        boolean followed,
        boolean shared,
        Runnable toggle,
        Runnable follow,
        Optional<Keep> keep,
        Optional<Consumer<Screen>> edit) {
    /**
     * What KEEP does, and whose the row is.
     *
     * @param waypoint the waypoint's own name, which the row's has before its owner's
     * @param owner the crewmate's name
     * @param room whether the player has room for one more
     * @param kept whether they have a copy already
     */
    public record Keep(String waypoint, String owner, boolean room, boolean kept, Runnable take) {
        /** Whether pressing it does something. */
        public boolean active() {
            return room && !kept;
        }
    }
}
