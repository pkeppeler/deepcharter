package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.DeepestPoint;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.pad.PadCargo;
import io.github.pkeppeler.deepcharter.pad.PadCountdown;
import io.github.pkeppeler.deepcharter.pad.PadData;
import io.github.pkeppeler.deepcharter.pad.PadDesk;
import io.github.pkeppeler.deepcharter.pad.PadFare;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pad.PadTerminals;
import io.github.pkeppeler.deepcharter.pad.PadTravel;
import io.github.pkeppeler.deepcharter.pad.PadTuning;
import io.github.pkeppeler.deepcharter.pad.PadView;
import io.github.pkeppeler.deepcharter.pod.DrillProof;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the pads (#2208): a plate in a layer 1 outpost pairs with Prosperity, a pilot and pod go both
 * ways for a fare that grows with depth and mass, and a refused trip moves nothing and costs nothing.
 */
public class PadTest {
    static final int Z = 7600;
    static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 200;
    private static final BlockPos PUMP = new BlockPos(-2, 1, -4);
    /** Where the plate goes, from the hall's floor middle: west of the pit, within reach of the pump. */
    static final BlockPos PLATE = new BlockPos(-3, 1, 0);

    record Stage(ServerLevel level, BlockPos floor, MockPlayer mock, CharterId charter) {
        ServerPlayer player() {
            return mock.player();
        }

        MinecraftServer server() {
            return level.getServer();
        }

        BlockPos pump() {
            return floor.offset(PUMP);
        }

        Optional<Charter> crew() {
            return Charters.readableCharterOf(server(), player().getUUID());
        }

        long account() {
            return Charters.findOrThrow(server(), charter).orElseThrow().account();
        }
    }

    static Stage stage(GameTestHelper helper, int x) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos floor =
                new BlockPos(x, TestLayers.band(level, 1).minY() + LayerTuning.DEFAULT.crustThickness() - 1, Z);
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, "padder-" + x);
        mock.player().setGameMode(GameType.SURVIVAL);
        if (Charters.found(
                        server,
                        mock.player().getUUID(),
                        "Pad Test " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        CharterId charter = Charters.charterOfOrThrow(server, mock.player().getUUID())
                .orElseThrow()
                .id();
        Charters.deposit(server, charter, 100_000);
        return new Stage(level, floor, mock, charter);
    }

    /** Runs {@code body} once the hall's chunk ticks, in a world with power, a woken Hoist House and no pads. */
    static void whenReady(GameTestHelper helper, Stage stage, Runnable body) {
        MinecraftServer server = helper.getLevel().getServer();
        FarChunks.awaitEntityTicking(helper, stage.level(), stage.floor(), () -> {
            BuildingPower buildings = new BuildingPower();
            buildings.wake(Building.HOIST_HOUSE, 0);
            WorldData.swap(server)
                    .with(TownPower.TYPE, TownPowers.on())
                    .with(BuildingPower.TYPE, buildings)
                    .with(OutpostData.TYPE, new OutpostData())
                    .with(PadData.TYPE, new PadData())
                    .run(() -> {
                        buildHall(helper, stage);
                        body.run();
                        helper.succeed();
                    });
        });
    }

    /** As {@link #whenReady}, then {@code then} a few ticks later, once the mock has read what it was sent. */
    static void whenReadyThen(GameTestHelper helper, Stage stage, Runnable body, Runnable then) {
        MinecraftServer server = helper.getLevel().getServer();
        FarChunks.awaitEntityTicking(helper, stage.level(), stage.floor(), () -> {
            BuildingPower buildings = new BuildingPower();
            buildings.wake(Building.HOIST_HOUSE, 0);
            WorldData.swap(server)
                    .with(TownPower.TYPE, TownPowers.on())
                    .with(BuildingPower.TYPE, buildings)
                    .with(OutpostData.TYPE, new OutpostData())
                    .with(PadData.TYPE, new PadData())
                    .run(() -> {
                        buildHall(helper, stage);
                        body.run();
                    });
            helper.runAfterDelay(5, () -> {
                then.run();
                helper.succeed();
            });
        });
    }

    static void buildHall(GameTestHelper helper, Stage stage) {
        ServerLevel level = stage.level();
        BlockPos floor = stage.floor();
        RoomCarver.carve(
                level,
                floor.getX() - 8,
                floor.getX() + 8,
                floor.getY() + 1,
                floor.getY() + 16,
                Z - 8,
                Z + 8,
                Blocks.STONE);
        stage.mock().teleportTo(level, Vec3.atBottomCenterOf(floor.above()), 0f, 0f);
        use(stage, new ItemStack(OutpostRegistry.KIT), floor);
        if (!level.getBlockState(stage.pump()).is(TerminalTypes.FUEL_PUMP.block())) {
            throw failure(
                    helper,
                    "the outpost kit should build the hall, the bar says %s",
                    stage.mock().actionBarMessages());
        }
    }

    static void use(Stage stage, ItemStack stack, BlockPos onTopOf) {
        ServerPlayer player = stage.player();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(onTopOf), Direction.UP, onTopOf, false);
        stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }

    static void setPlate(GameTestHelper helper, Stage stage) {
        use(
                stage,
                new ItemStack(PadRegistry.PLATE_ITEM),
                stage.floor().offset(PLATE).below());
        BlockPos at = stage.floor().offset(PLATE);
        if (!stage.level().getBlockState(at).is(PadRegistry.PLATE)) {
            throw failure(
                    helper,
                    "the plate should lie at %s, the bar says %s",
                    at,
                    stage.mock().actionBarMessages());
        }
    }

    /** A pod parked at {@code spot}, its player seated. */
    static PodEntity seat(GameTestHelper helper, Stage stage, ServerLevel level, Vec3 spot) {
        stage.mock().teleportTo(level, spot, 0f, 0f);
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(spot);
        level.addFreshEntity(pod);
        PodComponents.register(pod, stage.charter());
        if (!stage.player().startRiding(pod, true, false)) {
            throw failure(helper, "the player could not board the pod");
        }
        return pod;
    }

    static String key(Optional<Component> said) {
        return said.map(line -> line.getContents() instanceof TranslatableContents contents
                        ? contents.getKey()
                        : line.getString())
                .orElse("nothing: it went");
    }

    static void expectRefusal(GameTestHelper helper, Optional<Component> said, String key, String what) {
        if (!key(said).equals("message.deepcharter.pad." + key)) {
            throw failure(helper, "%s: the pad should say %s, it said %s", what, key, key(said));
        }
    }

    static Optional<Component> home(Stage stage) {
        return PadTravel.send(
                stage.player(), stage.crew(), stage.pump(), 0, stage.charter().value(), OptionalLong.empty());
    }

    static Optional<Component> out(Stage stage, BlockPos townPump) {
        return PadTravel.send(
                stage.player(), stage.crew(), townPump, 1, stage.charter().value(), OptionalLong.empty());
    }

    /** A fuel pump in the town, on a floor of its own inside the test's structure reach. */
    static BlockPos townPump(GameTestHelper helper, ServerLevel town) {
        BlockPos pump = helper.absolutePos(new BlockPos(2, 2, 2));
        townPump(helper, town, pump);
        return pump;
    }

    /** A fuel pump at {@code pump} of {@code town}, on a stone floor, both put back when the test ends. */
    static void townPump(GameTestHelper helper, ServerLevel town, BlockPos pump) {
        AbsoluteWrites.restoreOnFinish(helper);
        for (BlockPos cell : BlockPos.betweenClosed(pump.offset(-4, -1, -4), pump.offset(4, -1, 4))) {
            town.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
        }
        BlockState cabinet = TerminalTypes.FUEL_PUMP
                .block()
                .defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        town.setBlock(pump, cabinet.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER), 2);
        town.setBlock(pump.above(), cabinet.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), 2);
    }

    /** Runs the count of {@code player} to its end, within the tick whose swapped world data the trip reads. */
    static void count(Stage stage, ServerPlayer player) {
        for (int tick = 0; tick < PadTuning.DEFAULT.countTicks(); tick++) {
            PadCountdown.step(stage.server(), player.getUUID());
        }
    }

    static Vec3 onPlate(Stage stage) {
        return Vec3.atBottomCenterOf(stage.floor().offset(PLATE));
    }

    static BlockPos apron(GameTestHelper helper, MinecraftServer server) {
        return Colony.anchor(server, ColonyAnchor.FUEL_PUMP)
                .orElseThrow(() -> failure(helper, "the test world should have its colony"));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotAndPodGoHomeByPadAndPayForTheDepthAndTheMass(GameTestHelper helper) {
        Stage stage = stage(helper, 12000);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            PodEntity pod = seat(helper, stage, stage.level(), onPlate(stage));
            long before = stage.account();
            long fare = PadFare.of(Depth.of(stage.level(), stage.floor().getY() + 1), PadFare.pod(1, 1));
            Optional<Component> said = home(stage);
            if (said.isPresent()) {
                throw failure(helper, "the trip home should go, it said %s", key(said));
            }
            if (stage.account() != before || !stage.player().level().equals(stage.level())) {
                throw failure(helper, "nothing is billed or moved until the count ends");
            }
            count(stage, stage.player());
            PodEntity arrived = stage.player().getVehicle() instanceof PodEntity moved ? moved : null;
            BlockPos pump = apron(helper, stage.server());
            if (arrived == null
                    || !arrived.level().equals(stage.server().overworld())
                    || arrived.blockPosition().distSqr(pump) > 64) {
                throw failure(
                        helper,
                        "the pilot should be in their pod by the apron %s, is at %s",
                        pump,
                        stage.player().position());
            }
            if (before - stage.account() != fare) {
                throw failure(helper, "the trip should cost %d, it cost %d", fare, before - stage.account());
            }
            if (!pod.isRemoved() && pod != arrived) {
                throw failure(helper, "the pod must not be left behind at %s", pod.position());
            }
            arrived.discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void thePressThatStartsACountTellsThePageToClose(GameTestHelper helper) {
        Stage stage = stage(helper, 12500);
        stage.mock().announceChannel(TerminalViewPayload.TYPE);
        int[] views = {0};
        whenReadyThen(
                helper,
                stage,
                () -> {
                    setPlate(helper, stage);
                    seat(helper, stage, stage.level(), onPlate(stage));
                    views[0] =
                            stage.mock().payloadsOf(TerminalViewPayload.class).size();
                    var refused = Terminals.act(stage.player(), stage.pump(), PadTerminals.SEND, new CompoundTag());
                    if (refused.isPresent()) {
                        throw failure(
                                helper, "the pump's PADS press should send the pod home, it said %s", refused.get());
                    }
                },
                () -> {
                    List<TerminalViewPayload> sent = stage.mock().payloadsOf(TerminalViewPayload.class);
                    boolean departing = sent.size() > views[0]
                            && sent.getLast()
                                    .view()
                                    .feature(PadView.class)
                                    .map(PadView::departing)
                                    .orElse(false);
                    if (!departing) {
                        throw failure(helper, "the page should be told to close, got %s", sent);
                    }
                    if (stage.player().getVehicle() != null) {
                        stage.player().getVehicle().discard();
                    }
                });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotGoesOutFromTownOntoThePlate(GameTestHelper helper) {
        Stage stage = stage(helper, 12100);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            ServerLevel town = helper.getLevel();
            BlockPos pump = townPump(helper, town);
            seat(helper, stage, town, Vec3.atBottomCenterOf(pump.offset(0, 0, 2)));
            Optional<Component> said = out(stage, pump);
            if (said.isPresent()) {
                throw failure(helper, "the trip out should go, it said %s", key(said));
            }
            count(stage, stage.player());
            DeepestPoint.poll(stage.server());
            long reached = stage.crew().orElseThrow().deepestPoint();
            if (reached >= Depth.of(stage.level(), stage.floor().getY() + 1)) {
                throw failure(helper, "a pad arrival is no depth the charter reached, it now says %d", reached);
            }
            BlockPos plate = stage.floor().offset(PLATE);
            if (!(stage.player().getVehicle() instanceof PodEntity pod)
                    || !pod.level().equals(stage.level())
                    || pod.blockPosition().distSqr(plate) > 9
                    || !stage.level().noCollision(pod)) {
                throw failure(
                        helper,
                        "the pod should stand by the plate %s, is at %s",
                        plate,
                        stage.player().position());
            }
            pod.discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void nothingMinedRidesThePadsAndARefusalChangesNothing(GameTestHelper helper) {
        Stage stage = stage(helper, 12200);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            PodEntity pod = seat(helper, stage, stage.level(), onPlate(stage));
            Vec3 at = pod.position();
            long before = stage.account();

            pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.IRONIUM));
            expectRefusal(helper, home(stage), "cargo", "ore in the hold");
            pod.cargo().takeAll(pod);

            stage.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            expectRefusal(helper, home(stage), "carries", "ore in the pack");
            stage.player().getInventory().clearContent();

            ItemStack bundle = new ItemStack(net.minecraft.world.item.Items.BUNDLE);
            bundle.set(
                    DataComponents.BUNDLE_CONTENTS,
                    new BundleContents(
                            List.of(ItemStackTemplate.fromNonEmptyStack(OreRegistry.stack(OreType.IRONIUM)))));
            stage.player().getInventory().add(bundle);
            expectRefusal(helper, home(stage), "carries", "ore in a bundle");
            stage.player().getInventory().clearContent();

            stage.player().containerMenu.setCarried(new ItemStack(net.minecraft.world.item.Items.COBBLESTONE));
            expectRefusal(helper, home(stage), "carries", "rock on the cursor");
            stage.player().containerMenu.setCarried(ItemStack.EMPTY);

            if (!pod.position().equals(at) || stage.account() != before) {
                throw failure(
                        helper, "a refused trip must move and cost nothing: %s, %s", pod.position(), stage.account());
            }
            pod.discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aBrokenPlateADarkHoistHouseAndAnEmptyAccountRefuse(GameTestHelper helper) {
        Stage stage = stage(helper, 12300);
        whenReady(helper, stage, () -> {
            stage.mock().teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            expectRefusal(helper, home(stage), "no_plate_home", "no plate set down");
            setPlate(helper, stage);
            stage.mock().teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            WorldData.with(
                    stage.server(),
                    BuildingPower.TYPE,
                    new BuildingPower(),
                    () -> expectRefusal(helper, home(stage), "dark", "a dark Hoist House"));
            long account = stage.account();
            stage.level().removeBlock(stage.floor().offset(PLATE), false);
            expectRefusal(helper, home(stage), "no_plate_home", "a plate broken away");
            if (PadData.get(stage.server()).of(stage.charter(), 1).isPresent()) {
                throw failure(helper, "a plate that is gone should be forgotten");
            }
            if (stage.account() != account) {
                throw failure(helper, "a refused trip must cost nothing");
            }
        });
    }

    @GameTest
    public void theHoistHousesFuseIsInADeepCrateOfTheHollows(GameTestHelper helper) {
        if (!FuseFinds.where(Building.HOIST_HOUSE).equals(Optional.of(new FuseFinds.Where.Crate(3)))) {
            throw failure(helper, "the Hoist House's fuse should be in a layer 3 crate, as its door says");
        }
        helper.succeed();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void movingDamageAndABrokenPlateCallTheCountOffAndBillNothing(GameTestHelper helper) {
        Stage stage = stage(helper, 12800);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            PodEntity pod = seat(helper, stage, stage.level(), onPlate(stage));
            long before = stage.account();
            Vec3 at = pod.position();

            expectCountOff(helper, stage, "moved off", () -> pod.setPos(at.add(1, 0, 0)));
            pod.setPos(at);
            expectCountOff(helper, stage, "hull damage", () -> pod.damageHull(1f));
            expectCountOff(helper, stage, "a rider hurt", () -> stage.player().setHealth(1f));
            expectCountOff(
                    helper,
                    stage,
                    "a broken plate",
                    () -> stage.level().removeBlock(stage.floor().offset(PLATE), false));

            if (stage.account() != before || !pod.level().equals(stage.level()) || pod.isRemoved()) {
                throw failure(helper, "a count called off must bill and move nothing");
            }
            pod.discard();
        });
    }

    private static void expectCountOff(GameTestHelper helper, Stage stage, String what, Runnable spoil) {
        Optional<Component> said = home(stage);
        if (said.isPresent() || !PadCountdown.isCounting(stage.player())) {
            throw failure(helper, "%s: the press should start a count, it said %s", what, key(said));
        }
        PadCountdown.step(stage.server(), stage.player().getUUID());
        spoil.run();
        PadCountdown.step(stage.server(), stage.player().getUUID());
        if (PadCountdown.isCounting(stage.player())) {
            throw failure(helper, "%s should call the count off", what);
        }
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPodOffThePlateIsToldToParkOnIt(GameTestHelper helper) {
        Stage stage = stage(helper, 12900);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            PodEntity pod = seat(
                    helper,
                    stage,
                    stage.level(),
                    Vec3.atBottomCenterOf(stage.floor().offset(1, 1, 2)));
            expectRefusal(helper, home(stage), "park_on_plate", "a pod beside the plate");
            pod.discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aSecondCrewArrivingDoesNotLandInTheFirst(GameTestHelper helper) {
        Stage stage = stage(helper, 12600);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            BlockPos plate = stage.floor().offset(PLATE);
            PodEntity parked = TestEntities.create(PodRegistry.POD, stage.level());
            parked.setPos(Vec3.atBottomCenterOf(plate));
            stage.level().addFreshEntity(parked);
            ServerLevel town = helper.getLevel();
            BlockPos pump = townPump(helper, town);
            seat(helper, stage, town, Vec3.atBottomCenterOf(pump.offset(0, 0, 2)));
            Optional<Component> said = out(stage, pump);
            if (said.isPresent()) {
                throw failure(helper, "the second crew should go, it said %s", key(said));
            }
            count(stage, stage.player());
            if (!(stage.player().getVehicle() instanceof PodEntity arrived)
                    || !arrived.level().equals(stage.level())) {
                throw failure(helper, "the pilot should have gone down in their pod");
            }
            if (arrived.getBoundingBox().intersects(parked.getBoundingBox())) {
                throw failure(helper, "the second pod landed in the first at %s", arrived.position());
            }
            arrived.discard();
            parked.discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aGuestUsesAPadOnlyWhileItsOwnerSharesItsOutposts(GameTestHelper helper) {
        Stage stage = stage(helper, 12700);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            MockPlayer guest = MockPlayers.join(helper, "pad-guest");
            MinecraftServer server = stage.server();
            if (Charters.found(
                            server,
                            guest.player().getUUID(),
                            "Pad Guests " + guest.player().getUUID().toString().substring(0, 8))
                    .isPresent()) {
                throw failure(helper, "founding the guests' charter should succeed");
            }
            CharterId guests = Charters.charterOfOrThrow(server, guest.player().getUUID())
                    .orElseThrow()
                    .id();
            Charters.deposit(server, guests, 10_000);
            guest.teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            expectRefusal(
                    helper,
                    PadTravel.send(
                            guest.player(),
                            Charters.readableCharterOf(server, guest.player().getUUID()),
                            stage.pump(),
                            0,
                            stage.charter().value(),
                            OptionalLong.empty()),
                    "closed",
                    "an unshared outpost");
            Charters.setOutpostsShared(server, stage.player().getUUID(), true);
            long owners = stage.account();
            Optional<Component> said = PadTravel.send(
                    guest.player(),
                    Charters.readableCharterOf(server, guest.player().getUUID()),
                    stage.pump(),
                    0,
                    stage.charter().value(),
                    OptionalLong.empty());
            if (said.isPresent()) {
                throw failure(helper, "a guest of a shared outpost should go, it said %s", key(said));
            }
            count(stage, guest.player());
            if (stage.account() != owners
                    || Charters.findOrThrow(server, guests).orElseThrow().account() >= 10_000) {
                throw failure(helper, "the guest pays their own fare");
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void onePlateToAHallAndOnlyInTheHall(GameTestHelper helper) {
        Stage stage = stage(helper, 12400);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            ItemStack second = new ItemStack(PadRegistry.PLATE_ITEM);
            use(stage, second, stage.floor().offset(0, 0, -2));
            if (second.isEmpty()
                    || stage.level()
                            .getBlockState(stage.floor().offset(0, 1, -2))
                            .is(PadRegistry.PLATE)) {
                throw failure(helper, "a hall takes one plate");
            }
            ItemStack outside = new ItemStack(PadRegistry.PLATE_ITEM);
            BlockPos beyond = stage.floor().offset(7, 0, 0);
            stage.level().removeBlock(beyond.above(), false);
            stage.mock()
                    .teleportTo(
                            stage.level(), Vec3.atBottomCenterOf(stage.floor().above()), 0f, 0f);
            use(stage, outside, beyond);
            if (outside.isEmpty()) {
                throw failure(helper, "a plate goes only inside the hall");
            }
        });
    }

    /** One way to be refused: how to set it up, the line it gets, and how to put it right. */
    private record Case(String what, String key, Runnable spoil, Runnable mend) {}

    @GameTest(maxTicks = MAX_TICKS)
    public void everyRefusalSaysWhyAndMovesAndBillsNothing(GameTestHelper helper) {
        Stage stage = stage(helper, 13000);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            PodEntity pod = seat(helper, stage, stage.level(), onPlate(stage));
            PodEntity other = TestEntities.create(PodRegistry.POD, stage.level());
            other.setPos(onPlate(stage).add(2, 0, 2));
            stage.level().addFreshEntity(other);
            ServerPlayer player = stage.player();
            Vec3 at = pod.position();
            long before = stage.account();

            List<Case> cases = new ArrayList<>();
            cases.add(new Case(
                    "strongbox",
                    "strongbox",
                    () -> pod.setAttached(
                            PodStrongbox.STATE,
                            Versioned.of(new PodStrongbox(List.of(
                                    new ItemStack(Items.STICK), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)))),
                    () -> pod.removeAttached(PodStrongbox.STATE)));
            cases.add(new Case(
                    "spoil",
                    "spoil",
                    () -> pod.setAttached(PodLining.STATE, Versioned.of(PodLining.State.EMPTY.withSpoil(3))),
                    () -> pod.removeAttached(PodLining.STATE)));
            cases.add(
                    new Case("tow cable", "towing", () -> PodTowing.attach(pod, other), () -> PodTowing.detach(other)));
            cases.add(new Case(
                    "unreadable hold",
                    "cargo_unreadable",
                    () -> UnreadableChecks.makeUnreadable(pod, PodStrongbox.STATE),
                    () -> pod.removeAttached(PodStrongbox.STATE)));
            cases.add(carried(player, "a find", FindRegistry.stack(Find.values()[0])));
            cases.add(carried(player, "our own mined tag", new ItemStack(Items.COBBLESTONE)));
            ItemStack bundle = new ItemStack(Items.BUNDLE);
            bundle.set(
                    DataComponents.BUNDLE_CONTENTS,
                    new BundleContents(
                            List.of(ItemStackTemplate.fromNonEmptyStack(OreRegistry.stack(OreType.IRONIUM)))));
            ItemStack box = new ItemStack(Items.SHULKER_BOX);
            box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(bundle)));
            cases.add(carried(player, "a bundle in a box", box));

            for (Case one : cases) {
                one.spoil().run();
                expect(helper, home(stage), one.key(), one.what());
                one.mend().run();
            }
            if (!pod.position().equals(at) || stage.account() != before || PadCountdown.isCounting(player)) {
                throw failure(helper, "a refused press must move, bill and count nothing");
            }
            expect(helper, sendAs(stage, player, stage.floor().offset(8, 1, 0)), "not_parked", "a far terminal");
            Charters.spend(stage.server(), stage.charter(), stage.account());
            expect(helper, home(stage), "cannot_pay_fare", "an empty account, in a pod");
            other.damageHull(10_000f);
            if (!PadCargo.refusal(other).equals(Optional.of("wreck"))) {
                throw failure(helper, "a wreck should not go by pad, got %s", PadCargo.refusal(other));
            }
            pod.discard();
            other.discard();
        });
    }

    private static Case carried(ServerPlayer player, String what, ItemStack stack) {
        return new Case(
                what,
                "carries",
                () -> player.getInventory().add(stack.copy()),
                () -> player.getInventory().clearContent());
    }

    private static Optional<Component> sendAs(Stage stage, ServerPlayer player, BlockPos pump) {
        return PadTravel.send(
                player,
                Charters.readableCharterOf(stage.server(), player.getUUID()),
                pump,
                0,
                stage.charter().value(),
                OptionalLong.empty());
    }

    private static void expect(GameTestHelper helper, Optional<Component> said, String key, String what) {
        if (!key(said).equals("message.deepcharter.pad." + key)) {
            throw failure(helper, "%s: the pad should say %s, it said %s", what, key, key(said));
        }
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aRiderWithOreInACraftingGridAndAPassengerWhoIsNotPilot(GameTestHelper helper) {
        Stage stage = stage(helper, 13100);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, stage.level());
            pod.setPos(onPlate(stage));
            stage.level().addFreshEntity(pod);
            stage.mock().teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            io.github.pkeppeler.deepcharter.pod.PodComponents.register(pod, stage.charter());
            MockPlayer guest = MockPlayers.join(helper, "pad-passenger");
            Charters.signOn(stage.server(), guest.player().getUUID(), stage.charter())
                    .ifPresent(refusal -> {
                        throw failure(helper, "the passenger should sign on: %s", refusal);
                    });
            guest.teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            if (!stage.player().startRiding(pod, true, false) || !guest.player().startRiding(pod, true, false)) {
                throw failure(helper, "both should board the Prospector");
            }
            ServerPlayer rider = guest.player();
            expect(helper, sendAs(stage, rider, stage.pump()), "not_pilot", "a passenger pressing");

            rider.openMenu(new SimpleMenuProvider(
                    (id, inventory, who) ->
                            new CraftingMenu(id, inventory, ContainerLevelAccess.create(stage.level(), stage.pump())),
                    Component.literal("bench")));
            rider.containerMenu.getSlot(1).set(OreRegistry.stack(OreType.IRONIUM));
            expect(helper, home(stage), "carries", "ore in a rider's crafting grid");
            rider.getInventory().clearContent();

            long before = stage.account();
            Optional<Component> said = home(stage);
            if (said.isPresent()) {
                throw failure(helper, "the two should go, it said %s", key(said));
            }
            // A second press starts the count again: still one trip and one fare.
            home(stage);
            count(stage, stage.player());
            long fare = PadFare.of(Depth.of(stage.level(), stage.floor().getY() + 1), PadFare.pod(2, 2));
            if (before - stage.account() != fare) {
                throw failure(helper, "one trip costs %d, it cost %d", fare, before - stage.account());
            }
            if (rider.getVehicle() == null
                    || rider.getVehicle() != stage.player().getVehicle()) {
                throw failure(helper, "the passenger should keep their seat through the trip");
            }
            rider.getVehicle().discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPersonOnFootGoesHomeOnDebtAndAChangedFareIsRefused(GameTestHelper helper) {
        Stage stage = stage(helper, 13200);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            stage.mock().teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            expect(
                    helper,
                    PadTravel.send(
                            stage.player(),
                            stage.crew(),
                            stage.pump(),
                            0,
                            stage.charter().value(),
                            OptionalLong.of(1)),
                    "fare_changed",
                    "a stale fare on the button");
            Charters.spend(stage.server(), stage.charter(), stage.account());
            Optional<Component> said = home(stage);
            if (said.isPresent()) {
                throw failure(helper, "a person with an empty account should still get home: %s", key(said));
            }
            count(stage, stage.player());
            long debt = Charters.findOrThrow(stage.server(), stage.charter())
                    .orElseThrow()
                    .debt();
            if (debt <= 0 || stage.player().level().equals(stage.level())) {
                throw failure(helper, "the fare should be on the debt and the person home, debt %d", debt);
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void thePlateOutlastsADugFloorRefusesThePitAndNoDrillTakesIt(GameTestHelper helper) {
        Stage stage = stage(helper, 13300);
        whenReady(helper, stage, () -> {
            ItemStack overPit = new ItemStack(PadRegistry.PLATE_ITEM);
            use(stage, overPit, stage.floor().offset(1, 0, 0));
            if (overPit.isEmpty()) {
                throw failure(helper, "a plate must not go over the drill pit");
            }
            setPlate(helper, stage);
            BlockPos plate = stage.floor().offset(PLATE);
            BlockState state = stage.level().getBlockState(plate);
            if (!(state.getBlock() instanceof DrillProof proof) || !proof.drillProof(stage.level(), plate)) {
                throw failure(helper, "no drill takes the plate");
            }
            stage.level().setBlockAndUpdate(plate.below(), Blocks.AIR.defaultBlockState());
            if (!stage.level().getBlockState(plate).is(PadRegistry.PLATE)) {
                throw failure(helper, "a dug floor must not take the plate");
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theDeskSellsOnlyAPlateThatCouldBeSetDown(GameTestHelper helper) {
        Stage stage = stage(helper, 13400);
        whenReady(helper, stage, () -> {
            desk(helper, stage, Optional.empty(), "an outpost with no plate");
            stage.player().getInventory().add(new ItemStack(PadRegistry.PLATE_ITEM));
            desk(helper, stage, Optional.of("carried"), "a plate in the pack");
            stage.player().getInventory().clearContent();
            for (int slot = 0; slot < 36; slot++) {
                stage.player().getInventory().setItem(slot, new ItemStack(Items.STICK));
            }
            desk(helper, stage, Optional.of("pack_full"), "a full pack");
            stage.player().getInventory().clearContent();
            BlockPos counter = stage.floor().offset(3, 1, 3);
            stage.level().setBlock(counter, PadRegistry.HOIST_HOUSE.block().defaultBlockState(), Block.UPDATE_CLIENTS);
            stage.mock().teleportTo(stage.level(), Vec3.atBottomCenterOf(counter.offset(-1, 0, 0)), 0f, 0f);
            long before = stage.account();
            var refused = Terminals.act(stage.player(), counter, PadTerminals.BUY_PLATE, new CompoundTag());
            if (refused.isPresent()
                    || before - stage.account() != PadTuning.DEFAULT.platePrice()
                    || !stage.player().getInventory().contains(stack -> stack.is(PadRegistry.PLATE_ITEM))) {
                throw failure(helper, "a plate costs its price and lands in the pack, got %s", refused);
            }
            stage.player().getInventory().clearContent();
            setPlate(helper, stage);
            desk(helper, stage, Optional.of("all_plated"), "a plate in every hall");
            WorldData.with(
                    stage.server(),
                    io.github.pkeppeler.deepcharter.outpost.OutpostData.TYPE,
                    new io.github.pkeppeler.deepcharter.outpost.OutpostData(),
                    () -> desk(helper, stage, Optional.of("no_outpost"), "no outpost"));
            UnreadableChecks.assertSavedDataNoThrow(
                    helper,
                    "pads",
                    stage.server(),
                    PadData.TYPE,
                    Map.of(
                            "the press",
                            () -> expect(helper, home(stage), "unreadable", "unreadable pads"),
                            "the desk",
                            () -> desk(helper, stage, Optional.of("unreadable"), "unreadable pads")));
            if (PadTuning.DEFAULT.platePrice() <= 0) {
                throw failure(helper, "a plate costs money");
            }
        });
    }

    private static void desk(GameTestHelper helper, Stage stage, Optional<String> why, String what) {
        Optional<String> said =
                PadDesk.refusal(stage.server(), stage.player(), stage.crew().orElseThrow());
        if (!said.equals(why)) {
            throw failure(helper, "%s: the desk should answer %s, it answered %s", what, why, said);
        }
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void noTownAFullApronAClosedCharterAndADormantOwnerRefuse(GameTestHelper helper) {
        Stage stage = stage(helper, 13500);
        whenReady(helper, stage, () -> {
            setPlate(helper, stage);
            stage.mock().teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            MinecraftServer server = stage.server();
            WorldData.with(
                    server,
                    ColonySite.TYPE,
                    new ColonySite(),
                    () -> expect(helper, home(stage), "dark", "no colony, so no Hoist House"));

            ServerLevel town = server.overworld();
            BlockPos apron = apron(helper, server);
            Map<BlockPos, BlockState> was = new java.util.LinkedHashMap<>();
            for (BlockPos cell : BlockPos.betweenClosed(apron.offset(-6, 0, -6), apron.offset(6, 0, 6))) {
                was.put(cell.immutable(), town.getBlockState(cell));
                town.setBlock(
                        cell, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            expect(helper, home(stage), "apron_full", "a walled apron");
            was.forEach((cell, state) -> town.setBlock(cell, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));

            MockPlayer guest = MockPlayers.join(helper, "pad-closed");
            if (Charters.found(
                            server,
                            guest.player().getUUID(),
                            "Pad Closed " + guest.player().getUUID().toString().substring(0, 8))
                    .isPresent()) {
                throw failure(helper, "founding the guests' charter should succeed");
            }
            CharterId guests = Charters.charterOfOrThrow(server, guest.player().getUUID())
                    .orElseThrow()
                    .id();
            Charters.deposit(server, guests, 10_000);
            guest.teleportTo(stage.level(), onPlate(stage), 0f, 0f);
            expect(helper, sendAs(stage, guest.player(), stage.pump()), "closed", "another charter's plate");
            Charters.setOutpostsShared(server, stage.player().getUUID(), true);
            Charters.setOutpostsShared(server, stage.player().getUUID(), false);
            expect(helper, sendAs(stage, guest.player(), stage.pump()), "closed", "sharing switched off");
            Charters.setOutpostsShared(server, stage.player().getUUID(), true);
            Charters.leave(server, stage.player().getUUID());
            expect(helper, sendAs(stage, guest.player(), stage.pump()), "closed", "a dormant owner's plate");
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aTripWithinTheCampaignLevelArrivesAndSaysSoToThePilot(GameTestHelper helper) {
        Stage stage = stage(helper, 13600);
        whenReadyThen(
                helper,
                stage,
                () -> {
                    setPlate(helper, stage);
                    // The campaign world is one level: the town's pump and the plate are two heights of it.
                    int surface =
                            TestLayers.band(stage.level(), TestLayers.SURFACE).minY();
                    BlockPos pump = stage.floor().atY(surface + 128).offset(8, 0, 0);
                    townPump(helper, stage.level(), pump);
                    seat(helper, stage, stage.level(), Vec3.atBottomCenterOf(pump.offset(0, 0, 2)));
                    Optional<Component> said = out(stage, pump);
                    if (said.isPresent()) {
                        throw failure(helper, "the trip should go, it said %s", key(said));
                    }
                    count(stage, stage.player());
                    if (!(stage.player().getVehicle() instanceof PodEntity arrived)
                            || arrived.blockPosition().distSqr(stage.floor().offset(PLATE)) > 9) {
                        throw failure(helper, "the pilot should be in their pod by the plate");
                    }
                },
                () -> {
                    boolean told = stage.mock().actionBarMessages().stream()
                            .anyMatch(line -> key(Optional.of(line)).equals("message.deepcharter.pad.arrived"));
                    if (!told) {
                        throw failure(
                                helper,
                                "the pilot should be told they arrived, got %s",
                                stage.mock().actionBarMessages());
                    }
                    if (stage.player().getVehicle() != null) {
                        stage.player().getVehicle().discard();
                    }
                });
    }
}
