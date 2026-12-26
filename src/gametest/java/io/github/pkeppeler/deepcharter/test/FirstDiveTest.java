package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TripPilot;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A new crew's first dive (#2230): a newly issued Mole goes from the dig yard's ground, through the surface band and
 * into layer 1, and home, on what it was issued with. It runs in the surface band and layer 1 of
 * {@code deepcharter:campaign_sample}, the test pack's copy of the shipped overworld, and prints its numbers on lines
 * that start with {@code [first-dive]}.
 */
public class FirstDiveTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(FirstDiveTest.class);

    private static final ResourceKey<Level> SAMPLE =
            ResourceKey.create(Registries.DIMENSION, Identifier.parse("deepcharter:campaign_sample"));
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 20_000;
    /** A place on the dig yard (layout.json: x -40 to -27, z -27 to -10), with room for the side tunnel east. */
    private static final Vec3 YARD = new Vec3(-34, 65, -18); // fixed-pos: the dig yard's ground is the pad's

    private static final int INTO_LAYER_1 = 25;
    /** The blocks, besides air and ore, that the yard's generated columns hold down to layer 1's upper rock. */
    private static final Set<String> GENERATED = Set.of(
            "deepcharter:regolith",
            "deepcharter:regolith_packed",
            "deepcharter:regolith_rock",
            "deepcharter:hardpan",
            "deepcharter:black_shale",
            "deepcharter:packed_shale",
            "deepcharter:buried_scrap");

    /** How many things a failure names. */
    private static final int NAMED = 8;
    /** The litres a new pilot wastes before the dig: looking about, driving, flying. */
    private static final float WASTED_LITRES = 3f;

    private static final double MIN_LITRES_LEFT = 2.0;
    private static final int ISSUED_BIOFUEL = 4;
    private static final float BIOFUEL_LITRES = 3f;
    private static final int TICKS_PER_SECOND = 20;

    @GameTest(environment = "deepcharter-test:first_dive", maxTicks = MAX_TICKS)
    public void aNewlyIssuedMoleReachesLayerOneAndComesHomeOnWhatItWasIssued(GameTestHelper helper) {
        ServerLevel sample = Objects.requireNonNull(server(helper).getLevel(SAMPLE), "the campaign sample level");
        TripPilot[] script = new TripPilot[1];
        PodEntity[] flown = new PodEntity[1];
        MockPlayer[] pilot = new MockPlayer[1];
        int floor = (int) YARD.y;
        int firstLayer1Block = CampaignBands.LAYER_1.maxY();
        int turnaround = floor - (firstLayer1Block + 1 - INTO_LAYER_1);
        // The shaft, the side tunnel east of it and the chunk beyond: a mock pilot keeps no chunks loaded.
        int[] chunksTicking = {0};
        for (int east = 0; east <= 2; east++) {
            FarChunks.awaitEntityTicking(
                    helper, sample, BlockPos.containing(YARD).east(east * 16), () -> chunksTicking[0]++);
        }
        inTheHangar(helper, before -> {
            withFreshWorld(helper, () -> {
                MockPlayer mock = member(helper, "First Diver");
                stand(helper, mock, hangarAnchor(helper));
                expect(helper, MoleIssue.issue(server(helper), mock.player()), "a new hire in town is issued a Mole");
                PodEntity issued =
                        Hangar.moleOf(server(helper), mock.player().getUUID()).orElseThrow();
                int packed = mock.player().getInventory().countItem(FuelRegistry.BIOFUEL);
                expect(
                        helper,
                        packed == ISSUED_BIOFUEL
                                && PodFuelSlot.container(issued).isEmpty(),
                        "the first issue puts %s biofuel in the pack and none in the slot, the pack holds %s",
                        ISSUED_BIOFUEL,
                        packed);
                mock.teleportTo(sample, YARD, -90f, 0f);
                PodEntity pod = (PodEntity) Objects.requireNonNull(issued.teleport(new TeleportTransition(
                        sample, YARD, Vec3.ZERO, -90f, 0f, Relative.union(), TeleportTransition.DO_NOTHING)));
                expect(helper, mock.player().startRiding(pod), "the pilot mounts the issued Mole");
                pod.setFuel(pod.fuel()
                        - WASTED_LITRES
                                / PodStats.of(pod).tankLitres()
                                * PodTuning.DEFAULT.shell().fullFuel());
                pilot[0] = mock;
                flown[0] = pod;
            });
        });
        int[] ticks = {0};
        boolean[] wasLow = {false};
        int[] toLayer1 = {-1};
        boolean[] done = {false};
        TestTicks.each(helper, () -> {
            PodEntity pod = flown[0];
            if (pod == null || chunksTicking[0] < 3 || done[0]) {
                return;
            }
            if (script[0] == null) {
                // Read before anything is bored.
                expectGeneratedShaft(helper, sample, pod, floor - turnaround);
                hauls(helper, sample);
                putBackWhenDone(helper, sample);
                script[0] = new TripPilot(pod, pilot[0], floor, floor, 2 * turnaround, List.of(turnaround));
            }
            // At each low-fuel tone the pilot puts one biofuel in, as through the pod screen.
            boolean low = PodFuel.isLow(pod.fuel());
            if (low && !wasLow[0]) {
                putOneIn(pod, pilot[0]);
            }
            wasLow[0] = low;
            if (toLayer1[0] < 0 && pod.getY() <= firstLayer1Block + 0.5) {
                toLayer1[0] = ticks[0];
                LOGGER.info(
                        "[first-dive] layer 1 after {} s, {} L left",
                        ticks[0] / (double) TICKS_PER_SECOND,
                        litres(pilot[0], script[0]));
            }
            ticks[0]++;
            if (!script[0].finished()) {
                script[0].step();
                return;
            }
            // Home over the shaft on the rotor: move off the shaft's mouth and set down.
            if (script[0].phase() != TripPilot.Phase.HOME) {
                done[0] = true;
                throw failure(
                        helper,
                        "the Mole did not come home: %s, %s blocks down, %s L left, at %s, with %s under it",
                        script[0].phase(),
                        script[0].blocksDown(),
                        litres(pilot[0], script[0]),
                        pod.position(),
                        underDrill(sample, pod));
            }
            if (pod.getX() < YARD.x + 3) {
                pilot[0].setInput(Inputs.FORWARD_JUMP);
                return;
            }
            pilot[0].releaseInput();
            if (!pod.onGround()) {
                return;
            }
            done[0] = true;
            double left = litres(pilot[0], script[0]);
            LOGGER.info(
                    "[first-dive] landed after {} s at y {}: {} blocks down, fall {} L, climb {} L in {} s, {} L left in tank and pack",
                    ticks[0] / (double) TICKS_PER_SECOND,
                    pod.getY(),
                    turnaround,
                    script[0].descentLitres(),
                    script[0].climbLitres(),
                    script[0].climbSeconds(),
                    left);
            pod.discard();
            expect(helper, toLayer1[0] >= 0, "the Mole reached layer 1");
            expect(helper, left >= MIN_LITRES_LEFT, "at least %s L should be left, %s L are", MIN_LITRES_LEFT, left);
            helper.succeed();
        });
    }

    /**
     * Fails when the ground the Mole is about to dive through is not the generated one (#2334): a block no generated
     * column of this yard holds, or an entity, in the 2 x 2 shaft down to two below the turnaround or in the side
     * tunnel. An earlier test that leaves something there is named at once, not as a dry tank.
     */
    private static void expectGeneratedShaft(GameTestHelper helper, ServerLevel level, PodEntity pod, int bottom) {
        int x = (int) YARD.x - 1;
        int z = (int) YARD.z - 1;
        List<String> found = new ArrayList<>();
        BlockPos.betweenClosed(x, bottom - 2, z, x + 1, (int) YARD.y, z + 1)
                .forEach(pos -> notGenerated(level, pos).ifPresent(found::add));
        BlockPos.betweenClosed(x + 2, bottom, z, x + 1 + TripPilot.SIDE_BLOCKS, bottom + 2, z + 1)
                .forEach(pos -> notGenerated(level, pos).ifPresent(found::add));
        AABB shaft = new AABB(x, bottom - 2, z, x + 2 + TripPilot.SIDE_BLOCKS, YARD.y, z + 2);
        level.getEntities(pod, shaft, entity -> entity.getVehicle() != pod)
                .forEach(entity -> found.add(entity.getType().getDescriptionId() + " at " + entity.position()));
        expect(
                helper,
                found.isEmpty(),
                "the first dive's shaft is not the generated ground, an earlier test left %s thing(s) there: %s",
                found.size(),
                found.stream().limit(NAMED).toList());
    }

    private static Optional<String> notGenerated(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        boolean generated = state.isAir()
                || OreRegistry.typeOf(state.getBlock()).isPresent()
                || GENERATED.contains(
                        BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        return generated
                ? Optional.empty()
                : Optional.of(state.getBlock().getDescriptionId() + " at " + pos.toShortString());
    }

    /** What stands under the pod's drill: the blocks and entities a block and a half down from its feet. */
    private static List<String> underDrill(ServerLevel level, PodEntity pod) {
        AABB box = pod.getBoundingBox();
        AABB under = new AABB(box.minX, box.minY - 1.5, box.minZ, box.maxX, box.minY + 0.1, box.maxZ);
        List<String> found = new ArrayList<>();
        BlockPos.betweenClosed(BlockPos.containing(under.getMinPosition()), BlockPos.containing(under.getMaxPosition()))
                .forEach(pos -> {
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir()) {
                        found.add(state.getBlock().getDescriptionId() + " at " + pos.toShortString());
                    }
                });
        level.getEntities(pod, under, entity -> entity.getVehicle() != pod)
                .forEach(entity -> found.add(entity.getType().getDescriptionId() + " at " + entity.position()));
        return found;
    }

    /**
     * What a first trip brings home from columns under the dig yard, on the real terrain: straight down to the
     * turnaround and one side tunnel east, the ores the drill would take into the hold, sold at their price. No
     * scanner. Two trips of the mean haul cover the $100 scanner.
     */
    private static void hauls(GameTestHelper helper, ServerLevel level) {
        int top = CampaignBands.LAYER_1.maxY();
        int bottom = top - INTO_LAYER_1 + 1;
        long total = 0;
        int columns = 0;
        // Low corners of 2 x 2 shafts across the yard; the last is the one the test flies.
        int[][] corners = {
            {-39, -26}, {-36, -26}, {-33, -26}, {-30, -26},
            {-39, -22}, {-36, -22}, {-33, -22}, {-30, -22},
            {(int) YARD.x - 1, (int) YARD.z - 1}
        };
        for (int[] corner : corners) {
            Map<OreType, Integer> found = new EnumMap<>(OreType.class);
            BlockPos.betweenClosed(corner[0], bottom, corner[1], corner[0] + 1, top, corner[1] + 1)
                    .forEach(pos -> count(level, pos, found));
            BlockPos.betweenClosed(
                            corner[0] + 2,
                            bottom,
                            corner[1],
                            corner[0] + 1 + TripPilot.SIDE_BLOCKS,
                            bottom + 2,
                            corner[1] + 1)
                    .forEach(pos -> count(level, pos, found));
            long dollars = found.entrySet().stream()
                    .mapToLong(ore -> (long) ore.getKey().value() * ore.getValue())
                    .sum();
            LOGGER.info("[first-dive] haul at x {} z {}: {} = ${}", corner[0], corner[1], found, dollars);
            total += dollars;
            columns++;
        }
        long mean = total / columns;
        LOGGER.info("[first-dive] mean haul of {} columns: ${}", columns, mean);
        long scanner = UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, 1);
        expect(helper, 2 * mean >= scanner, "two trips of $%s should cover the $%s scanner", mean, scanner);
    }

    private static void count(ServerLevel level, BlockPos pos, Map<OreType, Integer> into) {
        OreRegistry.typeOf(level.getBlockState(pos).getBlock()).ifPresent(ore -> into.merge(ore, 1, Integer::sum));
    }

    /**
     * Keeps the dig yard's columns as they are now and puts them back when the test ends: {@code campaign_sample}'s
     * pad is shared, and other tests read it flat.
     */
    private static void putBackWhenDone(GameTestHelper helper, ServerLevel level) {
        BlockPos yard = BlockPos.containing(YARD);
        Map<BlockPos, BlockState> before = new HashMap<>();
        BlockPos.betweenClosed(
                        yard.getX() - 2,
                        CampaignBands.LAYER_1.maxY() - INTO_LAYER_1 - 2,
                        yard.getZ() - 2,
                        yard.getX() + TripPilot.SIDE_BLOCKS + 2,
                        yard.getY(),
                        yard.getZ() + 1)
                .forEach(pos -> before.put(pos.immutable(), level.getBlockState(pos)));
        TestCleanups.onFinish(
                helper,
                () -> before.forEach((pos, state) -> {
                    if (level.getBlockState(pos) != state) {
                        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    }
                }));
    }

    /** One biofuel from the pilot's pack into the fuel slot, if there is one. */
    private static void putOneIn(PodEntity pod, MockPlayer pilot) {
        Inventory pack = pilot.player().getInventory();
        int at = pack.findSlotMatchingItem(new ItemStack(FuelRegistry.BIOFUEL));
        if (at >= 0) {
            PodFuelSlot.container(pod).setItem(0, pack.removeItem(at, 1));
        }
    }

    /** Litres in the tank and in the pilot's pack. */
    private static double litres(MockPlayer pilot, TripPilot script) {
        return script.litres() + pilot.player().getInventory().countItem(FuelRegistry.BIOFUEL) * BIOFUEL_LITRES;
    }
}
