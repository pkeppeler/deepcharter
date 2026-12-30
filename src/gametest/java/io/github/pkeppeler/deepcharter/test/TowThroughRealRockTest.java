package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2781 with the real drill in the real rock: what a pod dug, a tug brings its wreck home through,
 * and a Badger makes a drift of its own high enough for a Hauler by driving it once more a row lower.
 */
public class TowThroughRealRockTest {
    private static final int X = 17600;
    private static final int Z = 20000;
    /** Blocks between two digs. */
    private static final int STEP = 64;

    /** Layers dug in, from the first. The five there are take five minutes, so all were measured once (PR #2789). */
    private static final int LAYERS = 1;
    /** The speed a pilot falls into a cave at: under the hard landing. */
    private static final double BRAKED = -0.6;
    /** The first layer whose caves hold lava and water side by side: what they leave in a bore holds a tow. */
    private static final int WET_LAYER = 4;
    /** Sticks of dynamite a crew sets on one row at most. */
    private static final int CHARGES_MOST = 2;
    /** Ticks an iron pick takes for a block of cobblestone. */
    private static final int PICK_TICKS = 12;
    /** Ticks a pod's drill does nothing before the rock ahead counts as refused. */
    private static final int REFUSED_TICKS = 60;

    private static final double SPEED = 0.35;
    /** Where the drift is cut, in the middle of layer 4: Haulers lie there. */
    private static final int DRIFT_X = 17600;

    private static final int DRIFT_Z = 19900;
    private static final int DRIFT_FLOOR = TestLayers.worldY(4, 128);
    private static final int DRIFT = 20;
    /** Seconds the second pass through the drift may take. */
    private static final double SECOND_PASS_MOST = 60;

    /** A leg of a dig: a direction and how many blocks of it. */
    private record Leg(Direction way, int blocks) {}

    private static final List<Leg> SHAFT_WITH_TWO_BENDS = List.of(
            new Leg(Direction.DOWN, 12),
            new Leg(Direction.EAST, 9),
            new Leg(Direction.DOWN, 10),
            new Leg(Direction.SOUTH, 9),
            new Leg(Direction.DOWN, 5));

    /** A pod digging its legs with its pilot's keys, and the way it went. */
    private static final class Dig {
        final PodEntity pod;
        final MockPlayer pilot;
        final List<Leg> legs;
        final List<Vec3> way = new ArrayList<>();
        private int leg;
        private double from = Double.NaN;
        private int still;
        private Vec3 was = Vec3.ZERO;
        int refused;
        /** The ticks each finished leg took. */
        final List<Integer> took = new ArrayList<>();

        private int legTicks;
        /** Legs not dug, because a fall into a cave wrecked the pod first. */
        int cut;

        Dig(PodEntity pod, MockPlayer pilot, List<Leg> legs) {
            this.pod = pod;
            this.pilot = pilot;
            // Lava and the fall into a cave are not what is measured.
            pilot.player().getAbilities().invulnerable = true;
            this.legs = legs;
        }

        boolean done() {
            return leg == legs.size();
        }

        /** Holds the keys of the leg; one that the rock refuses for a minute is left. */
        void tick() {
            Vec3 at = pod.position();
            if (way.isEmpty() || way.getLast().distanceTo(at) > 0.05) {
                way.add(at);
            }
            pod.setFuel(100f);
            pod.setHull(pod.maxHull());
            // Gas is not what is measured: a blast ends a dig before its bends.
            BlockPos.betweenClosedStream(pod.getBoundingBox().inflate(3))
                    .filter(cell -> pod.level().getBlockState(cell).is(HazardBlocks.GAS_POCKET))
                    .forEach(cell -> pod.level().setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState()));
            // As a pilot brakes a fall into a cave.
            pod.setDeltaMovement(
                    pod.getDeltaMovement().with(Direction.Axis.Y, Math.max(BRAKED, pod.getDeltaMovement().y)));
            if (pod.getControllingPassenger() == null) {
                // A fall into a cave wrecked the pod: that is the foot of its way.
                cut = legs.size() - leg;
                leg = legs.size();
                return;
            }
            Leg now = legs.get(leg);
            double along =
                    at.get(now.way.getAxis()) * now.way.getAxisDirection().getStep();
            if (Double.isNaN(from)) {
                from = along;
            }
            still = at.distanceTo(was) < 1e-3 && !pod.drilling() ? still + 1 : 0;
            was = at;
            if (still > REFUSED_TICKS) {
                blast(now.way);
                still = 0;
                refused++;
            }
            legTicks++;
            if (along - from >= now.blocks && pod.onGround()) {
                took.add(legTicks);
                legTicks = 0;
                leg++;
                from = Double.NaN;
                pilot.setInput(Input.EMPTY);
                return;
            }
            if (now.way.getAxis().isHorizontal()) {
                pod.setYRot(now.way.toYRot());
            }
            pilot.setInput(now.way == Direction.DOWN ? Inputs.SPRINT : Inputs.FORWARD);
        }

