package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;

/**
 * The blocks of the crashed supply lander and the derrick mast beside it (#471), which tools/colony/lander.py builds in
 * the salvage yard. Unlike the colony kit they break by hand, into salvage and never into themselves, so none has an
 * item. Breaking one takes a panel of them, and what the rest no longer holds up falls ({@link LanderFall}).
 */
public final class LanderBlocks {
    /** A lit window's light: enough to show the hull round it. */
    private static final int PORTHOLE_LIGHT = 7;

    /** The cargo bay's lamp. */
    private static final int LAMP_LIGHT = 13;

    /** What a hull block shows. */
    enum Look implements StringRepresentable {
        PALE,
        RED,
        SOOTY,
        SCORCHED,
        HAZARD,
        FRAME,
        PORTHOLE,
        LAMP;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        private int light() {
            return switch (this) {
                case PORTHOLE -> PORTHOLE_LIGHT;
                case LAMP -> LAMP_LIGHT;
                case PALE, RED, SOOTY, SCORCHED, HAZARD, FRAME -> 0;
            };
        }
    }

    public static final Block HULL = register(
            "lander_hull",
            SoundType.METAL,
            2.0F,
            properties -> new LanderBlock.Hull(properties.lightLevel(
                    state -> state.getValue(LanderBlock.Hull.LOOK).light())));

    public static final Block STRUT = register(
            "lander_strut", SoundType.METAL, 1.5F, properties -> new LanderStrutBlock(properties.noOcclusion()));

    public static final Block CANOPY = register(
            "lander_canopy", SoundType.WOOL, 0.8F, properties -> new LanderBlock.Canopy(properties.noOcclusion()));

    private LanderBlocks() {}

    /** Loads the class, which registers the blocks. */
    static void register() {}

    /** Whether {@code state} is a block of the lander or the mast. */
    public static boolean is(BlockState state) {
        return state.getBlock() instanceof LanderBlock;
    }

    static boolean isLamp(BlockState state) {
        return state.is(HULL) && state.getValue(LanderBlock.Hull.LOOK) == Look.LAMP;
    }

    /** Has what lost its hold this tick come down now, and not at the tick's end. */
    // test-seam: CrashedLanderTest puts a crash site in the world's data for one tick, and a fall reads it at the end
    public static void settle(MinecraftServer server) {
        LanderFall.settle(server);
    }

    private static Block register(
            String path, SoundType sound, float strength, Function<BlockBehaviour.Properties, Block> factory) {
        ResourceKey<Block> key =
                ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
        return Registry.register(
                BuiltInRegistries.BLOCK,
                key,
                factory.apply(BlockBehaviour.Properties.of()
                        .setId(key)
                        .strength(strength)
                        // A piston would leave a lamp or a window in the air.
                        .pushReaction(PushReaction.IMMOVEABLE)
                        .sound(sound)));
    }
}
