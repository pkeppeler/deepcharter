package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrderData;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.records.Records;
import io.github.pkeppeler.deepcharter.records.RecordsData;
import io.github.pkeppeler.deepcharter.records.RecordsTerminal;
import io.github.pkeppeler.deepcharter.records.RecordsView;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ColonyChunks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2207: the records board, its two kept counts and where the Personnel fuse lies. The counts, the
 * buildings are one per world, so each test swaps in its own and does its work in one tick.
 */
public class RecordsTest {
    @GameTest
    public void countingBeginsOnceAndMarksOnlyTheChartersThatWereThere(GameTestHelper helper) {
        RecordsData data = new RecordsData();
        CharterId old = new CharterId(UUID.randomUUID());
        CharterId later = new CharterId(UUID.randomUUID());
        data.begin(List.of(old));
        data.begin(List.of(later));
        data.add(old, 300, 0);
        data.add(old, 45, 1);
        data.add(later, Long.MAX_VALUE, 0);
        data.add(later, 1, 0);
        RecordsData loaded = RecordsData.CODEC
                .parse(
                        NbtOps.INSTANCE,
                        RecordsData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow())
                .getOrThrow();
        expect(helper, loaded.countsLate(old), "an old charter's counts began late");
        expect(helper, !loaded.countsLate(later), "a later charter's counts are whole");
        expect(helper, loaded.tally(old).hauled() == 345 && loaded.tally(old).salvaged() == 1, "the counts add up");
        expect(helper, loaded.tally(later).hauled() == Long.MAX_VALUE, "the haul stops at the largest number");
        helper.succeed();
    }

    @GameTest
    public void theBoardListsEveryCharterFromWhatTheWorldSaved(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorkOrdersTest.withProcessorOnline(
                server,
                () -> WorldData.swap(server)
                        .with(RecordsData.TYPE, new RecordsData())
                        .run(() -> {
                            MockPlayer mock = WorkOrdersTest.player(helper, "Scribe", true);
                            Charter charter = WorkOrdersTest.charter(server, mock.player());
                            Charters.recordDeepestPoint(server, charter.id(), 412);
                            BlockPos processor = WorkOrdersTest.processorFor(helper, mock);
                            WorkOrdersTest.carry(mock.player(), OreType.IRONIUM, 4);
                            Terminals.act(mock.player(), processor, OreProcessor.SELL_INVENTORY, new CompoundTag());
                            Records.salvaged(server, charter.id());

                            RecordsView view = Records.view(server, Optional.of(charter.id()));
                            expect(
                                    helper,
                                    view.entries().size()
                                            == Charters.allOrThrow(server).size(),
                                    "every charter has one entry");
                            RecordsView.Entry entry = view.entries().stream()
                                    .filter(listed -> listed.name().equals(charter.name()))
                                    .findFirst()
                                    .orElseThrow();
                            expect(helper, entry.deepest() == 412, "the deepest point is the charter's");
                            expect(
                                    helper,
                                    entry.hauled().equals(Optional.of(4 * (long) OreType.IRONIUM.value())),
                                    "an ore sale is hauled wealth");
                            expect(helper, entry.salvaged().equals(Optional.of(1)), "one wreck salvaged");
                            expect(helper, entry.orders().equals(Optional.of(0)), "no order filled");
                            expect(helper, entry.outposts().equals(Optional.of(0)), "no outpost built");
                            expect(helper, !entry.dormant(), "the charter has a Director");
                            expect(helper, entry.own(), "the reader's own charter is marked");
                            expect(helper, roundTrip(view).equals(view), "the view survives the wire");
                        }));
        helper.succeed();
    }

