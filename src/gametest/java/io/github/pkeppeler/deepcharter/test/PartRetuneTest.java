package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodHeatShield;
import io.github.pkeppeler.deepcharter.pod.PodHeatShieldTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for what #2267 changed about the parts: a pod saved while its parts had other sizes loses nothing, a
 * big cargo bay bears a share of its ore's weight, an engine lifts more without driving as much faster, and the top
 * heat shield soaks a share of a gas blast.
 */
public class PartRetuneTest {
    /** The slots a tier 2 bay had before #2267. */
    private static final int OLD_BAY = 25;

    private static PodEntity pod(GameTestHelper helper, EntityType<PodEntity> type, ComponentTrack track, int tier) {
        PodEntity pod = helper.spawn(type, 2, 2, 2);
        CharterId charter = CharterId.random();
        PodComponents.register(pod, charter);
        fit(helper, pod, track, tier);
        return pod;
    }

    private static void fit(GameTestHelper helper, PodEntity pod, ComponentTrack track, int tier) {
        CharterId charter = PodComponents.registration(pod).orElseThrow().owner();
        PodComponents.install(pod, ComponentItems.mint(helper.getLevel().getServer(), track, tier, charter));
    }

    private static PodEntity reload(GameTestHelper helper, PodEntity pod) {
        ServerLevel level = helper.getLevel();
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        CompoundTag tag = output.buildResult();
        EntityType<?> type = pod.getType();
        pod.discard();
        PodEntity loaded = (PodEntity) Objects.requireNonNull(type.create(level, EntitySpawnReason.LOAD), "a pod");
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        level.addFreshEntity(loaded);
        return loaded;
    }

