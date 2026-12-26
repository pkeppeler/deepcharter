package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.sound.phonograph.PhonographRegistry;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;

/**
 * The Prospector wreck sites ({@link StructureKind#WRECK}, #1678): the scar a Prospector cut when it broke through the
 * roof of Prospector's Run and skidded to a stop, drawn with the site (ADR 0025, ADR 0027), and the unowned Prospector
 * at hull 0 that lies in it. The one at the site nearest the Conduit is PROSPECTOR-0002, with one lamp still burning
 * and Note N10. Any charter may tow a wreck nobody owns to the hangar and restore it.
 *
 * <p>The site in its own coordinates ({@code u} along the skid, the pod at the origin facing {@code +u}):
 *
 * <ul>
 * <li>a low cave, {@value #HALF_U} by {@value #HALF_V} blocks from the middle, whose roof rises from 4 blocks at the
 *     edge to 9 over the pod, with a chimney where the pod came through ({@link #BREACH_U}); <li>the rail line it fell
 *     across, cut where it fell, and the furrow it ploughed from there to the pod: scorched rock between ridges of
 *     rubble, torn rails thrown aside; <li>the bank of rubble it stopped against, and the four lamps the crash shook
 *     loose round it, dark; <li>its hold split open on the {@code +v} side: ore it was carrying and the Company's steel
 *     crates ({@link CaveCrateBlock}); <li>on the {@code -v} side the camp the crew made while they waited: a prop
 *     under the cracked roof with the foreman's notice (N11) at its foot, a lunch pail on a cold fire's scorch, two
 *     bedrolls and the crew's locker ({@code loot_table/chests/wreck_locker.json}); <li>torn hull plate and grating
 *     over the rest of the floor.
 * </ul>
 *
 * Only PROSPECTOR-0002's site is lit ({@link #light}): an ordinary site is dark until a lamp comes in.
 */
final class ProspectorWrecks {
    /**
     * The name the nearest wreck carries for display; the lore mark ({@link PodComponents#markLore}) is what the
     * restore reads.
     */
    static final String FAMOUS_NAME = Serials.FAMOUS_PROSPECTOR;

    /** Blocks from the pod to the end of the scar along the skid. */
    static final int HALF_U = 20;

    /** Blocks from the pod to the side of the scar. */
    static final int HALF_V = 9;

    /** Blocks of hollow over the pod, the highest point of the roof. */
    static final int HEIGHT = 9;

    /** Where along the skid the pod came through the roof. */
    private static final int BREACH_U = -14;

    /** The foreman's notice, nailed to the camp's prop: "not to follow Long-Term Staff into unlit workings". */
    private static final int CAMP_NOTE = 11;

    /** Ines's log, on the table by PROSPECTOR-0002. */
    private static final int FAMOUS_NOTE = 10;

    /** The lowest roof, at the edge of the scar. */
    private static final int EDGE_ROOF = 3;

    /** The prop that holds the cracked roof over the camp, and the notice nailed to it. */
    private static final int PROP_U = -6;

    private static final int PROP_V = -6;

    /** The crew's locker, at the camp. */
    private static final int LOCKER_U = 3;

    private static final int LOCKER_V = -6;

