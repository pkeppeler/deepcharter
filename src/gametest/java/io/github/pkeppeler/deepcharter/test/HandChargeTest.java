package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.ThrowRoom;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.item.ItemEntity;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for charges set by hand, on foot (#1656, ADR 0126): a person right-clicks a floor or a wall with a
 * blasting charge, a shaped charge, dynamite or plastic explosives, the charge sticks to that face, a fuse burns, and
 * it blasts into the face by the rules a pod's charge keeps. Refusals keep the item. Each test has its own {@link
 * ThrowRoom}: a stone floor, and a wall the test builds at {@code dz = WALL}.
 *
 * <p>A blasting or shaped charge's face is {@code RepairTuning.looseWidth} cells across each way, from the struck block
 * toward the positive ends of the two axes along the face, so on a wall it opens upward from the struck block, a hole a
 * person walks through.
 */
public class HandChargeTest {
    private static final RepairTuning TUNING = RepairTuning.DEFAULT;
    private static final ThrownKitTuning THROWN = ThrownKitTuning.DEFAULT;
    private static final int WIDTH = TUNING.looseWidth();
    /** The row of the wall the tests build, south of the room's middle. */
    private static final int WALL = 3;
    /** Ticks either side of the fuse's end at which the blast is checked. */
    private static final int SLACK_TICKS = 6;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;

    private static final int FLOOR_X = 8544;
    private static final int WALL_X = 8608;
    private static final int SHAPED_X = 8672;
    private static final int REFUSED_X = 8736;
    private static final int SPARES_X = 8800;
    private static final int CLOSE_X = 8864;
    private static final int CLEAR_X = 8928;
    private static final int DYNAMITE_X = 8992;
    private static final int WALL_LINE_X = 9056;
    private static final int PLASTIC_X = 9120;
    private static final int SCRAP_X = 8480;

    private interface Verify {
        void check(GameTestHelper helper, ThrowRoom room);
    }

    private static void set(ThrowRoom room, int dx, int dy, int dz, Block block) {
        room.level().setBlock(room.cell(dx, dy, dz), block.defaultBlockState(), 2);
    }

    private static void expectAir(GameTestHelper helper, ThrowRoom room, BlockPos pos, String what) {
        expect(
                helper,
                room.level().getBlockState(pos).isAir(),
                "%s: %s should be air, was %s",
                what,
                pos,
                room.level().getBlockState(pos).getBlock());
    }

    private static int count(ServerPlayer player, Consumable item) {
        return player.getInventory().countItem(RepairRegistry.item(item));
    }

