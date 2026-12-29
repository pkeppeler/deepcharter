package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.FuseBox;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the fuse box (#2206), what a drilled fuse looks like. The two that drill with a real pod are
 * in a batch of their own, so that no other test turns the Brickworks' fuse up while they run. The others do their
 * work in one tick on records of their own, with the Pay Office standing in for a second building with a place.
 */
public class FuseBoxTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1000;
    private static final int Z = 3400;
    /** Rows of Stone Benches the pod bores through before the Deep Claim. */
    private static final int ABOVE = 2;
    /** Rows of the Deep Claim by which the fuse must be in the pack. */
    private static final int BY_ROW = 2;

    private static final Building SECOND = Building.PAY_OFFICE;

    @GameTest(maxTicks = MAX_TICKS, environment = "deepcharter-test:fuse_box")
    public void aStraightDownPilotHasTheFuseAsTheDrillEntersTheDeepClaim(GameTestHelper helper) {
        drillDown(helper, 9800, "fuse-finder", ItemStack.EMPTY);
    }

    @GameTest(maxTicks = MAX_TICKS, environment = "deepcharter-test:fuse_box_holder")
    public void aPilotWhoAlreadyHasTheFuseIsShownNoBox(GameTestHelper helper) {
        drillDown(helper, 9864, "fuse-holder", new ItemStack(Building.BRICKWORKS.fuse()));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void aBoxServesASecondBuildingAndLosesNothingLeftBehind(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 2);
        int top = TestLayers.zoneSpan(CampaignBands.ofLayer(2), 0).high();
        int floor = top - 4;
        int x = 9930;
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos at = new BlockPos(x, floor, Z);
        FarChunks.awaitEntityTicking(helper, level, at, () -> {
            RoomCarver.carve(level, x - 4, x + 4, floor - 4, floor + 6, Z - 4, Z + 4, Blocks.STONE);
            RoomCarver.carve(level, x - 1, x, floor, floor + 3, Z - 1, Z, Blocks.AIR);
            MockPlayer pilot = MockPlayers.join(helper, "fuse-leaver");
            WorldData.swap(server)
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .with(FuseFinds.TYPE, new FuseFinds())
                    .run(() -> leftBehind(helper, level, pilot, x, floor));
            // The mock reads its chat on its own tick.
            helper.runAfterDelay(3, () -> {
                expect(helper, freeASlot(pilot) == 1, "a full pack is told once, got %s", freeASlot(pilot));
                helper.succeed();
            });
        });
    }

    private static void leftBehind(GameTestHelper helper, ServerLevel level, MockPlayer pilot, int x, int floor) {
        MockPlayer other = MockPlayers.join(helper, "fuse-passer");
        pilot.player().setGameMode(GameType.SURVIVAL);
        other.player().setGameMode(GameType.SURVIVAL);
        pilot.teleportTo(level, new Vec3(x, floor, Z), 0, 0);
        other.teleportTo(level, new Vec3(x, floor + 2, Z), 0, 0);
        Function<Building, Optional<FuseFinds.Where>> places =
                building -> building == SECOND ? Optional.of(new FuseFinds.Where.Dig(2, 0)) : Optional.empty();
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(x, floor, Z);
        level.addFreshEntity(pod);
        try {
            expect(helper, pilot.player().startRiding(pod), "the pilot mounts");

            pilot.player().setGameMode(GameType.CREATIVE);
            FuseBox.bored(pod, places);
            expect(helper, boxes(level, x, floor - 4) == 0, "a creative pilot is shown no box");
            pilot.player().setGameMode(GameType.SURVIVAL);

            fill(pilot);
            FuseBox.bored(pod, places);
            FuseBox.bored(pod, places);
            expect(helper, boxes(level, x, floor - 4) == 0, "a pilot with no free slot is shown no box");
            pilot.player().getInventory().clearContent();

            FuseBox.bored(pod, places);
            BlockPos first = box(helper, level, x, floor);
            expect(
                    helper,
                    level.getBlockState(first).getValue(FuseBox.BUILDING) == SECOND,
                    "the box holds the second building's fuse");
            expect(helper, FuseFinds.isDue(server(helper), SECOND), "a box uncovered has turned nothing up");

            // The pilot's pack is full: the box stays, its fuse still due.
            fill(pilot);
            FuseBox.bored(pod, places);
            expect(helper, level.getBlockState(first).is(FuseBox.BLOCK), "a full pack leaves the box");
            expect(helper, FuseFinds.isDue(server(helper), SECOND), "and its fuse due");

            // The pilot drives off and gets out: the box stays, and another player takes its fuse.
            pilot.player().stopRiding();
            level.getBlockState(first)
                    .useWithoutItem(
                            level,
                            other.player(),
                            new BlockHitResult(Vec3.atCenterOf(first), Direction.UP, first, false));
            expect(helper, fuses(other) == 1, "anyone may take a box left behind, got %s", fuses(other));
            expect(
                    helper,
                    level.getBlockState(first).is(Blocks.STONE),
                    "and the wall holds rock where the box was, got %s",
                    level.getBlockState(first));
            expect(helper, !FuseFinds.isDue(server(helper), SECOND), "the fuse has turned up");

            // Turned up: no more boxes, and one left over is empty.
            pilot.player().getInventory().clearContent();
            expect(helper, pilot.player().startRiding(pod), "the pilot mounts again");
            FuseBox.bored(pod, places);
            expect(helper, boxes(level, x, floor - 4) == 0, "no box once the fuse has turned up");
            level.setBlockAndUpdate(first, FuseBox.BLOCK.defaultBlockState().setValue(FuseBox.BUILDING, SECOND));
            FuseBox.bored(pod, places);
            expect(helper, fuses(pilot) == 0, "a box left over is empty");
            expect(helper, boxes(level, x, floor - 4) == 0, "and goes");
        } finally {
            pod.discard();
        }
    }

    private static void fill(MockPlayer mock) {
        for (int slot = 0;
                slot < mock.player().getInventory().getNonEquipmentItems().size();
                slot++) {
            mock.player().getInventory().setItem(slot, new ItemStack(Items.STICK, 64));
        }
    }

    private static long freeASlot(MockPlayer mock) {
        return mock.chatMessages().stream()
                .filter(message -> message.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("deepcharter.pod.fuse_box.free_a_slot"))
                .count();
    }

    /** A drill going sideways in the zone of a fuse that is due uncovers nothing: the box is a down bore's. */
    @GameTest(maxTicks = MAX_TICKS, environment = "deepcharter-test:fuse_box_sideways_due")
    public void aSidewaysBoreInADueZoneUncoversNothing(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int floor = TestLayers.zoneSpan(CampaignBands.ofLayer(1), 2).high() - 6;
        int x = 10020;
        RoomCarver.carve(level, x - 4, x + 4, floor - 4, floor - 1, Z - 4, Z + 4, Blocks.STONE);
        RoomCarver.carve(level, x - 4, x + 4, floor, floor + 6, Z - 4, Z + 4, Blocks.AIR);
        RoomCarver.carve(level, x + 1, x + 3, floor, floor + 5, Z - 3, Z + 2, Blocks.STONE);
        // Rock beside the pod too: a box could stand there, so only the sideways direction keeps one out.
        RoomCarver.carve(level, x - 1, x, floor, floor + 3, Z + 1, Z + 1, Blocks.STONE);
        MockPlayer pilot = MockPlayers.join(helper, "fuse-sideways");
        pilot.player().setGameMode(GameType.SURVIVAL);
        pilot.teleportTo(level, new Vec3(x, floor, Z), -90f, 0f);
        PodEntity[] pods = new PodEntity[1];
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(x, floor, Z), () -> {
            FuseFinds.get(helper.getLevel().getServer()).forget(Building.BRICKWORKS);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(x, floor, Z);
            pod.setYRot(-90f);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod)) {
                throw failure(helper, "the pilot could not mount the pod");
            }
            pilot.setInput(FORWARD);
            pods[0] = pod;
        });
        TestTicks.each(helper, () -> {
            if (pods[0] == null
                    || !level.getBlockState(new BlockPos(x + 1, floor, Z)).isAir()) {
                return;
            }
            expect(helper, boxes(level, x, floor - 4) == 0, "a sideways bore shows no box");
            pods[0].discard();
            helper.succeed();
        });
    }

    /** The wares made of brick say the Brickworks is shut, and say nothing once it has power. */
    @GameTest
    public void theBrickWaresSayTheyNeedTheBrickworks(GameTestHelper helper) {
        UpgradeView shut = new UpgradeView(
                Optional.empty(), false, List.of(new UpgradeView.Fuse(Building.BRICKWORKS.id(), false)));
        UpgradeView awake = new UpgradeView(Optional.empty(), false, List.of());
        for (ComponentTrack track : ComponentTrack.values()) {
            boolean needs = track == ComponentTrack.SPOIL_HOPPER
                    || track == ComponentTrack.BRICK_RACK
                    || track == ComponentTrack.LINER
                    || track == ComponentTrack.HEAT_SHIELD;
            expect(
                    helper,
                    shut.shutBuildingFor(track).isPresent() == needs,
                    "%s with the Brickworks shut: %s",
                    track,
                    shut.shutBuildingFor(track));
            expect(helper, awake.shutBuildingFor(track).isEmpty(), "%s with it awake needs nothing", track);
        }
        helper.succeed();
    }

    /** A transmission of the zone waits near its top while the building is shut, the fuse taken or not. */
    @GameTest
    public void theZonesTransmissionWaitsForTheFuse(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int top = TestLayers.zoneSpan(CampaignBands.ofLayer(1), 2).high();
        MinecraftServer server = helper.getLevel().getServer();
        Identifier t10 = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t10");
        MockPlayer mock = MockPlayers.join(helper, "fuse-listener");
        mock.teleportTo(level, new Vec3(10040, top, Z), 0, 0);
        WorldData.swap(server)
                .with(CharterData.TYPE, new CharterData())
                .with(TransmissionData.TYPE, new TransmissionData())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, new FuseFinds())
                .run(() -> {
                    expect(
                            helper,
                            Charters.found(server, mock.player().getUUID(), "Listeners")
                                    .isEmpty(),
                            "founding");
                    CharterId charter = Charters.charterOfOrThrow(
                                    server, mock.player().getUUID())
                            .orElseThrow()
                            .id();
                    TransmissionTriggers.pollZones(server);
                    expect(
                            helper,
                            !TransmissionData.get(server)
                                    .progress(charter)
                                    .fired()
                                    .contains(t10),
                            "held while the fuse is in the rock");
                    FuseFinds.collect(mock.player(), Building.BRICKWORKS);
                    TransmissionTriggers.pollZones(server);
                    expect(
                            helper,
                            !TransmissionData.get(server)
                                    .progress(charter)
                                    .fired()
                                    .contains(t10),
                            "still held where the fuse was taken");
                    mock.teleportTo(level, new Vec3(10040, top - 8, Z), 0, 0);
                    TransmissionTriggers.pollZones(server);
                    expect(
                            helper,
                            TransmissionData.get(server)
                                    .progress(charter)
                                    .fired()
                                    .contains(t10),
                            "sent a few rows further down");
                });
        helper.succeed();
    }

    /** A crew caught up (#2752) while a member is at a fuse box: what lies above is filed, the box's zone waits. */
    @GameTest
    public void theCatchUpWaitsBehindAHeldDepth(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int top = TestLayers.zoneSpan(CampaignBands.ofLayer(1), 2).high();
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "fuse-caught");
        mock.teleportTo(level, new Vec3(10040, top, Z), 0, 0);
        WorldData.swap(server)
                .with(CharterData.TYPE, new CharterData())
                .with(TransmissionData.TYPE, new TransmissionData())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, new FuseFinds())
                .run(() -> {
                    expect(
                            helper,
                            Charters.found(server, mock.player().getUUID(), "Caught")
                                    .isEmpty(),
                            "founding");
                    CharterId charter = Charters.charterOfOrThrow(
                                    server, mock.player().getUUID())
                            .orElseThrow()
                            .id();
                    Charters.recordDeepestPoint(server, charter, 2000);
                    TransmissionTriggers.pollZones(server);
                    List<Identifier> fired =
                            TransmissionData.get(server).progress(charter).fired();
                    expect(
                            helper,
                            fired.contains(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t09")),
                            "what lies above the box's zone is caught up: %s",
                            fired);
                    for (String waiting : new String[] {"t10", "t11", "t33"}) {
                        expect(
                                helper,
                                !fired.contains(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, waiting)),
                                "%s waits behind the held depth: %s",
                                waiting,
                                fired);
                    }
                });
        helper.succeed();
    }

    /** A box in the slab a down bore cuts costs no tick and no second pass: the fuse is taken and every cell is air. */
    @GameTest(maxTicks = MAX_TICKS, environment = "deepcharter-test:fuse_box_down")
    public void aBoxInADownSlabIsBoredInOnePassLikeRock(GameTestHelper helper) {
        boxInASlab(helper, 9960, Direction.DOWN, SPRINT, "fuse-down");
    }

    @GameTest(maxTicks = MAX_TICKS, environment = "deepcharter-test:fuse_box_side")
    public void aBoxInASidewaysSlabIsBoredInOnePassLikeRock(GameTestHelper helper) {
        boxInASlab(helper, 9990, Direction.EAST, FORWARD, "fuse-side");
    }

    /**
     * Two Moles drill side by side, one into plain rock and one into a slab with a box in it, in layer 2, where no
     * drill turns a fuse up. The box holds {@link #SECOND}'s fuse, which its pilot then has.
     */
    private static void boxInASlab(GameTestHelper helper, int x, Direction direction, Input input, String name) {
        ServerLevel level = TestLayers.level(helper, 2);
        int floor = TestLayers.zoneSpan(CampaignBands.ofLayer(2), 0).high() - 6;
        int[] columns = {x, x + 12};
        for (int column : columns) {
            RoomCarver.carve(level, column - 4, column + 4, floor - 4, floor - 1, Z - 4, Z + 4, Blocks.STONE);
            RoomCarver.carve(level, column - 4, column + 4, floor, floor + 6, Z - 4, Z + 4, Blocks.AIR);
        }
        // The slab each bores: under the pod, or the face of a wall it stands against.
        List<List<BlockPos>> slabs = new ArrayList<>();
        for (int column : columns) {
            List<BlockPos> slab = new ArrayList<>();
            for (int a = 0; a < 2; a++) {
                for (int b = 0; b < 2; b++) {
                    slab.add(
                            direction == Direction.DOWN
                                    ? new BlockPos(column - 1 + a, floor - 1, Z - 1 + b)
                                    : new BlockPos(column + 1, floor + a, Z - 1 + b));
                }
            }
            if (direction != Direction.DOWN) {
                RoomCarver.carve(level, column + 1, column + 3, floor, floor + 5, Z - 3, Z + 2, Blocks.STONE);
            }
            slabs.add(slab);
        }
        BlockPos box = slabs.get(1).getFirst();
        level.setBlockAndUpdate(box, FuseBox.BLOCK.defaultBlockState().setValue(FuseBox.BUILDING, SECOND));
        List<MockPlayer> pilots = new ArrayList<>();
        PodEntity[] pods = new PodEntity[2];
        for (int i = 0; i < 2; i++) {
            MockPlayer pilot = MockPlayers.join(helper, name + i);
            pilot.player().setGameMode(GameType.SURVIVAL);
            pilot.teleportTo(level, new Vec3(columns[i], floor, Z), -90f, 0f);
            pilots.add(pilot);
        }
        // The two stand in two chunks: a pod in one that does not tick entities never drills (#2506).
        List<BlockPos> stands = List.of(new BlockPos(columns[0], floor, Z), new BlockPos(columns[1], floor, Z));
        FarChunks.awaitAllEntityTicking(helper, level, stands, () -> {
            FuseFinds.get(helper.getLevel().getServer()).forget(SECOND);
            for (int i = 0; i < 2; i++) {
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(columns[i], floor, Z);
                pod.setYRot(-90f);
                level.addFreshEntity(pod);
                if (!pilots.get(i).player().startRiding(pod)) {
                    throw failure(helper, "the pilot could not mount the pod");
                }
                pilots.get(i).setInput(input);
                pods[i] = pod;
            }
        });
        int[] started = {-1, -1};
        int[] took = {-1, -1};
        TestTicks.each(helper, () -> {
            for (int i = 0; i < 2; i++) {
                if (pods[i] == null || took[i] >= 0) {
                    continue;
                }
                if (started[i] < 0 && pods[i].drilling()) {
                    started[i] = pods[i].tickCount;
                }
                long air = slabs.get(i).stream()
                        .filter(pos -> level.getBlockState(pos).isAir())
                        .count();
                if (air == 4) {
                    took[i] = pods[i].tickCount - started[i];
                    pilots.get(i).releaseInput();
                } else if (air > 0) {
                    throw failure(helper, "a slab was bored in part: %s of 4 cells air", air);
                }
            }
            if (took[0] >= 0 && took[1] >= 0) {
                expect(helper, took[0] == took[1], "a box slows no bore: rock %s ticks, box %s", took[0], took[1]);
                expect(helper, fuses(pilots.get(1)) == 1, "the pilot who drilled the box has its fuse");
                for (PodEntity pod : pods) {
                    pod.discard();
                }
                helper.succeed();
            }
        });
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static int fuses(MockPlayer mock) {
        return mock.player().getInventory().countItem(SECOND.fuse());
    }

    private static void drillDown(GameTestHelper helper, int x, String name, ItemStack held) {
        ServerLevel level = TestLayers.level(helper, 1);
        int deepTop = TestLayers.zoneSpan(CampaignBands.ofLayer(1), 2).high();
        int floor = deepTop + 1 + ABOVE;
        RoomCarver.carve(level, x - 4, x + 3, deepTop - 8, floor - 1, Z - 4, Z + 4, Blocks.STONE);
        RoomCarver.carve(level, x - 4, x + 3, floor, floor + 6, Z - 4, Z + 4, Blocks.AIR);
        boolean fresh = held.isEmpty();
        MockPlayer pilot = MockPlayers.join(helper, name);
        pilot.player().setGameMode(GameType.SURVIVAL);
        Vec3 at = new Vec3(x, floor, Z + 1);
        pilot.teleportTo(level, at, 0f, 0f);
        PodEntity[] pods = new PodEntity[1];
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(at), () -> {
            // Tests of earlier batches bore the Deep Claim too, and may have turned the fuse up.
            FuseFinds.get(helper.getLevel().getServer()).forget(Building.BRICKWORKS);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(at);
            level.addFreshEntity(pod);
            if (!held.isEmpty()) {
                pilot.player().getInventory().add(held);
            }
            if (!pilot.player().startRiding(pod)) {
                throw failure(helper, "the pilot could not mount the pod");
            }
            pilot.setInput(SPRINT);
            pods[0] = pod;
        });
        boolean[] boxSeen = {false};
        TestTicks.each(helper, () -> {
            PodEntity pod = pods[0];
            if (pod == null) {
                return;
            }
            boolean box = boxes(level, x, deepTop - 8) > 0;
            boxSeen[0] |= box;
            boolean fuse = pilot.player().getInventory().contains(stack -> stack.is(Building.BRICKWORKS.fuse()));
            if (fresh && box && pod.getY() > deepTop + 1.5) {
                throw failure(helper, "a box above the Deep Claim, pod at %s", pod.position());
            }
            // The floor of the pod's bore: BY_ROW rows into the Deep Claim.
            if (pod.onGround() && pod.getY() <= deepTop + 1 - BY_ROW - 1 + 0.1) {
                if (fresh && !(fuse && boxSeen[0])) {
                    throw failure(helper, "rows %s in: box seen %s, fuse in the pack %s", BY_ROW, boxSeen[0], fuse);
                }
                if (!fresh && boxSeen[0]) {
                    throw failure(helper, "a pilot who has the fuse was shown a box");
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    private static BlockPos box(GameTestHelper helper, ServerLevel level, int x, int floor) {
        for (BlockPos pos : BlockPos.betweenClosed(x - 4, floor - 4, Z - 4, x + 4, floor + 8, Z + 4)) {
            if (level.getBlockState(pos).is(FuseBox.BLOCK)) {
                return pos.immutable();
            }
        }
        throw failure(helper, "no box was uncovered");
    }

    /** The boxes round the column {@code x}, from {@code low} up twenty rows. */
    private static int boxes(ServerLevel level, int x, int low) {
        int found = 0;
        for (BlockPos pos : BlockPos.betweenClosed(x - 4, low, Z - 4, x + 4, low + 20, Z + 4)) {
            if (level.getBlockState(pos).is(FuseBox.BLOCK)) {
                found++;
            }
        }
        return found;
    }
}
