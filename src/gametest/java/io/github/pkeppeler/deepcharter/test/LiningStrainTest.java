package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.CrackProbe;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for lining cracks (#715, ADR 0316). Each stages a Mole in a bore of its own in layer 5, with a slag
 * brick in the wall and lava behind it, and most start the pod one look short of the limit.
 */
public class LiningStrainTest {
    private static final LiningStrainTuning TUNING = LiningStrainTuning.DEFAULT;
    private static final int X = 35600;
    private static final int Z = 35600;
    private static final int STEP = 32;
    private static final int LAYER = 5;
    private static final int LIMIT = TUNING.limitTicks(LAYER, 0);
    /** What runs off in one look away from every wall. */
    private static final int RUN_OFF = TUNING.lookTicks() * TUNING.runOff();

    private static final int WORK = 900;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + WORK;

    /** A staged bore: the brick is east of the pod's lower east cell, and the lava behind it. */
    private record Bore(ServerLevel level, PodEntity pod, MockPlayer pilot, BlockPos brick) {
        /** The crack the brick shows, 0 with no brick there. */
        int crack() {
            return level.getBlockState(brick).getValueOrElse(SlagBrickBlock.CRACK, 0);
        }

        /** How far the crack at work beside the pod has come, empty with none. */
        Optional<LiningStrain.Phase> phase() {
            return LiningStrain.sign(pod).map(LiningStrain.Sign::phase);
        }

        LiningStrain.State state() {
            return Versioned.readable(pod, LiningStrain.STATE).orElseThrow();
        }

        /** The strain, as ticks beside a plain lining of layer 5. */
        int gathered() {
            return (int) Math.round(state().share() * LIMIT);
        }

        void strain(int ticks) {
            pod.setAttached(
                    LiningStrain.STATE, Versioned.of(new LiningStrain.State((double) ticks / LIMIT, Optional.empty())));
        }
    }

    private interface EachTick {
        /** @param tick ticks since the bore was staged */
        void run(Bore bore, int tick);
    }

    private static BlockState brick(int crack, boolean fused) {
        return SlagBrick.BLOCK
                .defaultBlockState()
                .setValue(SlagBrickBlock.CRACK, crack)
                .setValue(SlagBrickBlock.FUSED, fused);
    }

    /** Stages a bore in {@code layer}, then runs {@code ready} once and {@code each} on every tick from the next. */
    private static void stage(
            GameTestHelper helper, int room, int layer, BlockState brick, Consumer<Bore> ready, EachTick each) {
        stage(helper, PodRegistry.POD, room, layer, brick, ready, each);
    }

    private static void stage(
            GameTestHelper helper,
            EntityType<PodEntity> chassis,
            int room,
            int layer,
            BlockState brick,
            Consumer<Bore> ready,
            EachTick each) {
        ServerLevel level = TestLayers.level(helper, layer);
        BlockPos feet = new BlockPos(X + room * STEP, TestLayers.worldY(layer, 60), Z);
        MockPlayer pilot = MockPlayers.join(helper, "strain-" + room);
        pilot.player().setGameMode(GameType.SURVIVAL);
        // It waits in the rock till the bore is cut.
        pilot.player().setPermanentlyInvulnerable(true);
        pilot.teleportTo(level, Vec3.atLowerCornerOf(feet), 0f, 0f);
        Bore[] bore = {null};
        int[] tick = {0};
        TestTicks.each(helper, () -> {
            if (bore[0] != null) {
                each.run(bore[0], ++tick[0]);
                expect(
                        helper,
                        tick[0] < WORK,
                        "nothing came of it: phase %s, crack %s, %s, hull %s, crewed %s at %s",
                        bore[0].phase(),
                        bore[0].crack(),
                        bore[0].pod().getAttached(LiningStrain.STATE),
                        bore[0].pod().hull(),
                        bore[0].pod().getPassengers(),
                        bore[0].pod().position());
            }
        });
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            RoomCarver.carve(level, feet.offset(-5, -4, -5), feet.offset(4, 6, 4), Blocks.STONE.defaultBlockState());
            RoomCarver.carve(level, feet.offset(-1, 0, -1), feet.offset(0, 3, 0), Blocks.AIR.defaultBlockState());
            BlockPos wall = feet.offset(1, 1, 0);
            level.setBlock(wall, brick, Block.UPDATE_CLIENTS);
            level.setBlock(wall.east(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            PodEntity pod = TestEntities.create(chassis, level);
            pod.setPos(Vec3.atLowerCornerOf(feet));
            level.addFreshEntity(pod);
            PodLining.modify(pod, state -> LiningStocks.state(0, 8, 0, false, false));
            expect(helper, pilot.player().startRiding(pod, true, false), "the pilot could not board");
            bore[0] = new Bore(level, pod, pilot, wall);
            ready.accept(bore[0]);
        });
    }

    private static void finish(GameTestHelper helper, Bore bore) {
        bore.pod().discard();
        helper.succeed();
    }

    private static boolean anyLavaInBore(Bore bore) {
        BlockPos front = bore.brick().west();
        for (BlockPos pos : BlockPos.betweenClosed(front.offset(-1, -1, -1), front.offset(0, 2, 0))) {
            if (bore.level().getFluidState(pos).is(FluidTags.LAVA)) {
                return true;
            }
        }
        return false;
    }

    /** The limits, and what re-lining does to them: how many bricks five minutes parked by one wall ask for. */
    @GameTest
    public void aPlaceThatWasRelinedHoldsLonger(GameTestHelper helper) {
        for (int layer = 0; layer <= 4; layer++) {
            expect(helper, TUNING.limitTicks(layer, 0) == 0, "layer %s has a limit", layer);
        }
        expect(helper, LIMIT == 1200, "layer 5's limit is %s ticks", LIMIT);
        expect(helper, bricksInFiveMinutes(5) == 2, "layer 5 asks for %s bricks", bricksInFiveMinutes(5));
        expect(helper, bricksInFiveMinutes(6) == 3, "layer 6 asks for %s bricks", bricksInFiveMinutes(6));
        helper.succeed();
    }

    /**
     * One trouble at a time (#2732): under a lid of the Scabs a wall about to crack waits, and cracks once it is
     * gone.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWallWaitsForALid(GameTestHelper helper) {
        underALid(helper, 38, 100, bore -> lid(bore, Blocks.AIR.defaultBlockState()));
    }

    /** A lid that never goes holds it off for so long and no longer. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aLidHoldsAWallOffOnlySoLong(GameTestHelper helper) {
        underALid(helper, 39, 100, bore -> CrackProbe.waited(bore.pod(), TUNING.waitTicks()));
    }

    /** A wait that is broken off counts for nothing: under the next lid, however late, the wall waits anew. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBrokenOffWaitStartsAnew(GameTestHelper helper) {
        int off = 2 * TUNING.lookTicks();
        int again = off + 3 * TUNING.lookTicks();
        stage(
                helper,
                40,
                LAYER,
                brick(0, false),
                bore -> {
                    lid(bore, ScabCrust.BLOCK.defaultBlockState());
                    bore.strain(LIMIT - TUNING.lookTicks());
                },
                (bore, tick) -> {
                    expect(helper, bore.phase().isEmpty(), "the wall cracked after %s ticks", tick);
                    if (tick == off) {
                        lid(bore, Blocks.AIR.defaultBlockState());
                        bore.strain(0);
                        CrackProbe.waited(bore.pod(), TUNING.waitTicks());
                    }
                    if (tick == again) {
                        lid(bore, ScabCrust.BLOCK.defaultBlockState());
                        bore.strain(LIMIT - TUNING.lookTicks());
                    }
                    if (tick == again + 5 * TUNING.lookTicks()) {
                        finish(helper, bore);
                    }
                });
    }

    /** A wall one look from its crack stays whole under a lid until {@code then}, {@code after} ticks on. */
    private static void underALid(GameTestHelper helper, int room, int after, Consumer<Bore> then) {
        stage(
                helper,
                room,
                LAYER,
                brick(0, false),
                bore -> {
                    lid(bore, ScabCrust.BLOCK.defaultBlockState());
                    bore.strain(LIMIT - TUNING.lookTicks());
                },
                (bore, tick) -> {
                    if (tick <= after) {
                        expect(helper, bore.phase().isEmpty(), "the wall cracked under a lid after %s ticks", tick);
                    }
                    if (tick == after) {
                        then.accept(bore);
                    }
                    if (tick > after && bore.phase().isPresent()) {
                        finish(helper, bore);
                    }
                    expect(helper, tick < after + 3 * TUNING.lookTicks(), "it never cracked");
                });
    }

    /** Fills the row of the bore over the pod. */
    private static void lid(Bore bore, BlockState state) {
        BlockPos low = bore.brick().offset(-2, 2, -1);
        for (BlockPos cell : BlockPos.betweenClosed(low, low.offset(1, 0, 1))) {
            bore.level().setBlock(cell, state, Block.UPDATE_CLIENTS);
        }
    }

    /** For a pilot who re-lines as the warning comes. */
    private static int bricksInFiveMinutes(int layer) {
        int cracks = 0;
        for (int time = TUNING.limitTicks(layer, 0);
                time <= 5 * 60 * 20;
                time += TUNING.warnTicks() + TUNING.limitTicks(layer, cracks)) {
            cracks++;
        }
        return cracks;
    }

    /** The order of it: hairline, warning, spit, with five seconds and more between the last two. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theWarningStandsFiveSecondsBeforeTheFirstLava(GameTestHelper helper) {
        warned(helper, 0, 0);
    }

    /** A brick left open by an earlier crew gives the whole warning again. */
    @GameTest(maxTicks = MAX_TICKS)
    public void anOldCrackWarnsAsLong(GameTestHelper helper) {
        warned(helper, 1, SlagBrickBlock.OPEN);
    }

    private static void warned(GameTestHelper helper, int room, int crack) {
        int[] warnedAt = {0};
        stage(
                helper,
                room,
                LAYER,
                brick(crack, false),
                bore -> bore.strain(LIMIT - TUNING.lookTicks()),
                (bore, tick) -> {
                    Optional<LiningStrain.Phase> phase = bore.phase();
                    if (warnedAt[0] == 0 && phase.equals(Optional.of(LiningStrain.Phase.WARNING))) {
                        warnedAt[0] = tick;
                        expect(
                                helper,
                                bore.crack() == SlagBrickBlock.OPEN,
                                "the warned brick shows crack %s",
                                bore.crack());
                        expect(helper, bore.pod().hull() == bore.pod().maxHull(), "hull was lost before the warning");
                    }
                    if (bore.pod().hullBurning()) {
                        expect(helper, warnedAt[0] > 0, "lava came with no warning");
                        expect(
                                helper,
                                tick - warnedAt[0] >= 100,
                                "lava came %s ticks after the warning",
                                tick - warnedAt[0]);
                        finish(helper, bore);
                    }
                });
    }

    /**
     * An ignored brick spits at the hull for its whole time and is still there, and no block of lava is ever in the
     * bore. One spit costs what lava costs for as long.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSpitBurnsTheHullAndIsNoBlock(GameTestHelper helper) {
        float[] before = {0f};
        int[] burning = {0};
        stage(
                helper,
                2,
                LAYER,
                brick(0, false),
                bore -> {
                    bore.strain(LIMIT - TUNING.lookTicks());
                    before[0] = bore.pod().hull();
                    bore.level().setBlock(bore.brick().west().below(), Blocks.TORCH.defaultBlockState(), 2);
                },
                (bore, tick) -> {
                    expect(helper, !anyLavaInBore(bore), "a block of lava is in the bore at tick %s", tick);
                    if (bore.pod().hullBurning()) {
                        burning[0]++;
                    } else if (burning[0] > 0) {
                        float lost = before[0] - bore.pod().hull();
                        float due = TUNING.spitTicks() * LayerTuning.DEFAULT.lavaHullPerSecond() / 20f;
                        expect(helper, burning[0] == TUNING.spitTicks(), "a spit lasted %s ticks", burning[0]);
                        expect(helper, Math.abs(lost - due) < 0.01f, "a spit took %s hull, not %s", lost, due);
                        expect(helper, bore.level().getBlockState(bore.brick()).is(SlagBrick.BLOCK), "no brick");
                        expect(
                                helper,
                                bore.level()
                                        .getBlockState(bore.brick().west().below())
                                        .is(Blocks.TORCH),
                                "the torch is gone");
                        finish(helper, bore);
                    }
                });
    }

    /** The lining key lays the cracked brick again and stops: one brick, no spit, and the place holds twice as long. */
    @GameTest(maxTicks = MAX_TICKS)
    public void reliningOnTheWarningStopsIt(GameTestHelper helper) {
        int[] pressedAt = {0};
        stage(helper, 3, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            expect(helper, !bore.pod().hullBurning(), "the hull burns at tick %s", tick);
            if (pressedAt[0] == 0 && bore.phase().equals(Optional.of(LiningStrain.Phase.WARNING))) {
                PodLining.toggle(bore.pilot().player());
                pressedAt[0] = tick;
            }
            if (pressedAt[0] > 0 && tick == pressedAt[0] + TUNING.weepTicks()) {
                expect(helper, bore.crack() == 0, "the brick shows crack %s", bore.crack());
                expect(helper, LiningStrain.sign(bore.pod()).isEmpty(), "a crack is still at work");
                PodLining.State lining = PodLining.of(bore.pod());
                expect(helper, lining.bricks() == 7 && !lining.working(), "the lining is %s", lining);
                List<Component> bar = bore.pilot().actionBarMessages();
                expect(
                        helper,
                        said(bar, "deepcharter.pod.lining.mended") && !said(bar, "deepcharter.pod.lining.covered"),
                        "the pilot was told %s",
                        bar);
                int relined =
                        bore.state().place().map(LiningStrain.Place::relined).orElse(0);
                expect(helper, relined == 1, "the place was re-lined %s times", relined);
                finish(helper, bore);
            }
        });
    }

    /** With no lava behind the brick, or with nobody aboard, or in layer 4, time does nothing. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBrickWithNoLavaBehindItDoesNotStrain(GameTestHelper helper) {
        quiet(
                helper,
                4,
                LAYER,
                RUN_OFF,
                bore -> bore.level()
                        .setBlock(bore.brick().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void anEmptyPodStrainsNothing(GameTestHelper helper) {
        quiet(helper, 5, LAYER, 0, bore -> bore.pilot().player().stopRiding());
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void nothingStrainsInLayerFour(GameTestHelper helper) {
        quiet(helper, 6, 4, RUN_OFF, bore -> {});
    }

    /** Half a minute away takes off a full minute's strain, down to none and no lower. */
    @GameTest(maxTicks = MAX_TICKS)
    public void strainRunsOffAwayFromTheWall(GameTestHelper helper) {
        int start = 6 * TUNING.lookTicks();
        int[] from = {0};
        stage(
                helper,
                28,
                LAYER,
                brick(0, false),
                bore -> {
                    bore.strain(start);
                    from[0] = bore.pod().tickCount / TUNING.lookTicks();
                    bore.level().setBlock(bore.brick().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                },
                (bore, tick) -> {
                    int looks = bore.pod().tickCount / TUNING.lookTicks() - from[0];
                    int left = Math.max(0, start - looks * RUN_OFF);
                    expect(helper, bore.gathered() == left, "%s after %s looks", bore.gathered(), looks);
                    if (looks == 5) {
                        finish(helper, bore);
                    }
                });
    }

    /** A pod without power neither gathers strain nor loses any. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodWithNoPowerKeepsItsStrain(GameTestHelper helper) {
        quiet(helper, 29, LAYER, 0, bore -> {
            bore.level().setBlock(bore.brick().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            bore.pod().setFuel(0f);
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPodWithNoPowerStrainsNothing(GameTestHelper helper) {
        quiet(helper, 26, LAYER, 0, bore -> bore.pod().setFuel(0f));
    }

    /**
     * A crack at work stands still while the tank is dry, and goes on once there is fuel. What the pilot's press could
     * lay it with is shown with it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aCrackWaitsForPower(GameTestHelper helper) {
        int dry = 200;
        int[] at = {0};
        stage(helper, 27, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            Optional<LiningStrain.Phase> phase = bore.phase();
            if (at[0] == 0) {
                if (phase.equals(Optional.of(LiningStrain.Phase.WARNING))) {
                    expect(helper, LiningStrain.sign(bore.pod()).orElseThrow().stocked(), "8 bricks do not show");
                    PodLining.modify(bore.pod(), state -> LiningStocks.state(0, 0, 0, false, false));
                    bore.pod().setFuel(0f);
                    at[0] = tick;
                }
                return;
            }
            if (tick <= at[0] + dry) {
                expect(helper, phase.equals(Optional.of(LiningStrain.Phase.WARNING)), "the crack is %s", phase);
                expect(helper, !bore.pod().hullBurning(), "it spits at a pod without power");
            }
            if (tick == at[0] + dry) {
                expect(helper, !LiningStrain.sign(bore.pod()).orElseThrow().stocked(), "an empty rack shows brick");
                PodFuel.fillTank(bore.pod());
            }
            if (bore.pod().hullBurning()) {
                finish(helper, bore);
            }
        });
    }

    private static void quiet(GameTestHelper helper, int room, int layer, int lost, Consumer<Bore> ready) {
        int start = LIMIT - TUNING.lookTicks();
        int[] from = {0};
        stage(
                helper,
                room,
                layer,
                brick(0, false),
                bore -> {
                    bore.strain(start);
                    from[0] = bore.pod().tickCount / TUNING.lookTicks();
                    ready.accept(bore);
                },
                (bore, tick) -> {
                    if (tick == 5 * TUNING.lookTicks()) {
                        int looks = bore.pod().tickCount / TUNING.lookTicks() - from[0];
                        expect(helper, bore.gathered() == start - looks * lost, "the strain is %s", bore.state());
                        expect(helper, bore.crack() == 0, "the brick shows crack %s", bore.crack());
                        finish(helper, bore);
                    }
                });
    }

    /** Fused brick takes twice as long, and one plain brick beside it that holds lava ends that. */
    @GameTest(maxTicks = MAX_TICKS)
    public void fusedBrickStrainsAtHalfTheRate(GameTestHelper helper) {
        int span = 4 * TUNING.lookTicks();
        // The pod has settled by then.
        int from = 10;
        int[] strain = {0, 0};
        stage(helper, 7, LAYER, brick(0, true), bore -> {}, (bore, tick) -> {
            if (tick == from) {
                strain[0] = bore.gathered();
            }
            if (tick == from + span) {
                strain[1] = bore.gathered();
                expect(helper, strain[1] - strain[0] == span / 2, "%s, then %s", strain[0], strain[1]);
                BlockPos upper = bore.brick().above();
                bore.level().setBlock(upper, brick(0, false), Block.UPDATE_CLIENTS);
                bore.level().setBlock(upper.east(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            if (tick == from + 2 * span) {
                int more = bore.gathered() - strain[1];
                expect(helper, more == span, "%s ticks more with a plain brick", more);
                finish(helper, bore);
            }
        });
    }

    /** The better liner fuses what it lays, a cracked brick among it, and a pod without it lays a plain one. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theLinerLaysACrackedBrickAgainAndFusesIt(GameTestHelper helper) {
        stage(
                helper,
                8,
                LAYER,
                brick(SlagBrickBlock.OPEN, false),
                bore -> {
                    // No ring but a crack: the only cell the liner has to lay.
                    ScannerPods.fit(
                            bore.level().getServer(),
                            bore.pilot().player(),
                            bore.pod(),
                            ComponentTrack.LINER,
                            TUNING.fusingTier());
                    // One column aside, the ring is due at once.
                    bore.pod()
                            .setAttached(
                                    PodLiner.STATE,
                                    Versioned.of(new PodLiner.State(Optional.of(
                                            new PodLiner.Anchor(bore.pod().getBlockY(), 0, 0)))));
                },
                (bore, tick) -> {
                    if (tick == 10) {
                        BlockState laid = bore.level().getBlockState(bore.brick());
                        expect(helper, laid.equals(brick(0, true)), "the liner left %s", laid);
                        expect(helper, PodLining.of(bore.pod()).bricks() == 7, "%s", PodLining.of(bore.pod()));
                        finish(helper, bore);
                    }
                });
    }

    /** One quench of coolant puts a spit out, and the next one comes in its own time. */
    @GameTest(maxTicks = MAX_TICKS)
    public void coolantPutsOutASpit(GameTestHelper helper) {
        int[] burning = {0};
        int[] first = {0};
        int full = PodCoolant.capacityAt(2);
        stage(
                helper,
                10,
                LAYER,
                brick(0, false),
                bore -> {
                    ScannerPods.fit(
                            bore.level().getServer(), bore.pilot().player(), bore.pod(), ComponentTrack.COOLANT, 2);
                    PodCoolant.setQuenches(bore.pod(), full);
                    bore.strain(LIMIT - TUNING.lookTicks());
                },
                (bore, tick) -> {
                    if (!bore.pod().hullBurning()) {
                        if (burning[0] > 0 && tick == first[0] + burning[0]) {
                            int spent = full - PodCoolant.quenches(bore.pod());
                            expect(helper, spent == 1, "a spit took %s quenches", spent);
                        }
                        return;
                    }
                    if (first[0] == 0) {
                        first[0] = tick;
                    }
                    if (tick == first[0] + burning[0]) {
                        burning[0]++;
                        expect(helper, burning[0] < TUNING.spitTicks() / 2, "it burned %s ticks", burning[0]);
                        return;
                    }
                    int gap = tick - first[0];
                    expect(helper, gap == TUNING.spitEvery(), "the next spit came %s ticks after the first", gap);
                    finish(helper, bore);
                });
    }

    /** A person on foot is told, is burned once by a spit and not set alight, and can lay the brick again by hand. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPersonOnFootIsBurnedOnceASpitAndCanRelineByHand(GameTestHelper helper) {
        MockPlayer mate = MockPlayers.join(helper, "strain-mate");
        mate.player().setGameMode(GameType.SURVIVAL);
        float[] health = {0f};
        int[] burnedAt = {0};
        stage(
                helper,
                11,
                LAYER,
                brick(0, false),
                bore -> {
                    bore.strain(LIMIT - TUNING.lookTicks());
                    mate.teleportTo(
                            bore.level(), Vec3.atBottomCenterOf(bore.brick().west()), 0f, 0f);
                    health[0] = mate.player().getHealth();
                },
                (bore, tick) -> {
                    float lost = health[0] - mate.player().getHealth();
                    if (burnedAt[0] == 0 && lost > 0) {
                        burnedAt[0] = tick;
                    }
                    if (burnedAt[0] > 0 && tick == burnedAt[0] + TUNING.spitTicks()) {
                        expect(
                                helper,
                                said(mate.actionBarMessages(), "deepcharter.pod.lining.crack_foot"),
                                "the person on foot was told %s",
                                mate.actionBarMessages());
                        expect(
                                helper,
                                said(bore.pilot().chatMessages(), "deepcharter.pod.lining.first_crack")
                                        && !said(bore.pilot().chatMessages(), "deepcharter.layer.first_lava_burn"),
                                "the pilot was told %s",
                                bore.pilot().chatMessages());
                        expect(helper, lost <= TUNING.spitDamage(), "one spit took %s health", lost);
                        expect(helper, mate.player().getRemainingFireTicks() <= 0, "the person is alight");
                        ItemStack bricks = new ItemStack(SlagBrick.item(), 2);
                        mate.player().setItemInHand(InteractionHand.MAIN_HAND, bricks);
                        useOn(mate, bore.brick());
                        expect(helper, bore.crack() == 0, "the brick shows crack %s", bore.crack());
                        expect(helper, bricks.getCount() == 1, "%s bricks are left", bricks.getCount());
                        finish(helper, bore);
                    }
                });
    }

    /** A wreck shields nobody, as in lava: its rider is burned by a spit, and the pilot of the pod beside it is not. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSpitBurnsTheRiderOfAWreck(GameTestHelper helper) {
        MockPlayer mate = MockPlayers.join(helper, "strain-wreck-mate");
        mate.player().setGameMode(GameType.SURVIVAL);
        PodEntity[] wreck = {null};
        stage(
                helper,
                21,
                LAYER,
                brick(0, false),
                bore -> {
                    bore.strain(LIMIT - TUNING.lookTicks());
                    bore.pilot().player().setPermanentlyInvulnerable(false);
                    wreck[0] = TestEntities.create(PodRegistry.POD, bore.level());
                    wreck[0].setPos(bore.pod().position());
                    // Its seat is behind its middle: turned, the rider sits before the brick.
                    wreck[0].setYRot(180);
                    bore.level().addFreshEntity(wreck[0]);
                    mate.teleportTo(bore.level(), bore.pod().position(), 0f, 0f);
                    // Whoever is aboard as the hull runs out dies of it: they climb in later.
                    wreck[0].setHull(0);
                },
                (bore, tick) -> {
                    if (tick == 10) {
                        expect(helper, Wrecks.isWreck(wreck[0]), "the second pod is no wreck");
                        expect(helper, mate.player().startRiding(wreck[0], true, false), "nobody aboard the wreck");
                    }
                    float lost = mate.player().getMaxHealth() - mate.player().getHealth();
                    if (lost == 0) {
                        return;
                    }
                    expect(helper, mate.player().getVehicle() == wreck[0], "the rider left the wreck");
                    expect(helper, LiningStrain.spits(bore.pod()), "burned by something else than the spit");
                    expect(helper, lost <= TUNING.spitDamage(), "one spit took %s health", lost);
                    float pilot = bore.pilot().player().getHealth();
                    expect(helper, pilot == bore.pilot().player().getMaxHealth(), "the pilot has %s health", pilot);
                    wreck[0].discard();
                    finish(helper, bore);
                });
    }

    private static boolean said(List<Component> lines, String key) {
        return lines.stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(key));
    }

    private static void useOn(MockPlayer person, BlockPos brick) {
        person.player()
                .gameMode
                .useItemOn(
                        person.player(),
                        person.player().level(),
                        person.player().getMainHandItem(),
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(brick), Direction.WEST, brick, false));
    }

    /** The strain is saved with the pod, and the crack at work is not: a pod loaded from its save starts quiet. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodLoadedFromItsSaveKeepsTheStrainAndNoCrack(GameTestHelper helper) {
        stage(helper, 12, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            if (LiningStrain.sign(bore.pod()).isEmpty()) {
                return;
            }
            LiningStrain.State kept =
                    new LiningStrain.State(0.25, Optional.of(new LiningStrain.Place(bore.brick(), LAYER, 2)));
            bore.pod().setAttached(LiningStrain.STATE, Versioned.of(kept));
            TagValueOutput output = TagValueOutput.createWithContext(
                    ProblemReporter.DISCARDING, bore.level().registryAccess());
            bore.pod().saveWithoutId(output);
            PodEntity loaded = TestEntities.create(PodRegistry.POD, bore.level());
            loaded.load(TagValueInput.create(
                    ProblemReporter.DISCARDING, bore.level().registryAccess(), output.buildResult()));
            Optional<LiningStrain.State> read = Versioned.readable(loaded, LiningStrain.STATE);
            expect(helper, read.equals(Optional.of(kept)), "%s came back as %s", kept, read);
            expect(helper, LiningStrain.sign(loaded).isEmpty(), "a crack was saved with the pod");
            finish(helper, bore);
        });
    }

    /** A strain of a newer build is left as it is: a crack at work ends when it is mended, and none comes again. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStrainOfAnotherVersionIsKeptAndNeverThrows(GameTestHelper helper) {
        int[] at = {0};
        stage(helper, 31, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            PodEntity pod = bore.pod();
            if (at[0] == 0) {
                if (LiningStrain.sign(pod).isPresent()) {
                    UnreadableChecks.makeUnreadable(pod, LiningStrain.STATE);
                    bore.level().setBlock(bore.brick(), brick(0, false), Block.UPDATE_CLIENTS);
                    // One pass for the crack that was mended, and one for the next look.
                    UnreadableChecks.assertNoThrow(helper, "lining strain", Map.of("the tick", () -> {
                        pod.tickCount = TUNING.lookTicks();
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                    }));
                    at[0] = tick;
                }
                return;
            }
            if (tick == at[0] + 5 * TUNING.lookTicks()) {
                expect(helper, bore.crack() == 0, "the brick shows crack %s", bore.crack());
                expect(helper, LiningStrain.sign(pod).isEmpty(), "a crack is at work");
                expect(
                        helper,
                        pod.getAttached(LiningStrain.STATE) instanceof Versioned.Unreadable<LiningStrain.State>,
                        "the strain was written over");
                finish(helper, bore);
            }
        });
    }

    /** Cuts the bore, which is cut for a Mole, to the wider pod in it, and puts a brick and its lava in the wall. */
    private static BlockPos wallBesideAWidePod(Bore bore) {
        PodFootprint foot = PodFootprint.of(bore.pod());
        BlockPos low = new BlockPos(foot.lowX(), foot.feetY(), foot.lowZ());
        RoomCarver.carve(
                bore.level(),
                low,
                low.offset(foot.width() - 1, foot.height(), foot.width() - 1),
                Blocks.AIR.defaultBlockState());
        BlockPos wall = low.offset(foot.width(), 1, 1);
        bore.level().setBlock(wall, brick(0, false), Block.UPDATE_CLIENTS);
        bore.level().setBlock(wall.east(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        return wall;
    }

    /** Three more for the four-seat pod (#713): the navigator, the operator and the fitter, in this order. */
    private static List<MockPlayer> mates(GameTestHelper helper, int room) {
        return Stream.of("nav", "op", "fit")
                .map(seat -> {
                    MockPlayer mate = MockPlayers.join(helper, "strain-" + seat + "-" + room);
                    mate.player().setGameMode(GameType.SURVIVAL);
                    mate.player().setPermanentlyInvulnerable(true);
                    return mate;
                })
                .toList();
    }

    private static void board(GameTestHelper helper, Bore bore, List<MockPlayer> mates) {
        for (MockPlayer mate : mates) {
            mate.teleportTo(bore.level(), bore.pod().position(), 0f, 0f);
            expect(helper, mate.player().startRiding(bore.pod(), true, false), "a mate could not board");
        }
        expect(helper, PodSeat.isFitter(bore.pod(), mates.get(2).player()), "the fourth aboard is no fitter");
    }

    /**
     * Four aboard (#713): the navigator and the operator are told to tell the pilot, the fitter reads their own key,
     * and the pilot has the readout. That readout is told whose key has a brick.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void eachOfFourIsToldWhatTheyCanDo(GameTestHelper helper) {
        List<MockPlayer> mates = mates(helper, 33);
        String aboard = "deepcharter.pod.lining.crack_aboard";
        String key = "deepcharter.pod.lining.crack_fitter";
        int[] warnedAt = {0};
        stage(
                helper,
                OddPods.CREWED_TYPE,
                33,
                LAYER,
                brick(0, false),
                bore -> {
                    wallBesideAWidePod(bore);
                    bore.strain(LIMIT - TUNING.lookTicks());
                    board(helper, bore, mates);
                },
                (bore, tick) -> {
                    if (warnedAt[0] == 0 && bore.phase().equals(Optional.of(LiningStrain.Phase.WARNING))) {
                        warnedAt[0] = tick;
                        expectKeys(helper, bore, true, true);
                        PodLining.modify(bore.pod(), state -> LiningStocks.state(0, 0, 0, false, false));
                        mates.get(2).player().getInventory().add(new ItemStack(SlagBrick.item(), 2));
                    }
                    // What is sent arrives a tick or two later.
                    if (warnedAt[0] > 0 && tick == warnedAt[0] + 5) {
                        expectKeys(helper, bore, false, true);
                        for (int i = 0; i < 3; i++) {
                            List<Component> bar = mates.get(i).actionBarMessages();
                            boolean fitter = i == 2;
                            expect(
                                    helper,
                                    said(bar, key) == fitter && said(bar, aboard) != fitter,
                                    "seat %s was told %s",
                                    i + 2,
                                    bar);
                        }
                        List<Component> pilot = bore.pilot().actionBarMessages();
                        expect(helper, !said(pilot, aboard) && !said(pilot, key), "the pilot was told %s", pilot);
                        mates.get(2).player().getInventory().clearContent();
                    }
                    if (warnedAt[0] > 0 && tick == warnedAt[0] + 8) {
                        expectKeys(helper, bore, false, false);
                        finish(helper, bore);
                    }
                });
    }

    /** With nobody at the controls the rider without gauges is sent to whoever minds the pod, by their seat. */
    @GameTest(maxTicks = MAX_TICKS)
    public void withNoPilotTheFitterIsSentToTheOperator(GameTestHelper helper) {
        sentToTheMinder(helper, 35, PodSeat.OPERATOR, "deepcharter.pod.lining.crack_operator_minds");
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void withNoPilotTheOperatorIsSentToTheFitter(GameTestHelper helper) {
        sentToTheMinder(helper, 36, PodSeat.FITTER, "deepcharter.pod.lining.crack_fitter_minds");
    }

    /** Two aboard, both at the work seats, with no brick: the one at {@code minds} minds the pod. */
    private static void sentToTheMinder(GameTestHelper helper, int room, PodSeat minds, String line) {
        MockPlayer mate = MockPlayers.join(helper, "strain-mate-" + room);
        mate.player().setPermanentlyInvulnerable(true);
        int[] warnedAt = {0};
        stage(
                helper,
                OddPods.CREWED_TYPE,
                room,
                LAYER,
                brick(0, false),
                bore -> {
                    wallBesideAWidePod(bore);
                    PodLining.modify(bore.pod(), state -> LiningStocks.state(0, 0, 0, false, false));
                    bore.strain(LIMIT - TUNING.lookTicks());
                    mate.teleportTo(bore.level(), bore.pod().position(), 0f, 0f);
                    expect(helper, mate.player().startRiding(bore.pod(), true, false), "the mate could not board");
                },
                (bore, tick) -> {
                    // Seats change once the pod is at rest.
                    if (bore.pod().onGround() && bore.pod().getControllingPassenger() != null) {
                        PodSeat other = minds == PodSeat.OPERATOR ? PodSeat.FITTER : PodSeat.OPERATOR;
                        // Who swaps goes last in the order, and the first minds the pod.
                        PodSeats.swap(bore.pod(), bore.pilot().player(), minds);
                        PodSeats.swap(bore.pod(), mate.player(), other);
                    }
                    if (warnedAt[0] == 0 && bore.phase().equals(Optional.of(LiningStrain.Phase.WARNING))) {
                        warnedAt[0] = tick;
                        expect(
                                helper,
                                PodSeats.onWatch(bore.pod()) == bore.pilot().player()
                                        && bore.pod().getControllingPassenger() == null,
                                "the one who swapped first should mind the pod from the seat %s",
                                minds);
                    }
                    if (warnedAt[0] > 0 && tick == warnedAt[0] + 5) {
                        List<Component> bar = mate.actionBarMessages();
                        expect(
                                helper,
                                said(bar, line) && !said(bar, "deepcharter.pod.lining.crack_aboard"),
                                "the mate was told %s",
                                bar);
                        List<Component> minder = bore.pilot().actionBarMessages();
                        expect(helper, !said(minder, line), "who minds the pod was told %s", minder);
                        finish(helper, bore);
                    }
                });
    }

    /** A Badger with its operator alone: they have the gauges, and so the readout's line and not this one. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBadgersOperatorAloneIsNotSentToAPilot(GameTestHelper helper) {
        int[] warnedAt = {0};
        stage(
                helper,
                PodRegistry.BADGER,
                37,
                LAYER,
                brick(0, false),
                bore -> {
                    wallBesideAWidePod(bore);
                    bore.strain(LIMIT - TUNING.lookTicks());
                },
                (bore, tick) -> {
                    if (bore.pod().onGround() && bore.pod().getControllingPassenger() != null) {
                        PodSeats.swap(bore.pod(), bore.pilot().player(), PodSeat.OPERATOR);
                    }
                    if (warnedAt[0] == 0 && bore.phase().equals(Optional.of(LiningStrain.Phase.WARNING))) {
                        warnedAt[0] = tick;
                        expect(
                                helper,
                                PodSeat.isOperator(bore.pod(), bore.pilot().player()),
                                "the one aboard is not at the launcher");
                    }
                    if (warnedAt[0] > 0 && tick == warnedAt[0] + 5) {
                        List<Component> bar = bore.pilot().actionBarMessages();
                        expect(
                                helper,
                                !said(bar, "deepcharter.pod.lining.crack_aboard")
                                        && !said(bar, "deepcharter.pod.lining.crack_operator_minds"),
                                "the operator alone was told %s",
                                bar);
                        finish(helper, bore);
                    }
                });
    }

    private static void expectKeys(GameTestHelper helper, Bore bore, boolean pilot, boolean fitter) {
        LiningStrain.Sign sign = LiningStrain.sign(bore.pod()).orElseThrow();
        expect(
                helper,
                sign.stocked() == pilot && sign.fitter() == fitter,
                "a brick with the pilot %s and the fitter %s, not %s",
                pilot,
                fitter,
                sign);
    }

    /** The fitter's watch (#713) lays the brick again at its hairline: nobody is warned, and the place holds longer. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theFittersWatchLaysACrackedBrickAgain(GameTestHelper helper) {
        List<MockPlayer> mates = mates(helper, 34);
        BlockPos[] wall = {null};
        int[] mendedAt = {0};
        stage(
                helper,
                OddPods.CREWED_TYPE,
                34,
                LAYER,
                brick(0, false),
                bore -> {
                    wall[0] = wallBesideAWidePod(bore);
                    bore.strain(LIMIT - TUNING.lookTicks());
                    board(helper, bore, mates);
                    PodLining.toggle(mates.get(2).player());
                    expect(helper, PodFitter.of(bore.pod()).by().isPresent(), "the watch did not start");
                },
                (bore, tick) -> {
                    int relined = bore.state()
                            .place()
                            .map(LiningStrain.Place::relined)
                            .orElse(0);
                    if (mendedAt[0] == 0 && relined > 0) {
                        mendedAt[0] = tick;
                    }
                    if (mendedAt[0] == 0 || tick < mendedAt[0] + TUNING.weepTicks()) {
                        expect(
                                helper,
                                bore.phase()
                                        .filter(phase -> phase != LiningStrain.Phase.HAIRLINE)
                                        .isEmpty(),
                                "the crack came to %s under a watch",
                                bore.phase());
                        return;
                    }
                    expect(
                            helper,
                            bore.level().getBlockState(wall[0]).getValueOrElse(SlagBrickBlock.CRACK, -1) == 0,
                            "the wall is %s",
                            bore.level().getBlockState(wall[0]));
                    PodFitter.State watch = PodFitter.of(bore.pod());
                    expect(
                            helper,
                            watch.by().isPresent() && watch.used() == 1,
                            "one brick, and the watch goes on, not %s",
                            watch);
                    expect(helper, PodLining.of(bore.pod()).bricks() == 7, "the rack is not one brick down");
                    for (MockPlayer mate : mates) {
                        List<Component> bar = mate.actionBarMessages();
                        expect(helper, !said(bar, "deepcharter.pod.lining.crack_aboard"), "a mate was told %s", bar);
                    }
                    finish(helper, bore);
                });
    }

    /** The line above the item bar is for a rider whose seat has no gauges, and not for the pilot. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRiderWithNoGaugesIsToldToTellThePilot(GameTestHelper helper) {
        MockPlayer mate = MockPlayers.join(helper, "strain-rider");
        mate.player().setPermanentlyInvulnerable(true);
        String line = "deepcharter.pod.lining.crack_aboard";
        int[] warnedAt = {0};
        stage(
                helper,
                PodRegistry.PROSPECTOR,
                32,
                LAYER,
                brick(0, false),
                bore -> {
                    wallBesideAWidePod(bore);
                    bore.strain(LIMIT - TUNING.lookTicks());
                    mate.teleportTo(bore.level(), bore.pod().position(), 0f, 0f);
                    expect(helper, mate.player().startRiding(bore.pod(), true, false), "the rider could not board");
                },
                (bore, tick) -> {
                    if (warnedAt[0] == 0 && bore.phase().equals(Optional.of(LiningStrain.Phase.WARNING))) {
                        warnedAt[0] = tick;
                    }
                    // What is sent arrives a tick or two later.
                    if (warnedAt[0] > 0 && tick == warnedAt[0] + 5) {
                        expect(helper, said(mate.actionBarMessages(), line), "%s", mate.actionBarMessages());
                        List<Component> pilot = bore.pilot().actionBarMessages();
                        expect(helper, !said(pilot, line), "the pilot was told %s", pilot);
                        finish(helper, bore);
                    }
                });
    }

    /** A brick in reach of the lining key but under the hull, where its spit would meet nothing, does not strain. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBrickUnderTheHullDoesNotStrain(GameTestHelper helper) {
        quiet(helper, 13, LAYER, RUN_OFF, bore -> {
            BlockPos under = bore.brick().below(2);
            bore.level().setBlock(bore.brick().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            // The pod stands on the west half of its floor.
            RoomCarver.carve(bore.level(), under.west(), under.west(), Blocks.AIR.defaultBlockState());
            bore.level().setBlock(under, brick(0, false), Block.UPDATE_CLIENTS);
            bore.level().setBlock(under.east(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        });
    }

    /**
     * With nobody aboard a crack stands still and stays at work. Whoever climbs in again has three seconds before the
     * next spit, and then it comes.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aCrackWaitsWhileNobodyIsAboard(GameTestHelper helper) {
        int away = 150;
        int[] at = {0, 0};
        stage(helper, 14, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            Optional<LiningStrain.Phase> phase = bore.phase();
            if (at[0] == 0) {
                if (bore.pod().hullBurning()) {
                    bore.pilot().player().stopRiding();
                    at[0] = tick;
                }
                return;
            }
            expect(helper, phase.equals(Optional.of(LiningStrain.Phase.WEEPING)), "the crack is %s", phase);
            if (tick > at[0] + 1 && tick <= at[0] + away) {
                expect(helper, !bore.pod().hullBurning(), "it spits at an empty pod");
            }
            if (tick == at[0] + away) {
                expect(helper, bore.pilot().player().startRiding(bore.pod(), true, false), "no pilot aboard");
                at[1] = tick;
            }
            if (at[1] > 0 && bore.pod().hullBurning()) {
                expect(helper, tick - at[1] >= 60, "it spat %s ticks after the pilot was back", tick - at[1]);
                finish(helper, bore);
            }
        });
    }

    /** A player alone gets out, lays the brick again by hand, and the place holds twice as long from then on. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPlayerAloneRelinesOnFootAndThePlaceHoldsLonger(GameTestHelper helper) {
        int[] at = {0};
        int looks = 4;
        stage(helper, 15, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            if (at[0] == 0) {
                if (bore.phase().equals(Optional.of(LiningStrain.Phase.WARNING))) {
                    bore.pilot().player().stopRiding();
                    at[0] = tick;
                }
                return;
            }
            if (tick == at[0] + 10) {
                bore.pilot().player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(SlagBrick.item(), 1));
                bore.pilot()
                        .teleportTo(
                                bore.level(), Vec3.atBottomCenterOf(bore.brick().west()), 0f, 0f);
                useOn(bore.pilot(), bore.brick());
                expect(helper, bore.crack() == 0, "the brick shows crack %s", bore.crack());
            }
            if (tick == at[0] + 15) {
                Optional<LiningStrain.Place> place = bore.state().place();
                expect(
                        helper,
                        place.equals(Optional.of(new LiningStrain.Place(bore.brick(), LAYER, 1))),
                        "the place is %s",
                        place);
                expect(helper, bore.pilot().player().startRiding(bore.pod(), true, false), "no pilot aboard");
                bore.pod().setAttached(LiningStrain.STATE, Versioned.of(new LiningStrain.State(0, place)));
            }
            if (tick == at[0] + 15 + looks * TUNING.lookTicks()) {
                int half = looks * TUNING.lookTicks() / 2;
                expect(helper, bore.gathered() == half, "%s ticks gathered, not %s", bore.gathered(), half);
                finish(helper, bore);
            }
        });
    }

    /**
     * A re-lined place holds longer within 8 blocks of where it began, 8 among them, and no farther. One of the next
     * layer does not, however near.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPlaceEndsPastItsReach(GameTestHelper helper) {
        int span = 4 * TUNING.lookTicks();
        int[] start = {0};
        stage(helper, 16, LAYER, brick(0, false), bore -> bore.strain(0), (bore, tick) -> {
            BlockPos pod = bore.pod().blockPosition();
            for (int part = 0; part < 3; part++) {
                int from = 10 + part * (span + 10);
                if (tick == from) {
                    BlockPos at = pod.above(part == 2 ? 0 : TUNING.placeReach() + part);
                    bore.pod()
                            .setAttached(
                                    LiningStrain.STATE,
                                    Versioned.of(new LiningStrain.State(
                                            0,
                                            Optional.of(
                                                    new LiningStrain.Place(at, part == 2 ? LAYER + 1 : LAYER, 1)))));
                    start[0] = bore.gathered();
                }
                if (tick == from + span) {
                    int due = part == 0 ? span / 2 : span;
                    expect(helper, bore.gathered() - start[0] == due, "part %s: %s", part, bore.gathered());
                }
            }
            if (tick == 3 * span + 30) {
                finish(helper, bore);
            }
        });
    }

    /** A place stays where it began: re-lining 6 blocks under it counts there and does not move it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPlaceStaysWhereItBegan(GameTestHelper helper) {
        stage(
                helper,
                17,
                LAYER,
                brick(0, false),
                bore -> bore.pod()
                        .setAttached(
                                LiningStrain.STATE,
                                Versioned.of(new LiningStrain.State(
                                        1,
                                        Optional.of(new LiningStrain.Place(
                                                bore.brick().above(6), LAYER, 1))))),
                (bore, tick) -> {
                    if (LiningStrain.sign(bore.pod()).isPresent()) {
                        bore.level().setBlock(bore.brick(), brick(0, false), Block.UPDATE_CLIENTS);
                    }
                    Optional<LiningStrain.Place> place = bore.state().place();
                    if (place.map(LiningStrain.Place::relined).equals(Optional.of(2))) {
                        expect(
                                helper,
                                place.orElseThrow().at().equals(bore.brick().above(6)),
                                "the place moved: %s",
                                place);
                        finish(helper, bore);
                    }
                });
    }

    /** A crewed pod that moves up out of the brick's reach has moved off: the crack ends and stays in the brick. */
    @GameTest(maxTicks = MAX_TICKS)
    public void movingOffEndsIt(GameTestHelper helper) {
        ended(helper, 18, SlagBrickBlock.HAIRLINE, bore -> {
            BlockPos up = bore.brick().west().above(4);
            RoomCarver.carve(bore.level(), up.offset(-1, 0, -1), up.offset(0, 4, 0), Blocks.AIR.defaultBlockState());
            for (BlockPos pos : BlockPos.betweenClosed(up.offset(-1, -1, -1), up.offset(0, -1, 0))) {
                bore.level().setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            bore.pod().setPos(Vec3.atLowerCornerOf(up));
        });
    }

    /** Another pod that leaves the same brick closes it: it is open again while this one is at work on it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aCrackClosedByAnotherPodOpensAgain(GameTestHelper helper) {
        int[] at = {0};
        stage(helper, 30, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            if (at[0] == 0 && bore.crack() == SlagBrickBlock.OPEN) {
                SlagBrickBlock.close(bore.level(), bore.brick());
                expect(helper, bore.crack() == SlagBrickBlock.HAIRLINE, "it closed to crack %s", bore.crack());
                at[0] = tick;
            }
            if (at[0] > 0 && tick == at[0] + 3) {
                expect(helper, bore.crack() == SlagBrickBlock.OPEN, "the brick shows crack %s", bore.crack());
                finish(helper, bore);
            }
        });
    }

    /** A pod that is wrecked beside the brick strains it no more. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWreckEndsIt(GameTestHelper helper) {
        ended(helper, 19, SlagBrickBlock.HAIRLINE, bore -> bore.pod().setHull(0));
    }

    /** A brick that is mined out spits no more: there is nothing left to crack. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBrickThatIsGoneEndsIt(GameTestHelper helper) {
        ended(
                helper,
                22,
                0,
                bore -> RoomCarver.carve(bore.level(), bore.brick(), bore.brick(), Blocks.AIR.defaultBlockState()));
    }

    /** Nor does one whose lava is gone. */
    @GameTest(maxTicks = MAX_TICKS)
    public void lavaThatIsGoneEndsIt(GameTestHelper helper) {
        ended(
                helper,
                23,
                SlagBrickBlock.HAIRLINE,
                bore -> bore.level()
                        .setBlock(bore.brick().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS));
    }

    /** Hopping out and in again every 50 ticks holds no spit off. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aHopOutHoldsNoSpitOff(GameTestHelper helper) {
        stage(helper, 24, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            if (tick % 50 == 0) {
                bore.pilot().player().stopRiding();
            }
            if (tick % 50 == 2) {
                bore.pilot().player().startRiding(bore.pod(), true, false);
            }
            if (bore.pod().hull() < bore.pod().maxHull()) {
                finish(helper, bore);
            }
        });
    }

    /** While a brick is at work the lining key would lay it, also beside a pod that hangs between two rows. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theKeyLaysWhateverCracks(GameTestHelper helper) {
        int[] at = {0};
        stage(
                helper,
                25,
                LAYER,
                brick(0, false),
                bore -> {
                    // The top row beside the pod, in place of the row of its feet.
                    BlockPos top = bore.brick().above();
                    bore.level().setBlock(bore.brick().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    bore.level().setBlock(top, brick(0, false), Block.UPDATE_CLIENTS);
                    bore.level().setBlock(top.east(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
                    bore.strain(LIMIT - TUNING.lookTicks());
                },
                (bore, tick) -> {
                    Optional<LiningStrain.Phase> phase = bore.phase();
                    if (at[0] == 0 && phase.isPresent()) {
                        at[0] = tick;
                        BlockPos foot = bore.brick().west().below();
                        RoomCarver.carve(
                                bore.level(),
                                foot.offset(-1, -2, -1),
                                foot.offset(0, -1, 0),
                                Blocks.AIR.defaultBlockState());
                    }
                    if (at[0] == 0) {
                        return;
                    }
                    // Held half a row down, where the brick is still beside the hull and over the key's reach.
                    BlockPos feet = bore.brick().west().below();
                    bore.pod().setPos(Vec3.atLowerCornerOf(feet).subtract(0, 0.5, 0));
                    bore.pod().setDeltaMovement(Vec3.ZERO);
                    if (tick > at[0] + 2) {
                        boolean laid = PodLining.plan(bore.pod(), false).stream()
                                .anyMatch(cell -> cell.pos().equals(bore.brick().above()));
                        expect(helper, phase.isEmpty() || laid, "the key would not lay the brick that is %s", phase);
                    }
                    if (tick == at[0] + 40) {
                        finish(helper, bore);
                    }
                });
    }

    private static void ended(GameTestHelper helper, int room, int crack, Consumer<Bore> how) {
        int[] at = {0};
        stage(helper, room, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            if (at[0] == 0 && bore.phase().equals(Optional.of(LiningStrain.Phase.WARNING))) {
                how.accept(bore);
                at[0] = tick;
            }
            if (at[0] > 0 && tick == at[0] + 5) {
                expect(helper, LiningStrain.sign(bore.pod()).isEmpty(), "the crack is still at work");
                expect(helper, bore.crack() == crack, "the brick shows crack %s", bore.crack());
                expect(helper, bore.gathered() == 0, "the strain is %s", bore.state());
                finish(helper, bore);
            }
        });
    }

    /** Covering takes a cracked brick that holds lava back, and leaves one with no lava behind it to the ring. */
    @GameTest(maxTicks = MAX_TICKS)
    public void onlyACrackThatHoldsLavaIsUrgent(GameTestHelper helper) {
        stage(helper, 20, LAYER, brick(SlagBrickBlock.OPEN, false), bore -> {}, (bore, tick) -> {
            BlockPos dry = bore.brick().west(3);
            if (tick == 1) {
                bore.level().setBlock(dry, brick(SlagBrickBlock.OPEN, false), Block.UPDATE_CLIENTS);
                return;
            }
            List<BlockPos> covering = PodLining.plan(bore.pod(), false).stream()
                    .map(PodLining.Cell::pos)
                    .toList();
            List<BlockPos> whole = PodLining.plan(bore.pod(), true).stream()
                    .map(PodLining.Cell::pos)
                    .toList();
            expect(helper, covering.equals(List.of(bore.brick())), "covering takes %s", covering);
            expect(helper, whole.equals(List.of(bore.brick(), dry)), "the ring takes %s", whole);
            finish(helper, bore);
        });
    }
}
