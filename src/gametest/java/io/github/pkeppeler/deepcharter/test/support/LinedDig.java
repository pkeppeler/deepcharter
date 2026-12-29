package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A bore with two bends, dug with keys and lined by hand at every resting place, cover and then ring, as the digs of
 * #2781 that leaked were (#2792): down 12, east 9, down 10, south 9, down 5. It then stands for a while and tells what
 * stone lies in it and where lava came in. With {@code roof} the test lays brick in place of lava over the pod as well,
 * which the lining key does not.
 *
 * <p>Only {@code StoneInShaftTest} flies one, when {@code DEEPCHARTER_STONE_DIGS} asks for it, in the columns that its
 * claim in {@link TestSiteTable} covers. The two columns of #2781 belong to that issue's own test: a run there needs
 * a claim of its own, which is not committed.
 */
public final class LinedDig {
    private record Leg(Direction way, int blocks) {}

    private static final List<Leg> LEGS = List.of(
            new Leg(Direction.DOWN, 12),
            new Leg(Direction.EAST, 9),
            new Leg(Direction.DOWN, 10),
            new Leg(Direction.SOUTH, 9),
            new Leg(Direction.DOWN, 5));

    /** Once covers the lava, twice lays the ring too. */
    private static final int PRESSES = Integer.parseInt(System.getenv().getOrDefault("DEEPCHARTER_STONE_PRESSES", "2"));

    private static final int STANDS = 3600;
    private static final int MOST_TICKS = 24_000;

    private final ServerLevel level;
    private final MockPlayer pilot;
    private final String name;
    private final boolean roof;
    private final PodEntity pod;
    private final BoreWalls walls;
    /** The leg each cell of the bore was first entered on. */
    private final Map<BlockPos, Integer> bored = new HashMap<>();

    private int leg;
    private double from = Double.NaN;
    private BlockPos lined = BlockPos.ZERO;
    private int presses;
    private int ticks;
    private int stands;
    private int roofed;
    private String result = "";

