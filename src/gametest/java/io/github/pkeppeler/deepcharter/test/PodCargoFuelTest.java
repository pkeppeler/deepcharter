package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SecondSeat;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Server GameTests for pod cargo, lift and fuel. */
public class PodCargoFuelTest {
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 1);
    private static final int FLOOR_RADIUS = 3;
    private static final float SOUTH = 0f;

    private static final PodTuning.Cargo CARGO = PodTuning.DEFAULT.cargo();
    private static final PodTuning.Fuel FUEL = PodTuning.DEFAULT.fuel();
    // Independent of the formula: power 100 * gravity 0.08 / thrust 0.16.
    private static final float TAKEOFF_MASS_LIMIT = 50f;
    private static final float FULL_FUEL = PodTuning.DEFAULT.shell().fullFuel();

    private static void fillFloor(GameTestHelper helper, Block block) {
        for (int x = -FLOOR_RADIUS; x <= FLOOR_RADIUS; x++) {
            for (int z = -FLOOR_RADIUS; z <= FLOOR_RADIUS; z++) {
                helper.setBlock(new BlockPos(x + FLOOR_RADIUS, FLOOR_Y, z + FLOOR_RADIUS), block);
            }
        }
    }

    private static PodEntity spawnPod(GameTestHelper helper, double height) {
        fillFloor(helper, Blocks.STONE);
        return helper.spawn(PodRegistry.POD, new Vec3(FLOOR_RADIUS + 0.5, FLOOR_Y + 1 + height, FLOOR_RADIUS + 0.5));
    }

    private static MockPlayer seatPilot(GameTestHelper helper, PodEntity pod) {
        return seatPilot(helper, pod, "cargo-pilot");
    }

    private static MockPlayer seatPilot(GameTestHelper helper, PodEntity pod, String name) {
        MockPlayer pilot = MockPlayers.join(helper, name);
        pilot.teleportTo(helper.getLevel(), pod.position(), SOUTH, 0f);
        if (!pilot.player().startRiding(pod)) {
            throw failure(helper, "the pilot could not mount the pod");
        }
        return pilot;
    }

    private static void cleanUp(GameTestHelper helper, PodEntity pod, @Nullable MockPlayer pilot) {
        if (pilot != null) {
            pilot.leave();
        }
        pod.discard();
        fillFloor(helper, Blocks.AIR);
    }

    private static float expectedPercentPerTick(float litresPerSecond) {
        return litresPerSecond / 20f / FUEL.tankLitres() * 100f;
    }

    private static InteractionResult useOnPod(MockPlayer player, PodEntity pod) {
        return UseEntity.on(player.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    @GameTest
    public void bayHoldsSevenOreAndRefusesTheEighth(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            for (int i = 0; i < CARGO.slots(); i++) {
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 1f);
            }
            if (CARGO.slots() != 7 || pod.cargoUsed() != 7) {
                throw failure(
                        helper,
                        "the bay should have 7 slots, all used, got %s slots and %s used",
                        CARGO.slots(),
                        pod.cargoUsed());
            }
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM), 1f);
            if (pod.cargo().count(OreType.GOLDIUM) != 0) {
                throw failure(helper, "a full bay must refuse another ore");
            }
            if (pod.cargoUsed() != 7
                    || pod.cargoMass() != 7f
                    || pod.cargo().entries().size() != 7) {
                throw failure(
                        helper,
                        "a refused ore must change nothing, got used %s mass %s",
                        pod.cargoUsed(),
                        pod.cargoMass());
            }
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    @GameTest
    public void everyOreAddsItsMass(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 3f);
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), 30f);
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.BRONZIUM));
            float expected = 3f + 30f + OreType.BRONZIUM.mass();
            if (pod.cargoMass() != expected || pod.cargoUsed() != 3) {
                throw failure(
                        helper,
                        "mass should be %s over 3 slots, got %s over %s",
                        expected,
                        pod.cargoMass(),
                        pod.cargoUsed());
            }
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    @GameTest(maxTicks = 60)
    public void massExactlyAtTheLimitCannotLift(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 0);
        MockPlayer pilot = seatPilot(helper, pod);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), TAKEOFF_MASS_LIMIT);
        double startY = pod.getY();
        pilot.setInput(JUMP);
        helper.runAfterDelay(20, () -> {
            try {
                if (pod.getY() - startY > 1e-6) {
                    throw failure(helper, "a pod at exactly the limit should not lift, rose %s", pod.getY() - startY);
                }
                helper.succeed();
            } finally {
                cleanUp(helper, pod, pilot);
            }
        });
    }

    private static ValueInput inputOf(ServerLevel level, CompoundTag tag) {
        return TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag);
    }

    private static CompoundTag savedPod(ServerLevel level, PodEntity pod) {
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        return output.buildResult();
    }

    @GameTest
    public void loadDerivesTheCountsFromTheEntries(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        PodEntity copy = helper.spawn(PodRegistry.POD, 4, 2, 2);
        try {
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 4f);
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM), 6f);
            CompoundTag tag = savedPod(level, pod);
            // Stale or tampered counts from an older format must not matter.
            tag.putInt("cargo_used", 7);
            tag.putFloat("cargo_mass", 999f);
            copy.cargo().load(inputOf(level, tag), copy);
            if (copy.cargoUsed() != 2 || copy.cargoMass() != 10f) {
                throw failure(
                        helper,
                        "counts should derive from the 2 entries as 2/10, got %s/%s",
                        copy.cargoUsed(),
                        copy.cargoMass());
            }
            helper.succeed();
        } finally {
            pod.discard();
            copy.discard();
        }
    }

    @GameTest
    public void loadFailsLoudWithoutCargoKey(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            CompoundTag tag = savedPod(level, pod);
            tag.remove("cargo");
            try {
                pod.cargo().load(inputOf(level, tag), pod);
            } catch (IllegalStateException expected) {
                helper.succeed();
                return;
            }
            throw failure(helper, "loading a save with no cargo key should throw");
        } finally {
            pod.discard();
        }
    }

    @GameTest
    public void loadKeepsMoreThanSevenEntriesAndTheBayRefusesMore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        try {
            for (int i = 0; i < CARGO.slots(); i++) {
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 1f);
            }
            CompoundTag tag = savedPod(level, pod);
            ListTag list = tag.getListOrEmpty("cargo");
            CompoundTag extra = (CompoundTag) list.getFirst().copy();
            extra.putInt("slot", CARGO.slots());
            list.add(extra);
            // The bay's size is a stat that other features change (PodStats), so a load does not judge it.
            pod.cargo().load(inputOf(level, tag), pod);
            if (pod.cargoUsed() != CARGO.slots() + 1 || HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM), 1f)) {
                throw failure(
                        helper,
                        "8 ore should load into a 7-slot bay, which then refuses more, got %s used",
                        pod.cargoUsed());
            }
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    @GameTest
    public void anotherPodsEntryPointAndBadMassAreRefused(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        PodEntity other = helper.spawn(PodRegistry.POD, 4, 2, 2);
        try {
            boolean crossed = false;
            try {
                pod.cargo().tryAdd(other, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 1f);
            } catch (IllegalArgumentException expected) {
                crossed = true;
            }
            boolean nan = false;
            try {
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), Float.NaN);
            } catch (IllegalArgumentException expected) {
                nan = true;
            }
            if (!crossed || !nan || pod.cargoUsed() != 0 || other.cargoUsed() != 0) {
                throw failure(
                        helper,
                        "a foreign pod and a NaN mass must both throw and change nothing, crossed %s nan %s",
                        crossed,
                        nan);
            }
            helper.succeed();
        } finally {
            pod.discard();
            other.discard();
        }
    }

    private static CommandSourceStack source(MockPlayer player, LevelBasedPermissionSet permissions) {
        return player.player().createCommandSourceStack().withPermission(permissions);
    }

    @GameTest
    public void dumpCommandFailsWhenNotRidingAPod(GameTestHelper helper) {
        MockPlayer player = MockPlayers.join(helper, "walker");
        try {
            int result = helper.getLevel()
                    .getServer()
                    .getCommands()
                    .getDispatcher()
                    .execute("deepcharter pod dump", source(player, LevelBasedPermissionSet.GAMEMASTER));
            if (result != 0) {
                throw failure(helper, "dump with no pod should fail with 0, got %s", result);
            }
            helper.succeed();
        } catch (CommandSyntaxException e) {
            throw failure(helper, "dump should be allowed for an op: %s", String.valueOf(e.getMessage()));
        } finally {
            player.leave();
        }
    }

    @GameTest(maxTicks = 80)
    public void dumpCommandEmptiesCargoAndRestoresLift(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 0);
        MockPlayer pilot = seatPilot(helper, pod);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), TAKEOFF_MASS_LIMIT + 10f);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), 1f);
        try {
            int result = helper.getLevel()
                    .getServer()
                    .getCommands()
                    .getDispatcher()
                    .execute("deepcharter pod dump", source(pilot, LevelBasedPermissionSet.GAMEMASTER));
            if (result != 2 || pod.cargoUsed() != 0 || pod.cargoMass() != 0f) {
                throw failure(
                        helper,
                        "dump should empty 2 ore, got %s, left %s/%s",
                        result,
                        pod.cargoUsed(),
                        pod.cargoMass());
            }
        } catch (CommandSyntaxException e) {
            cleanUp(helper, pod, pilot);
            throw failure(helper, "dump should be allowed for an op: %s", String.valueOf(e.getMessage()));
        }
        double startY = pod.getY();
        pilot.setInput(JUMP);
        helper.runAfterDelay(15, () -> {
            try {
                if (pod.getY() - startY < 1.0) {
                    throw failure(helper, "after the dump command the pod should lift, rose %s", pod.getY() - startY);
                }
                helper.succeed();
            } finally {
                cleanUp(helper, pod, pilot);
            }
        });
    }

    @GameTest
    public void dumpCommandRefusesANonOp(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer pilot = seatPilot(helper, pod);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 1f);
        try {
            boolean refused = false;
            try {
                helper.getLevel()
                        .getServer()
                        .getCommands()
                        .getDispatcher()
                        .execute(
                                "deepcharter pod dump",
                                source(pilot, LevelBasedPermissionSet.forLevel(PermissionLevel.ALL)));
            } catch (CommandSyntaxException expected) {
                refused = true;
            }
            if (!refused || pod.cargoUsed() != 1) {
                throw failure(
                        helper,
                        "a non-op must be refused and the cargo kept, refused %s used %s",
                        refused,
                        pod.cargoUsed());
            }
            helper.succeed();
        } finally {
            pilot.leave();
            pod.discard();
        }
    }

    @GameTest
    public void spawnCommandIsOpOnly(GameTestHelper helper) {
        MockPlayer player = MockPlayers.join(helper, "spawner");
        try {
            var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
            boolean refused = false;
            try {
                dispatcher.execute(
                        "deepcharter pod spawn", source(player, LevelBasedPermissionSet.forLevel(PermissionLevel.ALL)));
            } catch (CommandSyntaxException expected) {
                refused = true;
            }
            int result =
                    dispatcher.execute("deepcharter pod spawn", source(player, LevelBasedPermissionSet.GAMEMASTER));
            if (!refused || result != 1) {
                throw failure(
                        helper,
                        "spawn must be refused to a non-op (%s) and run for an op (result %s)",
                        refused,
                        result);
            }
            helper.succeed();
        } catch (CommandSyntaxException e) {
            throw failure(helper, "spawn should be allowed for an op: %s", String.valueOf(e.getMessage()));
        } finally {
            player.leave();
        }
    }

    @GameTest
    public void creativeRefuelKeepsTheCoal(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "creative-refueler");
        try {
            player.player().setGameMode(GameType.CREATIVE);
            pod.setFuel(30f);
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL, 3));
            useOnPod(player, pod);
            int left = player.player().getItemInHand(InteractionHand.MAIN_HAND).getCount();
            if (pod.fuel() <= 30f || left != 3) {
                throw failure(
                        helper,
                        "a creative refuel should add fuel and keep the coal, fuel %s left %s",
                        pod.fuel(),
                        left);
            }
            helper.succeed();
        } finally {
            player.leave();
            pod.discard();
        }
    }

    @GameTest(maxTicks = 80)
    public void overloadedPodCannotLiftAndDumpingRestoresLift(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 0);
        MockPlayer pilot = seatPilot(helper, pod);
        // Past the limit but under the engine power: the rotor spins (flying) yet the pod cannot climb.
        float each = (TAKEOFF_MASS_LIMIT + 10f) / 2;
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), each);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), each);
        double startY = pod.getY();
        pilot.setInput(JUMP);
        helper.runAfterDelay(15, () -> {
            if (pod.getY() - startY > 1e-6) {
                cleanUp(helper, pod, pilot);
                throw failure(helper, "an overloaded pod should not lift, rose %s", pod.getY() - startY);
            }
            int dumped = pod.cargo().dump(pod, HoldReason.DUMPED);
            if (dumped != 2 || pod.cargoUsed() != 0 || pod.cargoMass() != 0f) {
                cleanUp(helper, pod, pilot);
                throw failure(
                        helper,
                        "dump should empty 2 ore, dumped %s, left %s/%s",
                        dumped,
                        pod.cargoUsed(),
                        pod.cargoMass());
            }
            helper.runAfterDelay(15, () -> {
                try {
                    if (pod.getY() - startY < 1.0 || !pod.flying()) {
                        throw failure(
                                helper,
                                "after dumping the pod should lift, rose %s, flying %s",
                                pod.getY() - startY,
                                pod.flying());
                    }
                    helper.succeed();
                } finally {
                    cleanUp(helper, pod, pilot);
                }
            });
        });
    }

    @GameTest(maxTicks = 80)
    public void justUnderTheLimitStillLifts(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 0);
        MockPlayer pilot = seatPilot(helper, pod);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), TAKEOFF_MASS_LIMIT - 10f);
        double startY = pod.getY();
        pilot.setInput(JUMP);
        helper.runAfterDelay(40, () -> {
            try {
                if (pod.getY() - startY < 0.1) {
                    throw failure(helper, "mass just under the limit should still lift, rose %s", pod.getY() - startY);
                }
                helper.succeed();
            } finally {
                cleanUp(helper, pod, pilot);
            }
        });
    }

    @GameTest
    public void cargoSurvivesSaveAndLoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 3f);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM), 6f);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM), 30f);
        List<PodCargo.Entry> before = List.copyOf(pod.cargo().entries());
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        pod.discard();

        Entity loaded = EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved pod did not load"));
        try {
            if (!(loaded instanceof PodEntity copy)) {
                throw failure(helper, "loaded a %s instead of a pod", loaded);
            }
            if (!copy.cargo().entries().equals(before) || copy.cargoUsed() != 3 || copy.cargoMass() != 39f) {
                throw failure(
                        helper,
                        "cargo did not survive save and load: %s, used %s mass %s",
                        copy.cargo().entries(),
                        copy.cargoUsed(),
                        copy.cargoMass());
            }
            if (copy.cargo().dump(copy, HoldReason.DUMPED) != 3 || copy.cargoUsed() != 0 || copy.cargoMass() != 0f) {
                throw failure(helper, "a loaded bay should dump like a live one");
            }
            helper.succeed();
        } finally {
            loaded.discard();
        }
    }

    @GameTest
    public void drainOrderIsIdleThenMovingThenDrilling(GameTestHelper helper) {
        float idle = PodFuel.drainPercentPerTick(PodStats.base(), PodFuel.Activity.IDLE);
        float moving = PodFuel.drainPercentPerTick(PodStats.base(), PodFuel.Activity.MOVING);
        float drilling = PodFuel.drainPercentPerTick(PodStats.base(), PodFuel.Activity.DRILLING);
        if (!(0f < idle && idle < moving && moving < drilling)) {
            throw failure(helper, "drain should rise idle < moving < drilling, got %s %s %s", idle, moving, drilling);
        }
        if (Math.abs(idle - expectedPercentPerTick(FUEL.idleLitresPerSecond())) > 1e-6
                || Math.abs(drilling - expectedPercentPerTick(FUEL.drillingLitresPerSecond())) > 1e-6) {
            throw failure(
                    helper,
                    "rates should follow the tuning in litres of a %s L tank, got %s and %s",
                    FUEL.tankLitres(),
                    idle,
                    drilling);
        }
        helper.succeed();
    }

    /** A parked pod with nobody aboard burns nothing (#1434); the same pod burns the idle rate once a pilot boards. */
    @GameTest(maxTicks = 120)
    public void aParkedPodBurnsNoFuelUntilSomeoneBoards(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 0);
        int parked = 60;
        int aboard = 10;
        helper.runAfterDelay(parked, () -> {
            if (pod.fuel() != FULL_FUEL) {
                cleanUp(helper, pod, null);
                throw failure(
                        helper,
                        "a pod parked for %s ticks with nobody aboard should keep a full tank, it has %s",
                        parked,
                        pod.fuel());
            }
            MockPlayer pilot = seatPilot(helper, pod);
            helper.runAfterDelay(aboard, () -> {
                try {
                    float burned = FULL_FUEL - pod.fuel();
                    float expected = aboard * expectedPercentPerTick(FUEL.idleLitresPerSecond());
                    if (Math.abs(burned - expected) > expected * 0.25f) {
                        throw failure(
                                helper,
                                "the pod with a pilot aboard should burn the idle rate, about %s over %s ticks, burned"
                                        + " %s",
                                expected,
                                aboard,
                                burned);
                    }
                    helper.succeed();
                } finally {
                    cleanUp(helper, pod, pilot);
                }
            });
        });
    }

    /**
     * A passenger left alone in a two-seat pod after the pilot gets out keeps it burning the idle rate (#1434). Vanilla
     * seats a server-side player ahead of any non-player rider, so a lone passenger always becomes the controller: this
     * pins the case, not the predicate.
     */
    @GameTest(maxTicks = 60)
    public void aPassengerLeftAloneAboardKeepsThePodBurning(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 0);
        SecondSeat.add(pod);
        MockPlayer pilot = seatPilot(helper, pod);
        MockPlayer passenger = seatPilot(helper, pod, "cargo-passenger");
        pilot.player().stopRiding();
        if (pod.getPassengers().size() != 1 || passenger.player().getVehicle() != pod) {
            cleanUp(helper, pod, passenger);
            pilot.leave();
            throw failure(
                    helper, "only the passenger should be aboard once the pilot gets out, got %s", pod.getPassengers());
        }
        float start = pod.fuel();
        int ticks = 10;
        helper.runAfterDelay(ticks, () -> {
            try {
                float burned = start - pod.fuel();
                float expected = ticks * expectedPercentPerTick(FUEL.idleLitresPerSecond());
                if (Math.abs(burned - expected) > expected * 0.25f) {
                    throw failure(
                            helper,
                            "a pod with only a passenger aboard should burn the idle rate, about %s over %s ticks,"
                                    + " burned %s",
                            expected,
                            ticks,
                            burned);
                }
                helper.succeed();
            } finally {
                pilot.leave();
                cleanUp(helper, pod, passenger);
            }
        });
    }

    /** A towed pod with nobody aboard keeps its tank (#1434); its piloted tower burns its own. */
    @GameTest(maxTicks = 60)
    public void aTowedEmptyPodKeepsItsTank(GameTestHelper helper) {
        PodEntity tower = spawnPod(helper, 0);
        PodEntity towed = helper.spawn(PodRegistry.POD, new Vec3(FLOOR_RADIUS + 0.5, FLOOR_Y + 1, FLOOR_RADIUS + 2.4));
        MockPlayer pilot = seatPilot(helper, tower);
        PodTowing.attach(tower, towed);
        int ticks = 20;
        helper.runAfterDelay(ticks, () -> {
            try {
                if (!PodTowing.isTowed(towed) || towed.fuel() != FULL_FUEL) {
                    throw failure(
                            helper,
                            "a towed pod with nobody aboard should keep a full tank over %s ticks, towed %s, it has %s",
                            ticks,
                            PodTowing.isTowed(towed),
                            towed.fuel());
                }
                if (tower.fuel() >= FULL_FUEL) {
                    throw failure(helper, "the piloted tower should burn its own fuel, it has %s", tower.fuel());
                }
                helper.succeed();
            } finally {
                towed.discard();
                cleanUp(helper, tower, pilot);
            }
        });
    }

    @GameTest(maxTicks = 60)
    public void aPilotedPodBurnsFuelIdleAndFasterWhenMoving(GameTestHelper helper) {
        PodEntity idlePod = spawnPod(helper, 0);
        PodEntity movingPod = helper.spawn(PodRegistry.POD, new Vec3(FLOOR_RADIUS + 0.5, FLOOR_Y + 1, 0.5));
        MockPlayer idlePilot = seatPilot(helper, idlePod);
        MockPlayer pilot = seatPilot(helper, movingPod, "cargo-mover");
        pilot.setInput(FORWARD);
        int ticks = 10;
        helper.runAfterDelay(ticks, () -> {
            try {
                float idleBurn = FULL_FUEL - idlePod.fuel();
                float movingBurn = FULL_FUEL - movingPod.fuel();
                float expectedIdle = ticks * expectedPercentPerTick(FUEL.idleLitresPerSecond());
                if (Math.abs(idleBurn - expectedIdle) > expectedIdle * 0.25f) {
                    throw failure(
                            helper,
                            "an idle pod with a pilot aboard should burn about %s over %s ticks, burned %s",
                            expectedIdle,
                            ticks,
                            idleBurn);
                }
                if (movingBurn <= idleBurn) {
                    throw failure(
                            helper,
                            "a moving pod should burn more than an idle one, moving %s idle %s",
                            movingBurn,
                            idleBurn);
                }
                helper.succeed();
            } finally {
                pilot.leave();
                movingPod.discard();
                cleanUp(helper, idlePod, idlePilot);
            }
        });
    }

    private static final int DROP_BLOCKS = 6;
    /**
     * The distance rule charged 10 hull for a 6-block drop; the speed rule (#319) charges about 14, and a braked drop
     * nothing.
     */
    private static final float FREE_DROP_HULL_MIN = 10f;

    private static final float FREE_DROP_HULL_MAX = 18f;
    /** A braked fall holds the rotor on while the pod sinks faster than this, in blocks per tick. */
    private static final double BRAKED_SINK = -0.3;

    private static void dropAndCheckHull(GameTestHelper helper, boolean braked) {
        PodEntity pod = spawnPod(helper, DROP_BLOCKS);
        MockPlayer pilot = seatPilot(helper, pod);
        if (braked) {
            TestTicks.each(helper, () -> pilot.setInput(pod.getDeltaMovement().y < BRAKED_SINK ? JUMP : Input.EMPTY));
        }
        helper.succeedWhen(() -> {
            if (!pod.onGround() || pod.tickCount < 5) {
                throw failure(helper, "the pod has not landed");
            }
            float lost = PodTuning.DEFAULT.shell().fullHull() - pod.hull();
            float min = braked ? 0f : FREE_DROP_HULL_MIN;
            float max = braked ? 0f : FREE_DROP_HULL_MAX;
            if (lost < min || lost > max) {
                throw failure(
                        helper,
                        "a %s fall of %s blocks should cost %s to %s hull, it cost %s",
                        braked ? "braked" : "free",
                        DROP_BLOCKS,
                        min,
                        max,
                        lost);
            }
        });
    }

    @GameTest(maxTicks = 200)
    public void aFreeFallCostsHullByTheSpeedItLandsAt(GameTestHelper helper) {
        dropAndCheckHull(helper, false);
    }

    /** The hull pays for the landing speed, so a pod that brakes with the rotor can drive down a deep shaft (PodHardLandingTest). */
    @GameTest(maxTicks = 200)
    public void aFallBrakedWithTheRotorCostsNoHull(GameTestHelper helper) {
        dropAndCheckHull(helper, true);
    }

    @GameTest
    public void beepThresholdIsTwentyOnePercent(GameTestHelper helper) {
        if (FUEL.lowFuelPercent() != 21f || !PodFuel.isLow(21f) || !PodFuel.isLow(5f) || PodFuel.isLow(21.5f)) {
            throw failure(helper, "low fuel should be 21%% and below, threshold %s", FUEL.lowFuelPercent());
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void emptyTankStrandsThePod(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 0);
        MockPlayer pilot = seatPilot(helper, pod);
        pod.setFuel(0.01f);
        helper.runAfterDelay(10, () -> {
            try {
                if (!pod.stranded() || pod.fuel() != 0f) {
                    throw failure(
                            helper,
                            "an empty pod should be stranded with fuel 0, got stranded %s fuel %s",
                            pod.stranded(),
                            pod.fuel());
                }
                helper.succeed();
            } finally {
                cleanUp(helper, pod, pilot);
            }
        });
    }

    @GameTest(maxTicks = 60)
    public void strandedPodIgnoresInputAndFalls(GameTestHelper helper) {
        PodEntity pod = spawnPod(helper, 6);
        MockPlayer pilot = seatPilot(helper, pod);
        pod.setFuel(0.01f);
        helper.runAfterDelay(5, () -> {
            if (!pod.stranded()) {
                cleanUp(helper, pod, pilot);
                throw failure(helper, "the pod should have run dry by now");
            }
            double startY = pod.getY();
            Vec3 start = pod.position();
            pilot.setInput(FORWARD_JUMP);
            helper.runAfterDelay(6, () -> {
                try {
                    Vec3 now = pod.position();
                    if (now.y >= startY - 0.1
                            || Math.abs(now.x - start.x) > 1e-6
                            || Math.abs(now.z - start.z) > 1e-6
                            || pod.flying()) {
                        throw failure(helper, "a stranded pod should ignore input and fall, from %s to %s", start, now);
                    }
                    helper.succeed();
                } finally {
                    cleanUp(helper, pod, pilot);
                }
            });
        });
    }

    @GameTest
    public void coalRefuelsAndConsumesOne(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "refueler");
        try {
            player.player().setGameMode(GameType.SURVIVAL);
            pod.setFuel(30f);
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL, 3));
            InteractionResult result = useOnPod(player, pod);
            float expected = 30f
                    + (float) PodFuelItems.litresOf(new ItemStack(Items.COAL)).orElseThrow() / FUEL.tankLitres() * 100f;
            int left = player.player().getItemInHand(InteractionHand.MAIN_HAND).getCount();
            if (!result.consumesAction() || Math.abs(pod.fuel() - expected) > 0.5f || left != 2) {
                throw failure(
                        helper,
                        "coal should bring fuel to %s and use one item, got result %s fuel %s left %s",
                        expected,
                        result,
                        pod.fuel(),
                        left);
            }
            helper.succeed();
        } finally {
            player.leave();
            pod.discard();
        }
    }

    @GameTest
    public void charcoalRescuesAStrandedPod(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "rescuer");
        try {
            pod.setFuel(0f);
            pod.setStranded(true);
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CHARCOAL));
            useOnPod(player, pod);
            if (pod.stranded() || pod.fuel() <= 0f) {
                throw failure(
                        helper,
                        "charcoal should restore a stranded pod, got stranded %s fuel %s",
                        pod.stranded(),
                        pod.fuel());
            }
            helper.succeed();
        } finally {
            player.leave();
            pod.discard();
        }
    }

    @GameTest
    public void fullTankAndOtherItemsDoNotRefuel(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 2, 2);
        MockPlayer player = MockPlayers.join(helper, "tinkerer");
        try {
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL, 2));
            InteractionResult full = useOnPod(player, pod);
            pod.setFuel(10f);
            player.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK, 2));
            InteractionResult stick = useOnPod(player, pod);
            if (full.consumesAction()
                    || stick.consumesAction()
                    || pod.fuel() != 10f
                    || player.player().getItemInHand(InteractionHand.MAIN_HAND).getCount() != 2) {
                throw failure(
                        helper,
                        "a full tank or a stick must not refuel, got %s and %s, fuel %s",
                        full,
                        stick,
                        pod.fuel());
            }
            helper.succeed();
        } finally {
            player.leave();
            pod.discard();
        }
    }
}
