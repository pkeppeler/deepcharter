package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the rule that nothing that works by itself closes the way up of a crew below (#2743): the
 * liner and the coolant beside, under and past a second pod, and the line that tells the upper pilot. In layer 1. Each
 * test has its own X. The upper pod is a Mole at {@code x}, so its columns are {@code x - 1} and {@code x} and it
 * rests on the column at {@code x} where a shaft opens under the other.
 */
public class CrewBelowTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();

    private static final int Z = 49016;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final int DEPTH = 20;
    private static final int RACK = 200;
    private static final int TICKS = 600;

    private static final Component LINE = Component.translatable("deepcharter.pod.lining.crew_below");

    /** The staged world of one test: the upper pod, who flies it, and the pods below. */
    private static final class Site {
        private final ServerLevel level;
        private final int x;
        private final List<MockPlayer> players = new ArrayList<>();
        private final List<PodEntity> pods = new ArrayList<>();

        private Site(ServerLevel level, int x) {
            this.level = level;
            this.x = x;
        }

        /** Rock under an open room as wide as the upper pod and the column east of it. */
        private void build() {
            RoomCarver.carve(level, x - 14, x + 4, FLOOR - DEPTH - 1, FLOOR - 1, Z - 4, Z + 3, Blocks.STONE);
            RoomCarver.carve(level, x - 14, x + 4, FLOOR, FLOOR + 6, Z - 4, Z + 3, Blocks.STONE);
            open(x - 1, x + 1, FLOOR, FLOOR + 6);
        }

        private void open(int lowX, int highX, int lowY, int highY) {
            RoomCarver.carve(level, lowX, highX, lowY, highY, Z - 1, Z, Blocks.AIR);
        }

        private void lava(int atX, int atY) {
            level.setBlock(new BlockPos(atX, atY, Z - 1), Blocks.LAVA.defaultBlockState(), 3);
        }

        private boolean isBrick(int atX, int atY) {
            return level.getBlockState(new BlockPos(atX, atY, Z - 1)).is(SlagBrick.BLOCK);
        }

        private long bricks(int lowX, int highX, int lowY, int highY) {
            return BlockPos.betweenClosedStream(lowX, lowY, Z - 1, highX, highY, Z)
                    .filter(cell -> level.getBlockState(cell).is(SlagBrick.BLOCK))
                    .count();
        }

        private PodEntity pod(int atX, int feetY) {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(atX, feetY, Z);
            level.addFreshEntity(pod);
            pods.add(pod);
            return pod;
        }

        private MockPlayer board(GameTestHelper helper, PodEntity pod) {
            MockPlayer player = MockPlayers.join(helper, "Crew " + PLAYERS.incrementAndGet());
            player.player().setGameMode(GameType.SURVIVAL);
            players.add(player);
            player.teleportTo(level, pod.position(), 0f, 0f);
            if (!player.player().startRiding(pod)) {
                throw failure(helper, "a player could not mount their pod");
            }
            return player;
        }

        private void end(GameTestHelper helper) {
            players.forEach(MockPlayer::leave);
            pods.forEach(PodEntity::discard);
            helper.succeed();
        }
    }

    /** A pod with a liner of tier 1 and its pilot, with the next ring due. */
    private static PodEntity liner(GameTestHelper helper, Site site) {
        PodEntity pod = site.pod(site.x, FLOOR);
        MockPlayer pilot = site.board(helper, pod);
        ScannerPods.fit(helper.getLevel().getServer(), pilot.player(), pod, ComponentTrack.LINER, 1);
        PodLining.modify(pod, state -> LiningStocks.state(0, RACK, 0, false, false));
        pod.setAttached(
                PodLiner.STATE,
                Versioned.of(
                        new PodLiner.State(Optional.of(new PodLiner.Anchor(FLOOR + 4, site.x - 1, Z - 1)))));
        return pod;
    }

    private static boolean rungAt(PodEntity pod, int feetY) {
        return Versioned.readable(pod, PodLiner.STATE)
                .orElseThrow()
                .anchor()
                .filter(anchor -> anchor.feetY() == feetY)
                .isPresent();
    }

    private static long toldTimes(Site site) {
        MockPlayer pilot = site.players.getFirst();
        pilot.readSent();
        return pilot.actionBarMessages().stream()
                .filter(LINE::equals)
                .count();
    }

    private interface Stage {
        void set(Site site);
    }

    private interface Check {
        /** Returns once it has seen what it waits for, true to end the test. */
        boolean at(Site site);
    }

    private static void staged(GameTestHelper helper, int x, Stage stage, Check check) {
        ServerLevel level = TestLayers.level(helper, 1);
        Site site = new Site(level, x);
        boolean[] built = {false};
        boolean[] done = {false};
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(x, FLOOR, Z), () -> {
            site.build();
            stage.set(site);
            built[0] = true;
        });
        TestTicks.each(helper, () -> {
            if (built[0] && !done[0] && check.at(site)) {
                done[0] = true;
                site.end(helper);
            }
        });
    }

    /** A shaft from the floor down to a pod {@code down} rows below, over the columns {@code atX - 1} and {@code atX}. */
    private static PodEntity crewBelow(GameTestHelper helper, Site site, int atX, int down) {
        site.open(atX - 1, atX, FLOOR - down, FLOOR - 1);
        PodEntity below = site.pod(atX, FLOOR - down);
        site.board(helper, below);
        return below;
    }

    /** The shaft lies a block aside, and the upper pod sinks past the rows it lined first. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theShaftBesideStaysOpenForTheNextRingToo(GameTestHelper helper) {
        int x = 5000;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (upper.size() == 1 && rungAt(upper.getFirst(), FLOOR)) {
                        if (!site.isBrick(x + 1, FLOOR)) {
                            throw failure(helper, "the first ring was not laid east of the pod");
                        }
                        // The slabs the drill would take, so the pod sinks to where its next ring falls due.
                        site.open(x, x, FLOOR - 4, FLOOR - 1);
                        // That carve sealed the lava in its shell (RoomSeal).
                        site.lava(x - 1, FLOOR - 1);
                        upper.add(upper.getFirst());
                        return false;
                    }
                    if (upper.size() < 2 || !rungAt(upper.getFirst(), FLOOR - 4)) {
                        return false;
                    }
                    long shaft = site.bricks(x - 2, x - 1, FLOOR - 12, FLOOR - 1);
                    if (shaft > 0 || toldTimes(site) != 1) {
                        throw failure(
                                helper,
                                "two rings should leave the shaft open and tell the pilot once: %s bricks in it, told %s times",
                                shaft,
                                toldTimes(site));
                    }
                    return true;
                });
    }

    /** The crew went down, then sideways: it is not under the pod, and the shaft it came down is. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theFloorOverAShaftStaysOpenForACrewThatWentAside(GameTestHelper helper) {
        int x = 5048;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    site.open(x - 2, x - 1, FLOOR - 9, FLOOR - 1);
                    site.open(x - 10, x - 1, FLOOR - 9, FLOOR - 7);
                    site.board(helper, site.pod(x - 9, FLOOR - 9));
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1)) {
                        throw failure(helper, "the liner bricked the shaft of a crew that went down and aside");
                    }
                    return true;
                });
    }

    /** Lava with a source beneath it is a lake and no shaft: the floor is lined as ever. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theFloorOverALakeIsLinedWithACrewAside(GameTestHelper helper) {
        int x = 5096;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    site.open(x - 10, x - 9, FLOOR - 9, FLOOR - 7);
                    site.board(helper, site.pod(x - 9, FLOOR - 9));
                    site.lava(x - 1, FLOOR - 2);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (!site.isBrick(x - 1, FLOOR - 1) || toldTimes(site) != 0) {
                        throw failure(helper, "the floor over a lake should be lined, with no line about a crew");
                    }
                    return true;
                });
    }

    /** A crew whose pod is under the ring's column alone, one block past the upper pod's. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewOneBlockAsideKeepsItsShaft(GameTestHelper helper) {
        int x = 5144;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 2, 6);
                    site.lava(x - 2, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 2, FLOOR - 1) || toldTimes(site) != 1) {
                        throw failure(
                                helper,
                                "the lava over the crew should stay, and the pilot be told once: told %s times",
                                toldTimes(site));
                    }
                    return true;
                });
    }

    /** The rows are counted from the top of the lower pod, 3 over its feet: the 12th is left open. */
    private static void limit(GameTestHelper helper, int x, int down, boolean covered) {
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 1, down);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1) != covered) {
                        throw failure(
                                helper, "over a pod %s blocks down the floor should be covered: %s", down, covered);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theTwelfthRowOverACrewStaysOpen(GameTestHelper helper) {
        limit(helper, 5192, 15, false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theThirteenthRowOverACrewIsCovered(GameTestHelper helper) {
        limit(helper, 5240, 16, true);
    }

    /** Cells left open with no lava in them are no news. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void openCellsWithNoLavaInThemAreNotTold(GameTestHelper helper) {
        int x = 5288;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x + 1, FLOOR);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    long shaft = site.bricks(x - 2, x - 1, FLOOR - 12, FLOOR - 1);
                    if (shaft > 0 || !site.isBrick(x + 1, FLOOR) || toldTimes(site) != 0) {
                        throw failure(
                                helper,
                                "the dry shaft stays open with nothing told: %s bricks in it, told %s times",
                                shaft,
                                toldTimes(site));
                    }
                    return true;
                });
    }

    private static PodEntity cooled(GameTestHelper helper, Site site) {
        PodEntity pod = site.pod(site.x, FLOOR);
        MockPlayer pilot = site.board(helper, pod);
        ScannerPods.fit(helper.getLevel().getServer(), pilot.player(), pod, ComponentTrack.COOLANT, 2);
        PodCoolant.setQuenches(pod, PodCoolant.capacityAt(2));
        return pod;
    }

    /** The lava at the hull is quenched: to the layer's rock, but to air where rock would plug a crew's way up. */
    private static void atTheHull(GameTestHelper helper, int x, boolean crewed) {
        List<PodEntity> upper = new ArrayList<>();
        BlockPos floor = new BlockPos(x - 1, FLOOR - 1, Z - 1);
        staged(
                helper,
                x,
                site -> {
                    upper.add(cooled(helper, site));
                    if (crewed) {
                        crewBelow(helper, site, x - 1, 12);
                    }
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    PodEntity pod = upper.getFirst();
                    if (PodCoolant.quenches(pod) == PodCoolant.capacityAt(2)) {
                        return false;
                    }
                    var found = site.level.getBlockState(floor);
                    if (crewed ? !found.isAir() : !found.is(PodCoolant.rockAt(pod))) {
                        throw failure(helper, "crewed %s below, the quenched lava left %s", crewed, found);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAtTheHullPlugsNoShaftOverACrew(GameTestHelper helper) {
        atTheHull(helper, 5336, true);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAtTheHullSetsRockWithNobodyBelow(GameTestHelper helper) {
        atTheHull(helper, 5384, false);
    }

    /** The same for the lava the nozzles reach ahead of the drill, in the shaft beside the bore. */
    private static void ahead(GameTestHelper helper, int x, boolean crewed) {
        List<PodEntity> upper = new ArrayList<>();
        BlockPos beside = new BlockPos(x - 2, FLOOR - 1, Z - 1);
        staged(
                helper,
                x,
                site -> {
                    if (crewed) {
                        site.open(x - 3, x - 2, FLOOR - 12, FLOOR - 2);
                        site.board(helper, site.pod(x - 2, FLOOR - 12));
                    }
                    PodEntity pod = cooled(helper, site);
                    site.players.getLast().setInput(SPRINT);
                    upper.add(pod);
                    site.lava(x - 2, FLOOR - 1);
                },
                site -> {
                    PodEntity pod = upper.getFirst();
                    if (PodCoolant.quenches(pod) == PodCoolant.capacityAt(2)) {
                        return false;
                    }
                    var found = site.level.getBlockState(beside);
                    if (crewed ? !found.isAir() : !found.is(PodCoolant.rockAt(pod))) {
                        throw failure(helper, "crewed %s below, the lava ahead was left as %s", crewed, found);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadPlugsNoShaftOverACrew(GameTestHelper helper) {
        ahead(helper, 5432, true);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadSetsRockWithNobodyBelow(GameTestHelper helper) {
        ahead(helper, 5480, false);
    }

    /**
     * A crew under a rock roof, half a block over in z, with a source two blocks out: the lava flows back over the roof
     * again and again. The nozzles boil those cells off once while the pod stands, then leave them and say so.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void lavaThatComesBackOverACrewIsNotBoiledOffAgain(GameTestHelper helper) {
        int x = 5528;
        List<PodEntity> upper = new ArrayList<>();
        int[] ticks = {0};
        staged(
                helper,
                x,
                site -> {
                    upper.add(cooled(helper, site));
                    RoomCarver.carve(site.level, x - 2, x - 1, FLOOR - 9, FLOOR - 7, Z - 2, Z - 1, Blocks.AIR);
                    PodEntity below = site.pod(x - 1, FLOOR - 9);
                    below.setPos(x - 1, FLOOR - 9, Z - 1);
                    site.board(helper, below);
                    for (int z = Z - 3; z <= Z - 1; z++) {
                        site.level.setBlock(new BlockPos(x - 1, FLOOR - 1, z), Blocks.LAVA.defaultBlockState(), 3);
                    }
                },
                site -> {
                    if (++ticks[0] < 300) {
                        return false;
                    }
                    int spent = PodCoolant.capacityAt(2) - PodCoolant.quenches(upper.getFirst());
                    var floor = site.level.getBlockState(new BlockPos(x - 1, FLOOR - 1, Z - 1));
                    if (spent != 2 || !floor.is(Blocks.LAVA) || toldTimes(site) != 1) {
                        throw failure(
                                helper,
                                "two cells boiled off once, then the lava left and told: %s quenches, found %s, told %s times",
                                spent,
                                floor,
                                toldTimes(site));
                    }
                    return true;
                });
    }
}