    /** The crew's locker: what the crew left, and the hold's best (#1678, #1679). */
    private static final ResourceKey<LootTable> WRECK_LOCKER = ResourceKey.create(
            Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "chests/wreck_locker"));

    /** The lamps the crash shook loose, one at each corner of the pod. */
    private static final int[][] LAMPS = {{3, 2}, {3, -2}, {-3, -2}, {-3, 2}};

    /** Where the hold's ore lies spilled, each block there on a roll. */
    private static final int[][] SPILLED_ORE = {{-2, 4}, {-3, 5}, {-4, 3}, {-5, 4}, {-6, 5}, {-4, 6}, {-7, 3}};

    private ProspectorWrecks() {}

    /** Draws the site in its own coordinates; the pod is placed after, by {@link #place}. */
    static void draw(StructurePlan p) {
        carve(p);
        furrow(p);
        breach(p);
        bank(p);
        hold(p);
        camp(p);
        plating(p);
        for (int[] lamp : LAMPS) {
            p.set(
                    lamp[0],
                    0,
                    lamp[1],
                    LayerBlocks.WRECK_LAMP.defaultBlockState().setValue(TextureProperties.ACTIVE, false));
        }
    }

    /**
     * The highest row of hollow at {@code (u, v)}, or -1 where the scar does not reach: an oval whose roof falls from
     * {@link #HEIGHT} over the pod to {@link #EDGE_ROOF} at the rim, with a ragged rim and roof, and the chimney the
     * pod came down.
     */
    private static int roofAt(StructurePlan p, int u, int v) {
        double reach = sq(u / (HALF_U + 0.5)) + sq(v / (HALF_V + 0.5));
        if (reach > 1 || (reach > 0.8 && p.roll(u, -1, v, 0.35))) {
            return -1;
        }
        if (sq(u - BREACH_U) + sq(v) <= 4) {
            return HEIGHT - 1;
        }
        int top = (int) Math.round(HEIGHT - 1 - (HEIGHT - 1 - EDGE_ROOF) * reach);
        return p.roll(u, HEIGHT, v, 0.3) ? top - 1 : top;
    }

    private static double sq(double x) {
        return x * x;
    }

    /** The hollow, and its floor of the layer's rock. */
    private static void carve(StructurePlan p) {
        BlockState floor = LayerBlocks.GREEN_SHALE.defaultBlockState();
        for (int u = -HALF_U; u <= HALF_U; u++) {
            for (int v = -HALF_V; v <= HALF_V; v++) {
                int top = roofAt(p, u, v);
                if (top >= 0) {
                    p.air(u, 0, v, u, top, v);
                    p.set(u, -1, v, floor);
                }
            }
        }
    }

    /**
     * The rail line across the scar, cut where the pod came down, and the furrow from there to the pod: scorched rock
     * between ridges of rubble, with the torn rails thrown onto the floor beside it.
     */
    private static void furrow(StructurePlan p) {
        BlockState rubble = LayerBlocks.GREEN_SHALE_RUBBLE.defaultBlockState();
        for (int u = -HALF_U; u <= 2; u++) {
            for (int v = -3; v <= 3; v++) {
                if (roofAt(p, u, v) < 0) {
                    continue;
                }
                int side = Math.abs(v);
                boolean scorched = u >= BREACH_U ? side <= 1 : side == 0 && p.roll(u, -1, v, 0.2);
                if (scorched || (Math.abs(u) <= 2 && side <= 2)) {
                    p.set(u, -1, v, Blocks.BLACKSTONE.defaultBlockState());
                }
                if (u < BREACH_U || u > -3) {
                    continue;
                }
                if (side == 2 && p.roll(u, 0, v, 0.55)) {
                    p.set(u, 0, v, rubble);
                }
                if (side == 3 && p.roll(u, 0, v, 0.3)) {
                    p.set(u, 0, v, rubble);
                    if (p.roll(u, 1, v, 0.35)) {
                        p.set(u, 1, v, rubble);
                    }
                }
            }
        }
        for (int u = -HALF_U; u < BREACH_U - 3; u++) {
            if (roofAt(p, u, 0) >= 0 && !p.roll(u, 0, 0, 0.15)) {
                p.set(u, 0, 0, p.railAlongU());
            }
        }
        for (int[] torn : new int[][] {{-11, 4}, {-8, -4}, {-6, 4}}) {
            p.set(torn[0], 0, torn[1], p.railAlongU());
        }
    }

    /** The roof the pod broke through, fallen in a heap under the chimney, and a torn cable hanging from it. */
    private static void breach(StructurePlan p) {
        BlockState rubble = LayerBlocks.GREEN_SHALE_RUBBLE.defaultBlockState();
        for (int u = BREACH_U - 3; u <= BREACH_U + 3; u++) {
            for (int v = -3; v <= 3; v++) {
                int heap = 3 - (int) Math.round(Math.sqrt(sq(u - BREACH_U) + sq(v)));
                for (int y = 0; y < heap; y++) {
                    p.set(u, y, v, p.roll(u, y, v, 0.2) ? Blocks.BLACKSTONE.defaultBlockState() : rubble);
                }
            }
        }
        for (int y = HEIGHT - 1; y >= HEIGHT - 4; y--) {
            p.set(BREACH_U + 1, y, 1, Blocks.IRON_CHAIN.defaultBlockState());
        }
        for (int y = HEIGHT - 1; y >= HEIGHT - 3; y--) {
            p.set(BREACH_U - 1, y, -1, Blocks.IRON_CHAIN.defaultBlockState());
        }
    }

    /**
     * The bank of rubble the pod ploughed up ahead of it and stopped against: 3 high at its foot, falling away from it.
     */
    private static void bank(StructurePlan p) {
        BlockState rubble = LayerBlocks.GREEN_SHALE_RUBBLE.defaultBlockState();
        for (int u = 4; u <= 8; u++) {
            for (int v = -4; v <= 4; v++) {
                int heap = 3 - (Math.abs(v) >= 3 ? 1 : 0) - Math.max(0, u - 6) - (p.roll(u, 0, v, 0.3) ? 1 : 0);
                for (int y = 0; y < heap; y++) {
                    p.set(u, y, v, p.roll(u, y + 1, v, 0.3) ? LayerBlocks.GREEN_SHALE.defaultBlockState() : rubble);
                }
            }
        }
    }

    /**
     * The hold split open on the pod's {@code +v} side: the ore it was carrying, spilled, and the Company's steel
     * crates it hauled, one always and a second on a roll. A crate breaks into the layer's deep crate table ({@link
     * CaveCrateBlock}).
     */
    private static void hold(StructurePlan p) {
        for (int[] spot : SPILLED_ORE) {
            if (p.roll(spot[0], 0, spot[1], 0.6)) {
                OreType ore = p.roll(spot[0], 1, spot[1], 0.35) ? OreType.PLATINIUM : OreType.GOLDIUM;
                p.set(spot[0], 0, spot[1], OreRegistry.block(ore).defaultBlockState());
            }
        }
        // Facing back toward the pod, -v.
        Direction facing = p.site().alongZ() ? Direction.WEST : Direction.NORTH;
        p.set(-5, 0, 6, LayerBlocks.CAVE_CRATE.in(2, facing));
        if (p.roll(-7, 0, 5, 0.5)) {
            p.set(-7, 0, 5, LayerBlocks.CAVE_CRATE.in(2, facing));
        }
    }

    /**
     * The crew's camp on the pod's {@code -v} side: a prop under the cracked roof, a timber and a plank taken from the
     * rail line's sets, with the foreman's notice (N11) on the plank, a lunch pail on the scorch of a fire long out,
     * two bedrolls and the locker, a barrel that fills from its table when first opened, the same for the same site.
     */
    private static void camp(StructurePlan p) {
        int top = Math.max(roofAt(p, PROP_U, PROP_V), EDGE_ROOF);
        p.box(PROP_U, 0, PROP_V, PROP_U, top, PROP_V, SurfaceBlocks.TIMBER_BEAM.defaultBlockState());
        p.set(PROP_U + 1, 0, PROP_V, SurfaceBlocks.SALVAGE_TIMBER.defaultBlockState());
        p.set(PROP_U + 1, 1, PROP_V, NoteBlock.stateOf(CAMP_NOTE));
        p.set(-3, -1, -6, Blocks.BLACKSTONE.defaultBlockState());
        p.set(
                -3,
                0,
                -6,
                LayerBlocks.LUNCH_PAIL
                        .defaultBlockState()
                        .setValue(
                                HorizontalDirectionalBlock.FACING,
                                p.site().alongZ() ? Direction.EAST : Direction.SOUTH));
        p.box(0, 0, -7, 1, 0, -7, Blocks.CARPET.white().defaultBlockState());
        p.box(0, 0, -5, 1, 0, -5, Blocks.CARPET.white().defaultBlockState());
        p.set(LOCKER_U, 0, LOCKER_V, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
        BlockPos locker = p.inChunk(LOCKER_U, 0, LOCKER_V);
        if (locker != null && p.chunk.getBlockEntity(locker) instanceof RandomizableContainerBlockEntity barrel) {
            barrel.setLootTable(WRECK_LOCKER, p.site.seed());
        }
    }

    /** Torn hull plating over the floor that nothing else of the site covers: riveted panels and bent grating. */
    private static void plating(StructurePlan p) {
        for (int u = -HALF_U; u <= HALF_U; u++) {
            for (int v = -HALF_V; v <= HALF_V; v++) {
                if (roofAt(p, u, v) < 1 || reserved(u, v) || !p.roll(u, 2, v, 0.05)) {
                    continue;
                }
                Block plate = p.roll(u, 3, v, 0.5) ? LayerBlocks.WRECK_GRATING : LayerBlocks.WRECK_PLATE;
                p.set(u, 0, v, plate.defaultBlockState());
            }
        }
    }

    /**
     * The floor that the pod, the furrow, the heaps, the hold, the camp and PROSPECTOR-0002's furniture keep for
     * themselves.
     */
    private static boolean reserved(int u, int v) {
        int side = Math.abs(v);
        return (u <= 3 && side <= 3)
                || (u >= 4 && u <= 8 && side <= 4)
                || (u >= -8 && u <= 0 && v >= 3 && v <= 7)
                || (u >= -7 && u <= 4 && v >= -8 && v <= -4)
                || (u >= -1 && u <= 1 && v >= 3 && v <= 5)
                || (u >= 4 && u <= 6 && v >= 4 && v <= 6);
    }

    /**
     * Sets the Prospector in the scar once, from the chunk that holds the site's origin. A pod that cannot be made is
     * logged and the site stays empty: a chunk callback never throws.
     */
    static void place(ServerLevel level, StructureSite site, ChunkPos chunk, boolean famous) {
        if (!ChunkPos.containing(site.origin()).equals(chunk)) {
            return;
        }
        Optional<PodEntity> placed =
                Pods.spawn(level, PodRegistry.PROSPECTOR, EntitySpawnReason.STRUCTURE, PodReason.FOUND, pod -> {
                    pod.setPos(Vec3.atBottomCenterOf(site.origin()));
                    pod.setHull(0f);
                    if (famous) {
                        pod.setCustomName(Component.literal(FAMOUS_NAME));
                        pod.setCustomNameVisible(true);
                        PodComponents.markLore(pod, Serials.FAMOUS_PROSPECTOR);
                    }
                });
        if (placed.isEmpty()) {
            DeepCharter.LOGGER.error(
                    "Could not place the Prospector at {}: it was not made, or the world refused it",
                    site.origin().toShortString());
        }
    }

    /**
     * PROSPECTOR-0002's site: of the four lamps round the pod, three dark and one burning, and Ines's log (N10) on a
     * table. Its cabin phonograph stands at u 5, v 5, clear of the lamps, the table, the bank and the camp: it sings
     * "Au clair de la lune" for a player who comes close (#861), the one place the tune is reliably found and learnt in
     * safety. No other site has one.
     */
    static void light(StructurePlan p) {
        p.set(LAMPS[0][0], 0, LAMPS[0][1], LayerBlocks.WRECK_LAMP.defaultBlockState());
        p.set(0, 0, 4, SurfaceBlocks.SALVAGE_TIMBER.defaultBlockState());
        p.set(0, 1, 4, NoteBlock.stateOf(FAMOUS_NOTE));
        p.set(5, 0, 5, PhonographRegistry.WRECK_PHONOGRAPH.defaultBlockState());
    }
}
