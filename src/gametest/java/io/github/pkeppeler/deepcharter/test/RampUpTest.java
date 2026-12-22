package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrders;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.rampup.RampUpData;
import io.github.pkeppeler.deepcharter.rampup.RampUpMark;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2199: each player's first pod, dig, sale, upgrade and dive are timed once, at their own play
 * time, through the game's own events, and {@code /deepcharter rampup} prints them.
 */
public class RampUpTest {
    private static final int Z = 3000;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;
    private static final int DRILL_X = 47000;
    private static final int CREW_X = 47064;
    private static final long START = 20L * 60 * 5;
    private static final BlockPos PROCESSOR = new BlockPos(2, 1, 2);
    private static final BlockPos UPGRADE = new BlockPos(2, 1, 5);

    private static void playedFor(ServerPlayer player, long ticks) {
        player.getStats().setValue(player, Stats.CUSTOM.get(Stats.PLAY_TIME), (int) ticks);
    }

    private static Optional<RampUpData.Entry> entry(GameTestHelper helper, ServerPlayer player) {
        return RampUpData.get(helper.getLevel().getServer()).entry(player.getUUID());
    }

    private static Map<RampUpMark, Long> marks(GameTestHelper helper, ServerPlayer player) {
        return entry(helper, player).map(RampUpData.Entry::marks).orElse(Map.of());
    }

