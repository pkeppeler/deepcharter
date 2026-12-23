package io.github.pkeppeler.deepcharter.handbook;

import com.mojang.serialization.Codec;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;

/**
 * Where a step is done, for the objective line's arrow (ADR 0208). {@link ObjectiveLine} finds each one in the world;
 * a new place is a constant here and its case there.
 */
public enum ObjectivePlace implements StringRepresentable {
    CONTRACT_TERMINAL,
    FUSE_RACK,
    BREAKER,
    /** The player's own Mole: the pod, or where it was last seen while it is not loaded. */
    MOLE,
    DIG_YARD,
    TOWN,
    ORE_PROCESSOR,
    UPGRADE_TERMINAL,
    FUEL_PUMP,
    REPAIR_STATION,
    HANGAR;

    public static final Codec<ObjectivePlace> CODEC = StringRepresentable.fromEnum(ObjectivePlace::values);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
