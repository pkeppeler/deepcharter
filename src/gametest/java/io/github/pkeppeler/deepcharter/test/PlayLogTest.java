package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.LooseEntries;
import io.github.pkeppeler.deepcharter.economy.Often;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.playlog.Line;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.playlog.PlayLogData;
import io.github.pkeppeler.deepcharter.playlog.PlayLogFile;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PlayLogLines;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2317: a dive, a purchase and a loss each write their line with the right figures, the record
 * of a dive still out survives a restart, and nothing that goes wrong with the file or the saved data stops the server.
 *
 * <p>The scenario runs on one tick, with its own saved data and {@link PlayLog#poll} for the look the server takes once
 * a second, so no other test sees it and no other test's lines fall between its own.
 */
public class PlayLogTest {
    private static final int X = 52000;
    private static final int Z = 3000;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 100;
    private static final long START = 20L * 60 * 5;
    private static final long SECOND = 20;

    /** The hall of an outpost and, away from it, open ground in the same layer. */
    private record Stage(GameTestHelper helper, ServerLevel level, Vec3 home, Vec3 away) {
        MinecraftServer server() {
            return level.getServer();
        }
    }

    private interface Scenario {
        void play(Stage stage, CharterId charter, ServerPlayer founder);
    }

    private static void playedFor(ServerPlayer player, long ticks) {
        player.getStats().setValue(player, Stats.CUSTOM.get(Stats.PLAY_TIME), (int) ticks);
    }

    private static List<JsonObject> linesAfter(Stage stage, long from) {
        return PlayLogLines.after(stage.server(), from);
    }

    private static long size(Stage stage) {
        return PlayLogLines.end(stage.server());
    }

    /** The one line of {@code type} added since {@code from}. */
    private static JsonObject one(Stage stage, long from, String type) {
        List<JsonObject> lines = linesAfter(stage, from);
        List<JsonObject> found = lines.stream()
                .filter(line -> line.get("type").getAsString().equals(type))
                .toList();
        if (found.size() != 1) {
            throw failure(stage.helper(), "expected one %s line, the log added %s", type, lines);
        }
        return found.getFirst();
    }

    private static void has(Stage stage, JsonObject line, String expected) {
        JsonObject wanted = JsonParser.parseString(expected).getAsJsonObject();
        for (String key : wanted.keySet()) {
            if (!wanted.get(key).equals(line.get(key))) {
                throw failure(stage.helper(), "%s should be %s in %s", key, wanted.get(key), line);
            }
        }
    }

    private static PodEntity pod(Stage stage, EntityType<PodEntity> type, Vec3 where) {
        PodEntity pod = TestEntities.create(type, stage.level());
        pod.setPos(where);
        stage.level().addFreshEntity(pod);
        return pod;
    }

    private static MockPlayer pilot(Stage stage, String name) {
        return placed(stage, MockPlayers.join(stage.helper(), name));
    }

    /** As {@link #pilot}, for a player who comes back: the same id each time. */
    private static MockPlayer returning(Stage stage, String name) {
        UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        return placed(stage, MockPlayers.join(stage.helper(), name, id));
    }

    private static MockPlayer placed(Stage stage, MockPlayer mock) {
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.teleportTo(stage.level(), stage.home(), 0f, 0f);
        playedFor(mock.player(), START);
        return mock;
    }

    private static void board(Stage stage, MockPlayer mock, PodEntity pod) {
        if (!mock.player().startRiding(pod)) {
            throw failure(stage.helper(), "the player could not mount the pod");
        }
    }

    private static BlockPos terminal(Stage stage, int dz, TerminalType type) {
        BlockPos pos = BlockPos.containing(stage.home()).offset(3, 0, dz);
        // The lower half alone serves, and it stays without the upper one when no neighbour is told.
        stage.level().setBlock(pos, type.block().defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        return pos;
    }

    private static void expectDone(Stage stage, MockPlayer mock, Optional<TerminalRefusal> refusal) {
        if (refusal.isPresent()) {
            throw failure(
                    stage.helper(),
                    "the terminal should do it, refused: %s, said %s",
                    refusal.get(),
                    mock.actionBarMessages());
        }
    }

    /** A new pod on the open ground with {@code mock} at its controls. */
    private static PodEntity boarded(Stage stage, MockPlayer mock) {
        PodEntity pod = pod(stage, PodRegistry.POD, stage.away());
        board(stage, mock, pod);
        return pod;
    }

    private static void load(PodEntity pod, OreType ore, int count) {
        for (int i = 0; i < count; i++) {
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(ore));
        }
    }

    private static void sell(Stage stage, MockPlayer mock, BlockPos processor) {
        expectDone(stage, mock, Terminals.act(mock.player(), processor, OreProcessor.SELL_CARGO, new CompoundTag()));
    }

    /** Out to the open ground and a look there. */
    private static void out(Stage stage, PodEntity pod) {
        pod.setPos(stage.away());
        PlayLog.poll(stage.server());
    }

    /** Back to the hall and a look there. */
    private static void back(Stage stage, PodEntity pod) {
        pod.setPos(stage.home());
        PlayLog.poll(stage.server());
    }

    /** Loads the room, carves it, and runs {@code scenario} with an outpost and a play log of its own. */
    private static void staged(GameTestHelper helper, int x, Scenario scenario) {
        ServerLevel level = TestLayers.level(helper, 1);
        BlockPos floor = new BlockPos(x, FLOOR - 1, Z);
        Stage stage = new Stage(helper, level, new Vec3(x + 0.5, FLOOR, Z + 0.5), new Vec3(x + 20.5, FLOOR, Z + 0.5));
        boolean[] carved = {false};
        boolean[] ticking = {false, false};
        boolean[] done = {false};
        FarChunks.whenBlocksLoaded(helper, FarChunks.overBlocks(level, x - 10, Z - 10, x + 30, Z + 10), () -> {
            RoomCarver.carve(level, x - 8, x + 26, FLOOR - 6, FLOOR - 1, Z - 6, Z + 6, Blocks.STONE);
            RoomCarver.carve(level, x - 8, x + 26, FLOOR, FLOOR + 5, Z - 6, Z + 6, Blocks.AIR);
            carved[0] = true;
        });
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(stage.home()), () -> ticking[0] = true);
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(stage.away()), () -> ticking[1] = true);
        TestTicks.each(helper, () -> {
            if (!carved[0] || !ticking[0] || !ticking[1] || done[0]) {
                return;
            }
            done[0] = true;
            MinecraftServer server = level.getServer();
            MockPlayer founder = MockPlayers.join(helper, "LogFounder" + (x - X));
            CharterId charter = TestCharters.found(helper, server, founder.player());
            Outpost hall = new Outpost(charter, 1, level.dimension(), floor);
            WorldData.swap(server)
                    .with(OutpostData.TYPE, SuitScenes.dataWith(hall))
                    .with(PlayLogData.TYPE, new PlayLogData())
                    .with(TownPower.TYPE, TownPowers.on())
                    .run(() -> scenario.play(stage, charter, founder.player()));
            founder.leave();
            helper.succeed();
        });
    }

    /** A dive with crew, hull lost and a haul, over a restart, sold at the outpost; then a part bought there. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDiveAndAPurchaseAreLoggedWithTheirFigures(GameTestHelper helper) {
        staged(helper, X, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogMiner");
            MockPlayer mate = pilot(stage, "LogMate");
            TestCharters.join(helper, server, charter, founder, miner.player());
            TestCharters.join(helper, server, charter, founder, mate.player());
            PodEntity pod = pod(stage, PodRegistry.PROSPECTOR, stage.home());
            PodComponents.register(pod, charter);
            board(stage, miner, pod);
            board(stage, mate, pod);
            long from = size(stage);
            PlayLog.poll(server);
            out(stage, pod);
            HullLosses.take(pod, HullCause.LAVA, 7f);
            HullLosses.take(pod, HullCause.LAVA, 5f);
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.BRONZIUM));
            pod.setFuel(pod.fuel() - 10f);
            playedFor(miner.player(), START + 90 * SECOND);
            PlayLog.poll(server);

            // A restart in the middle of the dive: the record is saved with the world and read back.
            Tag saved = PlayLogData.CODEC
                    .encodeStart(NbtOps.INSTANCE, PlayLogData.get(server))
                    .getOrThrow();
            WorldData.replace(
                    server,
                    PlayLogData.TYPE,
                    PlayLogData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());

            back(stage, pod);
            if (size(stage) != from) {
                throw failure(helper, "a haul waits for its sale, the log added %s", linesAfter(stage, from));
            }
            BlockPos processor = terminal(stage, 0, TerminalTypes.ORE_PROCESSOR);
            // Half of this sale pays the debt: the line still carries the whole sale, once (#2272).
            if (TestMoney.borrow(server, charter, 100_000).isPresent()) {
                throw failure(helper, "borrowing should succeed");
            }
            sell(stage, miner, processor);
            long dollars =
                    2 * OutpostRates.outpostOrePrice(OreType.IRONIUM) + OutpostRates.outpostOrePrice(OreType.BRONZIUM);
            JsonObject dive = one(stage, from, "dive");
            has(stage, dive, """
                    {"v":1,"player":1,"crew":[2],"seconds":90,"start_minutes":5.0,"carried":0,"chassis":"prospector","parts":{},"layer":1,
                     "hull":{"lava":12.0},"ores":{"bronzium":1,"ironium":2},"ended":"turned_back","result":"sale"}""");
            has(stage, dive, "{\"dollars\":" + dollars + ",\"minutes\":6.5}");
            if (dive.get("litres").getAsDouble() <= 0
                    || dive.get("zone").getAsString().isEmpty()) {
                throw failure(helper, "the dive should give its fuel and zone: %s", dive);
            }

            if (TestMoney.deposit(server, charter, 10_000).isPresent()) {
                throw failure(helper, "funding the account should succeed");
            }
            long account = Charters.readableFind(server, charter).orElseThrow().account();
            BlockPos upgrade = terminal(stage, 3, TerminalTypes.UPGRADE_TERMINAL);
            CompoundTag args = new CompoundTag();
            args.putString(UpgradeTerminal.TRACK_KEY, ComponentTrack.SCANNER.id());
            args.putInt(UpgradeTerminal.TIER_KEY, 1);
            long before = size(stage);
            expectDone(stage, miner, Terminals.act(miner.player(), upgrade, UpgradeTerminal.BUY, args));
            long price = account
                    - Charters.readableFind(server, charter).orElseThrow().account();
            has(
                    stage,
                    one(stage, before, "money"),
                    "{\"v\":1,\"player\":1,\"account_change\":" + -price + ",\"account\":" + (account - price)
                            + ",\"minutes\":6.5,\"parts\":[{\"entry\":\"part/scanner_1\",\"units\":1.0,\"dollars\":"
                            + price + ",\"list\":" + price + "}]}");
            pod.setFuel(1f);
            BlockPos pump = terminal(stage, -3, TerminalTypes.FUEL_PUMP);
            before = size(stage);
            expectDone(stage, miner, Terminals.act(miner.player(), pump, FuelPump.FILL, new CompoundTag()));
            if (!one(stage, before, "money").toString().contains("\"entry\":\"fuel/litre\"")) {
                throw failure(helper, "a fill should be logged as litres of fuel: %s", linesAfter(stage, before));
            }
            // The can (#2275): bought at its own price, then its litres are the pump's fuel, as FILL UP's are.
            args = new CompoundTag();
            args.putString(RepairStation.ITEM_KEY, Consumable.FUEL_CAN.itemId().toString());
            before = size(stage);
            expectDone(stage, miner, Terminals.act(miner.player(), pump, RepairStation.BUY, args));
            long can = Consumable.FUEL_CAN.price();
            has(
                    stage,
                    one(stage, before, "money"),
                    "{\"player\":1,\"account_change\":" + -can
                            + ",\"parts\":[{\"entry\":\"item/fuel_can\",\"units\":1.0," + "\"dollars\":" + can
                            + ",\"list\":" + can + "}]}");
            before = size(stage);
            expectDone(stage, miner, Terminals.act(miner.player(), pump, FuelCan.FILL, new CompoundTag()));
            // This pump stands at depth, where a litre is dearer than its list price.
            int litres = FuelTuning.DEFAULT.can().shownLitres();
            long paid = litres * OutpostRates.fuelPricePerLitre(miner.player().level(), pump.getY());
            has(
                    stage,
                    one(stage, before, "money"),
                    "{\"player\":1,\"account_change\":" + -paid + ",\"parts\":[{\"entry\":\"fuel/litre\",\"units\":"
                            + litres + ".0,\"dollars\":" + paid + ",\"list\":" + FuelTuning.DEFAULT.pricePerLitre()
                            + "}]}");
            String everything = linesAfter(stage, from).toString();
            for (ServerPlayer named : List.of(miner.player(), mate.player())) {
                if (everything.contains(named.getScoreboardName())
                        || everything.contains(named.getUUID().toString())) {
                    throw failure(helper, "no line names a player or holds a UUID: %s", everything);
                }
            }
            pod.discard();
            miner.leave();
            mate.leave();
        });
    }

    /** A trip that brings nothing home, and wrecks that are towed home, restored and given up. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aLossAndTheWayBackAreLogged(GameTestHelper helper) {
        staged(helper, X + 64, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogLoser");
            PodEntity first = pod(stage, PodRegistry.POD, stage.home());
            board(stage, miner, first);
            long from = size(stage);
            out(stage, first);
            back(stage, first);
            has(stage, one(stage, from, "dive"), "{\"result\":\"nothing\",\"ended\":\"turned_back\",\"dollars\":0}");

            first.setPos(stage.away());
            playedFor(miner.player(), START + 60 * SECOND);
            PlayLog.poll(server);
            first.cargo().tryAdd(first, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            playedFor(miner.player(), START + 100 * SECOND);
            PlayLog.poll(server);
            // The pilot is out of the pod when it goes, so this test's player lives to dive again.
            miner.player().stopRiding();
            from = size(stage);
            HullLosses.take(first, HullCause.GAS_BLAST, 10_000f);
            has(
                    stage,
                    one(stage, from, "dive"),
                    "{\"result\":\"wreck\",\"ended\":\"wreck\",\"dollars\":0,"
                            + "\"seconds\":40,\"hull\":{\"gas_blast\":100.0}}");
            has(
                    stage,
                    one(stage, from, "loss"),
                    "{\"v\":1,\"player\":1,\"chassis\":\"mole\",\"layer\":1," + "\"dollars_lost\":"
                            + OreType.IRONIUM.value() + ",\"minutes\":6.7}");

            first.setPos(stage.home());
            PodEntity second = pod(stage, PodRegistry.POD, stage.away());
            miner.teleportTo(stage.level(), stage.away(), 0f, 0f);
            board(stage, miner, second);
            playedFor(miner.player(), START + 400 * SECOND);
            from = size(stage);
            PlayLog.poll(server);
            has(
                    stage,
                    one(stage, from, "back"),
                    "{\"v\":1,\"player\":1,\"outcome\":\"towed_home\",\"dollars\":0,"
                            + "\"after_minutes\":5.0,\"chassis\":\"mole\"}");

            miner.player().stopRiding();
            HullLosses.take(second, HullCause.HARD_LANDING, 10_000f);
            HangarEvents.RESTORED.invoker().onRestored(server, miner.player(), second);
            PodEntity restored = boarded(stage, miner);
            from = size(stage);
            PlayLog.poll(server);
            has(
                    stage,
                    one(stage, from, "back"),
                    "{\"outcome\":\"restored\",\"dollars\":"
                            + HangarTuning.DEFAULT.restoreCost(Chassis.MOLE).money() + "}");

            miner.player().stopRiding();
            HullLosses.take(restored, HullCause.LAVA, 10_000f);
            restored.discard();
            PodEntity third = boarded(stage, miner);
            from = size(stage);
            PlayLog.poll(server);
            has(stage, one(stage, from, "back"), "{\"outcome\":\"given_up\"}");
            first.discard();
            second.discard();
            third.discard();
            miner.leave();
        });
    }

    /** A haul kept for another trip is counted once, and only the pod that was sold is sold. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aKeptHaulIsCountedOnceAndOnlyTheSoldPodIsSold(GameTestHelper helper) {
        staged(helper, X + 128, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogKeeper");
            TestCharters.join(helper, server, charter, founder, miner.player());
            MockPlayer stranger = pilot(stage, "LogStranger");
            TestCharters.found(helper, server, stranger.player());
            PodEntity pod = boarded(stage, miner);
            out(stage, pod);
            load(pod, OreType.IRONIUM, 2);
            back(stage, pod);
            long from = size(stage);
            out(stage, pod);
            has(
                    stage,
                    one(stage, from, "dive"),
                    "{\"result\":\"kept\",\"dollars\":0,\"carried\":0,\"ores\":{\"ironium\":2}}");

            load(pod, OreType.BRONZIUM, 1);
            back(stage, pod);
            PodEntity theirs = boarded(stage, stranger);
            out(stage, theirs);
            load(theirs, OreType.IRONIUM, 1);
            back(stage, theirs);
            // Dumped, and somebody else sells before the log looks again.
            theirs.cargo().takeAll(theirs, HoldReason.DUMPED);
            from = size(stage);
            sell(stage, miner, terminal(stage, 0, TerminalTypes.ORE_PROCESSOR));
            long old = 2 * OutpostRates.outpostOrePrice(OreType.IRONIUM);
            has(
                    stage,
                    one(stage, from, "dive"),
                    "{\"player\":1,\"result\":\"sale\",\"ores\":{\"bronzium\":1},"
                            + "\"carried\":" + old + ",\"dollars\":"
                            + (old + OutpostRates.outpostOrePrice(OreType.BRONZIUM))
                            + "}");
            from = size(stage);
            PlayLog.poll(server);
            has(stage, one(stage, from, "dive"), "{\"player\":2,\"result\":\"dumped\",\"dollars\":0}");
            pod.discard();
            theirs.discard();
            miner.leave();
            stranger.leave();
        });
    }

    /** A second pilot takes the controls and loses the pod: each line is on its own player's clock. */
    @GameTest(maxTicks = MAX_TICKS)
    public void twoPilotsOfOnePodKeepTheirOwnClocks(GameTestHelper helper) {
        staged(helper, X + 192, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer first = pilot(stage, "LogFirst");
            MockPlayer second = pilot(stage, "LogSecond");
            PodEntity pod = boarded(stage, first);
            out(stage, pod);
            playedFor(first.player(), START + 30 * SECOND);
            PlayLog.poll(server);
            // Time out of the pod is no digging.
            first.player().stopRiding();
            playedFor(first.player(), START + 90 * SECOND);
            PlayLog.poll(server);
            playedFor(second.player(), START + 1000 * SECOND);
            board(stage, second, pod);
            PlayLog.poll(server);
            long from = size(stage);
            HullLosses.take(pod, HullCause.LAVA, 10_000f);
            has(
                    stage,
                    one(stage, from, "dive"),
                    "{\"player\":1,\"crew\":[2],\"seconds\":30,\"minutes\":6.5,\"result\":\"wreck\"}");
            has(stage, one(stage, from, "loss"), "{\"player\":2,\"minutes\":21.7}");
            pod.discard();
            first.leave();
            second.leave();
        });
    }

    /** A pod left for another, a wreck at home, a wreck left where it lies, and a lost tug. */
    @GameTest(maxTicks = MAX_TICKS)
    public void leftPodsWrecksAtHomeAndTugsAreSaid(GameTestHelper helper) {
        staged(helper, X + 256, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogLeaver");
            PodEntity one = boarded(stage, miner);
            out(stage, one);
            miner.player().stopRiding();
            PodEntity two = boarded(stage, miner);
            long from = size(stage);
            out(stage, two);
            JsonObject left = one(stage, from, "dive");
            has(stage, left, "{\"result\":\"left_pod\",\"dollars\":0}");
            if (left.has("ended")) {
                throw failure(helper, "a dive that never came home ended on nothing: %s", left);
            }

            load(two, OreType.IRONIUM, 1);
            back(stage, two);
            miner.player().stopRiding();
            from = size(stage);
            HullLosses.take(two, HullCause.CHARGE, 10_000f);
            has(stage, one(stage, from, "loss"), "{\"at_home\":true}");
            PlayLog.poll(server);
            PodEntity three = boarded(stage, miner);
            from = size(stage);
            PlayLog.poll(server);
            has(stage, one(stage, from, "back"), "{\"outcome\":\"left\",\"at_home\":true}");

            miner.player().stopRiding();
            HullLosses.take(three, HullCause.CHARGE, 10_000f);
            PlayLog.poll(server);
            PodEntity four = boarded(stage, miner);
            from = size(stage);
            PlayLog.poll(server);
            has(stage, one(stage, from, "back"), "{\"outcome\":\"left\",\"at_home\":false}");

            MockPlayer tugger = pilot(stage, "LogTugger");
            PodEntity tug = pod(stage, PodRegistry.TUG, stage.away());
            board(stage, tugger, tug);
            from = size(stage);
            PlayLog.poll(server);
            HullLosses.take(tug, HullCause.LAVA, 10_000f);
            has(stage, one(stage, from, "loss"), "{\"chassis\":\"tug\"}");
            if (linesAfter(stage, from).size() != 1) {
                throw failure(helper, "a tug makes no dive: %s", linesAfter(stage, from));
            }
            // Towed home and then scrapped: the tow is what happened to it.
            miner.player().stopRiding();
            HullLosses.take(four, HullCause.CHARGE, 10_000f);
            four.setPos(stage.home());
            PlayLog.poll(server);
            four.discard();
            PodEntity five = boarded(stage, miner);
            from = size(stage);
            PlayLog.poll(server);
            has(stage, one(stage, from, "back"), "{\"outcome\":\"towed_home\",\"at_home\":false,\"dollars\":0}");
            five.discard();
            one.discard();
            two.discard();
            three.discard();
            miner.leave();
            tugger.leave();
        });
    }

    /** What brought each dive home, and where ore that was not sold went. */
    @GameTest(maxTicks = MAX_TICKS)
    public void whatEndedADiveAndWhereItsOreWentAreSaid(GameTestHelper helper) {
        staged(helper, X + 320, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogHauler");
            TestCharters.join(helper, server, charter, founder, miner.player());
            PodEntity pod = pod(stage, PodRegistry.POD, stage.home());
            PodComponents.register(pod, charter);
            board(stage, miner, pod);
            BlockPos processor = terminal(stage, 0, TerminalTypes.ORE_PROCESSOR);

            out(stage, pod);
            load(pod, OreType.IRONIUM, PodStats.of(pod).cargoSlots());
            back(stage, pod);
            long from = size(stage);
            sell(stage, miner, processor);
            has(stage, one(stage, from, "dive"), "{\"ended\":\"full_hold\",\"result\":\"sale\"}");

            out(stage, pod);
            while (!PodLoad.of(pod).cannotClimb()) {
                load(pod, OreType.LAWRENCIUM, 1);
            }
            back(stage, pod);
            from = size(stage);
            sell(stage, miner, processor);
            has(stage, one(stage, from, "dive"), "{\"ended\":\"weight\"}");

            out(stage, pod);
            load(pod, OreType.IRONIUM, 1);
            pod.setFuel(1f);
            back(stage, pod);
            from = size(stage);
            sell(stage, miner, processor);
            has(stage, one(stage, from, "dive"), "{\"ended\":\"fuel\"}");
            pod.setFuel(100f);

            out(stage, pod);
            load(pod, OreType.IRONIUM, 1);
            back(stage, pod);
            from = size(stage);
            CompoundTag withdrawal = new CompoundTag();
            withdrawal.putString(OreProcessor.ORE_KEY, "ironium");
            withdrawal.putInt(OreProcessor.COUNT_KEY, 1);
            expectDone(stage, miner, Terminals.act(miner.player(), processor, OreProcessor.WITHDRAW_ORE, withdrawal));
            has(stage, one(stage, from, "dive"), "{\"result\":\"withdrawn\",\"dollars\":0}");

            out(stage, pod);
            load(pod, WorkOrder.FOUNDERS_HANDS.ore(), 1);
            back(stage, pod);
            from = size(stage);
            CompoundTag order = new CompoundTag();
            order.putString(WorkOrders.ORDER_KEY, WorkOrder.FOUNDERS_HANDS.id().toString());
            // The pack goes first, so it gives up the ore withdrawn above before the hold does.
            miner.player().getInventory().clearContent();
            expectDone(stage, miner, Terminals.act(miner.player(), processor, WorkOrders.DELIVER, order));
            has(stage, one(stage, from, "dive"), "{\"result\":\"order\",\"dollars\":0}");
            pod.discard();
            miner.leave();
        });
    }

    /** One session line for a stay, with what the player had and what came before they left. */
    @GameTest(maxTicks = MAX_TICKS)
    public void leavingWritesOneSessionLine(GameTestHelper helper) {
        staged(helper, X + 384, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            long from = size(stage);
            MockPlayer miner = pilot(stage, "LogSitter");
            TestCharters.join(helper, server, charter, founder, miner.player());
            if (TestMoney.deposit(server, charter, 500).isPresent()) {
                throw failure(helper, "funding the account should succeed");
            }
            miner.teleportTo(stage.level(), stage.away(), 0f, 0f);
            PlayLog.poll(server);
            playedFor(miner.player(), START + 120 * SECOND);
            long before = size(stage);
            miner.leave();
            JsonObject line = one(stage, before, "session");
            has(
                    stage,
                    line,
                    "{\"v\":1,\"player\":1,\"start_minutes\":0.0,\"minutes\":7.0,\"account\":500,"
                            + "\"layer\":1,\"chassis\":\"\",\"parts\":{},\"last\":\"none\"}");
            if (line.has("after_minutes") || line.get("zone").getAsString().isEmpty()) {
                throw failure(helper, "nothing came before, in a zone of layer 1: %s", line);
            }
            if (PlayLogLines.after(server, from, "session").size() != 1) {
                throw failure(helper, "one stay is one line: %s", linesAfter(stage, from));
            }
        });
    }

    /** What the log has last of a player: a dive home, then a purchase, then a loss. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSessionSaysWhatCameBeforeItEnded(GameTestHelper helper) {
        staged(helper, X + 448, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = returning(stage, "LogQuitter");
            TestCharters.join(helper, server, charter, founder, miner.player());
            PodEntity pod = boarded(stage, miner);
            out(stage, pod);
            back(stage, pod);
            playedFor(miner.player(), START + 60 * SECOND);
            long before = size(stage);
            PlayLog.stopping(server);
            has(stage, one(stage, before, "session"), "{\"last\":\"dive\",\"after_minutes\":1.0,\"chassis\":\"mole\"}");
            before = size(stage);
            miner.leave();
            if (!PlayLogLines.after(server, before, "session").isEmpty()) {
                throw failure(helper, "a stop has written the line already: %s", linesAfter(stage, before));
            }
            pod.discard();

            miner = returning(stage, "LogQuitter");
            pod = boarded(stage, miner);
            out(stage, pod);
            playedFor(miner.player(), START + 180 * SECOND);
            if (TestMoney.deposit(server, charter, 10_000).isPresent()) {
                throw failure(helper, "funding the account should succeed");
            }
            BlockPos pump = terminal(stage, -3, TerminalTypes.FUEL_PUMP);
            pod.setPos(stage.home());
            pod.setFuel(1f);
            expectDone(stage, miner, Terminals.act(miner.player(), pump, FuelPump.FILL, new CompoundTag()));
            playedFor(miner.player(), START + 300 * SECOND);
            before = size(stage);
            miner.leave();
            has(stage, one(stage, before, "session"), "{\"last\":\"purchase\",\"after_minutes\":2.0}");
            pod.discard();

            miner = returning(stage, "LogQuitter");
            pod = boarded(stage, miner);
            out(stage, pod);
            miner.player().stopRiding();
            playedFor(miner.player(), START + 360 * SECOND);
            HullLosses.take(pod, HullCause.LAVA, 10_000f);
            playedFor(miner.player(), START + 420 * SECOND);
            before = size(stage);
            miner.leave();
            has(stage, one(stage, before, "session"), "{\"last\":\"loss\",\"after_minutes\":1.0}");
            pod.discard();
        });
    }

    /** What the pod door does is logged, whoever asked: a pod made and a pod taken out of the world. */
    @GameTest(maxTicks = MAX_TICKS)
    public void everyPodMadeOrRemovedIsLogged(GameTestHelper helper) {
        staged(helper, X + 576, (stage, charter, founder) -> {
            long from = size(stage);
            PodEntity pod = Pods.spawn(
                            stage.level(),
                            PodRegistry.POD,
                            EntitySpawnReason.COMMAND,
                            PodReason.SPAWNED,
                            made -> made.setPos(stage.away()))
                    .orElseThrow();
            has(stage, one(stage, from, "pod"), "{\"v\":1,\"why\":\"spawned\",\"chassis\":\"mole\"}");
            from = size(stage);
            HullLosses.take(pod, HullCause.LAVA, 10_000f);
            has(stage, one(stage, from, "pod"), "{\"why\":\"wrecked\"}");
            from = size(stage);
            Wrecks.restore(pod, pod.maxHull());
            has(stage, one(stage, from, "pod"), "{\"why\":\"restored\"}");
            from = size(stage);
            Pods.remove(pod, PodReason.SCRAPPED);
            has(stage, one(stage, from, "pod"), "{\"why\":\"scrapped\"}");

            PodEntity tug = pod(stage, PodRegistry.TUG, stage.away());
            from = size(stage);
            HullLosses.take(tug, HullCause.LAVA, 10_000f);
            if (!PlayLogLines.after(stage.server(), from, "pod").isEmpty()) {
                throw failure(helper, "a tug is lost when it is removed, at the end of the tick");
            }
        });
    }

    /** After a crash the world holds a stay nobody closed: the next join writes it, once. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStayCutShortIsWrittenWhenThePlayerNextJoins(GameTestHelper helper) {
        staged(helper, X + 512, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = returning(stage, "LogCrasher");
            playedFor(miner.player(), START + 120 * SECOND);
            PlayLog.poll(server);
            Tag saved = PlayLogData.CODEC
                    .encodeStart(NbtOps.INSTANCE, PlayLogData.get(server))
                    .getOrThrow();
            miner.leave();
            // The server comes back with what was last saved, which has the stay still open.
            WorldData.replace(
                    server,
                    PlayLogData.TYPE,
                    PlayLogData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());
            long before = size(stage);
            miner = returning(stage, "LogCrasher");
            has(stage, one(stage, before, "session"), "{\"minutes\":7.0,\"last\":\"none\"}");
            before = size(stage);
            miner.leave();
            one(stage, before, "session");
        });
    }

    /** A record as version 1 saved it: a player, a dive still out and a loss, and neither stays nor hold counts. */
    private static final String VERSION_1 = """
            {version:1,log:{
              players:["00000000-0000-0000-0000-000000000007"],
              dives:[{pilot:"00000000-0000-0000-0000-000000000007",pod:"00000000-0000-0000-0000-000000000008",
                crew:[],start:100L,seen:200L,aboard:100L,arrived:1b,ended:"fuel",teleported:0b,
                build:{chassis:"mole",parts:{}},reach:{layer:1,zone:"stone_benches",depth:90},
                before:{ores:{},colony_dollars:0L,outpost_dollars:0L,full:0b,heavy:0b},
                hold:{ores:{ironium:2},colony_dollars:60L,outpost_dollars:48L,full:0b,heavy:0b},
                burn:{litres:1.0f,in_tank:9.0f,stranded:0b},hull:{}}],
              losses:[{pod:"00000000-0000-0000-0000-000000000009",pilot:"00000000-0000-0000-0000-000000000007",
                owner:"00000000-0000-0000-0000-000000000007",at:50L,chassis:"mole",layer:1,zone:"stone_benches",
                at_home:0b,outcome:"restored",cost:100L}]}}
            """;

    /** A record of the version before this one keeps its players and is written back as this one. */
    @GameTest
    public void aRecordFromTheVersionBeforeStillLoads(GameTestHelper helper) {
        CompoundTag saved;
        try {
            saved = TagParser.parseCompoundFully(VERSION_1);
        } catch (CommandSyntaxException e) {
            throw new IllegalStateException("the version 1 record is not SNBT", e);
        }
        CompoundTag again = (CompoundTag) PlayLogData.CODEC
                .encodeStart(
                        NbtOps.INSTANCE,
                        PlayLogData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow())
                .getOrThrow();
        CompoundTag log = again.getCompoundOrEmpty("log");
        CompoundTag read = saved.getCompoundOrEmpty("log");
        if (again.getIntOr("version", 0) != PlayLogData.VERSION
                || PlayLogData.VERSION == 1
                // Version 2 adds lists and changes no field of these, so each is written back as it was read.
                || !log.getListOrEmpty("players").equals(read.getListOrEmpty("players"))
                || !log.getListOrEmpty("dives").equals(read.getListOrEmpty("dives"))
                || !log.getListOrEmpty("losses").equals(read.getListOrEmpty("losses"))) {
            throw failure(helper, "a version 1 record should be read and kept, wrote %s", again);
        }
        helper.succeed();
    }

    /**
     * A thing with a price that the game has never had, paid out and then bought, is logged both ways: the money verbs
     * write the line, so no log code knows of it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void anEntryNobodyWroteLogCodeForIsLoggedInAndOut(GameTestHelper helper) {
        staged(helper, X + 640, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            long from = size(stage);
            Income paid = LooseEntries.ware("test/made_up_ware", 40).income(3);
            if (Charters.sell(server, charter, paid).isPresent()) {
                throw failure(helper, "the made-up sale should be paid");
            }
            long account = Charters.readableFind(server, charter).orElseThrow().account();
            has(
                    stage,
                    one(stage, from, "money"),
                    "{\"v\":1,\"way\":\"in\",\"account_change\":120,\"debt_change\":0,\"account\":" + account
                            + ",\"parts\":[{\"entry\":\"test/made_up_ware\",\"units\":3.0,\"dollars\":120,\"list\":40}]}");
            Price price = LooseEntries.charge("test/made_up_charge", Cost.Kind.CHOICE, Often.NO_LIMIT, 25)
                    .price();
            from = size(stage);
            if (Charters.spend(server, charter, price).isPresent()) {
                throw failure(helper, "the made-up charge should be paid");
            }
            has(
                    stage,
                    one(stage, from, "money"),
                    "{\"way\":\"out\",\"account_change\":-25,\"parts\":[{\"entry\":\"test/made_up_charge\",\"units\":1.0,"
                            + "\"dollars\":25,\"list\":25}]}");
        });
    }

    /** What came in less what went out is what the hold holds, whatever way it left (#2350). */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDivesLineSaysEverythingThatWentIntoAndOutOfTheHold(GameTestHelper helper) {
        staged(helper, X + 704, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogSorter");
            TestCharters.join(helper, server, charter, founder, miner.player());
            PodEntity pod = boarded(stage, miner);
            long from = size(stage);
            out(stage, pod);
            load(pod, OreType.IRONIUM, 4);
            load(pod, OreType.BRONZIUM, 1);
            pod.cargo().removeAt(pod, HoldReason.DUMPED, 0, 1);
            pod.cargo().removeAt(pod, HoldReason.BY_HAND, 1, 1);
            // A stack moved within the hold is nothing.
            ItemStack moved = pod.cargo().removeAt(pod, HoldReason.BY_HAND, 2, 1);
            pod.cargo().setAt(pod, HoldReason.BY_HAND, 0, moved);
            back(stage, pod);
            BlockPos processor = terminal(stage, 0, TerminalTypes.ORE_PROCESSOR);
            sell(stage, miner, processor);
            has(stage, one(stage, from, "dive"), """
                    {"in":{"mined/bronzium":1,"mined/ironium":4},
                     "out":{"by_hand/ironium":1,"dumped/ironium":1,"sold/bronzium":1,"sold/ironium":2},
                     "result":"sale"}""");
            if (pod.cargo().occupied() != 0
                    || !PlayLogLines.after(server, from, "moved").isEmpty()) {
                throw failure(helper, "all of it should be on the dive's line: %s", linesAfter(stage, from));
            }

            // What moves in town is told as its own line when the pod next goes out.
            load(pod, OreType.IRONIUM, 2);
            pod.cargo().dump(pod, HoldReason.DUMPED);
            load(pod, OreType.BRONZIUM, 1);
            from = size(stage);
            out(stage, pod);
            has(
                    stage,
                    one(stage, from, "moved"),
                    "{\"in\":{\"mined/bronzium\":1,\"mined/ironium\":2},\"out\":{\"dumped/ironium\":2}}");
            pod.discard();
            miner.leave();
        });
    }

    /** A stop in mid-dive leaves the dive's ore for its line, whoever has the controls by then. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStopInMidDiveLeavesTheOreForTheDivesLine(GameTestHelper helper) {
        staged(helper, X + 896, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogFirstPilot");
            MockPlayer relief = pilot(stage, "LogSecondPilot");
            TestCharters.join(helper, server, charter, founder, miner.player());
            TestCharters.join(helper, server, charter, founder, relief.player());
            PodEntity pod = boarded(stage, miner);
            long from = size(stage);
            out(stage, pod);
            load(pod, OreType.IRONIUM, 1);
            miner.player().stopRiding();
            board(stage, relief, pod);
            load(pod, OreType.IRONIUM, 1);
            PlayLog.poll(server);
            PlayLog.stopping(server);
            if (!PlayLogLines.after(server, from, "moved").isEmpty()) {
                throw failure(helper, "a dive still out keeps its counts: %s", linesAfter(stage, from));
            }
            Tag saved = PlayLogData.CODEC
                    .encodeStart(NbtOps.INSTANCE, PlayLogData.get(server))
                    .getOrThrow();
            WorldData.replace(
                    server,
                    PlayLogData.TYPE,
                    PlayLogData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());
            back(stage, pod);
            sell(stage, relief, terminal(stage, 0, TerminalTypes.ORE_PROCESSOR));
            has(
                    stage,
                    one(stage, from, "dive"),
                    "{\"in\":{\"mined/ironium\":2},\"out\":{\"sold/ironium\":2},\"result\":\"sale\"}");
            pod.discard();
            miner.leave();
            relief.leave();
        });
    }

    /** A pod that a command or the void takes is in the log, and one the mod places as a wreck is only found. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodTakenByACommandOrTheVoidIsLogged(GameTestHelper helper) {
        staged(helper, X + 768, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            long from = size(stage);
            PodEntity found = Pods.spawn(
                            stage.level(), PodRegistry.POD, EntitySpawnReason.STRUCTURE, PodReason.FOUND, made -> {
                                made.setPos(stage.away());
                                made.setHull(0f);
                            })
                    .orElseThrow();
            has(stage, one(stage, from, "pod"), "{\"why\":\"found\"}");

            from = size(stage);
            server.getCommands()
                    .performPrefixedCommand(server.createCommandSourceStack(), "kill " + found.getStringUUID());
            has(stage, one(stage, from, "pod"), "{\"why\":\"destroyed\"}");

            PodEntity falling = pod(stage, PodRegistry.POD, stage.away());
            from = size(stage);
            // level-height: below the whole level, whatever its layer, is the void
            falling.setPos(stage.away().x, stage.level().getMinY() - 200, stage.away().z);
            falling.tick();
            if (!falling.isRemoved()) {
                throw failure(helper, "the void should take the pod");
            }
            has(stage, one(stage, from, "pod"), "{\"why\":\"destroyed\"}");
        });
    }

    /** Money is the payer's only inside their own action, and a part fitted by hand is told. */
    @GameTest(maxTicks = MAX_TICKS)
    public void moneyNamesNobodyOutsideItsPayersAction(GameTestHelper helper) {
        staged(helper, X + 832, (stage, charter, founder) -> {
            MinecraftServer server = stage.server();
            MockPlayer miner = pilot(stage, "LogPayer");
            TestCharters.join(helper, server, charter, founder, miner.player());
            try {
                PlayLog.acting(miner.player(), () -> {
                    throw new IllegalStateException("an action that fails");
                });
            } catch (IllegalStateException expected) {
                // The payer must not outlive it.
            }
            long from = size(stage);
            TestMoney.deposit(server, charter, 5);
            nobody(stage, from);

            from = size(stage);
            PlayLog.acting(miner.player(), () -> TestMoney.deposit(server, charter, 5));
            has(stage, one(stage, from, "money"), "{\"player\":1}");
            from = size(stage);
            TestMoney.deposit(server, charter, 5);
            nobody(stage, from);

            // A refund inside another player's action is nobody's, and is no income.
            from = size(stage);
            PlayLog.acting(
                    miner.player(),
                    () -> Charters.refund(
                            server,
                            charter,
                            LooseEntries.charge("test/refunded", Cost.Kind.CHOICE, Often.NO_LIMIT, 30)
                                    .refund()));
            nobody(stage, from);
            has(stage, one(stage, from, "money"), "{\"way\":\"refund\",\"account_change\":30}");

            // A message's bonus that an action sets off is nobody's.
            from = size(stage);
            PlayLog.acting(miner.player(), () -> {
                Transmissions.fire(server, charter, Identifier.fromNamespaceAndPath("deepcharter", "t07"));
                return 0;
            });
            nobody(stage, from);

            PodEntity pod = pod(stage, PodRegistry.POD, stage.home());
            PodComponents.register(pod, charter);
            from = size(stage);
            PartFitting.fit(miner.player(), pod, ComponentTrack.SCANNER, 1);
            has(stage, one(stage, from, "pod"), "{\"why\":\"fitted\"}");
            pod.discard();
            miner.leave();
        });
    }

    private static void nobody(Stage stage, long from) {
        JsonObject line = one(stage, from, "money");
        if (line.has("player") || line.has("minutes")) {
            throw failure(stage.helper(), "nobody moved this money: %s", line);
        }
    }

    /** A part of a payment is written with the keys of its record, which is what the tool is held to. */
    @GameTest
    public void aPartOfAPaymentIsWrittenWithTheKeysOfItsRecord(GameTestHelper helper) {
        Line money = new Line.Money(
                Optional.empty(), Optional.empty(), "in", List.of(new Line.Item("x", 1.0, 1L, 1L)), 1L, 0L, 1L, 0L);
        Set<String> written = new TreeSet<>(JsonParser.parseString(Line.write(money))
                .getAsJsonObject()
                .getAsJsonArray("parts")
                .get(0)
                .getAsJsonObject()
                .keySet());
        Set<String> expected = new TreeSet<>();
        for (RecordComponent component : Line.Item.class.getRecordComponents()) {
            expected.add(component.getName());
        }
        if (!written.equals(expected)) {
            throw failure(helper, "a part should write %s, writes %s", expected, written);
        }
        helper.succeed();
    }

    /** The writer gives each kind of line exactly the keys of its record, which is what the tool is held to. */
    @GameTest
    public void everyKindOfLineIsWrittenWithTheKeysOfItsRecord(GameTestHelper helper) {
        for (Class<?> kind : Line.class.getPermittedSubclasses()) {
            RecordComponent[] components = kind.getRecordComponents();
            Set<String> expected = new TreeSet<>(Set.of("v", "type"));
            Object[] values = new Object[components.length];
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                expected.add(components[i]
                        .getName()
                        .replaceAll("(?<!^)(?=[A-Z])", "_")
                        .toLowerCase(Locale.ROOT));
                types[i] = components[i].getType();
                values[i] = sample(components[i].getGenericType());
            }
            Line line;
            try {
                line = (Line) kind.getDeclaredConstructor(types).newInstance(values);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("cannot make a sample " + kind.getSimpleName(), e);
            }
            Set<String> written = new TreeSet<>(
                    JsonParser.parseString(Line.write(line)).getAsJsonObject().keySet());
            if (!written.equals(expected)) {
                throw failure(helper, "%s should write %s, writes %s", kind.getSimpleName(), expected, written);
            }
        }
        helper.succeed();
    }

    private static Object sample(Type type) {
        if (type instanceof ParameterizedType generic) {
            Type raw = generic.getRawType();
            if (raw == Optional.class) {
                return Optional.of(sample(generic.getActualTypeArguments()[0]));
            }
            return raw == List.class ? List.of() : Map.of();
        }
        if (type == String.class) {
            return "x";
        }
        if (type == boolean.class) {
            return true;
        }
        if (type == double.class || type == Double.class) {
            return 1.0;
        }
        return type == long.class ? (Object) 1L : (Object) 1;
    }

    /** A record from another version is left alone, and the server goes on. */
    @GameTest
    public void aRecordFromAnotherVersionIsKeptAndStopsNothing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        CompoundTag other = new CompoundTag();
        other.putInt("version", PlayLogData.VERSION + 1);
        other.putString("log", "from a later build");
        PlayLogData data = PlayLogData.CODEC.parse(NbtOps.INSTANCE, other).getOrThrow();
        MockPlayer mock = MockPlayers.join(helper, "LogLater");
        mock.player().setGameMode(GameType.SURVIVAL);
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        if (!mock.player().startRiding(pod)) {
            throw failure(helper, "the pilot could not mount the pod");
        }
        WorldData.with(server, PlayLogData.TYPE, data, () -> {
            PlayLog.poll(server);
            HullLosses.take(pod, HullCause.LAVA, 10_000f);
        });
        Tag again = PlayLogData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        if (!again.equals(other)) {
            throw failure(helper, "the other version's record should be written back as it was, got %s", again);
        }
        pod.discard();
        mock.leave();
        helper.succeed();
    }

    /** The file stays under its limit, keeps one older file, outlives a cut line and survives a write that fails. */
    @GameTest
    public void theFileHasALimitAndAFailedWriteThrowsNothing(GameTestHelper helper) {
        try {
            Path folder = Files.createTempDirectory("playlog");
            Path path = folder.resolve("log.jsonl");
            PlayLogFile log = new PlayLogFile(path, 20);
            log.append("{\"n\":1}");
            log.append("{\"n\":2}");
            log.append("{\"n\":3}");
            List<String> older = Files.readAllLines(PlayLogFile.older(path));
            if (!Files.readAllLines(path).equals(List.of("{\"n\":3}"))
                    || !older.equals(List.of("{\"n\":1}", "{\"n\":2}"))) {
                throw failure(helper, "at the limit the log should start again, older file %s", older);
            }
            Files.writeString(path, "{\"cut");
            log.append("{\"n\":4}");
            if (!Files.readAllLines(path).equals(List.of("{\"cut", "{\"n\":4}"))) {
                throw failure(helper, "a cut line should stay alone, got %s", Files.readAllLines(path));
            }
            Path blocked = Files.createDirectory(folder.resolve("blocked"));
            PlayLogFile cannot = new PlayLogFile(blocked, 1000);
            cannot.append("{}");
            cannot.append("{}");
            try (var walk = Files.walk(folder)) {
                for (Path one : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(one);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        helper.succeed();
    }
}
