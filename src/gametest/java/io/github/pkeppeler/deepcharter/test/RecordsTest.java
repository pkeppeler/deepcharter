package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.records.Records;
import io.github.pkeppeler.deepcharter.records.RecordsData;
import io.github.pkeppeler.deepcharter.records.RecordsTerminal;
import io.github.pkeppeler.deepcharter.records.RecordsView;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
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
        data.begin(List.of(old), 24_000 * 11 + 5);
        data.begin(List.of(later), 24_000 * 99);
        data.add(old, 300, 0);
        data.add(old, 45, 1);
        data.add(later, Long.MAX_VALUE, 0);
        data.add(later, 1, 0);
        RecordsData loaded = RecordsData.CODEC
                .parse(
                        NbtOps.INSTANCE,
                        RecordsData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow())
                .getOrThrow();
        expect(helper, loaded.countedSince(old).equals(Optional.of(12L)), "an old charter's counts start on day 12");
        expect(helper, loaded.countedSince(later).isEmpty(), "a later charter's counts are whole");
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

                            RecordsView view = Records.view(server);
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
                            expect(helper, roundTrip(view).equals(view), "the view survives the wire");
                        }));
        helper.succeed();
    }

    @GameTest
    public void theBoardIsShutUntilTheFuseIsInAndThenAnyoneReadsIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server).with(BuildingPower.TYPE, new BuildingPower()).run(() -> {
            MockPlayer mock = WorkOrdersTest.player(helper, "Passerby", false);
            BlockPos board = helper.absolutePos(new BlockPos(2, 1, 2));
            BlockState lower = RecordsTerminal.TYPE.block().defaultBlockState();
            helper.getLevel().setBlock(board, lower, Block.UPDATE_ALL);
            RecordsTerminal.TYPE.block().setPlacedBy(helper.getLevel(), board, lower, null, ItemStack.EMPTY);
            mock.teleportTo(helper.getLevel(), Vec3.atBottomCenterOf(board.south()), 180, 0);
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

    private static RecordsView roundTrip(RecordsView view) {
        ByteBuf buffer = Unpooled.buffer();
        RecordsView.STREAM_CODEC.encode(buffer, view);
        return RecordsView.STREAM_CODEC.decode(buffer);
    }
}