    /** A hold that held 25 in a bay that now takes 14: all of it stays, shows and comes out, and nothing goes in. */
    @GameTest
    public void aHoldOverItsBaysNewSizeKeepsAllItHasAndTakesNothingUntilItFits(GameTestHelper helper) {
        PodEntity old = pod(helper, PodRegistry.POD, ComponentTrack.CARGO_BAY, 2);
        int size = PodStats.of(old).cargoSlots();
        expect(helper, size < OLD_BAY, "a tier 2 bay takes %s: this test needs one that shrank", size);
        ItemStack scrap = new ItemStack(
                BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_iron")));
        old.cargo().setAt(old, HoldReason.GEAR, 0, scrap.copy());
        for (int slot = 1; slot < OLD_BAY; slot++) {
            old.cargo().setAt(old, HoldReason.MINED, slot, OreRegistry.stack(OreType.IRONIUM));
        }
        PodEntity pod = reload(helper, old);
        MockPlayer pilot = MockPlayers.join(helper, "retune-hold");
        try {
            expect(helper, pod.cargoUsed() == OLD_BAY, "%s of %s stacks are left", pod.cargoUsed(), OLD_BAY);
            expect(
                    helper,
                    pod.cargo().entries().size() == OLD_BAY - 1,
                    "the terminals see %s ore",
                    pod.cargo().entries().size());
            pilot.teleportTo(helper.getLevel(), pod.position().add(2, 0, 0), 0f, 0f);
            Component line = PodCargo.overLine(OLD_BAY, size);
            expect(
                    helper,
                    line.getContents() instanceof TranslatableContents said
                            && List.of(said.getArgs()).equals(List.of(size, OLD_BAY, OLD_BAY - size + 1)),
                    "a hold of %s in a bay of %s says %s",
                    OLD_BAY,
                    size,
                    line);
            PodMenu.open(pilot.player(), pod);
            expect(helper, pilot.player().containerMenu instanceof PodMenu, "the pod screen did not open");
            PodMenu menu = (PodMenu) pilot.player().containerMenu;
            menu.broadcastChanges();
            long shown = IntStream.range(0, PodMenu.HOLD_WINDOW)
                    .filter(slot -> menu.holdSlot(slot).isActive()
                            && !menu.holdSlot(slot).getItem().isEmpty())
                    .count();
            expect(helper, shown == OLD_BAY, "the pod screen shows %s of %s stacks", shown, OLD_BAY);
            expect(
                    helper,
                    !menu.holdSlot(0).mayPlace(scrap),
                    "more scrap goes onto the stack of a hold that is over its size");
            for (int slot : List.of(0, OLD_BAY + 1)) {
                Component why = menu.holdSlot(slot).rule().refusal(scrap).orElseThrow();
                expect(helper, why.equals(line), "hold slot %s refuses with %s, not %s", slot, why, line);
            }
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            expect(helper, pod.cargoUsed() == OLD_BAY, "the drill put ore in a hold over its size");
            ItemStack left = pod.cargo().tryAddScrap(pod, HoldReason.MINED, scrap.copy());
            expect(helper, left.getCount() == 1, "the drill put scrap in a hold over its size");
            for (int slot = OLD_BAY - 1; slot >= size - 1; slot--) {
                ItemStack out = pod.cargo().removeAt(pod, HoldReason.GEAR, slot, 1);
                expect(helper, !out.isEmpty(), "the stack in slot %s does not come out", slot);
            }
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            expect(helper, pod.cargoUsed() == size, "a hold that fits again takes no ore");
            helper.succeed();
        } finally {
            pilot.leave();
            pod.discard();
        }
    }

    /** Boarding a pod whose hold is over its bay's size says so, and boarding one whose hold fits says nothing. */
    @GameTest(maxTicks = 60)
    public void boardingAPodWithAHoldOverItsSizeSaysSo(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.POD, ComponentTrack.CARGO_BAY, 2);
        int size = PodStats.of(pod).cargoSlots();
        MockPlayer pilot = MockPlayers.join(helper, "retune-board");
        pilot.teleportTo(helper.getLevel(), pod.position().add(2, 0, 0), 0f, 0f);
        fill(pod, size);
        pod.interact(pilot.player(), InteractionHand.MAIN_HAND, Vec3.ZERO);
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    expect(helper, pilot.player().getVehicle() == pod, "the pilot is not aboard");
                    expect(helper, overLines(pilot) == 0, "a full hold that fits is said to be over its size");
                    pilot.player().stopRiding();
                    fill(pod, OLD_BAY);
                    pod.interact(pilot.player(), InteractionHand.MAIN_HAND, Vec3.ZERO);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    long said = overLines(pilot);
                    pilot.leave();
                    pod.discard();
                    expect(helper, said == 1, "boarding should say once that the hold is over its size, not %s", said);
                })
                .thenSucceed();
    }

    private static void fill(PodEntity pod, int stacks) {
        for (int slot = 0; slot < stacks; slot++) {
            pod.cargo().setAt(pod, HoldReason.MINED, slot, OreRegistry.stack(OreType.IRONIUM));
        }
    }

    private static long overLines(MockPlayer pilot) {
        return pilot.actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("deepcharter.pod.screen.refusal.hold_over"))
                .count();
    }

    /** Hull points and fuel in a part whose size changed stay as they were saved. */
    @GameTest
    public void aTankAndAHullOfAnotherSizeLoseNothing(GameTestHelper helper) {
        PodEntity old = pod(helper, PodRegistry.PROSPECTOR, ComponentTrack.HULL, 3);
        fit(helper, old, ComponentTrack.FUEL_TANK, 3);
        // A full tier 3 hull and a tank at three quarters, as they were before #2267.
        old.setHull(500f);
        old.setFuel(75f);
        PodEntity pod = reload(helper, old);
        try {
            expect(helper, pod.hull() == 500f, "the hull was 500 and is %s", pod.hull());
            expect(helper, pod.fuel() == 75f, "the gauge was at 75%% and is at %s", pod.fuel());
            float litres = pod.fuel() / 100f * PodStats.of(pod).tankLitres();
            expect(helper, litres >= 0.75f * 22f, "the tank held 16.5 L and holds %s", litres);
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    /** From tier 3 the bay's frame bears part of its ore's weight: when it is fitted, and after a save and a load. */
    @GameTest
    public void aBigBayBearsAShareOfItsOresWeight(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.BADGER, ComponentTrack.CARGO_BAY, 2);
        try {
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.PLATINIUM));
            float whole = OreType.PLATINIUM.mass();
            expect(helper, pod.cargoMass() == whole, "in a tier 2 bay %s of ore weighs %s", whole, pod.cargoMass());
            for (int tier = 3; tier <= 4; tier++) {
                fit(helper, pod, ComponentTrack.CARGO_BAY, tier);
                float share = UpgradeTuning.DEFAULT.oreWeightShare(tier);
                expect(helper, share < 1f, "a tier %s bay bears none of the weight", tier);
                expectMass(helper, pod, whole * share);
                pod = reload(helper, pod);
                expectMass(helper, pod, whole * share);
            }
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    private static void expectMass(GameTestHelper helper, PodEntity pod, float mass) {
        expect(helper, Math.abs(pod.cargoMass() - mass) < 1e-4f, "the ore weighs %s, not %s", pod.cargoMass(), mass);
    }

    /** An engine that lifts over three times as much drives a quarter faster and no more. */
    @GameTest
    public void aStrongEngineLiftsMuchMoreAndDrivesALittleFaster(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.BADGER, ComponentTrack.ENGINE, 4);
        try {
            PodStats stats = PodStats.of(pod);
            float lift = stats.enginePower() / PodStats.base().enginePower();
            float speed = stats.horizontalSpeed() / PodStats.base().horizontalSpeed();
            expect(helper, lift > 3f, "a tier 4 engine lifts %s times the stock one", lift);
            expect(helper, speed > 1f && speed < 1.3f, "a tier 4 engine drives %s times as fast", speed);
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    /** The tier 3 heat shield soaks half of a gas blast with its bricks; with none left, and below tier 3, none. */
    @GameTest
    public void theTopHeatShieldSoaksHalfAGasBlastWhileItHasBricks(GameTestHelper helper) {
        PodEntity pod = pod(helper, PodRegistry.PROSPECTOR, ComponentTrack.HEAT_SHIELD, 2);
        float blast = 64f;
        try {
            PodLining.modify(pod, state -> LiningStocks.state(0, 10, 0, false, false));
            expect(helper, PodHeatShield.absorbGas(pod, blast) == blast, "a tier 2 shield soaks gas");
            fit(helper, pod, ComponentTrack.HEAT_SHIELD, 3);
            float past = PodHeatShield.absorbGas(pod, blast);
            expect(helper, past == blast / 2, "of a blast of %s, %s gets past a tier 3 shield", blast, past);
            int burned = 10 - PodLining.of(pod).bricks();
            int due = (int)
                    Math.ceil(blast / 2 / PodHeatShieldTuning.DEFAULT.tier(3).hullPerBrick());
            expect(helper, burned == due, "it burned %s bricks, not %s", burned, due);
            PodLining.modify(pod, state -> LiningStocks.state(0, 0, 0, false, false));
            expect(helper, PodHeatShield.absorbGas(pod, blast) == blast, "a shield with no brick soaks gas");
            helper.succeed();
        } finally {
            pod.discard();
        }
    }
}
