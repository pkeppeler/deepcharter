package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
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
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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
    private static final int WORK = 900;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + WORK;

    /** A staged bore: the brick is east of the pod's lower east cell, and the lava behind it. */
    private record Bore(ServerLevel level, PodEntity pod, MockPlayer pilot, BlockPos brick) {
        int crack() {
            return level.getBlockState(brick).getValue(SlagBrickBlock.CRACK);
        }

        LiningStrain.State state() {
            return Versioned.readable(pod, LiningStrain.STATE).orElseThrow();
        }

        void strain(int ticks) {
            pod.setAttached(LiningStrain.STATE, Versioned.of(new LiningStrain.State(ticks, Optional.empty())));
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
                        LiningStrain.phase(bore[0].pod()),
                        bore[0].crack(),
                        bore[0].state(),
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
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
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

    /** The limits, and what re-lining does to them: five minutes parked by one wall of layer 6 ask for three bricks. */
    @GameTest
    public void aPlaceThatWasRelinedHoldsLonger(GameTestHelper helper) {
        for (int layer = 0; layer <= 4; layer++) {
            expect(helper, TUNING.limitTicks(layer, 0) == 0, "layer %s has a limit", layer);
        }
        expect(helper, LIMIT == 1200, "layer 5's limit is %s ticks", LIMIT);
        int cracks = 0;
        // A pilot who re-lines as the warning comes.
        for (int time = TUNING.limitTicks(6, 0);
                time <= 5 * 60 * 20;
                time += TUNING.warnTicks() + TUNING.limitTicks(6, cracks)) {
            cracks++;
        }
        expect(helper, cracks == 3, "five minutes ask for %s bricks", cracks);
        helper.succeed();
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
                    Optional<LiningStrain.Phase> phase = LiningStrain.phase(bore.pod());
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
            if (pressedAt[0] == 0 && LiningStrain.phase(bore.pod()).equals(Optional.of(LiningStrain.Phase.WARNING))) {
                PodLining.toggle(bore.pilot().player());
                pressedAt[0] = tick;
            }
            if (pressedAt[0] > 0 && tick == pressedAt[0] + TUNING.weepTicks()) {
                expect(helper, bore.crack() == 0, "the brick shows crack %s", bore.crack());
                expect(helper, LiningStrain.phase(bore.pod()).isEmpty(), "a crack is still at work");
                PodLining.State lining = PodLining.of(bore.pod());
                expect(helper, lining.bricks() == 7 && !lining.working(), "the lining is %s", lining);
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
                bore -> bore.level()
                        .setBlock(bore.brick().east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void anEmptyPodStrainsNothing(GameTestHelper helper) {
        quiet(helper, 5, LAYER, bore -> bore.pilot().player().stopRiding());
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void nothingStrainsInLayerFour(GameTestHelper helper) {
        quiet(helper, 6, 4, bore -> {});
    }

    private static void quiet(GameTestHelper helper, int room, int layer, Consumer<Bore> ready) {
        int start = LIMIT - TUNING.lookTicks();
        stage(
                helper,
                room,
                layer,
                brick(0, false),
                bore -> {
                    bore.strain(start);
                    ready.accept(bore);
                },
                (bore, tick) -> {
                    if (tick == 5 * TUNING.lookTicks()) {
                        expect(helper, bore.state().strain() == start, "the strain is %s", bore.state());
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
                strain[0] = bore.state().strain();
            }
            if (tick == from + span) {
                strain[1] = bore.state().strain();
                expect(helper, strain[1] - strain[0] == span / 2, "%s, then %s", strain[0], strain[1]);
                BlockPos upper = bore.brick().above();
                bore.level().setBlock(upper, brick(0, false), Block.UPDATE_CLIENTS);
                bore.level().setBlock(upper.east(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            if (tick == from + 2 * span) {
                int more = bore.state().strain() - strain[1];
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

    /** A pod that has left the brick behind is let go, and the crack stays as it was. */
    @GameTest(maxTicks = MAX_TICKS)
    public void leavingTheBrickEndsIt(GameTestHelper helper) {
        int[] leftAt = {0};
        stage(helper, 9, LAYER, brick(0, false), bore -> bore.strain(LIMIT - TUNING.lookTicks()), (bore, tick) -> {
            if (leftAt[0] == 0 && LiningStrain.phase(bore.pod()).equals(Optional.of(LiningStrain.Phase.WEEPING))) {
                bore.pilot().player().stopRiding();
                leftAt[0] = tick;
            }
            if (leftAt[0] > 0 && tick == leftAt[0] + 2 * TUNING.spitEvery()) {
                expect(helper, LiningStrain.phase(bore.pod()).isEmpty(), "the crack is still at work");
                expect(helper, bore.crack() == SlagBrickBlock.OPEN, "the brick shows crack %s", bore.crack());
                expect(helper, !bore.pod().hullBurning(), "the hull still burns");
                finish(helper, bore);
            }
        });
    }

    /** One quench of coolant puts a spit out. */
    @GameTest(maxTicks = MAX_TICKS)
    public void coolantPutsOutASpit(GameTestHelper helper) {
        int[] burning = {0};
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
                    if (bore.pod().hullBurning()) {
                        burning[0]++;
                    } else if (burning[0] > 0) {
                        expect(helper, burning[0] < TUNING.spitTicks() / 2, "it burned %s ticks", burning[0]);
                        int spent = full - PodCoolant.quenches(bore.pod());
                        expect(helper, spent == 1, "a spit took %s quenches", spent);
                        finish(helper, bore);
                    }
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

    /** The strain is saved with the pod, and the crack at work is not. */
    @GameTest
    public void aStateReadsBackAsItWasSaved(GameTestHelper helper) {
        LiningStrain.State state =
                new LiningStrain.State(340, Optional.of(new LiningStrain.Place(new BlockPos(1, -1100, 3), 2)));
        var ops = NbtOps.INSTANCE;
        var codec = LiningStrain.State.BODY.codec();
        LiningStrain.State back =
                codec.parse(ops, codec.encodeStart(ops, state).getOrThrow()).getOrThrow();
        expect(helper, back.equals(state), "%s came back as %s", state, back);
        expect(helper, List.of(0, 1, 2).equals(SlagBrickBlock.CRACK.getPossibleValues()), "the crack's stages moved");
        helper.succeed();
    }
}
