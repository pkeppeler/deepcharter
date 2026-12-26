package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import io.github.pkeppeler.deepcharter.creature.Drifters;
import io.github.pkeppeler.deepcharter.creature.SporeClouds;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.BurstBreaks;
import io.github.pkeppeler.deepcharter.outpost.OutpostNoise;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell;
import io.github.pkeppeler.deepcharter.outpost.ShellTuning;
import io.github.pkeppeler.deepcharter.outpost.VisitBreaks;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms.Room;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for live breaking (#926, ADR 0179): an outpost's machine heard through its shell draws a Drifter
 * while a player is near, and the drifter bursts beside it; a burst breaks at most {@link ShellTuning#burstBreaks} of
 * the blocks its gas reaches that the depth does not hold, nearest first, never a rated block, the world's rock or a
 * terminal, and a storage block spills into a heap. The halls are rooms of {@link SettlingRooms} in layer 3, in the
 * hollows. The outpost is never in the world's data, so no sweep settles it: each test refreshes its live noise
 * itself, every tick, as the sweep refreshes a recorded outpost's.
 */
public class DrifterOutpostTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    /**
     * Ticks a heard machine has to draw the drifter: a sweep's refresh, then a look ({@link
     * DrifterTuning.Noise#lookTicks}), with margin.
     */
    private static final int DRAW_TICKS = 60;
    /** Ticks after a drifter is drawn that it has to arm and reach the furnace 3 blocks away, and burst. */
    private static final int BURST_TICKS = 300;
    /** Ticks a case that must see nothing happen is watched. */
    private static final int QUIET_TICKS = 120;

    /** Sets a block as it is, with no update to it or its neighbours: a piece stands with nothing to hold it. */
    private static final int UNSHAPED = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Ticks a redstone lamp takes to go out once its power is gone (4), with margin. */
    private static final int LAMP_OFF_TICKS = 8;

    private static final double RADIUS =
            DrifterTuning.DEFAULT.body(DrifterVariant.JELLYFISH).gasRadius();

    private static Block planks() {
        return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "stalk_planks"));
    }

    private enum Near {
        PLAYER,
        NOBODY
    }

    private enum Damped {
        OPEN,
        FELT_BOOTH
    }

    /**
     * A furnace in an open hall, heard outside, draws a drifter in the hall while a player stands near: the drifter is
     * drawn, hears a machine, and bursts beside it.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS + BURST_TICKS)
    public void aHeardMachineDrawsADrifterThatBurstsBesideIt(GameTestHelper helper) {
        drawCase(helper, 50, Near.PLAYER, Damped.OPEN);
    }

    /** The same furnace in a felt booth draws nothing: the drifter stays undrawn. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aDampedMachineDrawsNothing(GameTestHelper helper) {
        drawCase(helper, 51, Near.PLAYER, Damped.FELT_BOOTH);
    }

    /** The open furnace with nobody near draws nothing: an empty outpost is settled while away, not hunted live. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aMachineWithNobodyNearDrawsNothing(GameTestHelper helper) {
        drawCase(helper, 52, Near.NOBODY, Damped.OPEN);
    }

    private static void drawCase(GameTestHelper helper, int slot, Near near, Damped damped) {
        Room room = SettlingRooms.stage(helper, slot, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos furnace = room.floor().offset(-3, 1, 0);
        // The player stands still in the hall's corner, so their steps make no noise of their own.
        Optional<MockPlayer> person = Optional.empty();
        if (near == Near.PLAYER) {
            MockPlayer joined = MockPlayers.join(helper, "outpost-listener-" + slot);
            joined.teleportTo(level, Vec3.atBottomCenterOf(room.floor().offset(3, 1, 3)), 0f, 0f);
            person = Optional.of(joined);
        }
        Optional<MockPlayer> listener = person;
        Drifter[] drifter = {null};
        long[] startAt = {-1};
        long[] drawnAt = {-1};
        boolean[] heardMachine = {false};
        TestTicks.each(helper, () -> {
            if (drifter[0] == null) {
                return;
            }
            OutpostNoise.refresh(level, room.outpost());
            long since = helper.getTick() - startAt[0];
            if (near == Near.NOBODY || damped == Damped.FELT_BOOTH) {
                if (drifter[0].isDrawn()) {
                    throw failure(helper, "the drifter was drawn (%s, %s)", near, damped);
                }
                if (since >= QUIET_TICKS) {
                    end(helper, room, listener, drifter[0]);
                }
                return;
            }
            heardMachine[0] |= Drifters.heardBy(level, drifter[0].position(), 1.0)
                    .filter(noise -> noise.kind() == Drifters.Kind.MACHINE)
                    .isPresent();
            if (drawnAt[0] < 0) {
                if (drifter[0].isDrawn()) {
                    drawnAt[0] = helper.getTick();
                } else if (since > DRAW_TICKS) {
                    throw failure(
                            helper,
                            "the drifter was not drawn by a furnace heard outside: heard %s, the level's noise %s,"
                                    + " removed %s",
                            OutpostNoise.heard(
                                    level,
                                    room.outpost(),
                                    OutpostSettling.shell(level, room.outpost(), room.zone()),
                                    ShellTuning.DEFAULT),
                            Drifters.heardBy(level, drifter[0].position(), 1.0),
                            drifter[0].isRemoved());
                }
                return;
            }
            if (drifter[0].hasBurst()) {
                expect(helper, heardMachine[0], "the drifter that burst heard the machine, not something else");
                expect(
                        helper,
                        // The tell counts from the first tick it hears the machine, the tick it is drawn.
                        helper.getTick() - drawnAt[0] >= DrifterTuning.DEFAULT.armTicks() - 1,
                        "the drifter burst %s ticks after it was drawn, before its tell",
                        helper.getTick() - drawnAt[0]);
                end(helper, room, listener, drifter[0]);
            } else if (helper.getTick() - drawnAt[0] > BURST_TICKS) {
                throw failure(
                        helper,
                        "the drawn drifter never burst beside the furnace: at %s, hearing %s, the furnace %s",
                        drifter[0].position(),
                        Drifters.heardBy(level, drifter[0].position(), 1.0),
                        level.getBlockState(furnace));
            }
        });
        whenLoaded(helper, room, () -> {
            // The machine goes in once the room is loaded, so its block entity is there for a burst to spill.
            level.setBlock(furnace, Blocks.FURNACE.defaultBlockState(), 3);
            if (damped == Damped.FELT_BOOTH) {
                for (Direction face : Direction.values()) {
                    if (face != Direction.DOWN) {
                        level.setBlock(furnace.relative(face), OutpostRegistry.FUNGAL_FELT.defaultBlockState(), 3);
                    }
                }
            }
            Drifter made = TestEntities.create(CreatureRegistry.DRIFTER, level);
            // In the hall's air, 5 blocks east of the furnace, clear of the floor.
            made.setPos(Vec3.atBottomCenterOf(room.floor().offset(2, 2, 0)));
            level.addFreshEntity(made);
            drifter[0] = made;
            startAt[0] = helper.getTick();
        });
    }

    /** Ends a draw case: with its player gone, a last refresh forgets the outpost's noise. */
    private static void end(GameTestHelper helper, Room room, Optional<MockPlayer> person, Drifter drifter) {
        drifter.discard();
        person.ifPresent(MockPlayer::leave);
        OutpostNoise.refresh(room.level(), room.outpost());
        helper.succeed();
    }

    /**
     * A burst in a hall of rock: of three stalk planks it reaches, it breaks the two nearest; a slag brick (rated for
     * layer 3) nearer still stays, as do a fuel pump, the rock, a plank behind the slag and one past the gas's reach.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBurstBreaksTheTwoNearestUnratedBlocksItReaches(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 53, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos floor = room.floor();
        Vec3 centre = Vec3.atCenterOf(floor.offset(0, 2, 0));
        BlockPos slag = floor.offset(1, 1, 0);
        BlockPos near = floor.offset(-1, 1, 0);
        BlockPos middle = floor.offset(0, 1, 2);
        BlockPos far = floor.offset(0, 1, -3);
        BlockPos behindSlag = floor.offset(2, 1, 0);
        BlockPos outOfReach = floor.offset(4, 1, 4);
        BlockPos pump = floor.offset(0, 1, 1);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (BlockPos pos : List.of(near, middle, far, behindSlag, outOfReach)) {
                level.setBlock(pos, planks().defaultBlockState(), 3);
            }
            level.setBlock(slag, SlagBrick.BLOCK.defaultBlockState(), 3);
            // The plank east of the slag is walled in on its other faces, so the gas cannot reach it round the slag.
            for (BlockPos wall :
                    List.of(behindSlag.above(), behindSlag.north(), behindSlag.south(), behindSlag.east())) {
                level.setBlock(wall, Blocks.STONE.defaultBlockState(), 3);
            }
            BlockState lower = TerminalTypes.FUEL_PUMP.block().defaultBlockState();
            level.setBlock(pump, lower, 3);
            level.setBlock(pump.above(), lower.setValue(TerminalBlock.HALF, DoubleBlockHalf.UPPER), 3);
            List<BlockPos> broken = BurstBreaks.apply(level, centre, RADIUS, ShellTuning.DEFAULT.burstBreaks());
            expect(
                    helper,
                    broken.equals(List.of(near, middle)),
                    "the burst broke the two nearest planks %s and %s, not %s",
                    near,
                    middle,
                    broken);
            expect(
                    helper,
                    level.getBlockState(near).isAir()
                            && level.getBlockState(middle).isAir(),
                    "both are air");
            expect(helper, level.getBlockState(far).is(planks()), "a third plank in reach waits for the next burst");
            expect(helper, level.getBlockState(slag).is(SlagBrick.BLOCK), "the rated slag brick holds");
            expect(helper, level.getBlockState(behindSlag).is(planks()), "the plank behind the slag is not reached");
            expect(helper, level.getBlockState(outOfReach).is(planks()), "the plank past the gas's reach stands");
            expect(helper, level.getBlockState(pump).is(TerminalTypes.FUEL_PUMP.block()), "the pump never breaks");
            expect(helper, !level.getBlockState(floor).isAir(), "the floor's rock is wild and never breaks");
            helper.succeed();
        });
    }

    /**
     * What a burst breaks follows the gas of its form: a sac's reaches a plank that a chain's, let out there, does not.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBurstBreaksAsFarAsTheGasOfItsForm(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 76, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        Vec3 centre = Vec3.atCenterOf(room.floor().offset(-2, 2, 0));
        BlockPos plank = room.floor().offset(3, 1, 0);
        double away = centre.distanceTo(Vec3.atCenterOf(plank));
        double chain = DrifterTuning.DEFAULT.body(DrifterVariant.CHAIN).gasRadius();
        double sac = DrifterTuning.DEFAULT.body(DrifterVariant.SAC).gasRadius();
        whenLoaded(helper, room, () -> {
            expect(helper, away > RADIUS && away < sac, "the plank is %s blocks off: only a sac reaches it", away);
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(plank, planks().defaultBlockState(), 3);
            SporeClouds.release(level, centre, chain);
            expect(helper, level.getBlockState(plank).is(planks()), "a chain's gas ate a plank %s blocks off", away);
            SporeClouds.release(level, centre, sac);
            expect(helper, level.getBlockState(plank).isAir(), "a sac's gas did not eat a plank %s blocks off", away);
            helper.succeed();
        });
    }

    /**
     * A burst reaching a chest spills it into a heap that keeps what it held; the release of a cloud alone does it,
     * as a drifter's burst beside a lined bore does: the stalk-plank lining it reaches goes too.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBurstSpillsStorageIntoAHeapAndEatsUnratedLining(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 54, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos floor = room.floor();
        BlockPos barrel = floor.offset(0, 1, 1);
        BlockPos lining = floor.offset(0, 4, -1);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(barrel, Blocks.CHEST.defaultBlockState(), 3);
            SettlingRooms.containerAt(level, barrel)
                    .setItem(0, Items.COAL.getDefaultInstance().copyWithCount(12));
            level.setBlock(lining, planks().defaultBlockState(), 3);
            SporeClouds.release(level, Vec3.atCenterOf(floor.offset(0, 2, 0)), RADIUS);
            expect(
                    helper,
                    level.getBlockState(barrel).is(WreckRegistry.HEAP),
                    "the chest became a heap: %s",
                    level.getBlockState(barrel));
            Container heap = SettlingRooms.containerAt(level, barrel);
            int coal = 0;
            boolean barrelKept = false;
            for (int i = 0; i < heap.getContainerSize(); i++) {
                coal += heap.getItem(i).is(Items.COAL) ? heap.getItem(i).getCount() : 0;
                barrelKept |= heap.getItem(i).is(Items.CHEST);
            }
            expect(helper, coal == 12 && barrelKept, "the heap keeps 12 coal and the chest: %s coal", coal);
            expect(helper, level.getBlockState(lining).isAir(), "the unrated lining the gas reaches is eaten");
            helper.succeed();
        });
    }

    /**
     * A burst eats only what players build with ({@code deepcharter:burst_breaks}): beside a plinth, a vault, a
     * spire, regolith, a wreck plate, a cave crate, the barrel of the layers' structures and the oak of an older
     * world, it breaks none of them.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBurstNeverEatsTheWorldsOwnBlocks(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 55, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos floor = room.floor();
        List<BlockPos> spots = List.of(
                floor.offset(-1, 1, 0),
                floor.offset(1, 1, 0),
                floor.offset(0, 1, -1),
                floor.offset(0, 1, 1),
                floor.offset(-1, 1, -1),
                floor.offset(1, 1, 1),
                floor.offset(-1, 1, 1),
                floor.offset(1, 1, -1));
        List<String> blocks = List.of(
                "deepcharter:plinth",
                "deepcharter:first_colony_vault",
                "deepcharter:spire",
                "deepcharter:regolith",
                "deepcharter:wreck_plate",
                "deepcharter:cave_crate",
                "minecraft:oak_planks",
                "minecraft:barrel");
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (int i = 0; i < spots.size(); i++) {
                level.setBlock(spots.get(i), block(blocks.get(i)).defaultBlockState(), 3);
            }
            List<BlockPos> broken = BurstBreaks.apply(
                    level, Vec3.atCenterOf(floor.offset(0, 2, 0)), RADIUS, ShellTuning.DEFAULT.burstBreaks());
            expect(helper, broken.isEmpty(), "the burst broke the world's own blocks at %s", broken);
            for (int i = 0; i < spots.size(); i++) {
                expect(
                        helper,
                        level.getBlockState(spots.get(i)).is(block(blocks.get(i))),
                        "%s survives a burst beside it",
                        blocks.get(i));
            }
            helper.succeed();
        });
    }

    /**
     * #2270: a burst eats every stalk piece that stands in its way, as it eats the planks, and drops nothing, and so it
     * does the mine's wood (#2443). One with
     * no collision (a sign, a button, a pressure plate) is open air to the gas, which passes it by.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBurstEatsEveryStalkPieceButTheOnesGasPasses(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 57, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos at = room.floor().offset(-1, 1, 0);
        Vec3 centre = Vec3.atCenterOf(room.floor().offset(1, 1, 0));
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            Set<String> eaten = new TreeSet<>();
            Set<String> passed = new TreeSet<>();
            Set<String> pieces = new TreeSet<>(StalkPiecesTest.pieces());
            pieces.addAll(List.of("salvage_timber", "timber_beam", "timber_post"));
            for (String path : pieces) {
                Block piece = block("deepcharter:" + path);
                level.setBlock(at, piece.defaultBlockState(), UNSHAPED);
                boolean solid =
                        !level.getBlockState(at).getCollisionShape(level, at).isEmpty();
                List<BlockPos> broken = BurstBreaks.apply(level, centre, RADIUS, 1);
                expect(
                        helper,
                        broken.equals(solid ? List.of(at) : List.of())
                                && level.getBlockState(at).is(piece) != solid,
                        "%s, which %s the gas, after a burst: broke %s",
                        path,
                        solid ? "stops" : "does not stop",
                        broken);
                expect(
                        helper,
                        piece.defaultBlockState().is(BurstBreaks.EATS) == solid,
                        "deepcharter:burst_breaks names a piece only if a burst can reach it: %s",
                        path);
                (solid ? eaten : passed).add(path);
                level.setBlock(at, Blocks.AIR.defaultBlockState(), UNSHAPED);
            }
            expectNoItems(helper, room);
            expect(
                    helper,
                    eaten.contains("stalk_stairs") && passed.contains("stalk_sign"),
                    "some are eaten and some are not: %s, %s",
                    eaten,
                    passed);
            helper.succeed();
        });
    }

    /**
     * #2270: a door is one block to whatever breaks it. A burst or a visit that takes either half takes both, drops no
     * door and counts one, and the visit's shell knows both cells are open.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBrokenDoorGoesWholeFromEitherHalfAndDropsNothing(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 58, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos lower = room.floor().offset(-2, 1, 0);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (DoubleBlockHalf half : DoubleBlockHalf.values()) {
                BlockPos hit = half == DoubleBlockHalf.LOWER ? lower : lower.above();
                String from = "from its " + half.getSerializedName() + " half";

                hangDoor(level, lower, block("deepcharter:stalk_door"));
                List<BlockPos> burst = BurstBreaks.apply(level, Vec3.atCenterOf(hit.east()), RADIUS, 2);
                expect(helper, burst.equals(List.of(hit)), "a burst takes one door %s: %s", from, burst);
                expectDoorGone(helper, room, lower, "a burst " + from);

                for (String door : List.of("deepcharter:stalk_door", "minecraft:oak_door")) {
                    hangDoor(level, lower, block(door));
                    OutpostShell.Shell shell = OutpostSettling.shell(level, room.outpost(), room.zone());
                    int pick = shell.candidates().indexOf(hit);
                    expect(
                            helper,
                            pick >= 0 && shell.candidates().size() == 2,
                            "a visit may take either half of %s and nothing else: %s",
                            door,
                            shell.candidates());
                    VisitBreaks.Broken broken = VisitBreaks.apply(level, shell, 1, 3, picking(pick));
                    expect(
                            helper,
                            broken.lost().equals(Map.of(Identifier.parse(door), 1)),
                            "a visit loses one %s %s, lost %s",
                            door,
                            from,
                            broken.lost());
                    expect(
                            helper,
                            shell.isOutside(lower) && shell.isOutside(lower.above()),
                            "the shell knows both cells of %s are open",
                            door);
                    expectDoorGone(helper, room, lower, "a visit " + from);
                }
            }
            helper.succeed();
        });
    }

    /** #2305: a torch on the eaten block, on its top and on its side, goes with it and drops nothing. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aTorchOnAnEatenBlockGoesWithItAndDropsNothing(GameTestHelper helper) {
        eatenSupport(
                helper,
                60,
                List.of(
                        new Fixed(new BlockPos(0, 1, 0), Blocks.TORCH.defaultBlockState()),
                        new Fixed(
                                new BlockPos(1, 0, 0),
                                Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST))),
                Map.of("Torch", 2));
    }

    /** #2305: a wall sign on the eaten block goes with it and drops nothing. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aWallSignOnAnEatenBlockGoesWithItAndDropsNothing(GameTestHelper helper) {
        eatenSupport(
                helper,
                61,
                List.of(new Fixed(
                        new BlockPos(1, 0, 0),
                        Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.EAST))),
                Map.of("Oak Sign", 1));
    }

    /** #2305: a door standing on the eaten block goes whole with it and drops nothing. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aDoorOnAnEatenBlockGoesWholeWithItAndDropsNothing(GameTestHelper helper) {
        BlockState door = Blocks.OAK_DOOR.defaultBlockState();
        eatenSupport(
                helper,
                62,
                List.of(
                        new Fixed(new BlockPos(0, 1, 0), door),
                        new Fixed(
                                new BlockPos(0, 2, 0),
                                door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER))),
                Map.of("Oak Door", 1));
    }

    /** #2305: what stands on what was fixed goes too: a carpet on a torch on the eaten block. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aChainOnAnEatenBlockGoesWithItAndDropsNothing(GameTestHelper helper) {
        eatenSupport(
                helper,
                63,
                List.of(
                        new Fixed(new BlockPos(0, 1, 0), Blocks.TORCH.defaultBlockState()),
                        new Fixed(new BlockPos(0, 2, 0), Blocks.CARPET.white().defaultBlockState())),
                Map.of("Torch", 1, "White Carpet", 1));
    }

    /**
     * #2305: two blocks vanilla breaks some other way than in its shape update go too: a rail that climbs onto the
     * eaten block (it looks when its neighbour changes) and scaffolding on it (it breaks in a tick).
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aRailAndScaffoldingOnAnEatenBlockGoWithItAndDropNothing(GameTestHelper helper) {
        eatenSupport(
                helper,
                65,
                List.of(
                        new Fixed(
                                new BlockPos(-1, 0, 0),
                                Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, RailShape.ASCENDING_EAST)),
                        new Fixed(new BlockPos(0, 1, 0), Blocks.SCAFFOLDING.defaultBlockState())),
                Map.of("Rail", 1, "Scaffolding", 1));
    }

    /** #2305: what vanilla leaves standing stays: a pad plate over an eaten block, and a lichen's other face. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void whatStandsWithoutTheEatenBlockStays(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 66, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos plank = room.floor().offset(-2, 1, 0);
        BlockState plate = block("deepcharter:pad_plate").defaultBlockState();
        BlockState lichen = Blocks.GLOW_LICHEN
                .defaultBlockState()
                .setValue(MultifaceBlock.getFaceProperty(Direction.WEST), true)
                .setValue(MultifaceBlock.getFaceProperty(Direction.DOWN), true);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (boolean visit : List.of(false, true)) {
                level.setBlock(plank, planks().defaultBlockState(), UNSHAPED);
                level.setBlock(plank.above(), plate, UNSHAPED);
                level.setBlock(plank.east(), lichen, UNSHAPED);
                Eaten eaten = eat(helper, room, plank, visit);
                expect(helper, level.getBlockState(plank.above()) == plate, "the plate stays, visit %s", visit);
                BlockState left = level.getBlockState(plank.east());
                expect(
                        helper,
                        left == lichen.setValue(MultifaceBlock.getFaceProperty(Direction.WEST), false),
                        "the lichen keeps the face on the floor: %s",
                        left);
                expect(helper, eaten.lost().size() == (visit ? 1 : 0), "only the plank is lost: %s", eaten.lost());
                expectNoItems(helper, room);
            }
            helper.succeed();
        });
    }

    /** #2305: a break takes at most 64 fixed blocks: of 66 carpets stacked on it, vanilla drops the top two. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBreakTakesNoMoreThanItsBoundOfFixedBlocks(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 67, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos plank = room.floor().offset(-2, 1, 0);
        int stack = 66;
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(plank, planks().defaultBlockState(), UNSHAPED);
            for (int up = 1; up <= stack; up++) {
                level.setBlock(plank.above(up), Blocks.CARPET.white().defaultBlockState(), UNSHAPED);
            }
            Eaten eaten = eat(helper, room, plank, true);
            int counted = eaten.lost().getOrDefault(Identifier.parse("minecraft:white_carpet"), 0);
            expect(helper, counted == 64, "the break takes 64 carpets, took %s", counted);
            AABB column = new AABB(plank).expandTowards(0, stack + 1, 0).inflate(1);
            // entity-query: not applicable, this is src/gametest: the room's chunks are entity-ticking
            List<ItemEntity> dropped = level.getEntitiesOfClass(ItemEntity.class, column);
            expect(helper, dropped.size() == stack - 64, "the rest fall: %s", dropped);
            dropped.forEach(ItemEntity::discard);
            helper.succeed();
        });
    }

    /** #2305: a painting hung on the eaten block goes with it: it would otherwise drop itself a little later. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aPaintingOnAnEatenBlockGoesWithItAndDropsNothing(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 64, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos plank = room.floor().offset(-2, 1, 0);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (boolean visit : List.of(false, true)) {
                level.setBlock(plank, planks().defaultBlockState(), UNSHAPED);
                Painting painting = Painting.create(level, plank.east(), Direction.EAST)
                        .orElseThrow(() -> failure(helper, "no painting fits the plank"));
                level.addFreshEntity(painting);
                Eaten eaten = eat(helper, room, plank, visit);
                expect(helper, painting.isRemoved(), "the painting goes with its wall, visit %s", visit);
                expect(
                        helper,
                        !visit || names(eaten.lost()).equals(Map.of("Painting", 1)),
                        "a visit counts the painting: %s",
                        eaten.lost());
                expectNoItems(helper, room);
            }
            helper.succeed();
        });
    }

    /** A block fixed to the eaten plank, directly or through another, and where it stands from the plank. */
    private record Fixed(BlockPos from, BlockState state) {}

    /**
     * Stands a stalk plank in the hall with {@code fixed} on it, has a burst and then a visit eat the plank, and
     * expects every fixed block gone, nothing dropped, the visit's shell to know them and its loss to count them as
     * {@code counted}, by the names a player reads.
     */
    private static void eatenSupport(GameTestHelper helper, int slot, List<Fixed> fixed, Map<String, Integer> counted) {
        Room room = SettlingRooms.stage(helper, slot, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos plank = room.floor().offset(-2, 1, 0);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (boolean visit : List.of(false, true)) {
                level.setBlock(plank, planks().defaultBlockState(), UNSHAPED);
                for (Fixed block : fixed) {
                    level.setBlock(plank.offset(block.from()), block.state(), UNSHAPED);
                }
                Eaten eaten = eat(helper, room, plank, visit);
                String by = visit ? "a visit" : "a burst";
                for (Fixed block : fixed) {
                    BlockPos at = plank.offset(block.from());
                    expect(helper, level.getBlockState(at).isAir(), "%s leaves %s", by, level.getBlockState(at));
                    if (eaten.shell() != null) {
                        expect(helper, eaten.shell().isOutside(at), "the shell knows %s is open", at);
                    }
                }
                if (visit) {
                    Map<String, Integer> named = names(eaten.lost());
                    expect(helper, named.equals(counted), "the report should count %s, counts %s", counted, named);
                }
                expectNoItems(helper, room);
            }
            helper.succeed();
        });
    }

    /** {@code lost} but for the eaten plank, by the name the report shows: a key with no item fails. */
    private static Map<String, Integer> names(Map<Identifier, Integer> lost) {
        Map<String, Integer> named = new HashMap<>();
        lost.forEach((id, count) -> {
            if (!id.equals(Identifier.parse("deepcharter:stalk_planks"))) {
                Item item = BuiltInRegistries.ITEM.getOptional(id).orElseThrow();
                named.put(new ItemStack(item).getHoverName().getString(), count);
            }
        });
        return named;
    }

    /** What a visit knows after it ate: a burst has no shell and counts nothing. */
    private record Eaten(OutpostShell.@Nullable Shell shell, Map<Identifier, Integer> lost) {}

    private static Eaten eat(GameTestHelper helper, Room room, BlockPos target, boolean visit) {
        ServerLevel level = room.level();
        if (!visit) {
            List<BlockPos> burst = BurstBreaks.apply(level, Vec3.atCenterOf(target.west()), RADIUS, 1);
            expect(helper, burst.equals(List.of(target)), "the burst takes its target: %s", burst);
            return new Eaten(null, Map.of());
        }
        OutpostShell.Shell shell = OutpostSettling.shell(level, room.outpost(), room.zone());
        List<BlockPos> candidates = shell.candidates();
        int pick = candidates.indexOf(target);
        expect(helper, pick >= 0, "a visit may take %s: %s", target, candidates);
        VisitBreaks.Broken broken = VisitBreaks.apply(level, shell, 1, 1, picking(pick, candidates.size()));
        expect(helper, level.getBlockState(target).isAir(), "the visit takes %s", target);
        return new Eaten(shell, broken.lost());
    }

    /** #2305: a bed a visit eats is one bed lost, whichever half it picks, as vanilla counts it. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void anEatenBedIsLostOnceFromEitherHalf(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 68, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos foot = room.floor().offset(-2, 1, 0);
        BlockPos head = foot.east();
        BlockState bed =
                Blocks.BED.white().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (BlockPos hit : List.of(foot, head)) {
                level.setBlock(foot, bed, UNSHAPED);
                level.setBlock(head, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD), UNSHAPED);
                Eaten eaten = eat(helper, room, hit, true);
                expect(
                        helper,
                        names(eaten.lost()).equals(Map.of("White Bed", 1)),
                        "one bed is lost, not %s",
                        eaten.lost());
                expect(
                        helper,
                        level.getBlockState(foot).isAir()
                                && level.getBlockState(head).isAir(),
                        "both halves go");
                expectNoItems(helper, room);
            }
            helper.succeed();
        });
    }

    /** #2305: a neighbour that only changes shape for the break still passes the change on: an observer on it fires. */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void anObserverOnAFenceBesideAnEatenBlockFires(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 69, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos plank = room.floor().offset(-2, 1, 0);
        whenLoaded(helper, room, () -> {
            level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
            for (boolean visit : List.of(false, true)) {
                Direction side = visit ? Direction.SOUTH : Direction.NORTH;
                BlockPos fence = plank.relative(side);
                BlockPos observer = fence.relative(side);
                level.setBlock(plank, planks().defaultBlockState(), UNSHAPED);
                level.setBlock(
                        fence,
                        Blocks.OAK_FENCE
                                .defaultBlockState()
                                .setValue(side == Direction.NORTH ? FenceBlock.SOUTH : FenceBlock.NORTH, true),
                        UNSHAPED);
                level.setBlock(
                        observer,
                        Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, side.getOpposite()),
                        UNSHAPED);
                expect(
                        helper,
                        !level.getBlockTicks().hasScheduledTick(observer, Blocks.OBSERVER),
                        "the observer is at rest before the break");
                eat(helper, room, plank, visit);
                expect(
                        helper,
                        level.getBlockTicks().hasScheduledTick(observer, Blocks.OBSERVER),
                        "the observer sees the fence let go, visit %s",
                        visit);
                level.setBlock(observer, Blocks.AIR.defaultBlockState(), UNSHAPED);
                level.setBlock(fence, Blocks.AIR.defaultBlockState(), UNSHAPED);
            }
            helper.succeed();
        });
    }

    /**
     * #2270: a powered button a visit breaks lets go of what it powers, as one broken by hand does: the lamp on the
     * other side of its stone goes out.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aBrokenButtonLetsGoOfTheLampItPowers(GameTestHelper helper) {
        Room room = SettlingRooms.stage(helper, 59, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos stone = room.floor().offset(-2, 1, 0);
        BlockPos button = stone.east();
        BlockPos lamp = stone.west();
        OutpostNoiseTest.whenLoaded(helper, room)
                .thenExecute(() -> {
                    level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(stone, Blocks.STONE.defaultBlockState(), UNSHAPED);
                    level.setBlock(
                            button,
                            Blocks.OAK_BUTTON
                                    .defaultBlockState()
                                    .setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL)
                                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                                    .setValue(BlockStateProperties.POWERED, true),
                            UNSHAPED);
                    level.setBlock(
                            lamp,
                            Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true),
                            UNSHAPED);
                    expect(helper, level.hasNeighborSignal(lamp), "the pressed button powers the lamp");
                    OutpostShell.Shell shell = OutpostSettling.shell(level, room.outpost(), room.zone());
                    int pick = shell.candidates().indexOf(button);
                    expect(
                            helper,
                            pick >= 0 && shell.candidates().size() == 2,
                            "a visit may take the button or the lamp: %s",
                            shell.candidates());
                    VisitBreaks.apply(level, shell, 1, 1, picking(pick));
                    expect(helper, level.getBlockState(button).isAir(), "the visit takes the button");
                })
                .thenExecuteAfter(LAMP_OFF_TICKS, () -> {
                    BlockState left = level.getBlockState(lamp);
                    expect(
                            helper,
                            left.is(Blocks.REDSTONE_LAMP) && !left.getValue(BlockStateProperties.LIT),
                            "the lamp goes out once its button is gone: %s",
                            left);
                })
                .thenSucceed();
    }

    /** A random source whose first pick of two is {@code index}. */
    private static RandomSource picking(int index) {
        return picking(index, 2);
    }

    /** A source whose first pick of {@code among} is {@code index}. */
    private static RandomSource picking(int index, int among) {
        for (long seed = 0; ; seed++) {
            if (RandomSource.create(seed).nextInt(among) == index) {
                return RandomSource.create(seed);
            }
        }
    }

    private static void hangDoor(ServerLevel level, BlockPos lower, Block door) {
        BlockState state = door.defaultBlockState();
        level.setBlock(lower, state, UNSHAPED);
        level.setBlock(
                lower.above(), state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), UNSHAPED);
    }

    private static void expectDoorGone(GameTestHelper helper, Room room, BlockPos lower, String what) {
        expect(
                helper,
                room.level().getBlockState(lower).isAir()
                        && room.level().getBlockState(lower.above()).isAir(),
                "%s leaves %s over %s",
                what,
                room.level().getBlockState(lower.above()),
                room.level().getBlockState(lower));
        expectNoItems(helper, room);
    }

    private static void expectNoItems(GameTestHelper helper, Room room) {
        List<ItemEntity> items =
                room.level().getEntitiesOfClass(ItemEntity.class, AABB.of(SettlingRooms.shellBox(room)));
        expect(helper, items.isEmpty(), "a break drops nothing, dropped %s", items);
    }

    /**
     * #2056: a player told what a burst ate, who leaves and comes back, is told again by the next burst: leaving drops
     * them from the line's rate limit.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aPlayerWhoRejoinsIsToldAfresh(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 56, SettlingRooms.nobody(), 3);
        ServerLevel level = room.level();
        BlockPos floor = room.floor();
        Vec3 centre = Vec3.atCenterOf(floor.offset(0, 2, 0));
        BlockPos plank = floor.offset(-1, 1, 0);
        Vec3 stand = Vec3.atBottomCenterOf(floor.offset(2, 1, 2));
        UUID id = UUID.randomUUID();
        MockPlayer[] player = {null};
        Runnable arriveAndBurst = () -> {
            player[0] = MockPlayers.join(helper, "burst-listener", id);
            player[0].teleportTo(level, stand, 0f, 0f);
            level.setBlock(plank, planks().defaultBlockState(), 3);
            SporeClouds.release(level, centre, RADIUS);
        };
        OutpostNoiseTest.whenLoaded(helper, room)
                .thenExecute(() -> {
                    level.setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
                    arriveAndBurst.run();
                })
                // The mock reads what it was sent on its own tick.
                .thenWaitUntil(() -> expect(
                        helper,
                        toldBurstAte(player[0]) == 1,
                        "waiting for the player near the burst to be told: %s",
                        player[0].actionBarMessages()))
                .thenExecute(() -> {
                    player[0].leave();
                    arriveAndBurst.run();
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        toldBurstAte(player[0]) == 1,
                        "waiting for the player who came back to be told by the next burst: %s",
                        player[0].actionBarMessages()))
                .thenSucceed();
    }

    private static long toldBurstAte(MockPlayer player) {
        return CueLines.told(player.actionBarMessages(), "notice.deepcharter.outpost.burst_ate");
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.parse(id));
    }

    /** Runs {@code then} once the room's chunk ticks entities and its zone is loaded. */
    private static void whenLoaded(GameTestHelper helper, Room room, Runnable then) {
        OutpostNoiseTest.whenLoaded(helper, room).thenExecute(then);
    }
}
