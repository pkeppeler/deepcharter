package io.github.pkeppeler.deepcharter.creature;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.OnFoot;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What brings limpets (#921): heat in layer 4's water, a pod's drill or a block dug by hand. Each pod and each person
 * counts their own ticks of drilling under water, and every {@link LimpetTuning#checkTicks()} of them rolls once, so
 * the work grows with what is drilled and not with who is about, and a pod that waits or passes draws nothing. What
 * comes appears on a rock face near the drill, in the {@link #WATERS} biomes only. Nothing hunts near the dead: none
 * comes or takes hold near the wrecks of Convoy Nine or Hal's Mole ({@link #keptOff}).
 *
 * <p>The grips themselves are the pod's ({@link PodLimpets}) and the suit's ({@link SuitLimpet}); this gives each its
 * body in the world, a new one where the last did not cross, load or stay.
 */
public final class Limpets {
    /** The biomes they live in: the Drowned Deep's zones, and in the test data pack a test biome too. */
    public static final TagKey<Biome> WATERS =
            TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "drowned_deep"));

    private static final int SECOND_TICKS = 20;

    private static final Direction[] WAYS = Direction.values();

    /**
     * What a pod or a person has drilled under water in the layer.
     *
     * @param ticks ticks of drilling since it came into the layer
     * @param last  the game time of the last of them
     */
    private record Heat(int ticks, long last) {}

    /**
     * Server thread only. Not saved: a pod that has just loaded or come down has drilled nothing here yet. Weak and by
     * identity: a respawned player has the id of the one who died.
     */
    private static final Map<Entity, Heat> HEAT = new MapMaker().weakKeys().makeMap();

    /** The source of chance for a pod's or a person's rolls, in place of the level's. Server thread only. */
    private static final Map<Entity, RandomSource> SEEDED =
            new MapMaker().weakKeys().makeMap();

    private Limpets() {}

    /**
     * Makes {@code source}'s rolls and places come from {@code random}, so that a test's one roll does not hang on
     * luck.
     */
    // test-seam: a test of the drilling that brings one seeds its pod: a roll of its own comes up one in 24
    public static void seed(Entity source, RandomSource random) {
        SEEDED.put(source, random);
    }

    public static void init() {
        PodEvents.AFTER_TICK.register(Limpets::afterTick);
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level instanceof ServerLevel server && player instanceof ServerPlayer person) {
                dug(server, person);
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getGameTime() % SECOND_TICKS == 0) {
                for (ServerPlayer person : level.players()) {
                    coolOutside(person);
                    if (SuitLimpet.on(person) && person.isAlive()) {
                        body(level, person, limpet -> true, limpet -> limpet.sealOn(person));
                    }
                }
            }
        });
    }

    private static void afterTick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        if (pod.tickCount % SECOND_TICKS == 0) {
            for (PodLimpets.Grip grip : PodLimpets.of(pod).grips()) {
                HullSpot spot = grip.spot();
                body(level, pod, limpet -> limpet.spot() == spot, limpet -> limpet.sealOn(pod, spot));
            }
            coolOutside(pod);
        }
        if (pod.drilling() && warms(pod)) {
            warm(level, pod, 1);
        }
    }

    /** What drilled in the layer and has left it starts anew when it comes back. */
    private static void coolOutside(Entity source) {
        if (HEAT.containsKey(source) && !inTheLayer(source)) {
            HEAT.remove(source);
        }
    }

    /**
     * Whether {@code pod}'s drill heats the water: under it, a working pod with a player who can be harmed on watch.
     */
    private static boolean warms(PodEntity pod) {
        Player minding = PodSeats.onWatch(pod);
        return minding != null
                && !minding.isCreative()
                && !minding.isSpectator()
                && pod.isInWater()
                && !Wrecks.isWreck(pod)
                && inTheLayer(pod);
    }

    private static void dug(ServerLevel level, ServerPlayer person) {
        if (takes(person) && inTheLayer(person)) {
            warm(level, person, LimpetTuning.DEFAULT.digTicks());
        }
    }

    private static boolean inTheLayer(Entity entity) {
        return bandOf(entity).isPresent();
    }

    private static Optional<Band> bandOf(Entity entity) {
        return LayerChain.layerAt(entity.level(), entity.getBlockY())
                .filter(band -> band.layer() == PodSeals.FLOODED_LAYER);
    }

    /** Adds {@code ticks} of drilling to {@code source}, and rolls once for each check they cross. */
    private static void warm(ServerLevel level, Entity source, int ticks) {
        LimpetTuning tuning = LimpetTuning.DEFAULT;
        int before = HEAT.getOrDefault(source, new Heat(0, 0)).ticks();
        int now = before + ticks;
        HEAT.put(source, new Heat(now, level.getGameTime()));
        if (now > tuning.warmTicks()
                && now / tuning.checkTicks() > before / tuning.checkTicks()
                && mayCome(level)
                && !Undertow.stirsRound(source)) {
            int zone = bandOf(source)
                    .map(band -> Zones.index(band, source.getBlockY()))
                    .orElse(0);
            RandomSource random = SEEDED.getOrDefault(source, level.getRandom());
            if (random.nextDouble() < tuning.chance(zone)) {
                send(level, source, random);
            }
        }
    }

    /** A mob the mod places itself honours the game's off switches: the {@code spawn_mobs} rule, and Peaceful. */
    private static boolean mayCome(ServerLevel level) {
        return level.getGameRules().get(GameRules.SPAWN_MOBS) && level.getDifficulty() != Difficulty.PEACEFUL;
    }

    /** Whether {@code source} has drilled in the water lately enough to keep one that is on its way from giving up. */
    static boolean draws(Entity source) {
        return heard(source, LimpetTuning.DEFAULT.calmTicks());
    }

    /** Whether {@code source} drills now, but for the moment between two slabs: one on its way goes on. */
    static boolean leads(Entity source) {
        return heard(source, LimpetTuning.DEFAULT.quietTicks());
    }

    private static boolean heard(Entity source, int within) {
        Heat heat = HEAT.get(source);
        return heat != null
                && !Undertow.stirsRound(source)
                && source.isInWater()
                && source.level().getGameTime() - heat.last() <= within
                && !(source instanceof PodEntity pod && Wrecks.isWreck(pod));
    }

    /** Whether one would take hold of {@code person}: on foot in the water, in play, with none on them yet. */
    static boolean takes(ServerPlayer person) {
        return OnFoot.is(person) && person.isInWater() && SuitLimpet.canSettle(person);
    }

    /** The nearest person it would take hold of within {@code blocks} of {@code limpet}, none who is kept off. */
    // test-seam: a test asks whom one would turn to: what it comes for is its own to know
    public static Optional<ServerPlayer> swimmerNear(ServerLevel level, Limpet limpet, double blocks) {
        Predicate<BlockPos> keptOff = keptOff(level);
        return level.players().stream()
                .filter(person -> person.distanceToSqr(limpet) <= blocks * blocks
                        && takes(person)
                        && !keptOff.test(person.blockPosition()))
                .min(Comparator.comparingDouble(person -> person.distanceToSqr(limpet)));
    }

    /**
     * Sends one to {@code source}, if there is a spot for it and a place on the rock for it to start from, with a way
     * through the water to the drill. None to a source that is kept off: it would hear one stir that cannot take hold.
     */
    public static void send(ServerLevel level, Entity source, RandomSource random) {
        if (keptOff(level).test(source.blockPosition())) {
            return;
        }
        LimpetTuning tuning = LimpetTuning.DEFAULT;
        // entity-query: round a source that ticks; one in a chunk that has unloaded is gone and counts for nothing
        List<Limpet> about = level.getEntities(
                CreatureRegistry.LIMPET, source.getBoundingBox().inflate(tuning.areaBlocks()), Limpet::atLarge);
        long coming = about.stream().filter(limpet -> limpet.comesFor(source)).count();
        long room = source instanceof PodEntity pod ? PodLimpets.free(pod).size() : 1;
        if (about.size() >= tuning.areaCap() || coming >= Math.min(tuning.coming(), room)) {
            return;
        }
        List<Rock> rocks = rocks(level, source);
        if (!rocks.isEmpty()) {
            Rock rock = rocks.get(random.nextInt(rocks.size()));
            place(level, source, rock.cell(), rock.out());
        }
    }

    /**
     * A face of rock that a limpet can sit on.
     *
     * @param cell the water cell it bounds
     * @param out  the way out of the rock
     */
    private record Rock(BlockPos cell, Direction out) {}

    /**
     * Every rock face from which a limpet can swim to {@code source}, near enough and not too near: the water is
     * followed out from the hull, each cell of it once, so water behind a wall has none, and the cost is at most the
     * ball of {@code maxBlocks}, paid only for a roll that comes up.
     */
    private static List<Rock> rocks(ServerLevel level, Entity source) {
        LimpetTuning tuning = LimpetTuning.DEFAULT;
        double most = tuning.maxBlocks() * tuning.maxBlocks();
        double least = tuning.minBlocks() * tuning.minBlocks();
        Vec3 from = source.position();
        LoadedBlocks blocks = new LoadedBlocks(level);
        Predicate<BlockPos> keptOff = keptOff(level);
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        AABB beside = source.getBoundingBox().inflate(1);
        for (BlockPos cell : BlockPos.betweenClosed(
                BlockPos.containing(beside.getMinPosition()), BlockPos.containing(beside.getMaxPosition()))) {
            if (open(blocks, blocks.getBlockState(cell), cell) && seen.add(cell.asLong())) {
                next.enqueue(cell.asLong());
            }
        }
        List<Rock> rocks = new ArrayList<>();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos beyond = new BlockPos.MutableBlockPos();
        while (!next.isEmpty()) {
            cell.set(next.dequeueLong());
            boolean far = cell.distToCenterSqr(from) >= least;
            for (Direction way : WAYS) {
                beyond.setWithOffset(cell, way);
                if (beyond.distToCenterSqr(from) > most || seen.contains(beyond.asLong())) {
                    continue;
                }
                BlockState state = blocks.getBlockState(beyond);
                if (open(blocks, state, beyond)) {
                    seen.add(beyond.asLong());
                    next.enqueue(beyond.asLong());
                } else if (far
                        && state.isFaceSturdy(blocks, beyond, way.getOpposite())
                        && lives(level, cell)
                        && !keptOff.test(cell)) {
                    rocks.add(new Rock(cell.immutable(), way.getOpposite()));
                }
            }
        }
        return rocks;
    }

    /**
     * The places in {@code level} where no limpet is set out or takes hold: within {@link LimpetTuning#convoyBlocks}
     * across of a wreck of Convoy Nine, at any height of its zone, and of MOLE-0117 (#2760) in the same way. A
     * limpet that is on a hull already keeps its hold there.
     */
    static Predicate<BlockPos> keptOff(ServerLevel level) {
        Optional<Band> band = ConvoyNine.band(level);
        if (band.isEmpty()) {
            return pos -> false;
        }
        Zones.Span road = Zones.span(band.get(), ConvoyNine.ROAD_ZONE);
        List<ConvoyNine.Stop> wrecks = ConvoyNine.line(level).stops();
        double near = LimpetTuning.DEFAULT.convoyBlocks();
        Predicate<BlockPos> byMole = NotePlacer.byMole(level, near);
        return byMole.or(pos -> pos.getY() >= road.low()
                && pos.getY() <= road.high()
                && wrecks.stream()
                        .anyMatch(wreck ->
                                Math.hypot(pos.getX() + 0.5 - wreck.x(), pos.getZ() + 0.5 - wreck.z()) <= near));
    }

    /** Whether one may be put into {@code cell}: water of theirs, where entities tick. */
    private static boolean lives(ServerLevel level, BlockPos cell) {
        return level.isPositionEntityTicking(cell) && level.getBiome(cell).is(WATERS);
    }

    /** Whether {@code state}, at {@code cell}, is water with nothing in the way. */
    private static boolean open(LoadedBlocks blocks, BlockState state, BlockPos cell) {
        return state.getFluidState().is(FluidTags.WATER)
                && state.getCollisionShape(blocks, cell).isEmpty();
    }

    /** Puts one on the rock, stirring, and tells who drew it: they have the time it stirs and swims to answer. */
    private static void place(ServerLevel level, Entity source, BlockPos cell, Direction face) {
        Limpet limpet = create(level);
        double in = 0.5 - limpet.halfAlong(face);
        limpet.setPos(
                cell.getX() + 0.5 - face.getStepX() * in,
                cell.getY() + 0.5 - limpet.getBbHeight() / 2 - face.getStepY() * in,
                cell.getZ() + 0.5 - face.getStepZ() * in);
        limpet.stir(face, source);
        level.addFreshEntity(limpet);
        level.playSound(
                null,
                limpet.getX(),
                limpet.getY(),
                limpet.getZ(),
                DeepSound.CREATURE_LIMPET_STIR.event(),
                SoundSource.HOSTILE,
                1.5f,
                1f);
        Component line = Component.translatable(
                "creature.deepcharter.limpet_comes", LimpetTuning.DEFAULT.calmTicks() / SECOND_TICKS);
        if (source instanceof ServerPlayer person) {
            // action-bar: creature.deepcharter.limpet_comes
            person.sendOverlayMessage(line);
            return;
        }
        for (Entity rider : source.getPassengers()) {
            if (rider instanceof ServerPlayer player) {
                // action-bar: creature.deepcharter.limpet_comes
                player.sendOverlayMessage(line);
            }
        }
    }

    private static Limpet create(ServerLevel level) {
        Limpet limpet = CreatureRegistry.LIMPET.create(level, EntitySpawnReason.EVENT);
        if (limpet == null) {
            throw new IllegalStateException(
                    "The limpet could not be created in " + level.dimension().identifier());
        }
        return limpet;
    }

    /** Makes sure that the grip on {@code holder} that {@code fits} describes has its body beside it. */
    private static void body(ServerLevel level, Entity holder, Predicate<Limpet> fits, Consumer<Limpet> seal) {
        // On Peaceful the game makes no monster, and the grip itself is shed within the second.
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            return;
        }
        AABB beside = holder.getBoundingBox().inflate(3);
        // entity-query: beside a holder that ticks; a body it misses is not beside it, and lets go by itself
        if (level.getEntities(CreatureRegistry.LIMPET, beside, limpet -> limpet.sitsOn(holder) && fits.test(limpet))
                .isEmpty()) {
            Limpet limpet = create(level);
            seal.accept(limpet);
            level.addFreshEntity(limpet);
        }
    }

    /**
     * {@code hand} pulls at a limpet on a hull or a suit: a person on foot has one off a hull, or off a crewmate, in
     * one pull, and off themselves in {@link SuitLimpet}'s few. A seated one cannot reach. True when they got hold.
     */
    static boolean pull(Limpet limpet, ServerPlayer hand) {
        // From the pod's own seats a limpet sits within a click's reach, behind the hull.
        if (hand.isPassenger() || hand.isSpectator()) {
            return false;
        }
        Entity holder = limpet.mark();
        boolean off = switch (holder) {
            case PodEntity pod -> PodLimpets.pry(pod, limpet.spot());
            case ServerPlayer person -> SuitLimpet.pull(person, hand);
            case null, default -> false;
        };
        Limpet.cry(limpet, off ? DeepSound.CREATURE_LIMPET_PRY : DeepSound.CREATURE_LIMPET_KNOCK, off ? 1f : 1.3f);
        // Whoever had it off a hull or a crewmate is told; one off their own suit is told by the suit.
        if (off && holder != hand) {
            hand.sendOverlayMessage(Component.translatable("creature.deepcharter.limpet_pried"));
        }
        return true;
    }
}
