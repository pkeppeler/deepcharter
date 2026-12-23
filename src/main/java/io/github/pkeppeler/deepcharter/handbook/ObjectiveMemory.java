package io.github.pkeppeler.deepcharter.handbook;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Optional;
import java.util.function.UnaryOperator;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.player.Player;

/**
 * What the objective line keeps about one player (ADR 0208). The player attachment
 * {@link HandbookRegistry#OBJECTIVE_MEMORY}: saved with the player and kept on death, so it holds over a relog.
 *
 * @param hidden  the line is hidden, until the dismiss key shows it again
 * @param flown   this player has flown a pod, so is no longer told how
 * @param drilled this player has drilled with a pod, likewise
 * @param moleAt  where their Mole was last seen loaded, for when it is not
 */
public record ObjectiveMemory(boolean hidden, boolean flown, boolean drilled, Optional<GlobalPos> moleAt) {
    public static final int VERSION = 1;
    public static final ObjectiveMemory DEFAULT = new ObjectiveMemory(false, false, false, Optional.empty());
    public static final MapCodec<ObjectiveMemory> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.BOOL.fieldOf("hidden").forGetter(ObjectiveMemory::hidden),
                    Codec.BOOL.fieldOf("flown").forGetter(ObjectiveMemory::flown),
                    Codec.BOOL.fieldOf("drilled").forGetter(ObjectiveMemory::drilled),
                    GlobalPos.CODEC.optionalFieldOf("mole_at").forGetter(ObjectiveMemory::moleAt))
            .apply(instance, ObjectiveMemory::new));
    /** The disk codec of the attachment, which never fails to decode. */
    public static final Codec<Versioned<ObjectiveMemory>> CODEC = Versioned.codec(VERSION, BODY);

    /** What is kept for {@code player}; the default while it cannot be read (logged once). Never throws. */
    public static ObjectiveMemory of(Player player) {
        return Versioned.readable(player, HandbookRegistry.OBJECTIVE_MEMORY).orElse(DEFAULT);
    }

    /** Changes what is kept for {@code player}. Does nothing to what cannot be read. */
    public static void change(Player player, UnaryOperator<ObjectiveMemory> change) {
        ObjectiveMemory old = of(player);
        ObjectiveMemory next = change.apply(old);
        if (!next.equals(old)
                && Versioned.readable(player, HandbookRegistry.OBJECTIVE_MEMORY).isPresent()) {
            Versioned.modifyOrThrow(player, HandbookRegistry.OBJECTIVE_MEMORY, _ -> next);
        }
    }

    public ObjectiveMemory withHidden(boolean value) {
        return new ObjectiveMemory(value, flown, drilled, moleAt);
    }

    public ObjectiveMemory withFlown() {
        return new ObjectiveMemory(hidden, true, drilled, moleAt);
    }

    public ObjectiveMemory withDrilled() {
        return new ObjectiveMemory(hidden, flown, true, moleAt);
    }

    public ObjectiveMemory withMoleAt(GlobalPos where) {
        return new ObjectiveMemory(hidden, flown, drilled, Optional.of(where));
    }
}