    public LinedDig(
            GameTestHelper helper,
            ServerLevel level,
            MockPlayer pilot,
            EntityType<PodEntity> type,
            String name,
            BlockPos start,
            boolean roof) {
        this.level = level;
        this.pilot = pilot;
        this.name = name;
        this.roof = roof;
        this.walls = new BoreWalls(level);
        RoomCarver.carve(level, start.offset(-4, 0, -4), start.offset(4, 24, 4), Blocks.AIR.defaultBlockState());
        for (BlockPos at : BlockPos.betweenClosed(start.offset(-6, -40, -6), start.offset(15, -1, 15))) {
            BlockState state = level.getBlockState(at);
            if (state.is(HazardBlocks.GAS_POCKET) || state.is(HazardBlocks.UNDIGGABLE)) {
                level.setBlock(at, LayerBlocks.SILTSTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        this.pod = TestEntities.create(type, level);
        double middle = pod.chassis().boreWidth() % 2 == 0 ? 0 : 0.5;
        pod.setPos(start.getX() + middle, start.getY(), start.getZ() + middle);
        level.addFreshEntity(pod);
        ScannerPods.fit(level.getServer(), pilot.player(), pod, ComponentTrack.SPOIL_HOPPER, 1);
        // arrived-ok: a server GameTest's mock, sent into chunks the test holds
        pilot.teleportTo(level, pod.position(), 0f, 0f);
        pilot.player().setGameMode(GameType.SURVIVAL);
        expect(helper, pilot.player().startRiding(pod), "the pilot of %s could not board", name);
    }

    /** One tick; true once the dig is done and has stood. */
    public boolean tick() {
        ticks++;
        if (stands > 0) {
            if (--stands == 0) {
                tell();
                return true;
            }
            return false;
        }
        level.getEntitiesOfClass(Mob.class, pod.getBoundingBox().inflate(24)).forEach(Mob::discard);
        pilot.player().setAirSupply(pilot.player().getMaxAirSupply());
        pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
        pod.setHull(pod.maxHull());
        PodLining.modify(pod, state -> state.racking(PodLining.rackSize(pod) - state.bricks()));
        BlockPos.betweenClosedStream(pod.getBoundingBox().deflate(0.01))
                .forEach(at -> bored.putIfAbsent(at.immutable(), leg));
        if (pod.onGround()) {
            walls.remember(pod);
        }
        if (leg == LEGS.size() || ticks > MOST_TICKS) {
            pilot.releaseInput();
            pilot.player().stopRiding();
            pilot.player().setGameMode(GameType.CREATIVE);
            pod.discard();
            stands = STANDS;
            return false;
        }
        pilot.setInput(keys());
        return false;
    }

    private Input keys() {
        if (PodLining.working(pod)) {
            return Input.EMPTY;
        }
        if (pod.onGround() && !pod.blockPosition().equals(lined)) {
            // Lava first, then the whole ring.
            if (presses < PRESSES) {
                presses++;
                PodLining.toggle(pilot.player());
                return Input.EMPTY;
            }
            presses = 0;
            lined = pod.blockPosition();
            if (roof) {
                layRoof();
            }
        }
        Leg now = LEGS.get(leg);
        double along = pod.position().get(now.way().getAxis())
                * now.way().getAxisDirection().getStep();
        from = Double.isNaN(from) ? along : from;
        if (along - from >= now.blocks() - 0.01 && pod.onGround()) {
            leg++;
            from = Double.NaN;
            return Input.EMPTY;
        }
        if (now.way().getAxis().isHorizontal()) {
            pod.setYRot(now.way().toYRot());
            return Inputs.FORWARD;
        }
        return pod.getDeltaMovement().y < -EarlyRunModel.DRIVE_DOWN_SINK
                ? BoreBot.withRotor(Inputs.SPRINT)
                : Inputs.SPRINT;
    }

    private void layRoof() {
        PodFootprint foot = PodFootprint.of(pod);
        int y = foot.feetY() + foot.height();
        for (BlockPos at : BlockPos.betweenClosed(
                foot.lowX(), y, foot.lowZ(), foot.lowX() + foot.width() - 1, y, foot.lowZ() + foot.width() - 1)) {
            if (level.getFluidState(at).is(FluidTags.LAVA) && !bored.containsKey(at)) {
                level.setBlockAndUpdate(at, SlagBrick.BLOCK.defaultBlockState());
                roofed++;
            }
        }
    }

    private void tell() {
        List<String> stones = new ArrayList<>();
        Map<Integer, Integer> legs = new TreeMap<>();
        Map<String, Integer> fluids = new TreeMap<>();
        bored.forEach((at, dugOn) -> {
            BlockState state = level.getBlockState(at);
            if (state.is(Blocks.STONE) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.OBSIDIAN)) {
                stones.add(BoreWalls.idOf(state) + " " + at.toShortString());
                legs.merge(dugOn, 1, Integer::sum);
            }
            if (!state.getFluidState().isEmpty() || state.is(SlagBrick.BLOCK)) {
                fluids.merge(BoreWalls.idOf(state) + " on leg " + dugOn, 1, Integer::sum);
            }
            // Every way in, whether stone stands under it yet or not.
            walls.findLeaks(at, bored::containsKey);
        });
        result = String.format(
                Locale.ROOT,
                "%s%s: %d of 5 legs in %d s, stone %d by leg %s, roof bricks %d, holds %s, foot %s; %s; lava in at %s",
                name,
                roof ? " with its roof laid" : "",
                leg,
                ticks / 20,
                stones.size(),
                legs,
                roofed,
                fluids,
                pod.blockPosition().toShortString(),
                stones,
                walls.leaks().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .map(leak -> leak.getKey().toShortString() + " " + leak.getValue())
                        .toList());
    }

    public String result() {
        return result;
    }

    public Map<BlockPos, String> leaks() {
        return walls.leaks();
    }
}
