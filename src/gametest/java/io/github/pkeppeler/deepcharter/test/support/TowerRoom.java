package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerBlockEntity;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerRegistry;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerTuning;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What the light tower's tests share (#1614): a sealed stone room in layer 1, {@code 2 * HALF + 1} blocks across and
 * {@link #HEIGHT} high, dark (layer 1 holds no light), with a person on foot (survival) beside its middle. The tower
 * stands on the floor at the middle, so its lamp is at {@code (x, FLOOR + 1, Z)}; the room reaches past the tower's
 * light (24) and the light it spills (15) on every side, so nothing it lights is outside the room. Each test has its
 * own {@code x}.
 */
public final class TowerRoom {
    private static final int Z = 150064;
    public static final int FLOOR = TestLayers.worldY(1, 60);
    /** Half the room's width and length. */
    public static final int HALF = 41;
    /** Rows of air over the floor. */
    private static final int HEIGHT = 12; // fixed-pos: a height in rows, not a Y
    /**
     * How far block light reaches: the chunks this far round the room are held, so the light the blocks give can be
     * worked out.
     */
    private static final int LIGHT_REACH = 15;
    /** How far from a room's middle the chunks are held, in blocks. */
    private static final int HELD = HALF + LIGHT_REACH;

    private final ServerLevel level;
    private final int x;
    private final MockPlayer person;
    private int ticks;

    private TowerRoom(ServerLevel level, int x, MockPlayer person) {
        this.level = level;
        this.x = x;
        this.person = person;
    }

    /**
     * Carves the room, joins a person on foot and, once every chunk of the room ticks, runs {@code first} once and then
     * {@code each} every tick with the room. Both may throw to fail the test.
     */
    public static void start(GameTestHelper helper, int x, Consumer<TowerRoom> first, Consumer<TowerRoom> each) {
        ServerLevel level = TestLayers.level(helper, 1);
        RoomCarver.carve(level, x - HALF, x + HALF, FLOOR - 3, FLOOR - 1, Z - HALF, Z + HALF, Blocks.STONE);
        RoomCarver.carve(level, x - HALF, x + HALF, FLOOR, FLOOR + HEIGHT - 1, Z - HALF, Z + HALF, Blocks.AIR);
        MockPlayer person = MockPlayers.join(helper, "tower-" + x);
        person.player().setGameMode(GameType.SURVIVAL);
        TowerRoom room = new TowerRoom(level, x, person);
        person.teleportTo(level, room.standingSpot(), 0f, 0f);
        boolean[] loaded = {false};
        boolean[] ready = {false};
        // The tower's block entity and the creatures tick only in a ticking chunk, so every chunk of the room must; the
        // chunks a light's reach (15) round the room are held too, for BlockLightOracle.
        List<BlockPos> columns = new ArrayList<>();
        List<FarChunks.At> around = FarChunks.overBlocks(level, x - HELD, Z - HELD, x + HELD, Z + HELD);
        for (FarChunks.At chunk : around) {
            columns.add(new BlockPos(chunk.chunkX() * 16 + 8, FLOOR, chunk.chunkZ() * 16 + 8));
        }
        FarChunks.awaitAllEntityTicking(helper, level, columns, () -> loaded[0] = true);
        // The carve above queued light work, and a test reads the room's light
        // (a dark place, a figure that may appear).
        BooleanSupplier carveLit = FarChunks.lightTasksRun(around);
        // Started now: one Deadline covers the wait for the chunks to tick as well as the light.
        FarChunks.Deadline by = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            if (!ready[0] && loaded[0]) {
                boolean lit = carveLit.getAsBoolean();
                by.await(helper, level, lit, () -> "the light of the carved room's queued tasks did not run");
                if (lit) {
                    first.accept(room);
                    ready[0] = true;
                }
            }
            if (ready[0]) {
                room.ticks++;
                each.accept(room);
            }
        });
    }

    public ServerLevel level() {
        return level;
    }

    public MockPlayer person() {
        return person;
    }

    /** Ticks since the room was ready, 1 on the first tick of {@code each}. */
    public int ticks() {
        return ticks;
    }

    /** Where the person stands: three blocks south of the tower. */
    private Vec3 standingSpot() {
        return new Vec3(x + 0.5, FLOOR, Z + 3.5);
    }

    /** The cell {@code (dx, dy, dz)} from the tower's footing, {@code (x, FLOOR, Z)}. */
    public BlockPos cell(int dx, int dy, int dz) {
        return new BlockPos(x + dx, FLOOR + dy, Z + dz);
    }

    /** The tower's lamp cell, the centre of its light. */
    public BlockPos lamp() {
        return cell(0, 1, 0);
    }

    /** The person places a tower from their hand on the floor at the middle, as a player's use of the item does. */
    public InteractionResult placeTower() {
        return use(new ItemStack(LightTowerRegistry.LIGHT_TOWER_ITEM), cell(0, -1, 0), Direction.UP);
    }

    /**
     * The person uses {@code stack} on the tower's footing, as a player's click does; what is left of it is in their
     * hand after.
     */
    public InteractionResult useOnTower(ItemStack stack) {
        return use(stack, cell(0, 0, 0), Direction.SOUTH);
    }

    private InteractionResult use(ItemStack stack, BlockPos at, Direction face) {
        person.player().setItemInHand(InteractionHand.MAIN_HAND, stack);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at).relative(face, 0.5), face, at, false);
        return person.player().gameMode.useItemOn(person.player(), level, stack, InteractionHand.MAIN_HAND, hit);
    }

    /** The tower standing at the middle, or null when there is none. */
    public @Nullable LightTowerBlockEntity tower() {
        return level.getBlockEntity(cell(0, 0, 0)) instanceof LightTowerBlockEntity tower ? tower : null;
    }

    /** Stands a two-high tower at {@code footing} by the blocks alone, and returns it, or null when none stands. */
    public static @Nullable LightTowerBlockEntity stand(ServerLevel level, BlockPos footing) {
        BlockState lower = LightTowerRegistry.LIGHT_TOWER.defaultBlockState();
        level.setBlock(footing, lower, Block.UPDATE_ALL);
        level.setBlock(
                footing.above(),
                lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER),
                Block.UPDATE_ALL);
        return level.getBlockEntity(footing) instanceof LightTowerBlockEntity tower ? tower : null;
    }

    /** Loads {@code tower} again from what it saved, as {@code edit} changed it: a chunk unloaded and come back. */
    public static void reload(ServerLevel level, LightTowerBlockEntity tower, Consumer<CompoundTag> edit) {
        CompoundTag saved = tower.saveCustomOnly(level.registryAccess());
        edit.accept(saved);
        tower.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
    }

    /** The shipped tuning with a burn {@code secondsPerLitre} long. */
    public static LightTowerTuning withBurn(float secondsPerLitre) {
        LightTowerTuning shipped = LightTowerTuning.DEFAULT;
        return new LightTowerTuning(
                shipped.radius(),
                shipped.latticeSpacing(),
                shipped.glowLevel(),
                shipped.surveyPointsPerTick(),
                shipped.glowRemovalsPerTick(),
                shipped.tankLitres(),
                secondsPerLitre,
                shipped.lowWarningSeconds(),
                shipped.tellBlocks());
    }

    /** The glow blocks in the room, counted over the whole room. */
    public int glowsInRoom() {
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(cell(-HALF, 0, -HALF), cell(HALF, HEIGHT - 1, HALF))) {
            if (level.getBlockState(pos).is(LightTowerRegistry.TOWER_GLOW)) {
                count++;
            }
        }
        return count;
    }

    /** How far east of tower A the overlapping tower B stands. */
    public static final int SECOND_TOWER_DX = 16;

    /** The chunk of the tower that sits by unloaded chunks: clear of the rooms, and of every other test's claim. */
    public static final int EDGE_CHUNK_X = 9500;

    public static final int EDGE_CHUNK_Z = 9375;

    /** The rings of chunks that a forced ticket loads round its chunk. */
    private static final int TICKET_RINGS = 2;

    /** The first ring of chunks round a forced chunk that its ticket does not load. */
    public static final int OUTER_RING = TICKET_RINGS + 1;

    private static final int FIRST_X = 150064;

    private static final int STEP_X = 160;

    /**
     * The middle of room {@code index}. Throws for a room whose held chunks' tickets would load the third ring of the
     * tower by unloaded chunks: the site gate lets the tower's classes hold rooms, and their tests run at once.
     */
    public static int roomX(int index) {
        int x = FIRST_X + index * STEP_X;
        int near = OUTER_RING + TICKET_RINGS;
        if (spans(x, HELD, EDGE_CHUNK_X, near) && spans(Z, HELD, EDGE_CHUNK_Z, near)) {
            throw new IllegalStateException("room " + index + " at x " + x + " holds chunks too near chunk "
                    + EDGE_CHUNK_X + ", " + EDGE_CHUNK_Z + ", which needs its third ring unloaded");
        }
        return x;
    }

    /** Whether the blocks {@code reach} round {@code middle} lie in a chunk within {@code near} of {@code chunk}. */
    private static boolean spans(int middle, int reach, int chunk, int near) {
        return (middle - reach) >> 4 <= chunk + near && (middle + reach) >> 4 >= chunk - near;
    }

    /** Places the tower and feeds it one coal by the person's hand; fails the test if either is refused. */
    public static LightTowerBlockEntity placeAndLight(GameTestHelper helper, TowerRoom room) {
        expect(helper, room.placeTower().consumesAction(), "the person could not place a tower on the floor");
        LightTowerBlockEntity tower = room.tower();
        if (tower == null) {
            throw failure(helper, "placing the tower left no tower at the middle of the room");
        }
        expect(
                helper,
                room.level().getBlockState(room.lamp()).is(LightTowerRegistry.LIGHT_TOWER),
                "the tower stands two blocks high: its lamp is over the footing");
        expect(helper, !tower.burning(), "a new tower is dry");
        expect(helper, room.useOnTower(new ItemStack(Items.COAL)).consumesAction(), "the tower refused a coal");
        expect(helper, tower.burning(), "a tower fed a coal burns");
        return tower;
    }

    /** Stands a tower at {@code footing} with {@code litres} in its tank, by the blocks alone. */
    public static LightTowerBlockEntity standWith(
            GameTestHelper helper, ServerLevel level, BlockPos footing, float litres) {
        LightTowerBlockEntity tower = stand(level, footing);
        if (tower == null) {
            throw failure(helper, "no tower stood at %s", footing.toShortString());
        }
        reload(level, tower, saved -> saved.putFloat("litres", litres));
        return tower;
    }
}
