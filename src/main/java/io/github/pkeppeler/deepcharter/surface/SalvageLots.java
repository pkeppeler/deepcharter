package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData.Patch;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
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
 * <p>A patch is set down only once every chunk under its spread is entity-ticking, and only on the yard's own biome
 * and the surface's own ground, so it never lands on a build, in an unloaded chunk or outside the ring, and a short
 * patch means bad ground, not an edge of the loaded area. Its rest moves to a new centre, up to
 * {@link SurfaceTuning#lotRerolls()} times; then it is given up, logged as an error with its owner, who is told. A
 * level whose generator cannot place the yard (a superflat) sets down nothing and burns no reroll, and its players are
 * told nothing.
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
        ServerPlayerEvents.JOIN.register(player -> {
            MinecraftServer server = player.level().getServer();
            if (Charters.readableCharterOf(server, player.getUUID()).isPresent()) {
                grant(server, player.getUUID());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % CHECK_TICKS == 0) {
                tick(server);
            }
        });
    }

    /**
     * Grants {@code player} their lot in the overworld, if they have had none, and tells them of it when they
     * are online and the overworld has a yard. Never throws: unreadable lots are logged once and skipped.
     */
    private static void grant(MinecraftServer server, UUID player) {
        ServerLevel level = server.overworld();
        SalvageLotsData.readable(server).ifPresent(data -> {
            List<Patch> lot = lot(player, level.dimension().identifier(), level.getRandom());
            if (!data.grant(player, lot) || !hasYard(level)) {
                return;
            }
            ServerPlayer online = server.getPlayerList().getPlayer(player);
            // On the road only the Mole matters (#2201): the line comes when they reach the lit town.
            if (online == null) {
                return;
            }
            if (SpareFuel.headsForThePool(server, online)) {
                SpareFuel.holdLot(online);
            } else {
                tell(online);
            }
        });
    }

    /** Grants {@code player} their lot, if they have had none, without a word: they start late (#2345). */
    public static void grantUntold(MinecraftServer server, UUID player) {
        ServerLevel level = server.overworld();
        SalvageLotsData.readable(server)
                .ifPresent(
                        data -> data.grant(player, lot(player, level.dimension().identifier(), level.getRandom())));
    }

    /** Tells {@code player} of their lot. */
    public static void tell(ServerPlayer player) {
        player.sendSystemMessage(
                Component.translatable("message.deepcharter.surface.salvage_lot", SurfaceTuning.DEFAULT.lotCrates()));
    }

    private static boolean pretendsAYard;

    /**
     * Runs {@code body} as if every level had a yard: a server GameTest's flat world has none, so no lot would be told
     * of or held there.
     */
    // test-seam: the road tests found a charter and are granted a real lot
    public static void inAYard(Runnable body) {
        pretendsAYard = true;
        try {
            body.run();
        } finally {
            pretendsAYard = false;
        }
    }

    /** True when the level's generator can place the yard. */
    public static boolean hasYard(ServerLevel level) {
        return pretendsAYard
                || level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                        .anyMatch(biome -> biome.is(YARD));
    }

    /**
     * A lot for {@code owner} in {@code level}: its crates in patches of {@link SurfaceTuning#lotPatchCrates()}, each
     * round a point of the ring round the origin.
     */
    public static List<Patch> lot(UUID owner, Identifier level, RandomSource random) {
        SurfaceTuning tuning = SurfaceTuning.DEFAULT;
        List<Patch> patches = new ArrayList<>();
        for (int left = tuning.lotCrates(); left > 0; left -= tuning.lotPatchCrates()) {
            patches.add(centred(owner, level, random, Math.min(left, tuning.lotPatchCrates()), 0));
        }
        return patches;
    }

    /**
     * A patch of {@code crates} at a new point of the ring, far enough inside its edges that its spread stays in it.
     */
    private static Patch centred(UUID owner, Identifier level, RandomSource random, int crates, int rerolls) {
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
                owner,
                level,
                (int) Math.floor(radius * Math.cos(angle)),
                (int) Math.floor(radius * Math.sin(angle)),
                crates,
                rerolls);
    }

    /**
     * Sets down each owed patch whose spread is wholly entity-ticking, in a level with a yard, as {@link #init} does
     * every {@link #CHECK_TICKS} ticks. Never throws: a bad patch is logged and kept.
     */
    public static void tick(MinecraftServer server) {
        SalvageLotsData.readable(server).ifPresent(data -> {
            for (Patch patch : data.pending()) {
                try {
                    ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, patch.level()));
                    if (level != null && hasYard(level) && ticks(level, patch)) {
                        int placed = setDown(level, patch, level.getRandom());
                        data.settle(patch, rest(server, patch, placed, level.getRandom()));
                    }
                } catch (RuntimeException e) {
                    DeepCharter.LOGGER.error("[salvage-lots] patch {} failed and stays queued", patch, e);
                }
            }
        });
    }

    /** True when every chunk under the patch's spread is entity-ticking. */
    private static boolean ticks(ServerLevel level, Patch patch) {
        int spread = SurfaceTuning.DEFAULT.lotSpread();
        for (int dx : new int[] {-spread, spread}) {
            for (int dz : new int[] {-spread, spread}) {
                // Only the column decides which chunk it is: any Y does.
                if (!level.isPositionEntityTicking(new BlockPos(patch.x() + dx, level.getSeaLevel(), patch.z() + dz))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * What {@code patch} still owes after {@code placed} crates, at a new centre; empty when nothing, or when it ran
     * out of rerolls, which is logged as an error with its owner and told to them if they are online.
     */
    private static Optional<Patch> rest(MinecraftServer server, Patch patch, int placed, RandomSource random) {
        int owed = patch.crates() - placed;
        if (owed <= 0) {
            return Optional.empty();
        }
        if (patch.rerolls() >= SurfaceTuning.DEFAULT.lotRerolls()) {
            DeepCharter.LOGGER.error(
                    "[salvage-lots] gave up {} crates of {}'s lot after {} new centres found no yard ground",
                    owed,
                    patch.owner(),
                    patch.rerolls());
            ServerPlayer owner = server.getPlayerList().getPlayer(patch.owner());
            if (owner != null) {
                owner.sendSystemMessage(Component.translatable("message.deepcharter.surface.salvage_lot_short", owed));
            }
            return Optional.empty();
        }
        return Optional.of(centred(patch.owner(), patch.level(), random, owed, patch.rerolls() + 1));
    }

    /**
     * Sets down up to {@code patch.crates()} crates round its centre on yard ground, as a worldgen patch spreads them,
     * and returns how many. A centre outside the yard (the colony's road, a pack's other ring) sets down none.
     */
    private static int setDown(ServerLevel level, Patch patch, RandomSource random) {
        int centreY = level.getHeight(Heightmap.Types.WORLD_SURFACE, patch.x(), patch.z());
        if (!inYard(level, new BlockPos(patch.x(), centreY, patch.z()))) {
            return 0;
        }
        int spread = SurfaceTuning.DEFAULT.lotSpread();
        Optional<HaulRoad> road = HaulRoad.of(level.getServer());
        Optional<CrashSite> crash = CrashSite.of(level.getServer());
        int placed = 0;
        for (int attempt = 0; attempt < patch.crates() * TRIES_PER_CRATE && placed < patch.crates(); attempt++) {
            int x = patch.x() + random.nextInt(spread + 1) - random.nextInt(spread + 1);
            int z = patch.z() + random.nextInt(spread + 1) - random.nextInt(spread + 1);
            BlockPos pos = new BlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z);
            // Never on the Haul Road (#2200), where a crate would stop a pod, nor in the crashed lander (#471).
            if (fits(level, pos, centreY)
                    && road.filter(at -> at.onRoad(pos)).isEmpty()
                    && crash.filter(at -> at.covers(pos)).isEmpty()) {
                level.setBlock(pos, crate(random), Block.UPDATE_ALL);
                placed++;
            }
        }
        return placed;
    }

    /** True when {@code pos} is in the yard's biome. */
    public static boolean inYard(ServerLevel level, BlockPos pos) {
        return level.getBiome(pos).is(YARD);
    }

    private static boolean fits(ServerLevel level, BlockPos pos, int centreY) {
        BlockPos below = pos.below();
        return Math.abs(pos.getY() - centreY) <= HEIGHT_SLACK
                && inYard(level, pos)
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
