package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * One dive in the pilot's own keys (#2792): out of a dry room, straight down through the layer's real rock, and home up
 * the same shaft. It measures how often lava and water set to stone in the shaft, and whether that shuts the pod in.
 *
 * <p>Down, the pilot holds sprint, brakes a fall with the rotor and steps two blocks aside from a slab the drill
 * refuses. They turn for home as the gauges say: a full hold, a load near what the rotor climbs with, a tank near what
 * the climb takes, or a hull under two fifths. Home, they fly back along the way they came. Turning to a side is staged
 * as {@link BoreBot.Side#face} does it. Mobs near the pod are taken away, so nothing but the ground acts on it.
 *
 * <p>A pod that is shut in has not come home. To see what else lies over it, the test then takes the row over its
 * head away after {@link #OPENS_AFTER} ticks, over and over. That is no control of the game's.
 */
public final class ShaftDive {
    /** When the pilot presses the lining key. */
    public enum Lines {
        NEVER,
        /** As the handbook says: at lava, stop and press; again lines the ring. */
        AT_LAVA,
        /** At every slab, whether lava is near or not. */
        EVERY_SLAB
    }

    /**
     * What a dive is flown with.
     *
     * @param fullLoad the share of the load the rotor climbs with at which the pilot turns for home
     */
    public record Rig(
            EntityType<PodEntity> type,
            Map<ComponentTrack, Integer> parts,
            Lines lines,
            int mostRows,
            double fullLoad) {}

    /** How it ended. */
    public enum End {
        HOME,
        SHUT_IN,
        WRECKED,
        STRANDED,
        /** The held rotor does not lift it out of water that falls down the shaft, with nothing over it. */
        HELD_DOWN,
        ASTRAY
    }

    private enum Phase {
        DOWN,
        ASIDE,
        HOME
    }

    /** A cell the pod has been in: when it last was, and when stone first stood there after. */
    private static final class Cell {
        private int last;
        private int shut = -1;
        private boolean solid;
    }

    private static final int OPENS_AFTER = 40;
    /** Ticks on one slab after which the pilot tries beside it, once a row: the layer's rock takes about two seconds. */
    private static final int TIRES_AFTER = 200;

    private static final int LOOKS_EVERY = 5;
    private static final int STILL_TICKS = 100;
    private static final int ASTRAY_TICKS = 2600;
    private static final int MOST_TICKS = 30_000;
    private static final int MOST_ASIDES = 40;
    private static final int MAX_DRIFT = 5;
    /** A hull has 0.05 of a block on each side in its own bore: a pilot drives against the far wall and goes up. */
    private static final double ON_LINE = 0.06;

    private static final double BY_THE_WALL = 0.35;
    /** Ticks without a move after which the pilot feels for the opening, and for how long each way. */
    private static final int FEELS_AFTER = 20;

    private static final int FEELS_FOR = 8;
    private static final int RACK_LOW = 12;

    private final ServerLevel level;
    private final MockPlayer pilot;
    private final Rig rig;
    private final String name;
    private final BlockPos room;
    private final int layer;
    private final PodEntity pod;
    private final Map<BlockPos, Cell> passed = new HashMap<>();
    private final Map<BlockPos, String> walls = new HashMap<>();
    private final List<Vec3> trail = new ArrayList<>();
    private final Map<String, Integer> kinds = new TreeMap<>();
    private final Map<Integer, Integer> zones = new TreeMap<>();
    private final List<Integer> delays = new ArrayList<>();
    private final Map<BlockPos, String> leaks = new HashMap<>();
    private final Set<BoreBot.Side> refused = EnumSet.noneOf(BoreBot.Side.class);

    private Phase phase = Phase.DOWN;
    private BoreBot.Side side = BoreBot.Side.EAST;
    private double asideFrom;
    private double lastAlong;
    private int asides;
    private int onSlab;
    private int slabY;
    private int tiredY = Integer.MAX_VALUE;
    private int slowSlabs;
    private final Map<String, Integer> slowIn = new TreeMap<>();
    private int idle;
    private int ticks;
    private int turnedAt = -1;
    private int turnedY;
    private String turnedFor = "";
    private int bricks;
    private int lastStock;
    private boolean covered;
    private int linedY = Integer.MAX_VALUE;
    private int next;
    private int stillAt = -1;
    private double stillY;
    private int still;
    private int shutFor;
    private int openings;
    private @Nullable End end;
    private String shutAs = "";
    private int shutOnTurn;
    private double leastHull;
    private boolean everShut;

    public ShaftDive(GameTestHelper helper, ServerLevel level, MockPlayer pilot, Rig rig, String name, BlockPos room) {
        this.level = level;
        this.pilot = pilot;
        this.rig = rig;
        this.name = name;
        this.room = room;
        this.layer = LayerChain.layerAt(level, room.getY() - 20).orElseThrow().layer();
        this.pod = TestEntities.create(rig.type(), level);
        int half = pod.chassis().boreWidth() / 2 + 2;
        RoomCarver.carve(
                level, room.offset(-half, 0, -half), room.offset(half, 7, half), Blocks.AIR.defaultBlockState());
        clearTheWay(half + MAX_DRIFT);
        double middle = pod.chassis().boreWidth() % 2 == 0 ? 0 : 0.5;
        pod.setPos(room.getX() + middle, room.getY(), room.getZ() + middle);
        level.addFreshEntity(pod);
        rig.parts().forEach((track, tier) -> ScannerPods.fit(level.getServer(), pilot.player(), pod, track, tier));
        pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
        pod.setHull(pod.maxHull());
        PodCoolant.setQuenches(pod, PodCoolant.capacity(pod));
        if (rig.lines() != Lines.NEVER || rig.parts().containsKey(ComponentTrack.LINER)) {
            fillRack();
        }
        // arrived-ok: a server GameTest's mock, sent into chunks the test holds
        pilot.teleportTo(level, pod.position(), 0f, 0f);
        pilot.player().setGameMode(GameType.SURVIVAL);
        expect(helper, pilot.player().startRiding(pod), "the pilot of %s could not board", name);
        leastHull = pod.hull();
        lastStock = PodLining.of(pod).bricks();
    }

    /**
     * A pilot hears the gas on a sounder and goes round Company rock, and this one bores blind: both are the layer's
     * plain rock under the room. Written without an update, so no fluid beside them wakes.
     */
    private void clearTheWay(int reach) {
        int floor = TestLayers.band(level, layer).minY() + 8;
        for (BlockPos at : BlockPos.betweenClosed(
                room.getX() - reach,
                floor,
                room.getZ() - reach,
                room.getX() + reach,
                room.getY() - 1,
                room.getZ() + reach)) {
            BlockState state = level.getBlockState(at);
            if (state.is(HazardBlocks.GAS_POCKET) || state.is(HazardBlocks.UNDIGGABLE)) {
                level.setBlock(at, LayerBlocks.layerGround(layer).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** One tick; true once the dive is over. */
    public boolean tick() {
        ticks++;
        level.getEntitiesOfClass(Mob.class, pod.getBoundingBox().inflate(24)).forEach(Mob::discard);
        pilot.player().setHealth(pilot.player().getMaxHealth());
        pilot.player().setAirSupply(pilot.player().getMaxAirSupply());
        pass();
        if (ticks % LOOKS_EVERY == 0) {
            look();
        }
        stock();
        leastHull = Math.min(leastHull, pod.hull());
        if (end == null) {
            if (pod.hull() <= 0f || pod.isRemoved()) {
                finish(End.WRECKED);
            } else if (pod.stranded()) {
                finish(End.STRANDED);
            } else if (ticks > MOST_TICKS) {
                finish(End.ASTRAY);
            } else {
                pilot.setInput(phase == Phase.HOME ? home() : down());
            }
        }
        return end != null;
    }

    private void finish(End how) {
        look();
        end = everShut ? End.SHUT_IN : how;
        if (everShut && how != End.HOME) {
            shutAs += " then " + how;
        }
        pilot.releaseInput();
        pilot.player().stopRiding();
        pilot.player().setGameMode(GameType.CREATIVE);
        pod.discard();
    }

    // ---- the way down ----

    private Input down() {
        if (PodLining.working(pod)) {
            idle = 0;
            return Input.EMPTY;
        }
        if (phase == Phase.DOWN && pod.onGround() && line()) {
            return Input.EMPTY;
        }
        String reason = reasonToTurn();
        if (!reason.isEmpty() && pod.onGround()) {
            turnedFor = reason;
            turnedAt = ticks;
            turnedY = pod.getBlockY();
            phase = Phase.HOME;
            next = trail.size() - 1;
            look();
            shutOnTurn = shutRows();
            return Inputs.JUMP;
        }
        boolean brakes = !pod.onGround() && -pod.getDeltaMovement().y > EarlyRunModel.DRIVE_DOWN_SINK;
        if (phase == Phase.ASIDE) {
            boolean stands = Math.abs(side.along(pod) - lastAlong) < 1e-4 && !pod.drilling();
            lastAlong = side.along(pod);
            idle = stands ? idle + 1 : 0;
            if (side.along(pod) - asideFrom >= BoreBot.SIDE_STEP - 0.05 || !pod.onGround()) {
                phase = Phase.DOWN;
                refused.clear();
                idle = 0;
            } else if (idle >= BoreBot.STUCK_TICKS) {
                refused.add(side);
                stepAside();
            } else {
                return Inputs.FORWARD;
            }
        } else {
            idle = pod.onGround() && !pod.drilling() ? idle + 1 : 0;
            int y = pod.getBlockY();
            onSlab = pod.drilling() && y == slabY ? onSlab + 1 : 0;
            slabY = y;
            if (onSlab == TIRES_AFTER) {
                slowSlabs++;
                under().forEach((block, cells) -> slowIn.merge(block, 1, Integer::sum));
            }
            boolean tires = onSlab >= TIRES_AFTER && y != tiredY;
            if (idle >= BoreBot.STUCK_TICKS || tires) {
                tiredY = tires ? y : tiredY;
                onSlab = 0;
                stepAside();
                return Inputs.FORWARD;
            }
        }
        return brakes ? BoreBot.withRotor(Inputs.SPRINT) : Inputs.SPRINT;
    }

    private void stepAside() {
        asides++;
        idle = 0;
        phase = Phase.ASIDE;
        BoreBot.Side way = side.turnedRight();
        for (int turn = 0; turn < 4; turn++, way = way.turnedRight()) {
            double x = pod.getX() + way.dx * BoreBot.SIDE_STEP - room.getX();
            double z = pod.getZ() + way.dz * BoreBot.SIDE_STEP - room.getZ();
            if (!refused.contains(way) && Math.abs(x) <= MAX_DRIFT && Math.abs(z) <= MAX_DRIFT) {
                break;
            }
        }
        side = way;
        side.face(pod);
        asideFrom = side.along(pod);
        lastAlong = asideFrom;
    }

    /** Presses the lining key where the rig's pilot does; true while there is something to lay. */
    private boolean line() {
        boolean wants = switch (rig.lines()) {
            case NEVER -> false;
            case AT_LAVA -> BoreBot.lavaToLine(pod);
            case EVERY_SLAB -> linedY != pod.getBlockY();
        };
        if (rig.lines() == Lines.AT_LAVA && !wants && covered) {
            covered = false;
            wants = true;
        } else if (rig.lines() == Lines.AT_LAVA && wants) {
            covered = true;
        }
        if (!wants || PodLining.plan(pod, true).isEmpty()) {
            linedY = pod.getBlockY();
            return false;
        }
        PodLining.toggle(pilot.player());
        return PodLining.working(pod);
    }

    private String reasonToTurn() {
        PodStats stats = PodStats.of(pod);
        PodLoad load = PodLoad.of(pod, stats);
        double climb = room.getY() - pod.getY();
        double needs = ReturnGauge.percentToClimb(
                        stats,
                        load.lift(),
                        pod.gravityPull(PodTuning.DEFAULT.movement().gravity()),
                        EngineSoot.burnMultiplier(pod),
                        climb)
                .orElse(100);
        if (pod.cargoUsed() >= stats.cargoSlots()) {
            return "full hold";
        }
        if (load.load() >= rig.fullLoad() * load.climbLimit()) {
            return "load";
        }
        if (pod.fuel() <= needs * 1.5 + 5) {
            return "fuel";
        }
        if (pod.hull() <= 0.4 * pod.maxHull()) {
            return "hull";
        }
        if (climb >= rig.mostRows()) {
            return "rows";
        }
        if (pod.getY() <= TestLayers.band(level, layer).minY() + 8) {
            return "floor";
        }
        return asides > MOST_ASIDES ? "no way down" : "";
    }

    // ---- the way home ----

    private Input home() {
        while (next >= 0 && isAt(trail.get(next))) {
            next--;
        }
        if (next < 0 || pod.getY() >= room.getY()) {
            finish(End.HOME);
            return Input.EMPTY;
        }
        if (next != stillAt || pod.getY() > stillY + 0.4) {
            stillAt = next;
            stillY = pod.getY();
            still = 0;
            shutFor = 0;
        } else {
            still++;
        }
        if (still >= STILL_TICKS) {
            List<BlockPos> over = overhead();
            if (!over.isEmpty()) {
                if (!everShut) {
                    everShut = true;
                    shutAs = String.format(
                            Locale.ROOT,
                            "at y %d (zone %d), %d up from the turn, %d s after it, under %d rows %s",
                            pod.getBlockY(),
                            zone(pod.getBlockY()),
                            pod.getBlockY() - turnedY,
                            (ticks - turnedAt) / 20,
                            rowsOverhead(),
                            count(over));
                }
                if (++shutFor >= OPENS_AFTER) {
                    over.forEach(cell -> level.destroyBlock(cell, false));
                    openings++;
                    shutFor = 0;
                }
            } else if (still > ASTRAY_TICKS) {
                boolean falls = level.getFluidState(pod.blockPosition()).is(FluidTags.WATER)
                        && !level.getFluidState(pod.blockPosition()).isSource();
                shutAs += String.format(
                        Locale.ROOT, " at %s for %s, load %s", pod.position(), trail.get(next), PodLoad.of(pod));
                finish(falls && pod.onGround() ? End.HELD_DOWN : End.ASTRAY);
                return Input.EMPTY;
            }
        }
        Vec3 to = trail.get(next);
        double dx = to.x - pod.getX();
        double dz = to.z - pod.getZ();
        boolean low = pod.getY() < to.y + 0.1;
        boolean feels =
                low && still >= FEELS_AFTER && still < STILL_TICKS && overhead().isEmpty();
        if (feels && still / FEELS_FOR % 5 < 4) {
            BoreBot.Side.values()[still / FEELS_FOR % 5].face(pod);
            return Inputs.FORWARD_JUMP;
        }
        double off = Math.max(Math.abs(dx), Math.abs(dz));
        if (off > ON_LINE && !(pod.horizontalCollision && off < BY_THE_WALL)) {
            BoreBot.Side way = Math.abs(dx) > Math.abs(dz)
                    ? dx > 0 ? BoreBot.Side.EAST : BoreBot.Side.WEST
                    : dz > 0 ? BoreBot.Side.SOUTH : BoreBot.Side.NORTH;
            way.face(pod);
            // Stone in a level stretch is ahead, where the drill bites: it needs the ground.
            return low && still < STILL_TICKS / 2 ? Inputs.FORWARD_JUMP : Inputs.FORWARD;
        }
        return low ? Inputs.JUMP : Input.EMPTY;
    }

    private boolean isAt(Vec3 to) {
        return Math.abs(to.x - pod.getX()) <= BY_THE_WALL
                && Math.abs(to.z - pod.getZ()) <= BY_THE_WALL
                && pod.getY() >= to.y - 0.1;
    }

    /** What lies on the row over the pod's head where it has been before. */
    private List<BlockPos> overhead() {
        return solid(headRow());
    }

    /** The first row that no part of the hull is in. */
    private int headRow() {
        return Mth.ceil(pod.getBoundingBox().maxY - 0.01);
    }

    private List<BlockPos> solid(int y) {
        PodFootprint foot = PodFootprint.of(pod);
        List<BlockPos> cells = new ArrayList<>();
        for (int x = foot.lowX(); x < foot.lowX() + foot.width(); x++) {
            for (int z = foot.lowZ(); z < foot.lowZ() + foot.width(); z++) {
                BlockPos cell = new BlockPos(x, y, z);
                if (passed.containsKey(cell) && isSolid(cell)) {
                    cells.add(cell);
                }
            }
        }
        return cells;
    }

    private Map<String, Integer> under() {
        PodFootprint foot = PodFootprint.of(pod);
        List<BlockPos> cells = new ArrayList<>();
        BlockPos.betweenClosed(
                        foot.lowX(),
                        foot.feetY() - 1,
                        foot.lowZ(),
                        foot.lowX() + foot.width() - 1,
                        foot.feetY() - 1,
                        foot.lowZ() + foot.width() - 1)
                .forEach(at -> cells.add(at.immutable()));
        return count(cells);
    }

    private int rowsOverhead() {
        int rows = 0;
        int y = headRow();
        for (int clear = 0; clear < pod.chassis().boreHeight() && y < room.getY(); y++) {
            boolean shut = !solid(y).isEmpty();
            rows += shut ? 1 : 0;
            clear = shut ? 0 : clear + 1;
        }
        return rows;
    }

    // ---- what is watched ----

    private void pass() {
        AABB box = pod.getBoundingBox().deflate(0.01);
        BlockPos.betweenClosedStream(box).forEach(at -> {
            if (at.getY() < room.getY()) {
                Cell cell = passed.computeIfAbsent(at.immutable(), fresh -> new Cell());
                cell.last = ticks;
            }
        });
        if (phase != Phase.HOME) {
            Vec3 at = pod.position();
            if (trail.isEmpty() || trail.getLast().distanceTo(at) >= 0.5) {
                trail.add(at);
            }
            if (pod.onGround()) {
                remember();
            }
        }
    }

    /** The walls round the pod as it leaves them, for where lava came in later. */
    private void remember() {
        PodFootprint foot = PodFootprint.of(pod);
        for (BlockPos at : BlockPos.betweenClosed(
                foot.lowX() - 1,
                foot.feetY() - 1,
                foot.lowZ() - 1,
                foot.lowX() + foot.width(),
                foot.feetY() + foot.height(),
                foot.lowZ() + foot.width())) {
            walls.put(at.immutable(), idOf(level.getBlockState(at)));
        }
    }

    private void look() {
        AABB hull = pod.getBoundingBox();
        for (Map.Entry<BlockPos, Cell> entry : passed.entrySet()) {
            BlockPos at = entry.getKey();
            Cell cell = entry.getValue();
            boolean solid = isSolid(at);
            if (solid && !cell.solid && hull.intersects(new AABB(at))) {
                continue;
            }
            if (solid && !cell.solid) {
                BlockState state = level.getBlockState(at);
                kinds.merge(idOf(state), 1, Integer::sum);
                if (cell.shut < 0) {
                    cell.shut = ticks;
                    delays.add(ticks - cell.last);
                    zones.merge(zone(at.getY()), 1, Integer::sum);
                    if (!state.is(SlagBrick.BLOCK)) {
                        findLeak(at);
                    }
                }
            }
            cell.solid = solid;
        }
    }

    /** Where lava stands beside the shaft within reach of new stone, and what stood there as the pod went by. */
    private void findLeak(BlockPos stone) {
        for (BlockPos at : BlockPos.betweenClosed(stone.offset(-7, 0, -7), stone.offset(7, 8, 7))) {
            if (!passed.containsKey(at)
                    && !leaks.containsKey(at)
                    && level.getFluidState(at).is(FluidTags.LAVA)) {
                for (Direction way : Direction.values()) {
                    if (passed.containsKey(at.relative(way))) {
                        leaks.put(at.immutable(), describeLeak(at.immutable(), way));
                        break;
                    }
                }
            }
        }
    }

    private String describeLeak(BlockPos at, Direction way) {
        String inwards = way == Direction.DOWN ? "from over" : way == Direction.UP ? "from under" : "from beside";
        return inwards + " " + walls.getOrDefault(at, "never beside the pod at rest")
                + (level.getFluidState(at).isSource() ? " source" : " flowing");
    }

    private void stock() {
        int stock = PodLining.of(pod).bricks();
        bricks += Math.max(0, lastStock - stock);
        boolean uses = rig.lines() != Lines.NEVER || rig.parts().containsKey(ComponentTrack.LINER);
        if (uses && stock < RACK_LOW) {
            // The brick press makes them of the rock the pod bores; the count of bricks says what it would have to.
            fillRack();
        }
        lastStock = PodLining.of(pod).bricks();
    }

    private void fillRack() {
        int room = PodLining.rackSize(pod) - PodLining.of(pod).bricks();
        PodLining.modify(pod, state -> state.racking(Math.max(0, room)));
    }

    private int shutRows() {
        Set<Integer> rows = new TreeSet<>();
        passed.forEach((at, cell) -> {
            if (cell.solid) {
                rows.add(at.getY());
            }
        });
        return rows.size();
    }

    private boolean isSolid(BlockPos at) {
        BlockState state = level.getBlockState(at);
        return !state.getCollisionShape(level, at).isEmpty();
    }

    private int zone(int y) {
        LayerChain.Band band = TestLayers.band(level, layer);
        return y > band.maxY() ? -1 : Zones.index(band, y);
    }

    private Map<String, Integer> count(List<BlockPos> cells) {
        Map<String, Integer> count = new TreeMap<>();
        cells.forEach(cell -> count.merge(idOf(level.getBlockState(cell)), 1, Integer::sum));
        return count;
    }

    private static String idOf(BlockState state) {
        Block block = state.getBlock();
        String id = BuiltInRegistries.BLOCK.getKey(block).getPath();
        if (SlagBrickBlock.isCracked(state)) {
            return id + "(cracked)";
        }
        return block == Blocks.LAVA && !state.getFluidState().isSource() ? "flowing_lava" : id;
    }

    // ---- what it found ----

    public @Nullable End end() {
        return end;
    }

    public boolean madeStone() {
        return kinds.keySet().stream().anyMatch(Set.of("stone", "cobblestone", "obsidian")::contains);
    }

    /** Ticks from the pod's leaving a cell to the first stone in it. */
    public List<Integer> delays() {
        return delays;
    }

    /** Cells of the shaft that something first closed in, by zone from the top. */
    public Map<Integer, Integer> zones() {
        return zones;
    }

    public String result() {
        List<Integer> sorted = delays.stream().sorted().toList();
        Map<String, Integer> ways = new TreeMap<>();
        leaks.values().forEach(leak -> ways.merge(leak, 1, Integer::sum));
        return String.format(
                Locale.ROOT,
                "%s: %s%s; %d rows down in %d s, turned for %s, home leg %d s, asides %d (slow slabs %d in %s); set in the shaft %s by zone %s,"
                        + " first %s s after the pod, median %s; %d rows shut at the turn; %d openings; bricks %d, coolant"
                        + " left %d, least hull %.0f of %.0f, fuel left %.0f%%; lava in %s",
                name,
                end,
                shutAs.isEmpty() ? "" : " " + shutAs,
                room.getY() - turnedY,
                turnedAt / 20,
                turnedFor,
                (ticks - turnedAt) / 20,
                asides,
                slowSlabs,
                slowIn,
                kinds,
                zones,
                sorted.isEmpty() ? "-" : sorted.getFirst() / 20.0,
                sorted.isEmpty() ? "-" : sorted.get(sorted.size() / 2) / 20.0,
                shutOnTurn,
                openings,
                bricks,
                PodCoolant.quenches(pod),
                leastHull,
                pod.maxHull(),
                pod.fuel(),
                ways);
    }

    /** Each place lava came in, for a lined shaft's leaks. */
    public List<String> leakLines() {
        return leaks.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(leak -> name + " leak " + leak.getKey().toShortString() + " " + leak.getValue())
                .toList();
    }
}
