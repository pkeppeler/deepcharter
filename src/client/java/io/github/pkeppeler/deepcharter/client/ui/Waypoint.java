package io.github.pkeppeler.deepcharter.client.ui;

import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * One row of the waypoint list (#2262). Today the game makes the only one, the player's wrecked Mole; #2289 adds the
 * player's own.
 *
 * @param name what it is
 * @param colour its icon's colour, ARGB
 * @param shape its icon's shape
 * @param target where it is from the player; empty in a level it cannot be told from
 * @param canRename whether the player may rename it
 * @param canRemove whether the player may remove it
 * @param shown whether its marker and line are drawn
 * @param followed whether it is the one with the line under the objective
 * @param toggle asks for it to be hidden, or shown again
 */
public record Waypoint(
        Component name,
        int colour,
        PlaceMarker.Shape shape,
        Optional<PlaceMarker.Target> target,
        boolean canRename,
        boolean canRemove,
        boolean shown,
        boolean followed,
        Runnable toggle) {}
