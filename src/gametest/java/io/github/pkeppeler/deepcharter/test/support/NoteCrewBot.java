package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * One player of a charter who goes from over layer 3 down to the last crust as a crew would, for how many of the placed
 * Notes (#2760) they meet: straight down one column, or with a walk in each hall. It cuts nothing: where a pod would
 * bore it goes slowly through the rock, and there it sees nothing. It has a placer of its own, which looks as often as
 * the game's does. What it has met it works out itself, by the distance and the open way between.
 */
public final class NoteCrewBot {
    /** Blocks a tick in open space, and ticks a block in rock: faster than any drill there, so a hard case. */
    private static final double FALLS = 0.8;

    private static final int BORES = 8;
    private static final int LANDED = 40;
    private static final double WALKS = 0.25;
    private static final int WALK_TICKS = 700;
    /** Blocks from the column that a walk stays within. */
    public static final int WALK_REACH = 40;

    private static final int HALL = 6;

    private final ServerLevel level;
    private final ServerPlayer player;
    private final CharterId charter;
    private final NotePlacer placer;
    private final boolean explores;
    private final BlockPos column;
    private final RandomSource random;
    private final Set<PlacedNote> met = EnumSet.noneOf(PlacedNote.class);
    private final Map<PlacedNote, BlockPos> lay = new EnumMap<>(PlacedNote.class);
    private final Set<PlacedNote> walked = EnumSet.noneOf(PlacedNote.class);
    private long slowest;
    private int open;
    private int waits;
    private int walks;
    private double heading;
    private int ticks;

    public NoteCrewBot(ServerLevel level, ServerPlayer player, CharterId charter, BlockPos column, boolean explores) {
        this.level = level;
        this.player = player;
        this.charter = charter;
        this.placer = new NotePlacer(level);
        this.explores = explores;
        this.column = column;
        this.random = RandomSource.create(column.asLong());
        player.setPos(Vec3.atBottomCenterOf(column));
    }

    /** One tick; false once they stand on the last crust. */
    public boolean tick() {
        if (++ticks % PlacedNotesTuning.DEFAULT.lookTicks() == 0) {
            long from = System.nanoTime();
            placer.look(List.of(player));
            slowest = Math.max(slowest, System.nanoTime() - from);
        }
        for (PlacedNote note : PlacedNote.values()) {
            place(note).ifPresent(at -> {
                lay.put(note, at);
                if (isBy(note, at)) {
                    met.add(note);
                }
            });
        }
        if (walks > 0) {
            walks--;
            walk();
            return true;
        }
        if (waits > 0) {
            waits--;
            return true;
        }
        goDown();
        return player.getY() > TestLayers.band(level, 5).minY() + 6;
    }

    private Optional<BlockPos> place(PlacedNote note) {
        return PlacedNotesData.placeOf(level.getServer(), charter, note)
                .map(place -> place.sheet().at().pos());
    }

    private boolean isBy(PlacedNote note, BlockPos at) {
        Vec3 to = note == PlacedNote.MOLE
                ? Vec3.atLowerCornerWithOffset(at, 1, Mole0117Block.HEIGHT + 0.1, 1)
                : Vec3.atBottomCenterOf(at).add(0, 0.2, 0);
        Vec3 eye = player.getEyePosition();
        return eye.closerThan(to, PlacedNotesTuning.DEFAULT.metBlocks())
                && isOpen(BlockPos.containing(eye))
                && level.clip(new ClipContext(eye, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
                                .getType()
                        == HitResult.Type.MISS;
    }

    private boolean isOpen(BlockPos at) {
        return level.getBlockState(at).getCollisionShape(level, at).isEmpty();
    }

    private void goDown() {
        BlockPos under = player.blockPosition().below();
        if (isOpen(under)) {
            open++;
            player.setPos(player.position().add(0, -FALLS, 0));
            return;
        }
        if (open >= HALL) {
            waits = LANDED;
            Optional<PlacedNote> here = zone();
            if (explores && here.isPresent() && walked.add(here.get())) {
                walks = WALK_TICKS;
                heading = random.nextDouble() * 2 * Math.PI;
            }
            open = 0;
            return;
        }
        open = 0;
        waits = BORES;
        player.setPos(Vec3.atBottomCenterOf(under));
    }

    private Optional<PlacedNote> zone() {
        return List.of(PlacedNote.values()).stream()
                .filter(note -> {
                    Zones.Span rows = note.rows(TestLayers.band(level, note.layer()));
                    return player.getBlockY() >= rows.low() && player.getBlockY() <= rows.high();
                })
                .findFirst();
    }

    /** A step along the ground, up or down with it; off a wall, a well or the edge of the walk they turn. */
    private void walk() {
        double x = player.getX() + WALKS * Math.cos(heading);
        double z = player.getZ() + WALKS * Math.sin(heading);
        boolean inside = Math.abs(x - column.getX()) <= WALK_REACH && Math.abs(z - column.getZ()) <= WALK_REACH;
        for (int up = 2; inside && up >= -3; up--) {
            BlockPos at = BlockPos.containing(x, player.getBlockY() + up, z);
            if (isOpen(at) && isOpen(at.above()) && !isOpen(at.below())) {
                player.setPos(x, at.getY(), z);
                return;
            }
        }
        heading += (random.nextBoolean() ? 1 : -1) * (0.5 + random.nextDouble());
    }

    public Set<PlacedNote> met() {
        return met;
    }

    /** Where each lies that has been set, met or not. */
    public Map<PlacedNote, BlockPos> lay() {
        return lay;
    }

    public ServerPlayer player() {
        return player;
    }

    /** The longest a look took, in milliseconds. */
    public double slowestMillis() {
        return slowest / 1e6;
    }
}
