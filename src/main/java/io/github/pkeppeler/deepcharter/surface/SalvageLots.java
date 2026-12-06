package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData.Patch;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Salvage lots (#1945, ADR 0158): the first time a player is on a charter, the Company sets down a lot of salvage
 * crates of their own in the yard, {@link SurfaceTuning#lotCrates()} of them in patches, so the yard grows with the
 * players who sign on and six players have crates enough for six Moles. A player has one lot, ever: leaving and
 * founding again brings none. The crates are the yard's crates (cache 0, the yard's loot), anyone may break them, and a
 * broken one never comes back.
 *
 * <p>A world made before this build gets the lots of its members when each next logs in, so a running server is helped
 * too.
 *
 * <p>A patch is set down only on ground that ticks, the yard's own biome and the surface's own ground, so it never
 * lands on a build, in an unloaded chunk or outside the ring. A patch whose ground takes too few crates moves the rest
 * to a new centre, up to {@link SurfaceTuning#lotRerolls()} times. A world whose overworld has no yard (a superflat or
 * another generator) grants no lots.
 */
public final class SalvageLots {
    private static final ResourceKey<Biome> YARD =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "salvage_yard"));
    /** Pending patches are looked at this often, in ticks: a second. */
    private static final int CHECK_TICKS = 20;
    /** A crate may stand this many blocks above or below its patch's centre, as a worldgen patch's offset allows. */
    private static final int HEIGHT_SLACK = 2;
    /** Tries for each crate a patch owes: a try fails on a slope, a stalk or a crate already there. */
    private static final int TRIES_PER_CRATE = 6;
    /**
     * The ground a crate may stand on: the surface's own blocks (the surface material rule), never a player's build.
     */
    private static final Set<Block> GROUND = Set.of(
            SurfaceBlocks.REGOLITH,
            SurfaceBlocks.OCHRE_REGOLITH,
            SurfaceBlocks.REGOLITH_PACKED,
            SurfaceBlocks.REGOLITH_ROCK,
            SurfaceBlocks.BASALT_OUTCROP);

    private SalvageLots() {}

    static void init() {
        CharterEvents.FOUNDED.register(
                (server, charter) -> charter.director().ifPresent(player -> grant(server, player)));
        CharterEvents.JOINED.register((server, charter, player) -> grant(server, player));
        CharterEvents.REVIVED.register((server, charter, director) -> grant(server, director));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            UUID player = handler.player.getUUID();
            if (Charters.readableCharterOf(server, player).isPresent()) {
                grant(server, player);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % CHECK_TICKS == 0) {
                tick(server);
            }
        });
    }

    /**
     * Grants {@code player} their lot, if they have had none and the overworld has a yard, and tells them where it lies
     * when they are online. Never throws: unreadable lots are logged once and skipped.
     */
    static void grant(MinecraftServer server, UUID player) {
        grant(server, server.overworld(), player);
    }

    /**
     * As {@link #grant(MinecraftServer, UUID)}, granting only when {@code level}, where the lot will lie, has a yard.
     */
    public static void grant(MinecraftServer server, ServerLevel level, UUID player) {
        if (!hasYard(level)) {
            return;
        }
        SalvageLotsData.readable(server).ifPresent(data -> {
            if (data.grant(player, lot(level.getRandom()))) {
                ServerPlayer online = server.getPlayerList().getPlayer(player);
                if (online != null) {
                    SurfaceTuning tuning = SurfaceTuning.DEFAULT;
                    online.sendSystemMessage(Component.translatable(
                            "message.deepcharter.surface.salvage_lot",
                            tuning.lotCrates(),
                            tuning.yardInner(),
                            tuning.yardOuter()));
                }
            }
        });
    }

    /** True when the level's generator can place the yard. */
    public static boolean hasYard(ServerLevel level) {
        return level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                .anyMatch(biome -> biome.is(YARD));
    }

    /**
     * A lot: its crates in patches of {@link SurfaceTuning#lotPatchCrates()}, each round a point of the ring round the
     * origin.
     */
    public static List<Patch> lot(RandomSource random) {
        SurfaceTuning tuning = SurfaceTuning.DEFAULT;
        List<Patch> patches = new ArrayList<>();
        for (int left = tuning.lotCrates(); left > 0; left -= tuning.lotPatchCrates()) {
            patches.add(centred(random, Math.min(left, tuning.lotPatchCrates()), 0));
        }
        return patches;
    }

    /**
     * A patch of {@code crates} at a new point of the ring, far enough inside its edges that its spread stays in it.
     */
    private static Patch centred(RandomSource random, int crates, int rerolls) {
        SurfaceTuning tuning = SurfaceTuning.DEFAULT;
        // A crate stands up to the spread past the centre's block each way, and flooring the centre moves it a block
        // more, so the patch's far corner lies up to (spread + 2) times root 2 from the point drawn.
        int reach = (int) Math.ceil((tuning.lotSpread() + 2) * Math.sqrt(2));
        int inner = tuning.yardInner() + reach;
        int outer = tuning.yardOuter() - reach;
        // Uniform over the ring's area, not its radius, so the outer rim, which has more ground, gets more patches.
        double radius = Math.sqrt(
                inner * (double) inner + random.nextDouble() * (outer * (double) outer - inner * (double) inner));
        double angle = random.nextDouble() * 2 * Math.PI;
        return new Patch(
                (int) Math.floor(radius * Math.cos(angle)),
                (int) Math.floor(radius * Math.sin(angle)),
                crates,
                rerolls);
    }

    /**
     * Sets down each owed patch whose centre ticks, as {@link #init} does every {@link #CHECK_TICKS} ticks. Never
     * throws: a bad patch is logged and kept.
     */
    public static void tick(MinecraftServer server) {
        SalvageLotsData.readable(server).ifPresent(data -> {
            ServerLevel level = server.overworld();
            for (Patch patch : data.pending()) {
                try {
                    if (level.isPositionEntityTicking(new BlockPos(patch.x(), level.getSeaLevel(), patch.z()))) {
                        data.settle(patch, rest(patch, setDown(level, patch, level.getRandom()), level.getRandom()));
                    }
                } catch (RuntimeException e) {
                    DeepCharter.LOGGER.error("[salvage-lots] patch {} failed and stays queued", patch, e);
                }
            }
        });
    }

    /**
     * What {@code patch} still owes after {@code placed} crates, at a new centre; empty when nothing, or when it ran
     * out of rerolls.
     */
    private static Optional<Patch> rest(Patch patch, int placed, RandomSource random) {
        int owed = patch.crates() - placed;
        if (owed <= 0) {
            return Optional.empty();
        }
        if (patch.rerolls() >= SurfaceTuning.DEFAULT.lotRerolls()) {
            DeepCharter.LOGGER.warn(
                    "[salvage-lots] gave up {} crates of a lot after {} new centres found no yard ground",
                    owed,
                    patch.rerolls());
            return Optional.empty();
        }
        return Optional.of(centred(random, owed, patch.rerolls() + 1));
    }

    /**
     * Sets down up to {@code patch.crates()} crates round its centre on ticking yard ground, as a worldgen patch
     * spreads them, and returns how many. A centre outside the yard (the colony's road, a pack's other ring) sets down
     * none.
     */
    static int setDown(ServerLevel level, Patch patch, RandomSource random) {
        return setDown(level, patch, random, pos -> inYard(level, pos));
    }

    /** True when {@code pos} is in the yard's biome. */
    public static boolean inYard(ServerLevel level, BlockPos pos) {
        return level.getBiome(pos).is(YARD);
    }

    /** As {@link #setDown(ServerLevel, Patch, RandomSource)}, with the yard's bounds given by {@code inYard}. */
    // test-seam: the yard biome lies only in the campaign ring that other tests survey; inYard is tested on its own
    public static int setDown(ServerLevel level, Patch patch, RandomSource random, Predicate<BlockPos> inYard) {
        int centreY = level.getHeight(Heightmap.Types.WORLD_SURFACE, patch.x(), patch.z());
        BlockPos centre = new BlockPos(patch.x(), centreY, patch.z());
        if (!inYard.test(centre)) {
            return 0;
        }
        int spread = SurfaceTuning.DEFAULT.lotSpread();
        int placed = 0;
        for (int attempt = 0; attempt < patch.crates() * TRIES_PER_CRATE && placed < patch.crates(); attempt++) {
            int x = patch.x() + random.nextInt(spread + 1) - random.nextInt(spread + 1);
            int z = patch.z() + random.nextInt(spread + 1) - random.nextInt(spread + 1);
            BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z);
            if (fits(level, pos, centreY, inYard)) {
                level.setBlock(pos, crate(random), Block.UPDATE_ALL);
                placed++;
            }
        }
        return placed;
    }

    private static boolean fits(ServerLevel level, BlockPos pos, int centreY, Predicate<BlockPos> inYard) {
        BlockPos below = pos.below();
        return Math.abs(pos.getY() - centreY) <= HEIGHT_SLACK
                && level.isPositionEntityTicking(pos)
                && inYard.test(pos)
                && level.getBlockState(pos).isAir()
                && GROUND.contains(level.getBlockState(below).getBlock())
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    private static BlockState crate(RandomSource random) {
        return SurfaceBlocks.SALVAGE_CRATE
                .defaultBlockState()
                .setValue(HorizontalDirectionalBlock.FACING, Direction.Plane.HORIZONTAL.getRandomDirection(random));
    }
}