        /** Takes the next slab out where a stock drill does not bite (Company rock), as a charge does. */
        private void blast(Direction way) {
            int wide = pod.chassis().boreWidth();
            BlockPos low = BlockPos.containing(
                    pod.getX() - wide / 2.0 + 0.01, pod.getY() + 0.01, pod.getZ() - wide / 2.0 + 0.01);
            BlockPos high = low.offset(wide - 1, pod.chassis().boreHeight() - 1, wide - 1);
            for (BlockPos cell : BlockPos.betweenClosed(
                    low.relative(way), way == Direction.DOWN ? high.atY(low.getY() - 1) : high.relative(way))) {
                pod.level().setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
            }
        }
    }

    /** A flight up a dug way: a tug with the wreck, in the middle or a corner of the bore, or the pod itself. */
    private enum Flight {
        MIDDLE(0, false),
        CORNER(1, false),
        OTHER_CORNER(-1, false),
        ITSELF(0, false),
        PICK(0, true),
        CHARGE(0, true);

        final int side;
        final boolean clears;

        Flight(int side, boolean clears) {
            this.side = side;
            this.clears = clears;
        }
    }

    private static boolean isStuckLine(Component line) {
        return line.getContents() instanceof TranslatableContents told
                && told.getKey().startsWith("message.deepcharter.towing.stuck");
    }

    /** One pod's dig in one layer, and then the tug's three flights home: down the middle and in two corners. */
    private static final class Trip {
        final int layer;
        final Chassis chassis;
        final ServerLevel level;
        final Vec3 start;
        final List<String> results = new ArrayList<>();
        private @Nullable Dig dig;
        private List<Vec3> home = List.of();
        private int flight = -1;
        private double flown;
        private int tugInRock;
        private double longest;
        private @Nullable PodEntity tug;
        private @Nullable PodEntity wreck;
        private Vec3 was = Vec3.ZERO;

        private final List<Flight> flights;

        Trip(ServerLevel level, int layer, Chassis chassis, int index, List<Flight> flights) {
            this.flights = flights;
            this.level = level;
            this.layer = layer;
            this.chassis = chassis;
            LayerChain.Band band = TestLayers.band(level, layer);
            start = new Vec3(X + STEP * index, band.minY() + band.height() * 6 / 10, Z + STEP * layer);
        }

        List<BlockPos> chunks() {
            BlockPos at = BlockPos.containing(start);
            List<BlockPos> all = new ArrayList<>();
            for (int dx = -16; dx <= 32; dx += 16) {
                for (int dz = -16; dz <= 32; dz += 16) {
                    all.add(at.offset(dx, 0, dz));
                }
            }
            return all;
        }

        void begin(MockPlayer pilot) {
            BlockPos at = BlockPos.containing(start);
            RoomCarver.carve(level, at.offset(-4, 0, -4), at.offset(4, 24, 4), Blocks.AIR.defaultBlockState());
            PodEntity pod = spawn(level, chassis, start);
            board(pilot, pod);
            dig = new Dig(pod, pilot, SHAFT_WITH_TWO_BENDS);
        }

        boolean done() {
            return flight == flights.size();
        }

        void tick() {
            Dig digging = dig;
            if (digging == null || done()) {
                return;
            }
            if (!digging.done()) {
                digging.tick();
                if (digging.done()) {
                    digging.pilot.player().stopRiding();
                    home = new ArrayList<>(digging.way);
                    Collections.reverse(home);
                    digging.pod.discard();
                    flight = 0;
                }
                return;
            }
            if (flights.get(flight) == Flight.ITSELF) {
                climb(digging);
                return;
            }
            if (tug == null) {
                double aside = flights.get(flight).side == 0 ? 0 : (chassis.width() - Chassis.TUG.width()) / 2.0 - 0.02;
                double sign = flights.get(flight).side;
                offset = new Vec3(aside * sign, 0, aside * sign);
                clearing = 0;
                charges = 0;
                reopen();
                if (flights.get(flight).clears) {
                    placeRow();
                }
                PodEntity lies = spawn(level, chassis, home.getFirst());
                lies.damageHull(lies.maxHull());
                flown = 5;
                PodEntity towing = spawn(level, Chassis.TUG, along(flown));
                PodTowing.attach(towing, lies);
                board(digging.pilot, towing);
                tug = towing;
                wreck = lies;
                was = lies.position();
                longest = 0;
                tugInRock = 0;
                return;
            }
            PodEntity towing = tug;
            PodEntity towed = wreck;
            if (towed == null) {
                return;
            }
            longest = Math.max(longest, towed.position().distanceTo(was));
            was = towed.position();
            if (flights.get(flight).clears && clear(digging.pilot, towing, towed)) {
                return;
            }
            flown += SPEED;
            towing.setPos(along(flown));
            towing.setDeltaMovement(Vec3.ZERO);
            double gap = towing.position().distanceTo(towed.position());
            double rope = TowTuning.DEFAULT.trailDistance(towing, towed);
            boolean rock = layer < WET_LAYER && !level.noBlockCollision(towed, towed.getBoundingBox());
            tugInRock += level.noBlockCollision(towing, towing.getBoundingBox()) ? 0 : 1;
            boolean lost = !PodTowing.towed(towing).contains(towed);
            boolean arrived = flown > length() + 25;
            if (lost || rock || arrived) {
                boolean fine = !lost && !rock && gap <= rope + chassis.width() / 2;
                results.add(String.format(
                                Locale.ROOT,
                                "%s, longest step %.2f, tug in rock %s ticks, told %s%s",
                                fine ? "home" : lost ? "LOST" : rock ? "IN ROCK" : "BEHIND",
                                longest,
                                tugInRock,
                                told(digging.pilot),
                                fine
                                        ? ""
                                        : String.format(
                                                Locale.ROOT,
                                                ", at %s, the tug at %s, in the bore: %s",
                                                towed.position(),
                                                towing.position(),
                                                shut()))
                        + freed);
                towing.discard();
                towed.discard();
                tug = null;
                freed = "";
                next(digging);
            }
        }

        private Vec3 offset = Vec3.ZERO;

        /** The last line of a stuck tow that the pilot read on this flight, or nothing. */
        private String told(MockPlayer pilot) {
            pilot.readSent();
            List<String> lines = pilot.actionBarMessages().stream()
                    .filter(TowThroughRealRockTest::isStuckLine)
                    .map(Component::getString)
                    .toList();
            String last = lines.size() > heard ? lines.size() - heard + "x " + lines.getLast() : "nothing";
            heard = lines.size();
            return last;
        }

        private int heard;

        private void report(Dig digging) {
            DeepCharter.LOGGER.info(
                    "[tow-rock] layer {} {}: dug {} blocks, {} slabs blasted, {} legs not dug: {}",
                    layer,
                    chassis.id(),
                    Math.round(length()),
                    digging.refused,
                    digging.cut,
                    results);
        }

        private void next(Dig digging) {
            flight++;
            if (done()) {
                report(digging);
                digging.pilot.leave();
            }
        }

        private double climbed = -1;

        /** The pod that dug the way flies back up it, a step a tick, as lava and water meet round it. */
        private void climb(Dig digging) {
            if (climbed < 0) {
                reopen();
                climbed = 0;
            }
            climbed += SPEED;
            offset = Vec3.ZERO;
            boolean shut = bore(along(climbed))
                    .anyMatch(cell -> !level.getBlockState(cell)
                            .getCollisionShape(level, cell)
                            .isEmpty());
            if (shut || climbed > length()) {
                results.add(
                        shut
                                ? String.format(
                                        Locale.ROOT, "itself stopped after %.0f of %.0f blocks", climbed, length())
                                : "itself home");
                climbed = -1;
                next(digging);
            }
        }

        private int clearing;
        private int clearTicks;
        private long outside;
        private int broken;
        private int charges;
        private float healthy;
        private String freed = "";

        /**
         * The crew frees a tow that is stuck on blocks in the way: the tug sets down there, the pilot gets out, breaks
         * the blocks or sets a charge on them, boards again and flies on. True while the tug waits for that.
         */
        private boolean clear(MockPlayer pilot, PodEntity towing, PodEntity towed) {
            ServerPlayer person = pilot.player();
            clearTicks++;
            List<BlockPos> shut = shutCells().stream()
                    .filter(cell -> Vec3.atCenterOf(cell).distanceTo(towed.position()) < 12)
                    .toList();
            switch (clearing) {
                case 0 -> {
                    pilot.readSent();
                    boolean read = pilot.actionBarMessages().stream()
                                    .filter(TowThroughRealRockTest::isStuckLine)
                                    .count()
                            > heard;
                    if (!read || shut.isEmpty()) {
                        return false;
                    }
                    freed = ", told " + told(pilot);
                    flown = arcAt(Vec3.atCenterOf(shut.getFirst())) + 2;
                    clearTicks = 0;
                    clearing = 1;
                }
                case 1 -> {
                    // Back at its own speed, then at rest there.
                    double back = arcAt(towing.position().subtract(offset)) - flown;
                    if (back > SPEED) {
                        towing.setPos(along(flown + back - SPEED));
                        towing.setDeltaMovement(Vec3.ZERO);
                        clearTicks = 0;
                    }
                    if (clearTicks < 40) {
                        return true;
                    }
                    person.stopRiding();
                    person.getAbilities().invulnerable = false;
                    // The bore is under water: the air of a crew's suit, whose time is reported.
                    person.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 6000));
                    outside = level.getGameTime();
                    healthy = person.getHealth();
                    broken = 0;
                    clearTicks = 0;
                    clearing = flights.get(flight) == Flight.PICK ? 2 : 3;
                }
                case 2 -> {
                    if (shut.isEmpty() || broken > 60) {
                        clearing = clearTicks > 40 || broken > 60 ? 5 : 2;
                        return true;
                    }
                    if (clearTicks < PICK_TICKS) {
                        return true;
                    }
                    clearTicks = 0;
                    BlockPos cell = shut.stream()
                            .min(Comparator.comparingDouble(
                                    at -> Vec3.atCenterOf(at).distanceTo(person.getEyePosition())))
                            .orElseThrow();
                    if (Vec3.atCenterOf(cell).distanceTo(person.getEyePosition()) > 4.5) {
                        freed += ", out of the pilot's reach: " + cell + " from " + person.position();
                        clearing = 5;
                        return true;
                    }
                    person.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
                    broken += person.gameMode.destroyBlock(cell) ? 1 : 0;
                }
                case 3 -> {
                    BlockPos cell = shut.stream()
                            .min(Comparator.comparingDouble(
                                    at -> Vec3.atCenterOf(at).distanceTo(person.getEyePosition())))
                            .orElseThrow();
                    Direction face = person.getZ() < cell.getZ() ? Direction.NORTH : Direction.SOUTH;
                    ItemStack charge = new ItemStack(RepairRegistry.item(Consumable.DYNAMITE));
                    person.setItemInHand(InteractionHand.MAIN_HAND, charge);
                    InteractionResult set = person.gameMode.useItemOn(
                            person,
                            level,
                            charge,
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(cell).relative(face, 0.5), face, cell, false));
                    pilot.readSent();
                    freed += ", the charge: " + set.consumesAction() + " "
                            + pilot.actionBarMessages().getLast().getString();
                    charges++;
                    clearTicks = 0;
                    clearing = 4;
                }
                case 4 -> {
                    if (!person.isPassenger()) {
                        board(pilot, towing);
                    }
                    // Out of the blast's way, up the bore, for its three seconds.
                    if (clearTicks < 12) {
                        flown += SPEED;
                    }
                    towing.setPos(along(flown));
                    towing.setDeltaMovement(Vec3.ZERO);
                    if (clearTicks > 100 && !shut.isEmpty() && charges < CHARGES_MOST) {
                        // One stick takes out three across, so a wide way asks for a second.
                        flown = arcAt(Vec3.atCenterOf(shut.getFirst())) + 2;
                        clearTicks = 0;
                        clearing = 1;
                        return true;
                    }
                    if (clearTicks > 100) {
                        freed += ", left in the bore " + shut();
                        clearing = 5;
                    }
                }
                case 5 -> {
                    freed += String.format(
                            Locale.ROOT,
                            ", freed in %.0f s: %s blocks by hand, the pilot lost %.1f health, the tug has %.0f of %.0f hull,"
                                    + " on the cable %s",
                            (level.getGameTime() - outside) / 20.0,
                            broken,
                            healthy - person.getHealth(),
                            towing.hull(),
                            towing.maxHull(),
                            PodTowing.towed(towing).contains(towed));
                    if (!person.isPassenger()) {
                        board(pilot, towing);
                    }
                    person.getAbilities().invulnerable = true;
                    flown = arcAt(towing.position());
                    clearing = 6;
                }
                default -> {
                    return false;
                }
            }
            return true;
        }

        /** How far along the way home its point nearest to {@code at} is. */
        private double arcAt(Vec3 at) {
            double arc = 0;
            double best = 0;
            for (int i = 1; i < home.size(); i++) {
                arc += home.get(i).distanceTo(home.get(i - 1));
                if (home.get(i).distanceTo(at) < along(best).subtract(offset).distanceTo(at)) {
                    best = arc;
                }
            }
            return best;
        }

        /** Puts a row of rock across the roof of the last gallery: a tug flies on under it and a wreck does not. */
        private void placeRow() {
            Vec3 at = along(arcAt(home.getFirst().add(0, 5, -4)));
            int roof = Mth.floor(at.y) + chassis.boreHeight() - 1;
            int z = Mth.floor(at.z);
            bore(at.subtract(offset))
                    .filter(cell -> cell.getY() == roof && cell.getZ() == z)
                    .forEach(cell -> level.setBlockAndUpdate(cell, LayerBlocks.GREEN_SHALE.defaultBlockState()));
        }

        /** The solid blocks that are in the bore now, by kind: it was open when it was dug. */
        private Map<String, Integer> shut() {
            Map<String, Integer> kinds = new TreeMap<>();
            shutCells()
                    .forEach(cell -> kinds.merge(
                            level.getBlockState(cell).getBlock().getName().getString(), 1, Integer::sum));
            return kinds;
        }

        private Set<BlockPos> shutCells() {
            Set<BlockPos> seen = new LinkedHashSet<>();
            for (Vec3 at : home) {
                bore(at).filter(cell -> !level.getBlockState(cell)
                                .getCollisionShape(level, cell)
                                .isEmpty())
                        .forEach(cell -> seen.add(cell.immutable()));
            }
            return seen;
        }

        private Stream<BlockPos> bore(Vec3 at) {
            return BlockPos.betweenClosedStream(PodRegistry.typeOf(chassis)
                    .getDimensions()
                    .makeBoundingBox(at)
                    .deflate(1e-3));
        }

        /**
         * Clears what came into the bore since it was dug (growth, stone from lava and water): no tug flies through
         * it.
         */
        private void reopen() {
            for (Vec3 at : home) {
                bore(at).filter(cell -> !level.getBlockState(cell)
                                .getCollisionShape(level, cell)
                                .isEmpty())
                        .forEach(cell -> level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState()));
            }
        }

        private double length() {
            double all = 0;
            for (int i = 1; i < home.size(); i++) {
                all += home.get(i).distanceTo(home.get(i - 1));
            }
            return all;
        }

        /** The place {@code blocks} along the way home, and on up over the room's floor. */
        private Vec3 along(double blocks) {
            double left = blocks;
            for (int i = 1; i < home.size(); i++) {
                Vec3 leg = home.get(i).subtract(home.get(i - 1));
                if (left <= leg.length()) {
                    return home.get(i - 1).add(leg.scale(left / leg.length())).add(offset);
                }
                left -= leg.length();
            }
            return home.getLast().add(offset).add(0, Math.min(18, left), 0);
        }
    }

    /**
     * Every pod digs a shaft with two bends in the rock of the first layer, through whatever cave lies there, and is
     * wrecked at its foot; a tug on a cable brings it up the way it dug, in the middle and in two corners of the bore.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 15000)
    public void aTugBringsEveryWreckHomeByTheWayItDug(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        List<Trip> trips = new ArrayList<>();
        List<Chassis> pods = List.of(Chassis.MOLE, Chassis.PROSPECTOR, Chassis.BADGER, Chassis.HAULER);
        for (int layer = 1; layer <= LAYERS; layer++) {
            for (int i = 0; i < pods.size(); i++) {
                trips.add(new Trip(
                        level,
                        layer,
                        pods.get(i),
                        i,
                        List.of(
                                Flight.MIDDLE,
                                Flight.CORNER,
                                Flight.OTHER_CORNER,
                                Flight.ITSELF,
                                Flight.PICK,
                                Flight.CHARGE)));
            }
        }
        for (int i = 0; i < trips.size(); i++) {
            Trip trip = trips.get(i);
            MockPlayer pilot = MockPlayers.join(helper, "rock-" + i);
            List<BlockPos> chunks = trip.chunks();
            int[] ready = {0};
            FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
                if (++ready[0] == chunks.size()) {
                    trip.begin(pilot);
                }
            });
        }
        TestTicks.each(helper, () -> {
            trips.forEach(Trip::tick);
            if (!trips.stream().allMatch(Trip::done)) {
                return;
            }
            List<String> lost = new ArrayList<>();
            for (Trip trip : trips) {
                trip.results.stream()
                        .filter(result -> !result.startsWith("home") && !result.startsWith("itself"))
                        .forEach(result -> lost.add("layer " + trip.layer + " " + trip.chassis.id() + ": " + result));
            }
            expect(helper, lost.isEmpty(), "%s wrecks did not come home: %s", lost.size(), lost);
            helper.succeed();
        });
    }

    /**
     * A Badger's drift is a row too low for a Hauler. Its pilot sinks one slab before the wreck and drives the drift
     * again a row lower, in under a minute for 20 blocks of layer 4's rock with the drill a crew has there, comes
     * back, hooks the wreck and brings it along the drift and up the shaft, with the keys of a pilot and the real
     * drill.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 4000)
    public void aBadgerDrivesItsDriftARowLowerAndBringsAHaulerHome(GameTestHelper helper) {
        driftARowLower(helper, DRIFT_Z, false);
    }

    /**
     * As above, by a pilot who hooks first: the wreck is on the cable and stuck at the mouth when its line says that
     * the way is too low. The cable stays on: the Badger sinks a slab where it is, drives back to the wreck, and on.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 4000)
    public void aBadgerThatHookedFirstGoesBackAndDigsTheFloorDeeper(GameTestHelper helper) {
        driftARowLower(helper, DRIFT_Z + 16, true);
    }

    private static void driftARowLower(GameTestHelper helper, int z, boolean hookedFirst) {
        ServerLevel level = TestLayers.level(helper, 1);
        int x = DRIFT_X;
        int floor = DRIFT_FLOOR;
        int end = x + 13 + DRIFT;
        Vec3 lies = new Vec3(x + 4, floor, z + 4);
        MockPlayer pilot = MockPlayers.join(helper, hookedFirst ? "hooked-first" : "second-pass");
        PodEntity[] pods = {null, null};
        Dig[] dig = {null};
        List<BlockPos> chunks = new ArrayList<>();
        for (int at = x; at <= x + 48; at += 16) {
            chunks.add(new BlockPos(at, floor, z));
            chunks.add(new BlockPos(at, floor, z + 8));
        }
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            RoomCarver.carve(level, x, end + 4, floor - 6, floor + 16, z, z + 8, LayerBlocks.SILTSTONE);
            RoomCarver.carve(level, x, end + 4, floor + 17, floor + 34, z, z + 8, Blocks.AIR);
            RoomCarver.carve(level, x + 2, x + 12, floor, floor + 5, z + 2, z + 5, Blocks.AIR);
            RoomCarver.carve(level, x + 13, end, floor, floor + 2, z + 2, z + 5, Blocks.AIR);
            RoomCarver.carve(level, end - 3, end, floor, floor + 16, z + 2, z + 5, Blocks.AIR);
            pods[1] = spawn(level, Chassis.HAULER, lies);
            pods[1].damageHull(pods[1].maxHull());
            pods[0] = spawn(level, Chassis.BADGER, lies.add(4, 0, 0));
            for (PodEntity pod : pods) {
                TestCleanups.onFinish(helper, pod::discard);
            }
            fitDrill(pods[0], 3);
            board(pilot, pods[0]);
            dig[0] = new Dig(
                    pods[0], pilot, List.of(new Leg(Direction.DOWN, 1), new Leg(Direction.EAST, end - 1 - (x + 8))));
            if (hookedFirst) {
                PodTowing.attach(pods[0], pods[1]);
            }
        });
        int[] age = {0};
        int[] stage = {hookedFirst ? 4 : 0};
        int[] in = {0};
        TestTicks.each(helper, () -> {
            Dig digging = dig[0];
            if (digging == null) {
                return;
            }
            PodEntity badger = pods[0];
            PodEntity wreck = pods[1];
            age[0]++;
            in[0]++;
            if (in[0] > 2000) {
                throw failure(helper, "stage %s stands, the Badger at %s", stage[0], badger.position());
            }
            badger.setFuel(100f);
            int was = stage[0];
            switch (stage[0]) {
                case 0 -> {
                    digging.tick();
                    if (digging.done()) {
                        double seconds = age[0] / 20.0;
                        DeepCharter.LOGGER.info("[tow-rock] the second pass of {} blocks took {} s", DRIFT, seconds);
                        expect(helper, seconds <= SECOND_PASS_MOST, "the second pass took %s s", seconds);
                        stage[0]++;
                    }
                }
                case 1 -> {
                    // Back to the wreck, and hooked.
                    badger.setYRot(Direction.WEST.toYRot());
                    pilot.setInput(Inputs.FORWARD);
                    if (badger.getX() < x + 9) {
                        pilot.setInput(Input.EMPTY);
                        PodTowing.attach(badger, wreck);
                        stage[0]++;
                    }
                }
                case 2 -> {
                    badger.setYRot(Direction.EAST.toYRot());
                    pilot.setInput(Inputs.FORWARD);
                    if (badger.horizontalCollision && badger.getX() > end - 2) {
                        stage[0]++;
                    }
                }
                case 3 -> {
                    pilot.setInput(Inputs.JUMP);
                    if (badger.getY() > floor + 28) {
                        expect(
                                helper,
                                wreck.getY() > floor + 16
                                        && PodTowing.towed(badger).contains(wreck),
                                "the wreck is not out of the shaft, it is at %s",
                                wreck.position());
                        pilot.leave();
                        helper.succeed();
                    }
                }
                case 4 -> {
                    // Into the drift, until the line says what is wrong.
                    badger.setYRot(Direction.EAST.toYRot());
                    pilot.setInput(Inputs.FORWARD);
                    pilot.readSent();
                    if (pilot.actionBarMessages().stream()
                            .anyMatch(line -> line.getContents() instanceof TranslatableContents told
                                    && told.getKey().equals("message.deepcharter.towing.stuck_low"))) {
                        pilot.setInput(Input.EMPTY);
                        // Under the wreck, so that all of it comes down.
                        int back = (int) Math.ceil(badger.getX()) - (x + 11);
                        dig[0] = new Dig(
                                badger, pilot, List.of(new Leg(Direction.DOWN, 1), new Leg(Direction.WEST, back)));
                        stage[0]++;
                    }
                }
                case 5 -> {
                    digging.tick();
                    if (digging.done()) {
                        dig[0] = new Dig(badger, pilot, List.of(new Leg(Direction.EAST, (int)
                                Math.floor(end - 1 - badger.getX()))));
                        stage[0]++;
                    }
                }
                case 6 -> {
                    digging.tick();
                    if (digging.done()) {
                        stage[0] = 2;
                    }
                }
                default -> throw new IllegalStateException("stage " + stage[0]);
            }
            in[0] = stage[0] == was ? in[0] : 0;
            expect(
                    helper,
                    level.noBlockCollision(wreck, wreck.getBoundingBox()),
                    "the wreck is in the rock at %s",
                    wreck.position());
        });
    }

    private static PodEntity spawn(ServerLevel level, Chassis chassis, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    /** Fits {@code pod} with a drill of {@code tier}, as a pod of a new charter. */
    private static void fitDrill(PodEntity pod, int tier) {
        MinecraftServer server = ((ServerLevel) pod.level()).getServer();
        UUID founder = UUID.randomUUID();
        if (Charters.found(server, founder, "Rock " + founder.toString().substring(0, 8))
                .isPresent()) {
            throw new IllegalStateException("founding a charter should succeed");
        }
        CharterId charter =
                Charters.charterOfOrThrow(server, founder).orElseThrow().id();
        PodComponents.register(pod, charter);
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.DRILL, tier, charter));
    }

    // seats-pod: puts the pilot in the pod it digs with
    private static void board(MockPlayer pilot, PodEntity pod) {
        pilot.teleportTo((ServerLevel) pod.level(), pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw new IllegalStateException("the pilot could not board " + pod);
        }
    }
}
