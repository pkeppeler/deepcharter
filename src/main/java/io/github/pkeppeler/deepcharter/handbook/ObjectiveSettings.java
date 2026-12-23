package io.github.pkeppeler.deepcharter.handbook;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Optional;
import net.minecraft.world.entity.player.Player;

/**
 * How one player has hidden their objective line (ADR 0208). The player attachment
 * {@link HandbookRegistry#OBJECTIVE_SETTINGS}: saved with the player and kept on death, so it holds over a relog.
 *
 * @param off    the line is hidden for good, until the player turns it on again
 * @param hidden the line, by its lang key, that the dismiss key hid: the next different line shows itself
 */
public record ObjectiveSettings(boolean off, Optional<String> hidden) {
    public static final int VERSION = 1;
    public static final ObjectiveSettings DEFAULT = new ObjectiveSettings(false, Optional.empty());
    public static final MapCodec<ObjectiveSettings> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.BOOL.fieldOf("off").forGetter(ObjectiveSettings::off),
                    Codec.STRING.optionalFieldOf("hidden").forGetter(ObjectiveSettings::hidden))
            .apply(instance, ObjectiveSettings::new));
    /** The disk codec of the attachment, which never fails to decode. */
    public static final Codec<Versioned<ObjectiveSettings>> CODEC = Versioned.codec(VERSION, BODY);

    /** What {@code player} chose; the default while it cannot be read (logged once). Never throws. */
    public static ObjectiveSettings of(Player player) {
        return Versioned.readable(player, HandbookRegistry.OBJECTIVE_SETTINGS).orElse(DEFAULT);
    }

    /** Hides the line for good, or brings it back with nothing hidden. Does nothing to unreadable settings. */
    public static void setOff(Player player, boolean off) {
        store(player, new ObjectiveSettings(off, Optional.empty()));
    }

    static void store(Player player, ObjectiveSettings settings) {
        if (Versioned.readable(player, HandbookRegistry.OBJECTIVE_SETTINGS).isPresent()) {
            Versioned.modifyOrThrow(player, HandbookRegistry.OBJECTIVE_SETTINGS, old -> settings);
        }
    }
}