    /**
     * Carves the room round {@code at} and runs {@code then} once a pod can tick there. Call it from the test method.
     * The worker threads load the room's chunks first: a carve that generates them holds the server thread for
     * seconds and starves the batch (#1016).
     */
    private static void inRoom(GameTestHelper helper, ServerLevel level, Vec3 at, Runnable then) {
        int x = BlockPos.containing(at).getX() - 1;
        boolean[] carved = {false};
        boolean[] ticking = {false};
        boolean[] done = {false};
        // The room and the shell the carve seals round it.
        FarChunks.whenBlocksLoaded(helper, FarChunks.overBlocks(level, x - 5, Z - 5, x + 6, Z + 5), () -> {
            RoomCarver.carve(level, x - 4, x + 5, FLOOR - 8, FLOOR - 1, Z - 4, Z + 4, Blocks.STONE);
            RoomCarver.carve(level, x - 4, x + 5, FLOOR, FLOOR + 10, Z - 4, Z + 4, Blocks.AIR);
            carved[0] = true;
        });
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(at), () -> ticking[0] = true);
        TestTicks.each(helper, () -> {
            if (carved[0] && ticking[0] && !done[0]) {
                done[0] = true;
                then.run();
            }
        });
    }

    private static PodEntity podIn(ServerLevel level, EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    /** A pilot who holds sprint in layer 1: boarding, the drill's first slab and being down there, all for real. */
    @GameTest(maxTicks = MAX_TICKS)
    public void boardingDrillingAndBeingDownAreTimed(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 at = new Vec3(DRILL_X + 1, FLOOR, Z + 1);
        String name = "RampDriller";
        LogCapture log = LogCapture.start("Ramp-up: " + name + " ");
        MockPlayer mock = survivor(helper, name);
        Arrival<PodEntity> arrival = new Arrival<>("pod", "the far chunk ticks");
        inRoom(helper, level, at, () -> {
            mock.teleportTo(level, at, 0f, 0f);
            PodEntity pod = podIn(level, PodRegistry.POD, at);
            playedFor(mock.player(), START);
            if (!mock.player().startRiding(pod)) {
                throw failure(helper, "the pilot could not mount the pod");
            }
            mock.setInput(SPRINT);
            arrival.set(pod);
        });
        TestTicks.each(helper, () -> {
            if (!arrival.isPresent()) {
                return;
            }
            Map<RampUpMark, Long> marks = marks(helper, mock.player());
            if (marks.size() < 3) {
                return;
            }
            for (RampUpMark mark : List.of(RampUpMark.POD, RampUpMark.DIG, RampUpMark.DIVE)) {
                Long time = marks.get(mark);
                if (time == null || time < START) {
                    throw failure(helper, "%s should be timed at or after %s, got %s", mark, START, marks);
                }
            }
            long lines = log.infos().size();
            if (lines != 3) {
                throw failure(helper, "three marks should log three lines, got %s", log.infos());
            }
            arrival.get().discard();
            mock.leave();
            helper.succeed();
        });
    }

    /** The second seat of a Prospector gets the dive and not the pod: that one is for a pilot. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPassengerGetsTheDiveAndNoPilotsMark(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        Vec3 at = new Vec3(CREW_X + 1, FLOOR, Z + 1);
        MockPlayer pilot = survivor(helper, "RampPilot");
        MockPlayer passenger = survivor(helper, "RampRider");
        Arrival<PodEntity> arrival = new Arrival<>("pod", "the far chunk ticks");
        inRoom(helper, level, at, () -> {
            pilot.teleportTo(level, at, 0f, 0f);
            passenger.teleportTo(level, at, 0f, 0f);
            PodEntity pod = podIn(level, PodRegistry.PROSPECTOR, at);
            if (!pilot.player().startRiding(pod) || !passenger.player().startRiding(pod)) {
                throw failure(helper, "both should mount the Prospector");
            }
            pilot.setInput(SPRINT);
            arrival.set(pod);
        });
        TestTicks.each(helper, () -> {
            if (!arrival.isPresent() || !marks(helper, passenger.player()).containsKey(RampUpMark.DIVE)) {
                return;
            }
            Map<RampUpMark, Long> rider = marks(helper, passenger.player());
            if (rider.containsKey(RampUpMark.POD) || rider.containsKey(RampUpMark.DIG)) {
                throw failure(helper, "a passenger should get no pilot's mark, got %s", rider);
            }
            // The drill has to have broken rock, or a passenger's missing dig says nothing.
            if (!marks(helper, pilot.player()).containsKey(RampUpMark.DIG)) {
                return;
            }
            arrival.get().discard();
            pilot.leave();
            passenger.leave();
            helper.succeed();
        });
    }

    /** On the surface a pilot has a pod and has made no dive. */
    @GameTest(maxTicks = 100)
    public void aPodOnTheSurfaceIsNoDive(GameTestHelper helper) {
        MockPlayer mock = survivor(helper, "RampSurface");
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        if (!mock.player().startRiding(pod)) {
            throw failure(helper, "the pilot could not mount the pod");
        }
        TestTicks.each(helper, () -> {
            Map<RampUpMark, Long> marks = marks(helper, mock.player());
            if (pod.tickCount < 41 || !marks.containsKey(RampUpMark.POD)) {
                return;
            }
            if (marks.containsKey(RampUpMark.DIVE)) {
                throw failure(helper, "a pod on the surface made a dive: %s", marks);
            }
            pod.discard();
            mock.leave();
            helper.succeed();
        });
    }

    /**
     * Two players sell and buy at real terminals. Each mark is timed once and survives a relog, and one player's marks
     * never reach another.
     */
    @GameTest
    public void salesAndUpgradesAreTimedOnceForEachPlayerAndSurviveARelog(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        withTerminals(server, () -> {
            MockPlayer first = shopper(helper, "RampSeller");
            MockPlayer second = shopper(helper, "RampBuyer");
            PodEntity pod = ownPod(helper, first);
            LogCapture log = LogCapture.start("Ramp-up: RampSeller ");
            playedFor(first.player(), START);
            sell(helper, first);
            playedFor(first.player(), 2 * START);
            expectDone(helper, buyScanner(helper, first));
            playedFor(first.player(), 3 * START);
            sell(helper, first);
            playedFor(second.player(), 4 * START);
            sell(helper, second);

            Map<RampUpMark, Long> expected = Map.of(RampUpMark.SALE, START, RampUpMark.UPGRADE, 2 * START);
            expectMarks(helper, first.player(), expected);
            expectMarks(helper, second.player(), Map.of(RampUpMark.SALE, 4 * START));
            if (log.infos().size() != 2
                    || !log.infos().contains("Ramp-up: RampSeller reached first sale at 5:00 of play time")) {
                throw failure(helper, "each of the two marks should log one line, got %s", log.infos());
            }

            UUID id = first.player().getUUID();
            first.leave();
            MockPlayer again = MockPlayers.join(helper, "RampSeller", id);
            again.player().setGameMode(GameType.SURVIVAL);
            expectMarks(helper, again.player(), expected);
            if (entry(helper, again.player()).orElseThrow().played() < 3 * START) {
                throw failure(helper, "a relog should keep the play time, got %s", entry(helper, again.player()));
            }
            pod.discard();
            again.leave();
            second.leave();
            helper.succeed();
        });
    }

    /**
     * A cargo sale is a sale. A part of a work order pays nothing, so it is none, and the next real sale still
     * counts.
     */
    @GameTest
    public void aCargoSaleIsASaleAndAPartDeliveryIsNot(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        withTerminals(server, () -> {
            MockPlayer hauler = shopper(helper, "RampHauler");
            MockPlayer giver = shopper(helper, "RampGiver");
            PodEntity pod = ownPod(helper, hauler);
            pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.IRONIUM));
            playedFor(hauler.player(), START);
            BlockPos processor = visit(helper, hauler, PROCESSOR, TerminalTypes.ORE_PROCESSOR);
            expectDone(helper, Terminals.act(hauler.player(), processor, OreProcessor.SELL_CARGO, new CompoundTag()));
            expectMarks(helper, hauler.player(), Map.of(RampUpMark.SALE, START));

            playedFor(giver.player(), START);
            visit(helper, giver, PROCESSOR, TerminalTypes.ORE_PROCESSOR);
            giver.player().getInventory().add(OreRegistry.stack(WorkOrder.FOUNDERS_HANDS.ore()));
            CompoundTag order = new CompoundTag();
            order.putString(WorkOrders.ORDER_KEY, WorkOrder.FOUNDERS_HANDS.id().toString());
            expectDone(helper, Terminals.act(giver.player(), processor, WorkOrders.DELIVER, order));
            expectMarks(helper, giver.player(), Map.of());

            playedFor(giver.player(), 2 * START);
            sell(helper, giver);
            expectMarks(helper, giver.player(), Map.of(RampUpMark.SALE, 2 * START));
            pod.discard();
            hauler.leave();
            giver.leave();
            helper.succeed();
        });
    }

    /** Creative and spectator play is a test of something, not the player's opening. */
    @GameTest(maxTicks = 100)
    public void creativeAndSpectatorPlayIsNotTimed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = shopper(helper, "RampMaker");
        mock.player().setGameMode(GameType.CREATIVE);
        withTerminals(server, () -> sell(helper, mock));
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        if (!mock.player().startRiding(pod)) {
            throw failure(helper, "the pilot could not mount the pod");
        }
        TestTicks.each(helper, () -> {
            // Two looks at the pod in creative, then two in spectator, and only then survival.
            if (pod.tickCount == 41) {
                expectMarks(helper, mock.player(), Map.of());
                mock.player().setGameMode(GameType.SPECTATOR);
                mock.player().startRiding(pod);
            } else if (pod.tickCount == 82) {
                expectMarks(helper, mock.player(), Map.of());
                playedFor(mock.player(), START);
                mock.player().setGameMode(GameType.SURVIVAL);
                mock.player().startRiding(pod);
            } else if (pod.tickCount > 82 && marks(helper, mock.player()).containsKey(RampUpMark.POD)) {
                pod.discard();
                mock.leave();
                helper.succeed();
            }
        });
    }

    /** A player who had play time before anything timed them: nothing of theirs is ever timed. */
    @GameTest
    public void aPlayerFromBeforeIsNotMeasured(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        withTerminals(server, () -> {
            MockPlayer mock = shopper(helper, "RampVeteran");
            playedFor(mock.player(), START);
            WorldData.with(server, RampUpData.TYPE, new RampUpData(), () -> {
                sell(helper, mock);
                RampUpData.Entry entry = entry(helper, mock.player()).orElseThrow();
                if (entry.measured() || !entry.marks().isEmpty()) {
                    throw failure(helper, "a player from before should not be measured, got %s", entry);
                }
                String printed = command(server);
                if (!printed.contains("RampVeteran (online): not measured")) {
                    throw failure(helper, "the command should say so, printed:%n%s", printed);
                }
            });
            mock.leave();
            helper.succeed();
        });
    }

    /** The command lists offline players, and marks a first dive that is late or missing past the target. */
    @GameTest
    public void theCommandPrintsOneRowForEachPlayerOnlineOrNot(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        RampUpData data = new RampUpData();
        data.put(row("RampQuick", 40_000, Map.of(RampUpMark.POD, 3_600L, RampUpMark.DIVE, 14_460L)));
        data.put(row("RampSlow", 40_000, Map.of(RampUpMark.DIVE, 25_800L)));
        data.put(row("RampQuit", 36_000, Map.of(RampUpMark.POD, 3_600L)));
        data.put(row("RampNew", 1_200, Map.of()));
        WorldData.with(server, RampUpData.TYPE, data, () -> {
            String printed = command(server);
            for (String line : List.of(
                    "(idle time counts). Target: first dive by 20:00.",
                    "dive = first aboard a pod in layer 1 or deeper, any seat.\n",
                    "RampQuick (offline, played 33:20) | pod 3:00 | dig not yet | sale not yet | upgrade not yet"
                            + " | dive 12:03\n",
                    "| dive 21:30 | OVER THE TARGET\n",
                    "RampQuit (offline, played 30:00) | pod 3:00 | dig not yet | sale not yet | upgrade not yet"
                            + " | dive not yet | OVER THE TARGET\n",
                    "RampNew (offline, played 1:00) | pod not yet | dig not yet | sale not yet | upgrade not yet"
                            + " | dive not yet\n")) {
                if (!printed.contains(line)) {
                    throw failure(helper, "the command should print '%s', printed:%n%s", line, printed);
                }
            }
        });
        helper.succeed();
    }

    /** The saved form round-trips, and data of another version is kept as it was. */
    @GameTest
    public void theSavedTimesRoundTripAndKeepANewerVersion(GameTestHelper helper) {
        RampUpData data = new RampUpData();
        RampUpData.Entry entry = row("RampSaved", 500, Map.of(RampUpMark.DIG, 40L));
        data.put(entry);
        Tag saved = RampUpData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        RampUpData loaded = RampUpData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        if (!loaded.entries().equals(List.of(entry))) {
            throw failure(helper, "the times should load as saved, got %s", loaded.entries());
        }

        CompoundTag newer = new CompoundTag();
        newer.putInt("version", RampUpData.VERSION + 1);
        newer.put("players", new ListTag());
        RampUpData unreadable = RampUpData.CODEC.parse(NbtOps.INSTANCE, newer).getOrThrow();
        Tag written = RampUpData.CODEC.encodeStart(NbtOps.INSTANCE, unreadable).getOrThrow();
        if (unreadable.isReadable() || !written.equals(newer)) {
            throw failure(helper, "a newer version should be kept as read, got %s", written);
        }
        helper.succeed();
    }

    private static RampUpData.Entry row(String name, long played, Map<RampUpMark, Long> marks) {
        return new RampUpData.Entry(UUID.randomUUID(), name, true, played, marks);
    }

    /** What the server console is told by {@code /deepcharter rampup}, one line each. */
    private static String command(MinecraftServer server) {
        List<Component> messages = new ArrayList<>();
        CommandSource console = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                messages.add(message);
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        server.getCommands()
                .performPrefixedCommand(server.createCommandSourceStack().withSource(console), "deepcharter rampup");
        return messages.stream().map(message -> message.getString() + "\n").reduce("", String::concat);
    }

    private static void withTerminals(MinecraftServer server, Runnable body) {
        RepairState fresh = new RepairState();
        for (TerminalType type :
                List.of(TerminalTypes.FUEL_PUMP, TerminalTypes.ORE_PROCESSOR, TerminalTypes.UPGRADE_TERMINAL)) {
            type.parts().forEach(part -> fresh.insert(type, part));
        }
        WorldData.with(server, RepairState.TYPE, fresh, body);
    }

    private static MockPlayer shopper(GameTestHelper helper, String name) {
        MockPlayer mock = survivor(helper, name);
        TestCharters.found(helper, helper.getLevel().getServer(), mock.player());
        return mock;
    }

    private static MockPlayer survivor(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    private static PodEntity ownPod(GameTestHelper helper, MockPlayer mock) {
        MinecraftServer server = helper.getLevel().getServer();
        CharterId charter = Charters.charterOfOrThrow(server, mock.player().getUUID())
                .orElseThrow()
                .id();
        if (Charters.deposit(server, charter, 10_000).isPresent()) {
            throw failure(helper, "funding the account should succeed");
        }
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 7);
        PodComponents.register(pod, charter);
        return pod;
    }

    /** Places the terminal and stands the player two blocks from it. */
    private static BlockPos visit(GameTestHelper helper, MockPlayer mock, BlockPos relative, TerminalType type) {
        BlockPos pos = helper.absolutePos(relative);
        TerminalBlock.place(helper.getLevel(), pos, type.block().defaultBlockState(), 3);
        Vec3 centre = Vec3.atCenterOf(pos);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 2, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
        return pos;
    }

    private static void sell(GameTestHelper helper, MockPlayer mock) {
        BlockPos processor = visit(helper, mock, PROCESSOR, TerminalTypes.ORE_PROCESSOR);
        mock.player().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        expectDone(helper, Terminals.act(mock.player(), processor, OreProcessor.SELL_INVENTORY, new CompoundTag()));
    }

    private static Optional<TerminalRefusal> buyScanner(GameTestHelper helper, MockPlayer mock) {
        BlockPos terminal = visit(helper, mock, UPGRADE, TerminalTypes.UPGRADE_TERMINAL);
        CompoundTag args = new CompoundTag();
        args.putString(UpgradeTerminal.TRACK_KEY, ComponentTrack.SCANNER.id());
        args.putInt(UpgradeTerminal.TIER_KEY, 1);
        return Terminals.act(mock.player(), terminal, UpgradeTerminal.BUY, args);
    }

    private static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal) {
        if (refusal.isPresent()) {
            throw failure(helper, "the terminal should do it, refused: %s", refusal.get());
        }
    }

    private static void expectMarks(GameTestHelper helper, ServerPlayer player, Map<RampUpMark, Long> expected) {
        if (!marks(helper, player).equals(expected)) {
            throw failure(
                    helper, "%s should have %s, got %s", player.getScoreboardName(), expected, entry(helper, player));
        }
    }
}