    @GameTest
    public void theBoardIsShutUntilTheFuseIsInAndThenAnyoneReadsIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server).with(BuildingPower.TYPE, new BuildingPower()).run(() -> {
            MockPlayer mock = WorkOrdersTest.player(helper, "Passerby", false);
            BlockPos board = boardFor(helper, mock);
            expect(
                    helper,
                    Terminals.open(mock.player(), board).equals(Optional.of(TerminalRefusal.BUILDING_SHUT)),
                    "a board in a shut office is not read");
            BuildingPower.get(server).wake(Building.PERSONNEL_OFFICE, 0);
            expect(
                    helper,
                    Terminals.open(mock.player(), board).isEmpty(),
                    "a player on no charter reads the board of an awake office");
        });
        helper.succeed();
    }

    @GameTest
    public void thePersonnelFuseLiesInTheUpperLevels(GameTestHelper helper) {
        expect(
                helper,
                FuseFinds.where(Building.PERSONNEL_OFFICE).equals(Optional.of(new FuseFinds.Where.Dig(2, 0))),
                "the Personnel fuse is dug up in layer 2's top zone");
        helper.succeed();
    }

    @GameTest
    public void aTownBuiltWithoutTheOfficeKeepsItsOrdersAsTheyWereAndSendsNobodyThere(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ColonySite without = builtWithNoBuildings(helper, server);
        WorkOrdersTest.withProcessorOnline(
                server,
                () -> WorldData.swap(server)
                        .with(ColonySite.TYPE, without)
                        .with(FuseFinds.TYPE, new FuseFinds())
                        .run(() -> {
                            MockPlayer mock = WorkOrdersTest.player(helper, "Settled", true);
                            ServerPlayer player = mock.player();
                            BlockPos processor = WorkOrdersTest.processorFor(helper, mock);
                            TerminalAction.Context context = WorkOrdersTest.context(server, player, processor);
                            WorkOrdersTest.carry(player, OreType.SILVERIUM, 10);
                            expect(
                                    helper,
                                    !offersMorale(server, player, processor),
                                    "not offered above layer 3, as before");
                            WorkOrdersTest.expectKey(
                                    helper,
                                    "deepcharter.market.refusal.order_depth",
                                    WorkOrders.deliver(context, WorkOrder.MORALE_INITIATIVE),
                                    "the refusal names the depth, not an office that is not there");
                            Charters.recordDeepestPoint(
                                    server,
                                    WorkOrdersTest.charter(server, player).id(),
                                    LayerChain.topDepth(server.registryAccess(), 3));
                            expect(
                                    helper,
                                    offersMorale(server, player, processor),
                                    "offered from layer 3 with power alone");
                            ServerLevel layer = TestLayers.level(helper, 2);
                            LayerChain.Band band = TestLayers.band(layer, 2);
                            FuseFinds.dug(player, layer, band.minY() + band.height() - 1, FuseFinds::where);
                            expect(
                                    helper,
                                    !FuseFinds.get(server).turnedUp(Building.PERSONNEL_OFFICE),
                                    "its fuse is never due");
                            expect(
                                    helper,
                                    !FuseSale.forSale(
                                            helper.getLevel(),
                                            WorkOrdersTest.charter(server, player),
                                            Building.PERSONNEL_OFFICE),
                                    "and never sold");
                        }));
        helper.succeed();
    }

    @GameTest
    public void theServerStartBeganTheCountAndAnOrderRewardIsHauled(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        CharterId probe = new CharterId(UUID.randomUUID());
        RecordsData.get(server).begin(List.of(probe));
        expect(helper, !RecordsData.get(server).countsLate(probe), "the count began when the server started");
        WorkOrdersTest.withProcessorOnline(
                server,
                () -> WorldData.swap(server)
                        .with(RecordsData.TYPE, new RecordsData())
                        .run(() -> {
                            MockPlayer mock = WorkOrdersTest.player(helper, "Keen", true);
                            BlockPos processor = WorkOrdersTest.processorFor(helper, mock);
                            BuildingPower.get(server).wake(Building.PERSONNEL_OFFICE, 0);
                            WorkOrdersTest.carry(mock.player(), OreType.SILVERIUM, 10);
                            Terminals.act(
                                    mock.player(),
                                    processor,
                                    WorkOrders.DELIVER,
                                    WorkOrdersTest.orderArgs(WorkOrder.MORALE_INITIATIVE));
                            CharterId id = WorkOrdersTest.charter(server, mock.player())
                                    .id();
                            expect(
                                    helper,
                                    RecordsData.get(server).tally(id).hauled() == WorkOrder.MORALE_INITIATIVE.reward(),
                                    "an order's reward is hauled wealth");
                        }));
        helper.succeed();
    }

    @GameTest
    public void unreadableRecordsLetASaleThroughAndShowNoCount(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        CompoundTag newer = new CompoundTag();
        newer.putInt("version", RecordsData.VERSION + 1);
        RecordsData unreadable = RecordsData.CODEC.parse(NbtOps.INSTANCE, newer).getOrThrow();
        WorkOrdersTest.withProcessorOnline(
                server,
                () -> WorldData.swap(server).with(RecordsData.TYPE, unreadable).run(() -> {
                    MockPlayer mock = WorkOrdersTest.player(helper, "Blank", true);
                    BlockPos processor = WorkOrdersTest.processorFor(helper, mock);
                    WorkOrdersTest.carry(mock.player(), OreType.IRONIUM, 4);
                    Terminals.act(mock.player(), processor, OreProcessor.SELL_INVENTORY, new CompoundTag());
                    Charter charter = WorkOrdersTest.charter(server, mock.player());
                    expect(helper, WorkOrdersTest.carried(mock.player(), OreType.IRONIUM) == 0, "the ore is taken");
                    expect(helper, charter.account() == 4L * OreType.IRONIUM.value(), "and paid for");
                    RecordsView.Entry entry = Records.view(server, Optional.of(charter.id())).entries().stream()
                            .filter(RecordsView.Entry::own)
                            .findFirst()
                            .orElseThrow();
                    expect(
                            helper,
                            entry.hauled().isEmpty() && entry.salvaged().isEmpty(),
                            "the two counts are unknown, not zero");
                }));
        helper.succeed();
    }

    @GameTest
    public void aBoardWithNoChartersListsNoneAndOpensWithTheRecords(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = WorkOrdersTest.player(helper, "Reader", false);
        mock.announceChannel(TerminalViewPayload.TYPE);
        BlockPos board = boardFor(helper, mock);
        WorldData.swap(server)
                .with(CharterData.TYPE, new CharterData())
                .with(BuildingPower.TYPE, new BuildingPower())
                .run(() -> {
                    expect(
                            helper,
                            Records.view(server, Optional.empty()).entries().isEmpty(),
                            "no charter, no entry");
                    BuildingPower.get(server).wake(Building.PERSONNEL_OFFICE, 0);
                    Terminals.open(mock.player(), board);
                });
        // The mock reads what the server sent it on its own tick.
        helper.succeedWhen(() -> expect(
                helper,
                mock.payloadsOf(TerminalViewPayload.class).stream()
                        .anyMatch(payload ->
                                payload.view().feature(RecordsView.class).isPresent()),
                "the board is sent its records"));
    }

    @GameTest
    public void aRepeatRoundAndAFinishedOneShotAreOrdersFilled(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = WorkOrdersTest.player(helper, "Filled", true);
        CharterId id = WorkOrdersTest.charter(server, mock.player()).id();
        ListTag progress = new ListTag();
        progress.add(progress(id, WorkOrder.FOUNDERS_HANDS, WorkOrder.FOUNDERS_HANDS.quantity(), 0));
        progress.add(progress(id, WorkOrder.MORALE_INITIATIVE, 3, 1));
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", WorkOrderData.VERSION);
        saved.put("progress", progress);
        WorldData.with(
                server,
                WorkOrderData.TYPE,
                WorkOrderData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow(),
                () -> expect(
                        helper,
                        Records.view(server, Optional.of(id)).entries().stream()
                                .filter(RecordsView.Entry::own)
                                .findFirst()
                                .orElseThrow()
                                .orders()
                                .equals(Optional.of(2)),
                        "one finished one-shot and one repeat round are two orders"));
        helper.succeed();
    }

    private static CompoundTag progress(CharterId charter, WorkOrder order, int delivered, int rounds) {
        CompoundTag one = new CompoundTag();
        one.put("charter", CharterId.CODEC.encodeStart(NbtOps.INSTANCE, charter).getOrThrow());
        one.putString("order", order.getSerializedName());
        one.putInt("delivered", delivered);
        one.putInt("rounds", rounds);
        return one;
    }

    @GameTest
    public void theDoorNamesTheTerminalOnceTheFuseHasTurnedUp(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, new FuseFinds())
                .run(() -> {
                    MockPlayer mock = WorkOrdersTest.player(helper, "Knocker", false);
                    expectDoor(helper, mock.player(), Building.PERSONNEL_OFFICE.doorLineKey());
                    FuseFinds.crateOpened(
                            mock.player(),
                            1,
                            building -> building == Building.PERSONNEL_OFFICE
                                    ? Optional.of(new FuseFinds.Where.Crate(1))
                                    : Optional.empty());
                    expectDoor(helper, mock.player(), Building.PERSONNEL_OFFICE.carriedLineKey());
                    mock.player().getInventory().clearContent();
                    expectDoor(helper, mock.player(), Building.PERSONNEL_OFFICE.soldLineKey());
                });
        helper.succeed();
    }

    private static void expectDoor(GameTestHelper helper, ServerPlayer player, String key) {
        Component line = Buildings.doorLine(player, Building.PERSONNEL_OFFICE);
        expect(
                helper,
                line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals(key),
                "the door should say %s, says %s",
                key,
                line);
    }

    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void anOfficeThatIsNotThereKeepsItsLampsOnTheTownsPower(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        MinecraftServer server = level.getServer();
        ColonySite.Placed colony = Colony.placed(server).orElseThrow();
        ColonySite without = builtWithNoBuildings(helper, server);
        List<ColonyLayout.Light> own = ColonyLayout.read(server).power().orElseThrow().lights().stream()
                .filter(light -> light.building().equals(Optional.of(Building.PERSONNEL_OFFICE.id())))
                .toList();
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            BlockPos lamp = own.stream()
                    .map(light -> colony.center().offset(light.at()))
                    .filter(pos -> level.getBlockState(pos).hasProperty(TextureProperties.ACTIVE))
                    .findFirst()
                    .orElseThrow(() -> failure(helper, "the Personnel Office has no lamp"));
            WorldData.swap(server)
                    .with(ColonySite.TYPE, without)
                    .with(TownPower.TYPE, new TownPower())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .run(() -> {
                        TownLights.replan();
                        TownLights.draw(server, TownPowers.on());
                        expect(helper, level.getBlockState(lamp).getValue(TextureProperties.ACTIVE), "the lamp is on");
                        TownLights.draw(server, new TownPower());
                    });
            TownLights.replan();
            TownLights.draw(server, TownPower.get(server));
            helper.succeed();
        });
    }

    private static boolean offersMorale(MinecraftServer server, ServerPlayer player, BlockPos processor) {
        return WorkOrders.view(server, player, Charters.charterOfOrThrow(server, player.getUUID()), processor)
                .orders()
                .stream()
                .anyMatch(entry -> entry.order() == WorkOrder.MORALE_INITIATIVE);
    }

    /** The world's colony, saved as one built with none of the buildings. */
    private static ColonySite builtWithNoBuildings(GameTestHelper helper, MinecraftServer server) {
        CompoundTag tag = ((CompoundTag) ColonySite.CODEC
                        .encodeStart(NbtOps.INSTANCE, ColonySite.get(server))
                        .getOrThrow())
                .copy();
        tag.getCompound("colony").orElseThrow().put("buildings", new ListTag());
        ColonySite loaded = ColonySite.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        expect(helper, loaded.placed().isPresent(), "the colony is built and loads");
        return loaded;
    }

    /** A records board in the test's box, with {@code mock} standing in front of it. */
    private static BlockPos boardFor(GameTestHelper helper, MockPlayer mock) {
        BlockPos board = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockState lower = RecordsTerminal.TYPE.block().defaultBlockState();
        helper.getLevel().setBlock(board, lower, Block.UPDATE_ALL);
        RecordsTerminal.TYPE.block().setPlacedBy(helper.getLevel(), board, lower, null, ItemStack.EMPTY);
        mock.teleportTo(helper.getLevel(), Vec3.atBottomCenterOf(board.south()), 180, 0);
        return board;
    }

    private static RecordsView roundTrip(RecordsView view) {
        ByteBuf buffer = Unpooled.buffer();
        RecordsView.STREAM_CODEC.encode(buffer, view);
        return RecordsView.STREAM_CODEC.decode(buffer);
    }
}
