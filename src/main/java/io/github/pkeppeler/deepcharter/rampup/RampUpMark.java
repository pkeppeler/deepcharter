package io.github.pkeppeler.deepcharter.rampup;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/**
 * The steps of a player's opening that are timed, each once. This is the one place that says what each mark means; {@link
 * RampUp} listens for them. The names are saved in the world, so they never change.
 */
public enum RampUpMark implements StringRepresentable {
    /** The player first pilots a pod, any chassis. A passenger does not get it. */
    POD("pod"),
    /** A pod's drill first breaks rock while the player pilots it. Hand tools and charges do not count. */
    DIG("dig"),
    /** The first sale at an ore processor that the player makes: a cargo or pack sale, or a delivered work order. */
    SALE("sale"),
    /** The first part the player buys at the upgrade terminal. */
    UPGRADE("upgrade"),
    /**
     * The player is first aboard a pod, in any seat, in a layer. The surface's rock holds no ore (ADR 0047), so the first
     * dive for a haul is the one that reaches layer 1; a scoop out of the dig yard does not count.
     */
    DIVE("dive");

    static final Codec<RampUpMark> CODEC = StringRepresentable.fromEnum(RampUpMark::values);

    private final String id;

    RampUpMark(String id) {
        this.id = id;
    }

    @Override
    public String getSerializedName() {
        return id;
    }
}
