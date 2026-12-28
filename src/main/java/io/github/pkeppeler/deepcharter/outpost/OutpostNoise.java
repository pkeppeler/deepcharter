package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.Drifters;
import io.github.pkeppeler.deepcharter.creature.listener.Rings;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Shell;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What a creature outside an outpost hears through its shell (ADR 0179). A source of noise is heard when it is reached
 * by the shell's rule ({@link Shell#reaches}): it faces a pocket of open air too big to be a room. Fungal felt, or any
 * block, between it and that air muffles it. A source is heard only where something listens: every kind in the {@link
 * Drifters#FUNGAL_HOLLOWS}, where the Drifters hunt by ear, and in the {@link Rings#LATTICE} the machines that run,
 * for a Listener (#928) knows what rings and not an engine or a dark terminal. Elsewhere nothing outside listens, and
 * the pump's risk line says nothing of noise.
 *
 * <p>While a player is near an outpost, its loudest heard source draws Drifters, or Listeners, as a pod's drill does
 * ({@link #init}): one noise for the outpost, refreshed every settling sweep and forgotten when nobody is near or
 * nothing is heard. Nothing is saved.
 */
public final class OutpostNoise {
    /** Machines: the terminals and the furnaces. Each is heard at {@link ShellTuning#machineLoudness}. */
    public static final TagKey<Block> MACHINES = tag("noise/machine");
    /**
     * Pads, where pods land and lift; none is built yet, so the tag ships empty. Heard at {@link
     * ShellTuning#padLoudness}.
     */
    public static final TagKey<Block> PADS = tag("noise/pad");

    /** What makes a noise, and how loud it is. */
    public enum Kind {
        MACHINE,
        ENGINE,
        PAD;

        public int loudness(ShellTuning tuning) {
            return switch (this) {
                case MACHINE -> tuning.machineLoudness();
                case ENGINE -> tuning.engineLoudness();
                case PAD -> tuning.padLoudness();
            };
        }
    }

    /**
     * A source a creature outside hears: where it is (a pod's block for an engine, the lower block of a tall machine).
     */
    public record Heard(BlockPos pos, Kind kind) {}

    /** Each outpost's live noise, while it has one, rewritten every sweep. Server thread only. */
    private static final Map<Outpost, Drifters.Noise> LIVE = new HashMap<>();

    private OutpostNoise() {}

    private static TagKey<Block> tag(String path) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    /** Registers the sweep that keeps each outpost's live noise, and hands the noises to the Drifters. */
    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(_ -> LIVE.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % SettlingTuning.DEFAULT.sweepIntervalTicks() == 0) {
                refreshAll(server);
            }
        });
        Drifters.listen(OutpostNoise::live);
        Rings.listen(level -> live(level).stream()
                .filter(noise ->
                        level.getBiome(BlockPos.containing(noise.pos())).is(Rings.LATTICE))
                .map(noise -> new Rings.Ring(
                        noise.pos(), noise.radius(), Long.MAX_VALUE, Rings.Cause.MACHINE, noise.listener()))
                .toList());
    }

    /** The noises that outposts in {@code level} make now. */
    private static List<Drifters.Noise> live(ServerLevel level) {
        return LIVE.entrySet().stream()
                .filter(entry -> entry.getKey().dimension().equals(level.dimension()))
                .map(Map.Entry::getValue)
                .toList();
    }

    /** Rewrites every outpost's live noise ({@link #refresh}); an outpost no longer in the world's data has none. */
    private static void refreshAll(MinecraftServer server) {
        LIVE.clear();
        OutpostData outposts = OutpostData.get(server);
        if (!outposts.isReadable()) {
            return;
        }
        for (Outpost outpost : outposts.all()) {
            ServerLevel level = server.getLevel(outpost.dimension());
            if (level != null) {
                refresh(level, outpost);
            }
        }
    }

    /**
     * Rewrites {@code outpost}'s live noise: the loudest source heard from it, as long as its middle is where
     * something listens, a player who is not a spectator is near and its zone is loaded, otherwise none. The noise
     * carries {@link DrifterTuning.Noise#outpost} blocks and its cue goes to the nearest such player.
     */
    public static void refresh(ServerLevel level, Outpost outpost) {
        // Elsewhere nothing hunts by ear, so a hall there is never surveyed for noise.
        if (!isListenedTo(level, outpost.centre())) {
            LIVE.remove(outpost);
            return;
        }
        SettlingTuning settling = SettlingTuning.DEFAULT;
        Optional<ServerPlayer> near = nearest(level, outpost, settling.nearBlocks());
        BoundingBox zone = OutpostSettling.zone(outpost, settling);
        List<Heard> heard = near.isEmpty() || !OutpostSettling.isLoaded(level, zone)
                ? List.of()
                : heard(level, outpost, OutpostSettling.shell(level, outpost, zone), ShellTuning.DEFAULT);
        if (heard.isEmpty()) {
            LIVE.remove(outpost);
            return;
        }
        LIVE.put(
                outpost,
                new Drifters.Noise(
                        Vec3.atCenterOf(heard.getFirst().pos()),
                        DrifterTuning.DEFAULT.noise().outpost(),
                        near.orElseThrow().getUUID(),
                        Drifters.Kind.MACHINE));
    }

    /**
     * The sources in {@code outpost}'s zone that a creature outside hears through {@code shell}, loudest first, then
     * nearest the hall's middle. Empty where nothing listens.
     */
    public static List<Heard> heard(ServerLevel level, Outpost outpost, Shell shell, ShellTuning tuning) {
        BoundingBox zone = OutpostSettling.zone(outpost, SettlingTuning.DEFAULT);
        List<Heard> heard = new ArrayList<>();
        for (BlockPos pos : shell.matching(state -> state.is(MACHINES) || state.is(PADS))) {
            BlockState state = level.getBlockState(pos);
            if (level.getBlockState(pos.below()).is(state.getBlock())) {
                continue; // the upper block of a tall machine: its lower block stands for it
            }
            boolean tall = level.getBlockState(pos.above()).is(state.getBlock());
            if (shell.reaches(pos) || (tall && shell.reaches(pos.above()))) {
                heard.add(new Heard(pos, state.is(PADS) ? Kind.PAD : Kind.MACHINE));
            }
        }
        // entity-query: the zone is loaded whenever a shell of it is surveyed; a pod in an entity section that is not
        // loaded yet goes unheard for one sweep, and the next one hears it
        for (PodEntity pod : level.getEntitiesOfClass(PodEntity.class, AABB.of(zone), pod -> !Wrecks.isWreck(pod))) {
            if (BlockPos.betweenClosedStream(pod.getBoundingBox()).anyMatch(shell::isOutside)) {
                heard.add(new Heard(pod.blockPosition(), Kind.ENGINE));
            }
        }
        BlockPos centre = outpost.centre();
        return heard.stream()
                .filter(source -> isHeardAt(level, source))
                .sorted(Comparator.comparingInt((Heard source) -> -source.kind().loudness(tuning))
                        .thenComparingDouble(source -> source.pos().distSqr(centre)))
                .toList();
    }

    private static boolean isListenedTo(ServerLevel level, BlockPos pos) {
        return level.getBiome(pos).is(Drifters.FUNGAL_HOLLOWS)
                || level.getBiome(pos).is(Rings.LATTICE);
    }

    /** Whether what listens where {@code source} is hears its kind: in the Lattice only a machine that runs rings. */
    private static boolean isHeardAt(ServerLevel level, Heard source) {
        if (level.getBiome(source.pos()).is(Drifters.FUNGAL_HOLLOWS)) {
            return true;
        }
        return level.getBiome(source.pos()).is(Rings.LATTICE)
                && source.kind() == Kind.MACHINE
                && isRunning(level.getBlockState(source.pos()));
    }

    /** Whether a machine runs: a furnace that burns, a terminal that is online. */
    private static boolean isRunning(BlockState machine) {
        return machine.getOptionalValue(BlockStateProperties.LIT)
                .or(() -> machine.getOptionalValue(TextureProperties.ACTIVE))
                .orElse(true);
    }

    private static Optional<ServerPlayer> nearest(ServerLevel level, Outpost outpost, int nearBlocks) {
        Vec3 middle = Vec3.atCenterOf(outpost.centre());
        return level.players().stream()
                .filter(player ->
                        !player.isSpectator() && player.distanceToSqr(middle) <= (double) nearBlocks * nearBlocks)
                .min(Comparator.comparingDouble(player -> player.distanceToSqr(middle)));
    }
}
