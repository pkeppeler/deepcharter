package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What the thrown kit's tests share (#985): a sealed stone room in layer 1 whose floor is at {@link #FLOOR}, a person
 * on foot at its south end who faces north-to-south along +z, and the cells round {@code (x, FLOOR, Z)}. Each test has
 * its own {@code x}. Every chunk the room lies in ticks entities, so what a test puts anywhere in the room lives;
 * {@link #cell} and {@link #add} fail the test for a place outside it, or in a chunk that does not tick. Layer 1 has no
 * sky light, but the terrain the room is cut from holds lava, whose block light outlives the carve until the light
 * engine clears it: a test that needs the dark waits for it.
 */
public final class ThrowRoom {
    public static final int Z = 5400;
    public static final int FLOOR = TestLayers.worldY(1, 60);
    /** Half the room's width and length: a flat throw (about 12 blocks) and a lob both land inside it. */
    public static final int HALF = 24;
    /** How far south of {@code (x, Z)} the thrower stands. */
    public static final int THROWER_BACK = 11;

    /** How far either side of the room's middle line {@link #flare()} looks. */
    private static final int FLARE_REACH = 8;

    private final ServerLevel level;
    private final int x;
    private final MockPlayer thrower;
    private int ticks;

    private ThrowRoom(ServerLevel level, int x, MockPlayer thrower) {
        this.level = level;
        this.x = x;
        this.thrower = thrower;
    }

    /**
     * Once every chunk of the room ticks entities, carves the room, joins a person on foot (survival) and runs
     * {@code first} once, then {@code each} every tick with the room. Both may throw to fail the test.
     */
    public static void start(GameTestHelper helper, int x, Consumer<ThrowRoom> first, Consumer<ThrowRoom> each) {
        ServerLevel level = TestLayers.level(helper, 1);
        @Nullable ThrowRoom[] built = {null};
        // An entity in a chunk that does not tick hangs still, so every chunk of the room must.
        List<BlockPos> chunks = new ArrayList<>();
        for (int chunkX = SectionPos.blockToSectionCoord(x - HALF);
                chunkX <= SectionPos.blockToSectionCoord(x + HALF);
                chunkX++) {
            for (int chunkZ = SectionPos.blockToSectionCoord(Z - HALF);
                    chunkZ <= SectionPos.blockToSectionCoord(Z + HALF);
                    chunkZ++) {
                chunks.add(new BlockPos(
                        SectionPos.sectionToBlockCoord(chunkX), FLOOR, SectionPos.sectionToBlockCoord(chunkZ)));
            }
        }
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> {
            RoomCarver.carve(level, x - HALF, x + HALF, FLOOR - 8, FLOOR - 1, Z - HALF, Z + HALF, Blocks.STONE);
            RoomCarver.carve(level, x - HALF, x + HALF, FLOOR, FLOOR + 10, Z - HALF, Z + HALF, Blocks.AIR);
            MockPlayer thrower = MockPlayers.join(helper, "thrower-" + x);
            thrower.player().setGameMode(GameType.SURVIVAL);
            ThrowRoom room = new ThrowRoom(level, x, thrower);
            thrower.teleportTo(level, room.throwingSpot(), 0f, 0f);
            first.accept(room);
            built[0] = room;
        });
        TestTicks.each(helper, () -> {
            ThrowRoom room = built[0];
            if (room != null) {
                room.ticks++;
                each.accept(room);
            }
        });
    }

    public ServerLevel level() {
        return level;
    }

    public MockPlayer thrower() {
        return thrower;
    }

    /** Ticks since the room was ready, 1 on the first tick of {@code each}. */
    public int ticks() {
        return ticks;
    }

    public Vec3 throwingSpot() {
        return new Vec3(x + 0.5, FLOOR, Z - THROWER_BACK + 0.5);
    }

    /** The cell {@code (dx, dy, dz)} from {@code (x, FLOOR, Z)}; fails the test when it is outside the room. */
    public BlockPos cell(int dx, int dy, int dz) {
        BlockPos cell = new BlockPos(x + dx, FLOOR + dy, Z + dz);
        requireInRoom(cell.getX(), cell.getZ());
        requireTicking(cell);
        return cell;
    }

    /** Adds {@code entity}, placed already, to the room; fails the test when it stands outside it. */
    public void add(Entity entity) {
        requireInRoom(entity.getX(), entity.getZ());
        requireTicking(entity.blockPosition());
        level.addFreshEntity(entity);
    }

    private void requireTicking(BlockPos pos) {
        if (!level.isPositionEntityTicking(pos)) {
            throw new IllegalStateException(
                    "x " + pos.getX() + ", z " + pos.getZ() + " is in a chunk that does not tick entities");
        }
    }

    private void requireInRoom(double atX, double atZ) {
        int blockX = Mth.floor(atX);
        int blockZ = Mth.floor(atZ);
        if (Math.abs(blockX - x) > HALF || Math.abs(blockZ - Z) > HALF) {
            throw new IllegalStateException(
                    "x " + blockX + ", z " + blockZ + " is outside the throw room (x " + (x - HALF)
                            + ".." + (x + HALF) + ", z " + (Z - HALF) + ".." + (Z + HALF)
                            + "): only the room's chunks are sure to tick entities");
        }
    }

    /** The cell with a flare in the strip the throws land in, or null when none burns there. */
    public @Nullable BlockPos flare() {
        for (int z = -HALF; z <= HALF; z++) {
            for (int dx = -FLARE_REACH; dx <= FLARE_REACH; dx++) {
                BlockPos cell = cell(dx, 0, z);
                if (level.getBlockState(cell).is(RepairRegistry.FLARE_LIGHT)) {
                    return cell;
                }
            }
        }
        return null;
    }

    /** Whether a thrown kit is in the room and has come to rest. */
    public boolean kitLanded() {
        List<ThrownKitEntity> kits = kits();
        return !kits.isEmpty() && kits.getFirst().landed();
    }

    /** The thrown kit in the room, in flight or landed. */
    public List<ThrownKitEntity> kits() {
        // Every test's room is its own 49 blocks wide, so what is within it is this test's.
        return new ArrayList<>(level.getEntities(RepairRegistry.THROWN_KIT, kit -> Math.abs(kit.getX() - x) <= HALF));
    }
}
