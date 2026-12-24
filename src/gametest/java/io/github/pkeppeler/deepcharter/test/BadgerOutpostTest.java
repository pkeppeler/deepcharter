package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.TestOutposts;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes.Hall;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2355: a Badger that comes down its own shaft through an outpost's hatch drills on through the
 * floor with sprint alone, in a hall the kit builds and in one that stood before the change, and leaves a hole with the
 * hazard band all round it. A Mole and a Prospector get no more of the floor than its 3 x 3 pit, and every refusal that
 * stays says why.
 */
public class BadgerOutpostTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int DRIVE_TICKS = 3000;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + DRIVE_TICKS;
    private static final Input SPRINT = new Input(false, false, false, false, false, false, true);
    private static final Input FORWARD = new Input(true, false, false, false, false, false, false);
    private static final float WEST = 90f;
    /** Ticks of a held sprint on the ground, the drill still, that count as a refusal: more than two tellings. */
    private static final int REFUSED_TICKS = 90;
    /** Blocks over the floor block at which a pod starts: in the shaft, over the hatch. */
    private static final int DROP = 8;

    private static final String FLOOR_LINE = "message.deepcharter.outpost.drill_floor";
    private static final String PLATING_LINE = "message.deepcharter.outpost.drill_plating";
    private static final String PLATE_LINE = "message.deepcharter.pad.plate.under_drill";
    private static final String WAY_LINE = "message.deepcharter.pad.plate.in_drill_way";
    private static final String CRUST_LINE = "deepcharter.pod.drill.last_crust";

    /**
     * A hall at a layer's floor under a shaft as wide as a Badger, and the pod that drops down it with sprint held from
     * the moment it lands. Nobody steers.
     */
    private static final class Drop {
        private final GameTestHelper helper;
        private final Hall hall;
        private final EntityType<PodEntity> type;
        private @Nullable PodEntity pod;
        private int still;
        private Input held = SPRINT;
        private double from = DROP;

        /** Carves the stage, its floor {@code raised} blocks above the crust's top. Call from the test method. */
        Drop(GameTestHelper helper, int layer, int x, int raised, EntityType<PodEntity> type) {
            this.helper = helper;
            this.type = type;
            Hall crust = SuitScenes.stageHall(helper, layer, x, "badger-hall-" + layer + "-" + x);
            BlockPos floor = crust.floor().above(raised);
            hall = new Hall(crust.level(), layer, floor, crust.mock(), crust.charter());
            BlockPos under = crust.floor().below(LayerTuning.DEFAULT.crustThickness());
            fill(under.offset(-8, -8, -8), under.offset(8, 0, 8), Blocks.STONE);
            if (raised > 0) {
                fill(crust.floor().offset(-8, 1, -8), floor.offset(8, 0, 8), Blocks.STONE);
            }
            fill(floor.offset(-1, 1, -1), floor.offset(2, 12, 2), Blocks.AIR);
        }

        private void fill(BlockPos a, BlockPos b, Block block) {
            RoomCarver.carve(hall.level(), a, b, block.defaultBlockState());
        }

        /** Builds the hall and drops the pod, its middle {@code dx}, {@code dz} from the floor block's corner. */
        void whenReady(Runnable build, double dx, double dz) {
            FarChunks.awaitEntityTicking(helper, hall.level(), hall.floor(), () -> {
                build.run();
                PodEntity made = TestEntities.create(type, hall.level());
                Vec3 at = Vec3.atLowerCornerOf(hall.floor()).add(dx, from, dz);
                hall.mock().teleportTo(hall.level(), at, 0f, 0f);
                made.setPos(at);
                made.setYRot(WEST);
                hall.level().addFreshEntity(made);
                expect(helper, hall.player().startRiding(made), "the pilot could not board");
                pod = made;
            });
        }

        /** Starts the pod {@code height} over the floor block, inside the hall, to drive west and not to dig down. */
        Drop west(double height) {
            from = height;
            held = FORWARD;
            return this;
        }

        /** One tick of the drive: the tank is kept full, and its input is held on the ground. */
        void drive() {
            if (pod != null) {
                pod.setFuel(100f);
                if (pod.onGround()) {
                    hall.mock().setInput(held);
                    still = pod.drilling() ? 0 : still + 1;
                }
            }
        }

        boolean refused() {
            return still >= REFUSED_TICKS;
        }

        /** The pod's feet over the floor block, or its start before it is there. */
        double height() {
            return pod == null ? from : pod.getY() - hall.floor().getY();
        }

        String where() {
            return "the pod is at "
                    + (pod == null ? "no place yet" : pod.position())
                    + ", over the floor block "
                    + hall.floor()
                    + ", the bar said "
                    + hall.mock().actionBarMessages();
        }

        boolean said(String key) {
            return hall.mock().actionBarMessages().stream()
                    .anyMatch(line -> line.getContents() instanceof TranslatableContents translatable
                            && translatable.getKey().equals(key));
        }

        BlockState at(int dx, int dy, int dz) {
            return hall.level().getBlockState(hall.floor().offset(dx, dy, dz));
        }

        void done() {
            if (pod != null) {
                pod.discard();
            }
            helper.succeed();
        }
    }

    /** Drops a Badger into {@code drop}'s hall and expects it to get more than {@code depth} below the floor block. */
    private static void throughTheFloor(GameTestHelper helper, Drop drop, Runnable build, int depth) {
        // On the middle of the hatch, half a block off the middle of any slab 4 wide: the drill slides it over.
        drop.whenReady(build, 0.5, 0.5);
        TestTicks.each(helper, () -> {
            drop.drive();
            expect(helper, !drop.refused(), "the drill refuses: %s", drop.where());
            if (drop.height() < -depth) {
                expectSafeHole(helper, drop);
                drop.done();
            }
        });
    }

    /** The hole is the Badger's 4 x 4 and no more, with the band on every side, and the hall stands. */
    private static void expectSafeHole(GameTestHelper helper, Drop drop) {
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                boolean hole = dx >= -1 && dx <= 2 && dz >= -1 && dz <= 2;
                boolean edge = !hole && dx >= -2 && dx <= 3 && dz >= -2 && dz <= 3;
                BlockState state = drop.at(dx, 0, dz);
                boolean right = hole
                        ? state.isAir()
                        : state.is(ColonyKit.HAZARD_BAND) || (!edge && state.is(ColonyKit.CONCRETE_FOOTING));
                expect(helper, right, "the floor at %s, %s is %s: hole %s, edge %s", dx, dz, state, hole, edge);
            }
        }
        expect(
                helper,
                drop.at(-2, 1, -4).is(TerminalTypes.FUEL_PUMP.block())
                        && drop.at(2, 1, -4).is(TerminalTypes.ORE_PROCESSOR.block())
                        && drop.at(5, 1, 0).is(ColonyKit.RIVETED_PLATE)
                        && drop.at(3, 6, 0).is(ColonyKit.RIVETED_PLATE),
                "the pump, the processor, the walls and the roof stand");
    }

    /** Below the crust, in the next layer. */
    private static int throughCrust(int raised) {
        return raised + LayerTuning.DEFAULT.crustThickness() + 1;
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBadgerGoesThroughTheLayerOneOutpost(GameTestHelper helper) {
        Drop drop = new Drop(helper, 1, 7600, 0, PodRegistry.BADGER);
        throughTheFloor(helper, drop, drop.hall::build, throughCrust(0));
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBadgerGoesThroughTheLayerThreeOutpost(GameTestHelper helper) {
        Drop drop = new Drop(helper, 3, 7600, 0, PodRegistry.BADGER);
        throughTheFloor(helper, drop, drop.hall::build, throughCrust(0));
    }

    /**
     * The last layer's hall stands on rock over the last crust: the Badger goes through its floor and the rock, and the
     * crust that no pod may open stops it and says so.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBadgerGoesThroughTheLastLayersOutpostToTheLastCrust(GameTestHelper helper) {
        int raised = 3;
        Drop drop = new Drop(helper, CampaignBands.lastLayer(), 7600, raised, PodRegistry.BADGER);
        drop.whenReady(drop.hall::build, 0.5, 0.5);
        TestTicks.each(helper, () -> {
            drop.drive();
            if (drop.refused()) {
                expect(
                        helper,
                        Math.abs(drop.height() + raised - 1) < 0.01 && drop.said(CRUST_LINE),
                        "only the last crust stops it, and the pilot is told: %s",
                        drop.where());
                expectSafeHole(helper, drop);
                drop.done();
            }
        });
    }

    /**
     * A hall from before #2355: its record read from its saved form, and its floor laid here block by block as the kit
     * laid it then, whatever {@code OutpostBuilder} lays now.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBadgerGoesThroughAnOutpostBuiltBeforeTheChange(GameTestHelper helper) {
        Drop drop = new Drop(helper, 1, 7660, 0, PodRegistry.BADGER);
        throughTheFloor(helper, drop, () -> standSince(drop.hall), throughCrust(0));
    }

    private static void standSince(Hall hall) {
        BlockPos floor = hall.floor();
        SuitScenes.unbuiltHall(hall.level(), floor);
        String[] rows = {
            "PPPPPPPPPPP",
            "PCCCCCCCCCP",
            "PCCCCCCCCCP",
            "PCCHHHHHCCP",
            "PCCHBBBHCCP",
            "PCCHBBBHCCP",
            "PCCHBBBHCCP",
            "PCCHHHHHCCP",
            "PCCCCCCCCCP",
            "PCCCCCCCCCP",
            "PPPPPPPPPPP"
        };
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < rows[row].length(); column++) {
                Block block = switch (rows[row].charAt(column)) {
                    case 'B' -> LayerBlocks.BREACH_CRUST;
                    case 'H' -> ColonyKit.HAZARD_BAND;
                    default -> ColonyKit.CONCRETE_FOOTING;
                };
                hall.level().setBlock(floor.offset(column - 5, 0, row - 5), block.defaultBlockState(), 2);
            }
        }
        RoomCarver.carve(hall.level(), floor.offset(-1, 6, -1), floor.offset(2, 12, 2), Blocks.AIR.defaultBlockState());
        Outpost outpost = new Outpost(hall.charter(), 1, hall.level().dimension(), floor);
        TestOutposts.record(
                hall.level().getServer(), SuitScenes.dataWith(outpost).all().getFirst());
    }

    /** Expects the drill to refuse {@code height} over the floor block, and to say {@code key}. */
    private static void refusesAt(
            GameTestHelper helper, Drop drop, Runnable build, double dx, double dz, double height, String key) {
        drop.whenReady(build, dx, dz);
        TestTicks.each(helper, () -> {
            drop.drive();
            expect(helper, drop.height() > height - 0.01, "it went on: %s", drop.where());
            if (drop.refused()) {
                expect(
                        helper,
                        Math.abs(drop.height() - height) < 0.01 && drop.said(key),
                        "it stops at %s and the bar says %s: %s",
                        height,
                        key,
                        drop.where());
                boolean plate = key.equals(WAY_LINE);
                expect(
                        helper,
                        !plate
                                || (drop.at(-4, 1, 0).is(PadRegistry.PLATE)
                                        && drop.at(-4, 1, -1).is(Blocks.STONE)),
                        "the plate and the rock beside it stay");
                drop.done();
            }
        });
    }

    /** A pod no wider than the pit goes through it and leaves the band and the footing as the kit laid them. */
    private static void throughThePitAlone(GameTestHelper helper, Drop drop, double middle) {
        drop.whenReady(drop.hall::build, middle, middle);
        TestTicks.each(helper, () -> {
            drop.drive();
            expect(helper, !drop.refused(), "the drill refuses: %s", drop.where());
            if (drop.height() >= -1) {
                return;
            }
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    int out = Math.max(Math.abs(dx), Math.abs(dz));
                    BlockState state = drop.at(dx, 0, dz);
                    boolean right = out <= 1 || state.is(out == 2 ? ColonyKit.HAZARD_BAND : ColonyKit.CONCRETE_FOOTING);
                    expect(helper, right, "the floor at %s, %s is %s", dx, dz, state);
                }
            }
            drop.done();
        });
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aProspectorGoesThroughThePitAsBefore(GameTestHelper helper) {
        throughThePitAlone(helper, new Drop(helper, 1, 7960, 0, PodRegistry.PROSPECTOR), 0.5);
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aMoleGoesThroughThePitAsBefore(GameTestHelper helper) {
        throughThePitAlone(helper, new Drop(helper, 1, 8020, 0, PodRegistry.POD), 1);
    }

    /** One block off the pit, a Prospector's slab takes in the band, which only a wider pod gets. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aProspectorOffThePitIsRefusedAsBeforeAndToldWhy(GameTestHelper helper) {
        Drop drop = new Drop(helper, 1, 7720, 0, PodRegistry.PROSPECTOR);
        refusesAt(helper, drop, drop.hall::build, 1.5, 0.5, 1, FLOOR_LINE);
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aMoleOnTheBandIsRefusedAsBeforeAndToldWhy(GameTestHelper helper) {
        Drop drop = new Drop(helper, 1, 7780, 0, PodRegistry.POD);
        refusesAt(helper, drop, drop.hall::build, 2, 1, 1, FLOOR_LINE);
    }

    /** A shaft that misses the hatch ends on the roof's plates. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBadgerOnTheRoofIsToldTheWayIsThroughItsMiddle(GameTestHelper helper) {
        Drop drop = new Drop(helper, 1, 7840, 0, PodRegistry.BADGER);
        refusesAt(
                helper,
                drop,
                () -> {
                    drop.hall.build();
                    RoomCarver.carve(
                            drop.hall.level(),
                            drop.hall.floor().offset(1, 7, -1),
                            drop.hall.floor().offset(6, 12, 2),
                            Blocks.AIR.defaultBlockState());
                },
                4,
                1,
                7,
                PLATING_LINE);
    }

    /** A pad plate laid on the band before a Badger came: the drill leaves it and the floor under it, and says so. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPadPlateOnTheBandStopsABadgerAndStays(GameTestHelper helper) {
        Drop drop = new Drop(helper, 1, 7900, 0, PodRegistry.BADGER);
        refusesAt(
                helper,
                drop,
                () -> {
                    drop.hall.build();
                    drop.hall
                            .level()
                            .setBlock(drop.hall.floor().offset(2, 1, -1), PadRegistry.PLATE.defaultBlockState(), 3);
                },
                0.5,
                0.5,
                1,
                PLATE_LINE);
    }

    /** A plate beside rock across a sideways bore: the drill takes neither, and says that the plate is in its way. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPadPlateAcrossASidewaysBoreStopsAMoleAndStays(GameTestHelper helper) {
        // The Mole stands 2 blocks west of the floor block, in the same chunk, the one that is waited for.
        Drop drop = new Drop(helper, 1, 8088, 0, PodRegistry.POD).west(1);
        refusesAt(
                helper,
                drop,
                () -> {
                    drop.hall.build();
                    BlockPos rock = drop.hall.floor().offset(-4, 1, -1);
                    drop.hall.level().setBlock(rock, Blocks.STONE.defaultBlockState(), 3);
                    drop.hall.level().setBlock(rock.south(), PadRegistry.PLATE.defaultBlockState(), 3);
                },
                -2,
                0,
                1,
                WAY_LINE);
    }

    /** Down in the dug pit, a Mole that pushes sideways meets the floor's edge: the line is the floor's. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aMoleInThePitThatPushesIntoTheFloorsEdgeIsToldOfTheFloor(GameTestHelper helper) {
        Drop drop = new Drop(helper, 1, 8152, 0, PodRegistry.POD).west(0);
        refusesAt(
                helper,
                drop,
                () -> {
                    drop.hall.build();
                    BlockPos.betweenClosed(
                                    drop.hall.floor().offset(-1, 0, -1),
                                    drop.hall.floor().offset(1, 0, 1))
                            .forEach(pos -> drop.hall.level().setBlock(pos, Blocks.AIR.defaultBlockState(), 3));
                },
                0,
                0,
                0,
                FLOOR_LINE);
    }
}
