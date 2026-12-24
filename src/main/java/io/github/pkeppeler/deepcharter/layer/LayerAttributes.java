package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.AttributeRange;
import net.minecraft.world.attribute.AttributeTypes;
import net.minecraft.world.attribute.EnvironmentAttribute;

/** The environment attributes of our own that a biome sets. */
public final class LayerAttributes {
    /**
     * How much of night vision's brightening of the air fog a place keeps (#1201, ADR 0248): 1, vanilla's, where no
     * biome says, and 0 in every biome under the surface, so night vision lights the rock and leaves the dark dark.
     * The camera blends it over the biomes as it blends the fog's colour, so no edge snaps.
     */
    public static final EnvironmentAttribute<Float> NIGHT_VISION_FOG_LIFT = Registry.register(
            BuiltInRegistries.ENVIRONMENT_ATTRIBUTE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "visual/night_vision_fog_lift"),
            EnvironmentAttribute.builder(AttributeTypes.FLOAT)
                    .defaultValue(1f)
                    .valueRange(AttributeRange.UNIT_FLOAT)
                    .spatiallyInterpolated()
                    .syncable()
                    .build());

    private LayerAttributes() {}

    /** Loads the class, which registers the attributes before a biome that names one is read. */
    static void register() {}
}
