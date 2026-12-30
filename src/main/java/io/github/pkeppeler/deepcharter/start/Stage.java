package io.github.pkeppeler.deepcharter.start;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.layer.Zones;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;

/**
 * The stages a new world can start at. The id is saved, and names the stage in the command, the kit file, the play log
 * and the lang file.
 */
public enum Stage implements StringRepresentable {
    /** The Mole is as good as it gets, and the next dive breaches into layer 2. */
    LAYER_2("layer_2", 2, false),
    /** Layer 2 is dug to its bottom zone and the first Prospector is found, not towed. */
    WRECK_FOUND("wreck_found", 2, true),
    /** The first Prospector is about to breach into layer 3. */
    LAYER_3("layer_3", 3, false),
    /** The Badger is about to breach into layer 4. */
    LAYER_4("layer_4", 4, false),
    /** Layer 4 is dug to its bottom zone, where the Lymphium lies, so nobody has restored a Hauler yet. */
    LAYER_4_BOTTOM("layer_4_bottom", 4, true),
    /** The Hauler is about to breach into layer 5. */
    LAYER_5("layer_5", 5, false),
    /** The Hauler, with the radiator that hot rock asks for, is about to breach into layer 6. */
    LAYER_6("layer_6", 6, false),
    /** The Hauler, with the breach brace that the beat asks for, is about to breach into layer 7. */
    LAYER_7("layer_7", 7, false);

    public static final Codec<Stage> CODEC = StringRepresentable.fromEnum(Stage::values);

    private final String id;
    private final int layer;
    private final boolean bottom;

    Stage(String id, int layer, boolean bottom) {
        this.id = id;
        this.layer = layer;
        this.bottom = bottom;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    /** The layer the next dive works, from 1. The crew has been through every layer above it. */
    public int layer() {
        return layer;
    }

    /** Whether the crew has been in {@link #layer} already, down to its bottom zone. */
    public boolean bottom() {
        return bottom;
    }

    /** The zone of {@link #layer} the next dive works, 0 at the top. The crew has been through every zone above it. */
    public int zone() {
        return bottom ? Zones.count(layer) - 1 : 0;
    }

    public Component title() {
        return Component.translatable("deepcharter.start.stage." + id);
    }
}
