package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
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
 * Notes (#2760) they meet: straight down one column, or with a walk in each hall, on which they go to a lamp they see
 * and to a radio they hear. It cuts nothing: where a pod would bore it goes slowly through the rock, and there it sees
 * nothing. It has a placer of its own, which looks as often as the game's does. What it has met it works out itself,
 * by the distance and the open way between.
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
    /** Blocks from which a lamp is made out: inside the fog of all these zones but the Spore Fields, which is 20. */
    private static final int LAMP_SEEN = 20;
    /** And the one on MOLE-0117, which is drawn past the fog. */
    private static final int MOLE_SEEN = 30;
    /** Blocks that a tier 1 wreck locator reaches. */
    private static final int LOCATOR = WreckTuning.DEFAULT.locatorRange(1);

    private static final double HEARD = PlacedNotesTuning.DEFAULT.hearBlocks();
    /** Ticks for which the radio crackles each time: five times, three seconds apart. */
    private static final int CRACKLES_FOR = 300;
    /** Looks after which the game has loaded all that a look uses. */
    private static final int WARM = 100;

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
    private int slowestLook;
    private long all;
    private int looks;
    private int slow;
    private int heardAt;
    private boolean turnedToTheMole;
    private boolean inLocatorsReach;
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

    /** Whether the game knows what everybody has explored, as it does by the time a crew comes this far down. */
    boolean isReady() {
        return placer.isReady();
    }

    /** One tick; false once they stand on the last crust. */
    public boolean tick() {
        if (++ticks % PlacedNotesTuning.DEFAULT.lookTicks() == 0) {
            // Its own work: other tests' chunks and the collector pause the clock on the wall.
            long took = ProcessorTime.nanos(() -> placer.look(List.of(player), ticks));
            if (took > slowest) {
                slowest = took;
                slowestLook = looks;
            }
            all += took;
            slow += looks >= WARM && took > 3_000_000 ? 1 : 0;
            looks++;
        }
        for (PlacedNote note : PlacedNote.values()) {
            place(note).ifPresent(at -> {
                lay.put(note, at);
                if (isBy(note, at, PlacedNotesTuning.DEFAULT.metBlocks())) {
                    met.add(note);
                }
                inLocatorsReach |= note == PlacedNote.MOLE
                        && zone().equals(Optional.of(note))
                        && player.blockPosition().closerThan(at, LOCATOR);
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

    private boolean isBy(PlacedNote note, BlockPos at, double range) {
        Vec3 to = note == PlacedNote.MOLE
                ? Vec3.atLowerCornerWithOffset(at, 1, Mole0117Block.HEIGHT + 0.1, 1)
                : Vec3.atBottomCenterOf(at).add(0, 0.2, 0);
        Vec3 eye = player.getEyePosition();
        return eye.closerThan(to, range)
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

    /** Whether the Mole's radio crackles for them now: for some seconds as they come near, then not for minutes. */
    private boolean isHeard(BlockPos mole) {
        boolean near = player.position().closerThan(Vec3.atCenterOf(mole), HEARD);
        if (near && (heardAt == 0 || ticks - heardAt >= PlacedNotesTuning.DEFAULT.hearAgain())) {
            heardAt = ticks;
        }
        boolean crackles = near && heardAt > 0 && ticks - heardAt < CRACKLES_FOR;
        turnedToTheMole |= crackles;
        return crackles;
    }

    /** Whether MOLE-0117 lay in a tier 1 locator's reach while they were in its zone. They have none themselves. */
    public boolean wasInLocatorsReach() {
        return inLocatorsReach;
    }

    /** Whether they heard the Mole's radio and turned toward it, whether they came to it or not. */
    public boolean turnedToTheMole() {
        return turnedToTheMole;
    }

    /**
     * Turns to a lamp that they see and have not been to, as a light in these halls is what a crew goes to, and to the
     * Mole's radio.
     */
    private void turnToALamp() {
        for (PlacedNote note : PlacedNote.values()) {
            Optional<BlockPos> at = place(note);
            if (at.isPresent()
                    && !met.contains(note)
                    && (note == PlacedNote.MOLE
                            ? isBy(note, at.get(), MOLE_SEEN) || isHeard(at.get())
                            : isBy(note, at.get(), LAMP_SEEN))) {
                heading = Math.atan2(
                        at.get().getZ() + 0.5 - player.getZ(), at.get().getX() + 0.5 - player.getX());
            }
        }
    }

    /** A step along the ground, up or down with it; off a wall, a well or the edge of the walk they turn. */
    private void walk() {
        if (walks % 40 == 0) {
            turnToALamp();
        }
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

    /** What its looks cost, for the log. */
    public String cost() {
        return String.format(
                "%s looks, %.2f ms on average, %.2f at most, at look %s; %s of those after the first %s over 3 ms",
                looks, all / 1e6 / looks, slowest / 1e6, slowestLook, slow, WARM);
    }
}
