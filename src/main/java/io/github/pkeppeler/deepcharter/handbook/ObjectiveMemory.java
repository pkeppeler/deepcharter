package io.github.pkeppeler.deepcharter.handbook;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * What the objective line keeps about one player (ADR 0208). The player attachment
 * {@link HandbookRegistry#OBJECTIVE_MEMORY}: saved with the player and kept on death, so it holds over a relog.
 *
 * @param hidden  the line is hidden, until the dismiss key shows it again
 * @param flown   this player has flown a pod, so is no longer told how
 * @param drilled this player has drilled with a pod, likewise
 * @param moleAt     where their Mole was last seen loaded, for when it is not
 * @param walked     this player has walked, so is no longer told which keys do
 * @param walkFrom   where they stood when first looked at, until they have walked
 * @param toldOfTug  this player has been told the hangar sells a tug, for the wreck they have now
 * @param scannedMole the Mole of theirs that was last seen with a working scanner, or bare in a charter with one on a
 *     bigger pod
 */
public record ObjectiveMemory(
        boolean hidden,
        boolean flown,
        boolean drilled,
        Optional<GlobalPos> moleAt,
        boolean walked,
        Optional<GlobalPos> walkFrom,
        boolean toldOfTug,
        Optional<UUID> scannedMole) {
    public static final int VERSION = 2;
    public static final ObjectiveMemory DEFAULT = new ObjectiveMemory(
            false, false, false, Optional.empty(), false, Optional.empty(), false, Optional.empty());
    public static final MapCodec<ObjectiveMemory> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.BOOL.fieldOf("hidden").forGetter(ObjectiveMemory::hidden),
                    Codec.BOOL.fieldOf("flown").forGetter(ObjectiveMemory::flown),
                    Codec.BOOL.fieldOf("drilled").forGetter(ObjectiveMemory::drilled),
                    GlobalPos.CODEC.optionalFieldOf("mole_at").forGetter(ObjectiveMemory::moleAt),
                    Codec.BOOL.fieldOf("walked").forGetter(ObjectiveMemory::walked),
                    GlobalPos.CODEC.optionalFieldOf("walk_from").forGetter(ObjectiveMemory::walkFrom),
                    Codec.BOOL.fieldOf("told_of_tug").forGetter(ObjectiveMemory::toldOfTug),
                    UUIDUtil.CODEC.optionalFieldOf("scanned_mole").forGetter(ObjectiveMemory::scannedMole))
            .apply(instance, ObjectiveMemory::new));
    /** Version 1, from before the walking line: whoever saved it has walked. */
    private static final MapCodec<ObjectiveMemory> BODY_1 = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.BOOL.fieldOf("hidden").forGetter(ObjectiveMemory::hidden),
                    Codec.BOOL.fieldOf("flown").forGetter(ObjectiveMemory::flown),
                    Codec.BOOL.fieldOf("drilled").forGetter(ObjectiveMemory::drilled),
                    GlobalPos.CODEC.optionalFieldOf("mole_at").forGetter(ObjectiveMemory::moleAt))
            .apply(
                    instance,
                    (hidden, flown, drilled, moleAt) -> new ObjectiveMemory(
                            hidden, flown, drilled, moleAt, true, Optional.empty(), false, Optional.empty())));
    /** The disk codec of the attachment, which never fails to decode. */
    public static final Codec<Versioned<ObjectiveMemory>> CODEC = Versioned.codec(VERSION, BODY, Map.of(1, BODY_1));

    /** What is kept for {@code player}; the default while it cannot be read (logged once). Never throws. */
    public static ObjectiveMemory of(Player player) {
        return readable(player).orElse(DEFAULT);
    }

    /** What is kept for {@code player}; empty while it cannot be read. Never throws. */
    public static Optional<ObjectiveMemory> readable(Player player) {
        return Versioned.readable(player, HandbookRegistry.OBJECTIVE_MEMORY);
    }

    /** Changes what is kept for {@code player}. Does nothing to what cannot be read. */
    public static void change(Player player, UnaryOperator<ObjectiveMemory> change) {
        ObjectiveMemory old = of(player);
        ObjectiveMemory next = change.apply(old);
        if (!next.equals(old) && readable(player).isPresent()) {
            Versioned.modifyOrThrow(player, HandbookRegistry.OBJECTIVE_MEMORY, _ -> next);
        }
    }

    /**
     * Records that {@code player} can walk, fly and drill, and that {@code mole}, theirs, is bare on purpose: they
     * start late (#2345). Throws on data it cannot read, as every explicit change does.
     */
    public static void practised(ServerPlayer player, Optional<UUID> mole) {
        Versioned.modifyOrThrow(
                player,
                HandbookRegistry.OBJECTIVE_MEMORY,
                kept -> kept.withWalked().withFlown().withDrilled().withScannedMole(mole.or(kept::scannedMole)));
    }

    public ObjectiveMemory withHidden(boolean value) {
        return new ObjectiveMemory(value, flown, drilled, moleAt, walked, walkFrom, toldOfTug, scannedMole);
    }

    public ObjectiveMemory withFlown() {
        return new ObjectiveMemory(hidden, true, drilled, moleAt, walked, walkFrom, toldOfTug, scannedMole);
    }

    public ObjectiveMemory withDrilled() {
        return new ObjectiveMemory(hidden, flown, true, moleAt, walked, walkFrom, toldOfTug, scannedMole);
    }

    public ObjectiveMemory withMoleAt(GlobalPos where) {
        return new ObjectiveMemory(
                hidden, flown, drilled, Optional.of(where), walked, walkFrom, toldOfTug, scannedMole);
    }

    public ObjectiveMemory withWalked() {
        return new ObjectiveMemory(hidden, flown, drilled, moleAt, true, Optional.empty(), toldOfTug, scannedMole);
    }

    public ObjectiveMemory withWalkFrom(GlobalPos where) {
        return new ObjectiveMemory(hidden, flown, drilled, moleAt, walked, Optional.of(where), toldOfTug, scannedMole);
    }

    public ObjectiveMemory withToldOfTug(boolean value) {
        return new ObjectiveMemory(hidden, flown, drilled, moleAt, walked, walkFrom, value, scannedMole);
    }

    public ObjectiveMemory withScannedMole(Optional<UUID> pod) {
        return new ObjectiveMemory(hidden, flown, drilled, moleAt, walked, walkFrom, toldOfTug, pod);
    }
}
