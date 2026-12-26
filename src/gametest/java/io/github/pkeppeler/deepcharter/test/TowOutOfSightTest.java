package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.TowCablesProbe;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

/**
 * GameTests for #2590 (ADR 0293): a tow whose ground is not loaded is still known to its tug, which waits for it in the
 * bay, and it comes off its cable once that ground loads if the tug went in the meantime. The far chunk is really
 * unloaded, so what the pod and the tug know of each other comes from what is saved.
 */
public class TowOutOfSightTest {
    /** Blocks up, in open air: the pods hang there without gravity. */
    private static final int HIGH = 200;

    private static final int FAR_X = 172_008;
    private static final int FREED_Z = 172_008;
    private static final int WAITS_Z = 172_328;

    /** Longer than the five seconds a pod with a cut cable waits for its tower to load. */
    private static final int FREED_TICKS = 140;

    /** Longer than the two seconds a tug rests in the bay before it docks. */
    private static final int HELD_TICKS = 60;

    /** The pods a test says are on record, asked by a listener that no other test's pod meets. */
    private static final Set<UUID> RECORDED = ConcurrentHashMap.newKeySet();

    static {
        PodEvents.ON_RECORD.register((server, pod) -> RECORDED.contains(pod));
    }

    /**
     * A tug that docks, one that is lost and one that is taken back while their tows are not loaded: each tow is off
     * its cable once its ground ticks again. The tow of a tug that is still out stays on its own.
     */
    @GameTest(maxTicks = 3 * FarChunks.AWAIT_BUDGET_TICKS + 2 * FREED_TICKS)
    public void aTowWhoseTugWentWhileItWasNotLoadedIsFreedOnceItLoads(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        MinecraftServer server = level.getServer();
        BlockPos far = new BlockPos(FAR_X, HIGH, FREED_Z);
        List<PodEntity> tugs = new ArrayList<>();
        List<UUID> tows = new ArrayList<>();
        boolean[] back = {false};
        whenUnloaded(helper, far, 4, tugs, tows, () -> {
            for (PodEntity tug : tugs) {
                expect(helper, PodTowing.isTowing(tug), "a tug forgot the tow that is not loaded");
            }
            // The fourth stays out of the world, as a tug on ground that is not loaded.
            for (PodEntity tug : tugs.subList(0, 3)) {
                tug.setPos(helper.absoluteVec(new Vec3(2.5, 2, 2.5)));
                level.addFreshEntity(tug);
            }
            PodTug.retire(tugs.get(0), PodReason.TAKEN_BACK);
            tugs.get(1).damageHull(tugs.get(1).maxHull());
            PodTug.takeBack(tugs.get(2));
            TowCablesProbe.afterRestart(server, () -> {
                for (int i = 0; i < 4; i++) {
                    expect(
                            helper,
                            PodTowing.isOnCable(server, tows.get(i)) == (i == 3),
                            "after a restart, tow %s has the wrong cable",
                            i);
                }
            });
            FarChunks.force(helper, level, far.getX() >> 4, far.getZ() >> 4);
            back[0] = true;
        });
        FarChunks.Deadline deadline = FarChunks.deadline();
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (!back[0]) {
                return;
            }
            List<PodEntity> pods = tows.stream()
                    .flatMap(id -> Hangar.podOf(server, id).stream())
                    .toList();
            deadline.await(helper, level, pods.size() == 4, () -> "only " + pods.size() + " of 4 tows loaded again");
            if (pods.size() < 4 || ++ticks[0] < FREED_TICKS) {
                return;
            }
            List<Boolean> towed = pods.stream().map(PodTowing::isTowed).toList();
            pods.forEach(PodEntity::discard);
            expect(
                    helper,
                    towed.equals(List.of(false, false, false, true)),
                    "docked, lost, taken back and still out: on a cable %s",
                    towed);
            helper.succeed();
        });
    }

    /**
     * A tug in the bay whose tow is not loaded waits as for one that is, and says how far back it was last seen; with
     * the tow given up it docks. It says at no time that it came with nothing in tow while it had one.
     */
    @GameTest(maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS + 4 * HELD_TICKS)
    public void aTugWaitsInTheBayForATowThatIsNotLoaded(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        MinecraftServer server = level.getServer();
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        BlockPos far = new BlockPos(FAR_X, HIGH, WAITS_Z);
        List<PodEntity> tugs = new ArrayList<>();
        List<UUID> tows = new ArrayList<>();
        MockPlayer[] pilot = {null};
        boolean[] ready = {false};
        FarChunks.awaitEntityTicking(helper, level, anchor, () -> ready[0] = true);
        whenUnloaded(helper, far, 1, tugs, tows, () -> {});
        int[] age = {0};
        FarChunks.Deadline bayFree = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            if (!ready[0]
                    || tugs.isEmpty()
                    || Hangar.podOf(server, tows.getFirst()).isPresent()) {
                return;
            }
            PodEntity tug = tugs.getFirst();
            if (age[0] == 0) {
                // The town's bay is every test's: with it full, wait for one of them to end.
                Optional<Vec3> free = Hangar.freeSlot(level, anchor, Chassis.TUG);
                bayFree.await(helper, level, free.isPresent(), () -> "the bay has no free place for a tug");
                if (free.isEmpty()) {
                    return;
                }
                Vec3 slot = free.get();
                age[0]++;
                tug.setPos(slot);
                level.addFreshEntity(tug);
                PodTug.markLaunched(tug);
                pilot[0] = MockPlayers.join(server, "tug-far-tow", level, slot);
                TestCleanups.onFinish(helper, pilot[0]::leave);
                expect(helper, pilot[0].player().startRiding(tug, true, false), "the pilot boards the tug");
                return;
            }
            if (++age[0] < HELD_TICKS) {
                expect(helper, !tug.isRemoved(), "the tug docked without its tow");
                return;
            }
            if (age[0] == HELD_TICKS) {
                long blocks = Math.round(tug.position().distanceTo(Vec3.atBottomCenterOf(far)));
                expect(
                        helper,
                        blocksSaid(pilot[0]).equals(List.of(blocks)),
                        "the pilot read %s blocks back, not once %s",
                        blocksSaid(pilot[0]),
                        blocks);
                expect(
                        helper,
                        PodTowing.refusal(tug, tug(level)).isPresent(),
                        "a tug with a tow far off could hook another");
                PodTowing.letGo(server, tows.getFirst());
                return;
            }
            expect(helper, age[0] < 3 * HELD_TICKS, "the tug did not dock once its tow was given up");
            if (tug.isRemoved()) {
                helper.succeed();
            }
        });
    }

    /**
     * What an older build saved: a pod on a cable to a tug that is gone, with no line of the cable anywhere, is freed.
     * One whose tug is on record as out keeps it, though that tug is not loaded either.
     */
    @GameTest(maxTicks = FREED_TICKS + 40)
    public void aPodSavedOnACableToAGoneTugIsFreed(GameTestHelper helper) {
        PodEntity orphan = helper.spawn(PodRegistry.POD, new Vec3(2.5, 2, 2.5));
        PodEntity waiting = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 5.5));
        UUID out = UUID.randomUUID();
        RECORDED.add(out);
        TestCleanups.onFinish(helper, () -> RECORDED.remove(out));
        savedOnACableTo(orphan, UUID.randomUUID());
        savedOnACableTo(waiting, out);
        MinecraftServer server = helper.getLevel().getServer();
        expect(helper, !PodTowing.isOnCable(server, orphan.getUUID()), "the cable to a gone tug leads to a pod");
        helper.runAfterDelay(FREED_TICKS, () -> {
            expect(helper, !PodTowing.isTowed(orphan), "the pod is still on the cable to a gone tug");
            expect(helper, PodTowing.isTowed(waiting), "the pod came off the cable of a tug that is out");
            expect(helper, TowCablesProbe.holds(server, waiting.getUUID()), "its cable was not put on record");
            orphan.discard();
            waiting.discard();
            helper.succeed();
        });
    }

    /** A line of a pod that is not where it should be, on ground that ticks, does not hold a tug for ever. */
    @GameTest
    public void aLineWhosePodIsNotThereIsDropped(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(2.5, 2, 2.5));
        UUID nobody = UUID.randomUUID();
        TowCablesProbe.put(
                server, nobody, tug.getUUID(), GlobalPos.of(helper.getLevel().dimension(), tug.blockPosition()));
        boolean towing = PodTowing.isTowing(tug);
        tug.discard();
        expect(helper, !towing && !TowCablesProbe.holds(server, nobody), "a tug tows a pod that is not there");
        helper.succeed();
    }

    /** With cables this build cannot read nothing throws, and a tug still knows the tow that is loaded. */
    @GameTest
    public void unreadableCablesLeaveTheLoadedTowKnown(GameTestHelper helper) {
        PodEntity tug = helper.spawn(PodRegistry.TUG, new Vec3(2.5, 2, 2.5));
        PodEntity towed = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 2.5));
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("hook", () -> PodTowing.attach(tug, towed));
        paths.put("ask", () -> {
            boolean towing = PodTowing.isTowing(tug);
            towed.setPos(towed.position().add(0, 40, 0));
            Optional<PodTowing.FarTow> far = PodTowing.farTow(tug);
            towed.setPos(towed.position().add(0, -40, 0));
            if (!towing || far.isEmpty()) {
                throw failure(helper, "the tug forgot its loaded tow: %s, %s", towing, far);
            }
        });
        paths.put("tick", towed::tick);
        paths.put("let go", () -> PodTowing.releaseTowed(tug));
        TowCablesProbe.unreadable(helper, paths);
        boolean free = !PodTowing.isTowed(towed);
        tug.discard();
        towed.discard();
        expect(helper, free, "the released tow is still on its cable");
        helper.succeed();
    }

    /**
     * Hooks {@code count} Moles at {@code far} to a tug each, then lets the chunk unload and runs {@code then}. The
     * tugs are not in the world: a tug that is would pull its tow in.
     */
    private static void whenUnloaded(
            GameTestHelper helper, BlockPos far, int count, List<PodEntity> tugs, List<UUID> tows, Runnable then) {
        ServerLevel level = overworld(helper);
        int chunkX = far.getX() >> 4;
        int chunkZ = far.getZ() >> 4;
        FarChunks.Deadline[] by = {null};
        boolean[] unloaded = {false};
        FarChunks.awaitEntityTicking(helper, level, far, () -> {
            for (int i = 0; i < count; i++) {
                PodEntity towed = TestEntities.create(PodRegistry.POD, level);
                towed.setNoGravity(true);
                towed.setPos(Vec3.atBottomCenterOf(far));
                level.addFreshEntity(towed);
                PodEntity tug = tug(level);
                tug.setPos(towed.position());
                PodTowing.attach(tug, towed);
                tugs.add(tug);
                tows.add(towed.getUUID());
            }
            FarChunks.release(helper, level, chunkX, chunkZ);
            by[0] = FarChunks.deadline();
        });
        TestTicks.each(helper, () -> {
            if (unloaded[0] || by[0] == null || !by[0].awaitUnloaded(helper, level, chunkX, chunkZ)) {
                return;
            }
            unloaded[0] = true;
            for (UUID id : tows) {
                expect(helper, Hangar.podOf(level.getServer(), id).isEmpty(), "a tow is loaded on unloaded ground");
            }
            then.run();
        });
    }

    private static PodEntity tug(ServerLevel level) {
        EntityType<PodEntity> type = PodRegistry.TUG;
        return TestEntities.create(type, level);
    }

    private static void savedOnACableTo(PodEntity pod, UUID tower) {
        Versioned.modifyOrThrow(pod, PodTowing.STATE, state -> new PodTowing.State(Optional.of(tower)));
    }

    /** The blocks back in each line about a stuck tow the pilot read. */
    private static List<Object> blocksSaid(MockPlayer pilot) {
        return pilot.actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("deepcharter.hangar.tug_tow_stuck"))
                .map(line -> ((TranslatableContents) line.getContents()).getArgs()[0])
                .toList();
    }

    private static ServerLevel overworld(GameTestHelper helper) {
        return helper.getLevel().getServer().overworld();
    }
}
