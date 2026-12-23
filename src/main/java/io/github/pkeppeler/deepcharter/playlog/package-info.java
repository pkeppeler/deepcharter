/**
 * The play log (#2317): one JSON line for each dive, purchase, loss and way back, in the world's own folder, read by
 * {@code tools/playlog.py} to correct the balance model. Nothing here is sent anywhere or shown to a player, and no
 * line holds a name or a UUID (ADR 0231).
 */
@NullMarked
package io.github.pkeppeler.deepcharter.playlog;

import org.jspecify.annotations.NullMarked;
