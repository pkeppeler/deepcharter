package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.gen.StrataPrefill;
import java.util.Objects;
import net.minecraft.core.Holder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import org.jspecify.annotations.Nullable;

/**
 * Study of #233, throwaway: which sections the noise fill makes of its default block whole. DEEPCHARTER_WHOLE_ROCK is
 * {@code rows}, the unbuilt depth of the campaign, or {@code solid}, every section whose densities are all solid and in
 * whose rows no strata are laid. {@code mix} gives each chunk one of {@link #ARMS} by its place, so that one run times
 * them side by side; DEEPCHARTER_WHOLE_TURN shifts which chunk gets which.
 */
public final class WholeRock {
    private static final @Nullable String FORM = System.getenv("DEEPCHARTER_WHOLE_ROCK");
    public static final boolean ON = FORM != null;
    /** The two that change nothing show what the sorting by place alone does. */
    private static final String[] ARMS = {"off", "rows", "solid", "off_again"};

    private static final int TURN = Integer.parseInt(System.getenv().getOrDefault("DEEPCHARTER_WHOLE_TURN", "0"));
    /** The measured world's, for whole sections of rock. */
    public static volatile @Nullable PalettedContainerFactory factory;

    private WholeRock() {}

    private static @Nullable String form(ChunkAccess chunk) {
        if (!Objects.equals(FORM, "mix")) {
            return FORM;
        }
        return ARMS[Math.floorMod(chunk.getPos().x() + 2 * chunk.getPos().z() + TURN, ARMS.length)];
    }

    /** The stage's name, with the chunk's form in a run that mixes them. */
    public static String stage(String name, ChunkAccess chunk) {
        return Objects.equals(FORM, "mix") ? name + "@" + form(chunk) : name;
    }

    public static boolean @Nullable [] write(
            Holder<NoiseGeneratorSettings> settings,
            ChunkAccess chunk,
            DensityVolume volume,
            ScopedDensityBuffer density) {
        PalettedContainerFactory containers = factory;
        String form = form(chunk);
        if (containers == null || form == null || form.startsWith("off")) {
            return null;
        }
        boolean rows = form.equals("rows");
        BlockState rock = settings.value().defaultBlock();
        LevelChunkSection[] sections = chunk.getSections();
        boolean[] whole = new boolean[sections.length];
        StrataPrefill strata = StrataPrefill.of(settings);
        int made = 0;
        for (int i = 0; i < sections.length; i++) {
            int bottom = chunk.getSectionYFromSectionIndex(i) * 16;
            whole[i] = rows
                    ? strata != null && bottom >= CampaignBands.UNBUILT.minY() && bottom <= CampaignBands.UNBUILT.maxY()
                    : !hasStrata(strata, bottom) && isSolid(volume, density, bottom - volume.minBlockY());
            if (whole[i]) {
                sections[i] = new LevelChunkSection(
                        new PalettedContainer<>(rock, containers.blockStatesStrategy()), sections[i].getBiomes());
                made++;
                if (!rows) {
                    raise(chunk, bottom + 15, rock);
                }
            }
        }
        StageClock.count("rock.whole", made);
        return whole;
    }

    /**
     * The heightmaps the fill keeps by each block: a section's top row may be its column's top, where the surface pass
     * starts. The unbuilt depth's never is.
     */
    private static void raise(ChunkAccess chunk, int y, BlockState rock) {
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                floor.update(x, y, z, rock);
                surface.update(x, y, z, rock);
            }
        }
    }

    private static boolean hasStrata(@Nullable StrataPrefill strata, int bottom) {
        if (strata == null) {
            return false;
        }
        for (int row = 0; row < 16; row++) {
            if (strata.at(0, bottom + row, 0) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSolid(DensityVolume volume, ScopedDensityBuffer density, int from) {
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int index = volume.indexUnchecked(x, from, z);
                for (int row = 0; row < 16; row++) {
                    if (!(density.get(index + row) > 0)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