    /**
     * Builds the room's extras with {@code build}, has the person set {@code charge} on the {@code face} side of {@code
     * struck} and walk away (unless {@code stay}), checks {@code watched} stands until the fuse is nearly out, then
     * runs {@code verify} once it is past.
     */
    private static void setThenBlast(
            GameTestHelper helper,
            int x,
            Consumer<ThrowRoom> build,
            Consumable charge,
            int[] struck,
            Direction face,
            int[] watched,
            Verify verify) {
        int fuse = TUNING.chargeFuseTicks();
        ThrowRoom.start(
                helper,
                x,
                room -> {
                    build.accept(room);
                    ServerPlayer player = room.thrower().player();
                    room.thrower().teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, -1)), 0f, 0f);
                    InteractionResult result =
                            ChargeUse.useOn(player, charge, room.cell(struck[0], struck[1], struck[2]), face);
                    expect(
                            helper,
                            result.consumesAction(),
                            "%s set by hand should be taken, the use gave %s and the bar says %s",
                            charge,
                            result,
                            room.thrower().actionBarMessages());
                    expect(helper, count(player, charge) == 0, "a charge that is set is used up");
                    room.thrower().teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, -20)), 0f, 0f);
                },
                room -> {
                    BlockPos watch = room.cell(watched[0], watched[1], watched[2]);
                    boolean gone = room.level().getBlockState(watch).isAir();
                    if (room.ticks() < fuse - SLACK_TICKS) {
                        expect(helper, !gone, "the charge blew %d ticks after it was set: it has a fuse", room.ticks());
                    } else if (room.ticks() > fuse + SLACK_TICKS) {
                        expect(helper, room.kits().isEmpty(), "a charge that has blown is gone");
                        verify.check(helper, room);
                        helper.succeed();
                    }
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aBlastingChargeSetByHandOnTheFloorBoresTheBoreSquareDownAfterTheFuse(GameTestHelper helper) {
        int bottom = -TUNING.chargeDepth();
        setThenBlast(
                helper,
                FLOOR_X,
                room -> {
                    set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK);
                    set(room, WIDTH - 1, bottom, WIDTH - 1, HazardBlocks.COMPANY_ROCK);
                },
                Consumable.BLASTING_CHARGE,
                new int[] {0, -1, 0},
                Direction.UP,
                new int[] {0, -1, 0},
                (h, room) -> {
                    for (int dx = 0; dx < WIDTH; dx++) {
                        for (int dz = 0; dz < WIDTH; dz++) {
                            for (int dy = bottom; dy <= -1; dy++) {
                                expectAir(h, room, room.cell(dx, dy, dz), "inside the bore square");
                            }
                        }
                    }
                    ChargeUse.expectBlock(h, room.level(), room.cell(WIDTH, -1, 0), Blocks.STONE, "beside the square");
                    ChargeUse.expectBlock(h, room.level(), room.cell(-1, -1, 0), Blocks.STONE, "beside the square");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, bottom - 1, 0), Blocks.STONE, "under the square");
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aBlastingChargeSetByHandOnAWallBoresIntoItAndOpensUpward(GameTestHelper helper) {
        int far = WALL + TUNING.chargeSideDepth() - 1;
        setThenBlast(
                helper,
                WALL_X,
                room -> buildWall(room, HazardBlocks.COMPANY_ROCK),
                Consumable.BLASTING_CHARGE,
                new int[] {0, 0, WALL},
                Direction.NORTH,
                new int[] {0, 0, WALL},
                (h, room) -> {
                    for (int dx = 0; dx < WIDTH; dx++) {
                        for (int dy = 0; dy < WIDTH; dy++) {
                            for (int dz = WALL; dz <= far; dz++) {
                                expectAir(h, room, room.cell(dx, dy, dz), "inside the hole in the wall");
                            }
                        }
                    }
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, WIDTH, WALL), HazardBlocks.COMPANY_ROCK, "over the hole");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(-1, 0, WALL), HazardBlocks.COMPANY_ROCK, "beside the hole");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, 0, far + 1), HazardBlocks.COMPANY_ROCK, "past the depth");
                    ChargeUse.expectBlock(h, room.level(), room.cell(0, -1, WALL), Blocks.STONE, "the floor under it");
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aShapedChargeSetByHandOnAWallClearsCompanyRockAlongTheFacingToTheFirstOtherBlock(
            GameTestHelper helper) {
        int far = WALL + TUNING.shapedSideDepth() - 1;
        setThenBlast(
                helper,
                SHAPED_X,
                room -> {
                    // A long band of Company rock, with stone in one run part of the way in.
                    for (int dz = WALL; dz <= far + 2; dz++) {
                        for (int dx = -1; dx <= WIDTH; dx++) {
                            for (int dy = 0; dy <= WIDTH; dy++) {
                                set(room, dx, dy, dz, HazardBlocks.COMPANY_ROCK);
                            }
                        }
                    }
                    set(room, 1, 0, WALL + 2, Blocks.STONE);
                },
                Consumable.SHAPED_CHARGE,
                new int[] {0, 0, WALL},
                Direction.NORTH,
                new int[] {0, 0, WALL},
                (h, room) -> {
                    for (int dz = WALL; dz <= far; dz++) {
                        expectAir(h, room, room.cell(0, 0, dz), "the run of the struck cell");
                        expectAir(h, room, room.cell(0, 1, dz), "the run over it");
                    }
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, 0, far + 1), HazardBlocks.COMPANY_ROCK, "past the depth");
                    expectAir(h, room, room.cell(1, 0, WALL + 1), "a run up to the stone");
                    ChargeUse.expectBlock(h, room.level(), room.cell(1, 0, WALL + 2), Blocks.STONE, "the stone");
                    ChargeUse.expectBlock(
                            h,
                            room.level(),
                            room.cell(1, 0, WALL + 3),
                            HazardBlocks.COMPANY_ROCK,
                            "past the stone: the jet stops at it");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, WIDTH, WALL), HazardBlocks.COMPANY_ROCK, "over the face");
                });
    }

    /** A wall of {@code block} {@link #WALL} south of the room's middle: 6 wide, 4 high, 10 deep. */
    private static void buildWall(ThrowRoom room, Block block) {
        for (int dz = WALL; dz < WALL + 10; dz++) {
            for (int dx = -2; dx <= 3; dx++) {
                for (int dy = 0; dy <= 3; dy++) {
                    set(room, dx, dy, dz, block);
                }
            }
        }
    }

    /**
     * Each refusal keeps the item and says why: plain rock (use dynamite), the underside of a block (a charge bores
     * down or sideways), a shaped run that ends on lava, nothing in reach to set it on, and dynamite with nothing it
     * can clear.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeSetByHandIsRefusedAndKeptWithTheReason(GameTestHelper helper) {
        int[] step = {0};
        @Nullable Component[] pending = new Component[1];
        ThrowRoom.start(
                helper,
                REFUSED_X,
                room -> {
                    room.thrower().teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, -1)), 0f, 0f);
                    set(room, 0, 2, 0, HazardBlocks.COMPANY_ROCK); // a roof to try the underside of
                    set(room, 4, -1, 0, HazardBlocks.COMPANY_ROCK);
                    set(room, 4, -2, 0, Blocks.LAVA);
                    set(room, -4, 0, 0, SlagBrick.BLOCK);
                },
                room -> {
                    MockPlayer person = room.thrower();
                    ServerPlayer player = person.player();
                    if (pending[0] != null) {
                        List<Component> bar = person.actionBarMessages();
                        if (bar.isEmpty() || !bar.getLast().getString().equals(pending[0].getString())) {
                            throw failure(
                                    helper,
                                    "the refusal should read '%s', the bar says %s",
                                    pending[0].getString(),
                                    bar);
                        }
                        pending[0] = null;
                    }
                    switch (step[0]++) {
                        case 0 ->
                            pending[0] = refusedOn(
                                    helper,
                                    player,
                                    Consumable.BLASTING_CHARGE,
                                    room.cell(0, -1, 0),
                                    Direction.UP,
                                    "charge_no_company_rock_hand");
                        case 1 ->
                            pending[0] = refusedOn(
                                    helper,
                                    player,
                                    Consumable.BLASTING_CHARGE,
                                    room.cell(0, 2, 0),
                                    Direction.DOWN,
                                    "charge_hand_ceiling");
                        case 2 ->
                            pending[0] = refusedOn(
                                    helper,
                                    player,
                                    Consumable.SHAPED_CHARGE,
                                    room.cell(4, -1, 0),
                                    Direction.UP,
                                    "charge_opens_lava_hand");
                        case 3 ->
                            pending[0] = refusedOn(
                                    helper,
                                    player,
                                    Consumable.DYNAMITE,
                                    room.cell(-4, 0, 0),
                                    Direction.UP,
                                    "charge_no_rock_hand");
                        case 4 -> {
                            InteractionResult result = ChargeUse.use(player, Consumable.BLASTING_CHARGE);
                            expect(helper, !result.consumesAction(), "a charge used at nothing should be refused");
                            expect(helper, count(player, Consumable.BLASTING_CHARGE) == 1, "and kept");
                            player.getInventory().clearContent();
                            pending[0] = Component.translatable("message.deepcharter.repair.charge_hand_aim");
                        }
                        case 5 -> {
                            expect(helper, room.kits().isEmpty(), "no refused charge was set");
                            helper.succeed();
                        }
                        default -> throw failure(helper, "past the last step");
                    }
                });
    }

    private static Component refusedOn(
            GameTestHelper helper,
            ServerPlayer player,
            Consumable charge,
            BlockPos struck,
            Direction face,
            String key) {
        InteractionResult result = ChargeUse.useOn(player, charge, struck, face);
        expect(helper, !result.consumesAction(), "%s on %s %s should be refused (%s)", charge, struck, face, key);
        expect(helper, count(player, charge) == 1, "a refused %s must stay in the pack (%s)", charge, key);
        player.getInventory().clearContent();
        return Component.translatable("message.deepcharter.repair." + key);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeSetByHandSparesWhatIsBuiltFluidsAndBedrock(GameTestHelper helper) {
        setThenBlast(
                helper,
                SPARES_X,
                room -> {
                    set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK);
                    set(room, 1, -1, 0, SlagBrick.BLOCK);
                    set(room, 0, -2, 1, Blocks.OAK_PLANKS);
                    set(room, 1, -3, 1, Blocks.BEDROCK);
                    set(room, 1, -4, 0, Blocks.LAVA);
                },
                Consumable.BLASTING_CHARGE,
                new int[] {0, -1, 0},
                Direction.UP,
                new int[] {0, -1, 0},
                (h, room) -> {
                    expectAir(h, room, room.cell(0, -1, 0), "the Company rock it was set on");
                    ChargeUse.expectBlock(h, room.level(), room.cell(1, -1, 0), SlagBrick.BLOCK, "a slag brick");
                    ChargeUse.expectBlock(h, room.level(), room.cell(0, -2, 1), Blocks.OAK_PLANKS, "planks");
                    ChargeUse.expectBlock(h, room.level(), room.cell(1, -3, 1), Blocks.BEDROCK, "bedrock");
                    ChargeUse.expectBlock(h, room.level(), room.cell(1, -4, 0), Blocks.LAVA, "lava");
                });
    }

    /** A person who stays by their charge is hurt, but never killed, as a thrown charge's blast is. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPersonWhoStaysByTheirChargeIsHurtButNeverKilled(GameTestHelper helper) {
        float[] health = {0};
        int fuse = TUNING.chargeFuseTicks();
        ThrowRoom.start(
                helper,
                CLOSE_X,
                room -> {
                    set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK);
                    ServerPlayer player = room.thrower().player();
                    room.thrower().teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, -1)), 0f, 0f);
                    expect(
                            helper,
                            ChargeUse.useOn(player, Consumable.BLASTING_CHARGE, room.cell(0, -1, 0), Direction.UP)
                                    .consumesAction(),
                            "the charge should be set, the bar says %s",
                            room.thrower().actionBarMessages());
                    player.setHealth(THROWN.charge().personDamage() / 2);
                    health[0] = player.getHealth();
                },
                room -> {
                    ServerPlayer player = room.thrower().player();
                    // Stood beside the hole, not over it, so the person does not fall in.
                    room.thrower().teleportTo(room.level(), Vec3.atBottomCenterOf(room.cell(0, 0, -1)), 0f, 0f);
                    if (room.ticks() > fuse + SLACK_TICKS) {
                        expect(helper, player.isAlive(), "a charge set by hand killed the person beside it");
                        expect(helper, player.getHealth() < health[0], "a person beside the blast should be hurt");
                        expect(
                                helper,
                                player.getHealth() >= 1f,
                                "a person keeps half a heart, has %s",
                                player.getHealth());
                        helper.succeed();
                    }
                });
    }

    /** A person who runs out of the reach is not hurt, and the bar said how far and which way to go. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPersonWhoGetsClearIsNotHurtAndTheBarSaidHowFar(GameTestHelper helper) {
        float[] health = {0};
        setThenBlast(
                helper,
                CLEAR_X,
                room -> {
                    set(room, 0, -1, 0, HazardBlocks.COMPANY_ROCK);
                    room.thrower().player().setHealth(THROWN.charge().personDamage() / 2);
                    health[0] = room.thrower().player().getHealth();
                },
                Consumable.BLASTING_CHARGE,
                new int[] {0, -1, 0},
                Direction.UP,
                new int[] {0, -1, 0},
                (h, room) -> {
                    ServerPlayer player = room.thrower().player();
                    // Survival heals over the fuse, so out of reach means no less health than at the start.
                    expect(
                            h,
                            player.getHealth() >= health[0],
                            "a person out of reach lost %s health",
                            health[0] - player.getHealth());
                    expectLine(
                            h,
                            room.thrower(),
                            Component.translatable(
                                    "message.deepcharter.repair.charge_set_hand_floor",
                                    blocks(TUNING.chargeReach()),
                                    TUNING.chargeFuseTicks() / 20));
                    expectLine(h, room.thrower(), Component.translatable("message.deepcharter.repair.charge_count", 1));
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeSetByHandOnAWallTellsThePersonToBackAway(GameTestHelper helper) {
        setThenBlast(
                helper,
                WALL_LINE_X,
                room -> buildWall(room, HazardBlocks.COMPANY_ROCK),
                Consumable.BLASTING_CHARGE,
                new int[] {0, 0, WALL},
                Direction.NORTH,
                new int[] {0, 0, WALL},
                (h, room) -> expectLine(
                        h,
                        room.thrower(),
                        Component.translatable(
                                "message.deepcharter.repair.charge_set_hand_wall",
                                blocks(TUNING.chargeReach()),
                                TUNING.chargeFuseTicks() / 20)));
    }

    /** A distance as the bar says it: "1 block", "3 blocks". */
    private static Component blocks(double blocks) {
        return blocks == 1
                ? Component.translatable("message.deepcharter.repair.distance_one")
                : Component.translatable(
                        "message.deepcharter.repair.distance",
                        blocks == Math.rint(blocks) ? String.valueOf((long) blocks) : String.valueOf(blocks));
    }

    private static void expectLine(GameTestHelper helper, MockPlayer person, Component line) {
        expect(
                helper,
                person.actionBarMessages().stream().anyMatch(m -> m.getString().equals(line.getString())),
                "the bar should have said '%s', it said %s",
                line.getString(),
                person.actionBarMessages());
    }

    /**
     * Dynamite set by hand clears the natural rock of its cube round the cell in front of the face, as round a pod's
     * feet.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void dynamiteSetByHandClearsTheNaturalRockOfItsCubeAndSparesCompanyRock(GameTestHelper helper) {
        cube(helper, DYNAMITE_X, Consumable.DYNAMITE, TUNING.dynamiteRadius());
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void plasticExplosivesSetByHandClearTheNaturalRockOfTheirCube(GameTestHelper helper) {
        cube(helper, PLASTIC_X, Consumable.PLASTIC_EXPLOSIVES, TUNING.plasticRadius());
    }

    private static void cube(GameTestHelper helper, int x, Consumable charge, int radius) {
        setThenBlast(
                helper,
                x,
                room -> {
                    set(room, radius, -1, radius, HazardBlocks.COMPANY_ROCK);
                    set(room, 1, 0, 0, Blocks.STONE);
                },
                charge,
                new int[] {0, -1, 0},
                Direction.UP,
                new int[] {0, -1, 0},
                (h, room) -> {
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            for (int dy = -radius; dy <= -1; dy++) {
                                if (dx == radius && dz == radius && dy == -1) {
                                    continue;
                                }
                                expectAir(h, room, room.cell(dx, dy, dz), "natural rock in the cube");
                            }
                        }
                    }
                    expectAir(h, room, room.cell(1, 0, 0), "stone on the floor in the cube");
                    ChargeUse.expectBlock(
                            h,
                            room.level(),
                            room.cell(radius, -1, radius),
                            HazardBlocks.COMPANY_ROCK,
                            "Company rock: no explosive but a charge clears it");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(radius + 1, -1, 0), Blocks.STONE, "beside the cube");
                    ChargeUse.expectBlock(
                            h, room.level(), room.cell(0, -radius - 1, 0), Blocks.STONE, "under the cube");
                    // The cube stands radius + 1 out from the floor, so the way clear is that and the reach.
                    expectLine(
                            h,
                            room.thrower(),
                            Component.translatable(
                                    "message.deepcharter.repair.charge_set_hand_floor",
                                    blocks(radius + 1 + TUNING.chargeReach()),
                                    TUNING.chargeFuseTicks() / 20));
                });
    }

    /**
     * #1959: a charge set by hand shatters buried scrap and leaves nothing, as every blast drops nothing, so a charge
     * is no way round the pick's refusal: only a pod's drill brings scrap home.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void dynamiteSetByHandShattersBuriedScrapAndDropsNothing(GameTestHelper helper) {
        int radius = TUNING.dynamiteRadius();
        setThenBlast(
                helper,
                SCRAP_X,
                room -> {
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            set(room, dx, -1, dz, BuriedScrap.BLOCK);
                        }
                    }
                },
                Consumable.DYNAMITE,
                new int[] {0, -1, 0},
                Direction.UP,
                new int[] {0, -1, 0},
                (h, room) -> {
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            expectAir(h, room, room.cell(dx, -1, dz), "buried scrap in the cube");
                        }
                    }
                    // entity-query: the room's chunks tick, the person stood in them a fuse ago
                    List<ItemEntity> drops = room.level()
                            .getEntitiesOfClass(ItemEntity.class, new AABB(room.cell(0, -1, 0)).inflate(radius + 2));
                    expect(h, drops.isEmpty(), "a blast over buried scrap dropped %s", drops);
                });
    }
}
