package io.github.pkeppeler.deepcharter.outpost.tower;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A light tower's state and its light (#1614): the litres in its tank, and the glows it has set. While it has fuel it
 * burns ({@link LightTowerTuning#litresPerTick}), its light holds Moloch's things off ({@link DrawSources#lightTower}),
 * and it looks at a few points of its {@link TowerLattice} each tick, setting a {@link TowerGlowBlock} in the air
 * nearest each point that has none; a glow broken or built over is set again at the next pass. When the tank runs dry
 * it says so to everyone in its light and puts its glows out, a few a tick. It warns once when a minute of fuel is
 * left. It burns by game time, so the minutes its chunk spent unloaded are burned when it next ticks.
 *
 * <p>Light costs the light engine, so a tower changes at most {@code surveyPointsPerTick} glows a tick while it burns,
 * and {@code glowRemovalsPerTick} while it goes dark: never the whole sphere in one tick. The one exception is the
 * tower broken or replaced, which puts out at once every glow whose chunk is loaded. It never loads a chunk: a point
 * whose cells are not loaded waits for the next pass.
 *
 * <p>Saved as plain values of vanilla codecs, not through {@code Versioned}: it is neither a SavedData nor an
 * attachment, and its glows can be lost without harm (a glow no burning tower holds puts itself out).
 */
public final class LightTowerBlockEntity extends BlockEntity {
    /** A lattice point with no glow. */
    private static final long NONE = Long.MIN_VALUE;
    /**
     * The low-fuel warning's volume. Over 1 it plays no louder: it is sent to 16 blocks times this and fades to nothing
     * there, past the light's edge.
     */
    private static final float LOW_VOLUME = 3f;
    /** A game time never reached. */
    private static final long NEVER = Long.MIN_VALUE;

    private LightTowerTuning tuning = LightTowerTuning.DEFAULT;
    private TowerLattice lattice = TowerLattice.of(tuning);
    private float litres;
    /** The glow each lattice point holds, as a packed position, or {@link #NONE}. */
    private long[] glows = emptyGlows(lattice);
    /** Glows saved under another lattice, put out as the tower goes dark or as it burns. */
    private final List<BlockPos> strays = new ArrayList<>();
    /** The next lattice point the tower looks at. */
    private int cursor;
    /** Whether the low-fuel warning has been given since the tank was last fed above it. */
    private boolean warned;
    /**
     * The game time the tank was last burned to, or {@link #NEVER}. A tower burns by game time, not by its own ticks,
     * so one whose chunk was unloaded burns the time it missed when it next ticks: nobody's absence keeps a light
     * burning for free.
     */
    private long burnedTo = NEVER;

    public LightTowerBlockEntity(BlockPos pos, BlockState state) {
        super(LightTowerRegistry.LIGHT_TOWER_ENTITY, pos, state);
    }

    private static long[] emptyGlows(TowerLattice lattice) {
        long[] glows = new long[lattice.size()];
        Arrays.fill(glows, NONE);
        return glows;
    }

    /** Litres in the tank. */
    // test-seam: the tests read the tank to measure the burn; players read it through report()
    public float litres() {
        return litres;
    }

    /** Whether the tower burns: fuel in the tank. */
    public boolean burning() {
        return litres > 0;
    }

    /** The cell of the lamp, over the footing: the centre of the light. */
    private BlockPos lamp() {
        return getBlockPos().above();
    }

    /** The glows the tower holds now. */
    public List<BlockPos> glows() {
        List<BlockPos> held = new ArrayList<>();
        for (long glow : glows) {
            if (glow != NONE) {
                held.add(BlockPos.of(glow));
            }
        }
        return held;
    }

    /**
     * Runs the tower on {@code shorter}, which changes how it burns and spreads, not what it holds: the litres in the
     * tank stay. The glows it set under another lattice go out.
     */
    // test-seam: a test shortens the burn, or spreads a whole pass in one tick, without the shipped numbers
    public void useTuning(LightTowerTuning shorter) {
        if (!shorter.equals(tuning)) {
            strays.addAll(glows());
            tuning = shorter;
            lattice = TowerLattice.of(shorter);
            glows = emptyGlows(lattice);
            cursor = 0;
        }
    }

    /** Server, each tick of the lower half. */
    void tick(ServerLevel level) {
        long now = level.getGameTime();
        long elapsed = burnedTo == NEVER ? 1 : Math.max(0, now - burnedTo);
        burnedTo = now;
        if (burning()) {
            litres = (float) Math.max(0.0, litres - elapsed * (double) tuning.litresPerTick());
            setChanged();
            if (!burning()) {
                goDark(level);
                return;
            }
            light(level);
            warnIfLow(level);
            putOutStrays(level, tuning.glowRemovalsPerTick());
            survey(level, tuning.surveyPointsPerTick());
        } else {
            showLit(level, false);
            putOut(level, tuning.glowRemovalsPerTick());
        }
    }

    /** The tower burns: its light holds Moloch's things off from this tick, and its lamp shows lit. */
    private void light(ServerLevel level) {
        DrawSources.lightTower(
                level, getBlockPos(), getBlockState().getBlock(), Vec3.atCenterOf(lamp()), tuning.radius());
        showLit(level, true);
    }

    /**
     * Looks at {@code points} lattice points, from the cursor on, and sets a glow at each that has none and has open
     * air.
     */
    private void survey(ServerLevel level, int points) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        BlockPos lamp = lamp();
        for (int step = 0; step < points; step++) {
            int index = cursor;
            cursor = (cursor + 1) % lattice.size();
            long held = glows[index];
            if (held != NONE) {
                BlockPos at = BlockPos.of(held);
                if (!blocks.canChange(at) || level.getBlockState(at).is(LightTowerRegistry.TOWER_GLOW)) {
                    continue;
                }
                // Broken, built over or flooded: look for open air again.
                glows[index] = NONE;
                setChanged();
            }
            BlockPos point = lattice.point(lamp, index);
            if (!blocks.canChange(point)) {
                continue;
            }
            BlockPos cell = nearestOpenCell(blocks, lamp, point);
            if (cell != null) {
                level.setBlock(cell, LightTowerRegistry.TOWER_GLOW.defaultBlockState(), Block.UPDATE_CLIENTS);
                glows[index] = cell.asLong();
                setChanged();
            }
        }
    }

    /**
     * The air cell of {@code point}'s cube nearest it, within the tower's radius and changeable without loading a
     * chunk; null when none is.
     */
    private @Nullable BlockPos nearestOpenCell(LoadedBlocks blocks, BlockPos lamp, BlockPos point) {
        int reach = lattice.reach();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    double distance = dx * dx + dy * dy + dz * dz;
                    if (distance >= bestDistance) {
                        continue;
                    }
                    cell.setWithOffset(point, dx, dy, dz);
                    // Loaded first: a cube reaches past its point's chunk, and a read of a chunk that is not loaded
                    // loads it.
                    if (lattice.covers(lamp, cell)
                            && blocks.canChange(cell)
                            && blocks.getBlockState(cell).isAir()) {
                        best = cell.immutable();
                        bestDistance = distance;
                    }
                }
            }
        }
        return best;
    }

    /** Puts out up to {@code count} glows, and the strays. */
    private void putOut(ServerLevel level, int count) {
        int left = count - putOutStrays(level, count);
        for (int index = 0; index < glows.length && left > 0; index++) {
            if (glows[index] != NONE) {
                clear(level, BlockPos.of(glows[index]));
                glows[index] = NONE;
                setChanged();
                left--;
            }
        }
    }

    /** Puts out up to {@code count} strays; how many it put out. */
    private int putOutStrays(ServerLevel level, int count) {
        int done = 0;
        while (done < count && !strays.isEmpty()) {
            clear(level, strays.removeLast());
            setChanged();
            done++;
        }
        return done;
    }

    /**
     * Takes the glow at {@code pos} away if it is still one and its chunk is loaded; one in a chunk that is not puts
     * itself out. A glow another burning tower's light covers stays, so an overlapping light has no gap: it puts itself
     * out once no light covers it.
     */
    private void clear(ServerLevel level, BlockPos pos) {
        if (new LoadedBlocks(level).canChange(pos)
                && level.getBlockState(pos).is(LightTowerRegistry.TOWER_GLOW)
                && !DrawSources.inOtherTowerLight(level, Vec3.atCenterOf(pos), getBlockPos())) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** Sets the lamp's look on both halves when it changes. */
    private void showLit(ServerLevel level, boolean lit) {
        BlockState lower = getBlockState();
        if (lower.getValue(BlockStateProperties.LIT) == lit) {
            return;
        }
        level.setBlock(getBlockPos(), lower.setValue(BlockStateProperties.LIT, lit), Block.UPDATE_ALL);
        BlockState upper = level.getBlockState(lamp());
        if (upper.is(lower.getBlock())) {
            level.setBlock(lamp(), upper.setValue(BlockStateProperties.LIT, lit), Block.UPDATE_ALL);
        }
    }

    private void goDark(ServerLevel level) {
        DrawSources.darkTower(level, getBlockPos());
        showLit(level, false);
        warned = false;
        level.playSound(null, lamp(), DeepSound.LIGHT_OUT.event(), SoundSource.BLOCKS, 0.8f, 0.6f);
        tellNear(level, Component.translatable("message.deepcharter.light_tower.out"));
    }

    private void warnIfLow(ServerLevel level) {
        if (warned || litres * tuning.secondsPerLitre() > tuning.lowWarningSeconds()) {
            return;
        }
        warned = true;
        level.playSound(null, lamp(), DeepSound.LIGHT_LOW.event(), SoundSource.BLOCKS, LOW_VOLUME, 1f);
        tellNear(level, Component.translatable("message.deepcharter.light_tower.low", tuning.minutesOf(litres)));
    }

    /** Tells everyone within {@link LightTowerTuning#tellBlocks} of the lamp, inside its light or just outside it. */
    private void tellNear(ServerLevel level, Component line) {
        Vec3 centre = Vec3.atCenterOf(lamp());
        double reach = tuning.tellBlocks();
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(centre) <= reach * reach) {
                // action-bar: message.deepcharter.light_tower.out message.deepcharter.light_tower.low
                player.sendOverlayMessage(line);
            }
        }
    }

    /** {@code player} puts one fuel item of {@code stack} in the tank, or is told the tank is full. */
    void feed(ServerPlayer player, ItemStack stack) {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        OptionalDouble fuel = PodFuelItems.litresOf(stack);
        if (fuel.isEmpty()) {
            return;
        }
        float added = (float) fuel.getAsDouble();
        if (litres + added > tuning.tankLitres() + 1.0E-4f) {
            player.sendOverlayMessage(Component.translatable(
                    "message.deepcharter.light_tower.full", litresText(litres), litresText(tuning.tankLitres())));
            return;
        }
        boolean wasDark = !burning();
        if (wasDark) {
            // A dry tower burns nothing, so the time it spent unloaded is not owed out of the new fuel.
            burnedTo = server.getGameTime();
        }
        litres += added;
        if (litres * tuning.secondsPerLitre() > tuning.lowWarningSeconds()) {
            warned = false;
        }
        stack.consume(1, player);
        setChanged();
        server.playSound(null, getBlockPos(), DeepSound.FUEL_REFUEL.event(), SoundSource.BLOCKS, 1f, 1f);
        if (wasDark) {
            server.playSound(null, lamp(), DeepSound.TERMINAL_POWER_ON.event(), SoundSource.BLOCKS, 1f, 1f);
            light(server);
        }
        report(player);
    }

    /** Tells {@code player} how long the tank lasts, or that the tower is dark and what it burns. */
    void report(ServerPlayer player) {
        if (burning()) {
            // action-bar: message.deepcharter.light_tower.status
            player.sendOverlayMessage(Component.translatable(
                    "message.deepcharter.light_tower.status",
                    tuning.minutesOf(litres),
                    litresText(litres),
                    litresText(tuning.tankLitres())));
        } else {
            player.sendOverlayMessage(Component.translatable("message.deepcharter.light_tower.dark"));
        }
    }

    private static String litresText(float litres) {
        return String.format(Locale.ROOT, "%.1f", litres);
    }

    /** The tower is broken or replaced: its light goes, and every glow whose chunk is loaded goes out at once. */
    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel server) {
            DrawSources.darkTower(server, pos);
            for (BlockPos glow : glows()) {
                clear(server, glow);
            }
            for (BlockPos stray : strays) {
                clear(server, stray);
            }
            glows = emptyGlows(lattice);
            strays.clear();
        }
        super.preRemoveSideEffects(pos, state);
    }

    /**
     * Its chunk unloads, or the tower is gone: its light holds nothing off. Its glows stay, and go out by themselves if
     * it does not return.
     */
    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel server) {
            DrawSources.darkTower(server, getBlockPos());
        }
        super.setRemoved();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putFloat("litres", litres);
        output.store("glows", Codec.LONG.listOf(), Arrays.stream(glows).boxed().toList());
        output.store("strays", BlockPos.CODEC.listOf(), List.copyOf(strays));
        output.putBoolean("warned", warned);
        if (burnedTo != NEVER) {
            output.putLong("burned_to", burnedTo);
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        float read = input.getFloatOr("litres", 0f);
        litres = Float.isFinite(read) ? Math.clamp(read, 0f, tuning.tankLitres()) : 0f;
        glows = emptyGlows(lattice);
        strays.clear();
        List<Long> saved = input.read("glows", Codec.LONG.listOf()).orElse(List.of());
        if (saved.size() == glows.length) {
            for (int index = 0; index < glows.length; index++) {
                glows[index] = saved.get(index);
            }
        } else {
            saved.stream().filter(glow -> glow != NONE).map(BlockPos::of).forEach(strays::add);
        }
        input.read("strays", BlockPos.CODEC.listOf()).ifPresent(strays::addAll);
        warned = input.getBooleanOr("warned", false);
        burnedTo = input.getLongOr("burned_to", NEVER);
    }
}
