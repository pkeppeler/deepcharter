package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractView;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyEvents;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoadLamps;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2201: a new player arrives at the Haul Road's head, signs on there while the town is dark, and
 * finds their own nearly dry Mole at the motor pool, or reports straight to town.
 */
public class RoadArrivalTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    private static final AtomicReference<LevelData.@Nullable RespawnData> BUILT_SPAWN = new AtomicReference<>();

    static {
        // The game test server moves the world spawn before its first test.
        ColonyEvents.BUILT.register((server, colony) -> BUILT_SPAWN.compareAndSet(null, server.getRespawnData()));
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static HaulRoad road(GameTestHelper helper) {
        return HaulRoad.of(server(helper)).orElseThrow(() -> failure(helper, "the test colony has no Haul Road"));
    }

    private static BlockPos anchor(GameTestHelper helper, ColonyAnchor anchor) {
        ColonySite.Placed colony =
                ColonySite.get(server(helper)).placed().orElseThrow(() -> failure(helper, "the colony is not built"));
        return TestColony.anchor(colony, anchor);
    }

    private static List<BlockPos> bays(HaulRoad road) {
        return road.stalls().stream().map(HaulRoad.Spot::pos).toList();
    }

    /** A new player on a charter of their own, in survival, at {@code at} in the overworld. */
    private static MockPlayer member(GameTestHelper helper, String name, Vec3 at) {
        MockPlayer mock = MockPlayers.join(helper, name);
        RoadLamps.stepOffOnFinish(helper, mock);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.teleportTo(server(helper).overworld(), at, 0f, 0f);
        found(helper, mock);
        return mock;
    }

    private static void found(GameTestHelper helper, MockPlayer mock) {
        expect(
                helper,
                Charters.found(
                                server(helper),
                                mock.player().getUUID(),
                                "road " + UUID.randomUUID().toString().substring(0, 8))
                        .isEmpty(),
                "founding a charter should succeed");
    }

    /** The player stands before {@code terminal}, on the side its screen faces. */
    private static void before(GameTestHelper helper, MockPlayer mock, BlockPos terminal, Direction facing) {
        mock.teleportTo(
                server(helper).overworld(),
                Vec3.atBottomCenterOf(terminal.relative(facing)),
                facing.getOpposite().toYRot(),
                0f);
    }

    @GameTest(environment = "deepcharter-test:road_arrival", maxTicks = MAX_TICKS)
    public void sixNewPlayersArriveOnSpotsOfTheirOwnAtTheRoadHeadFacingTown(GameTestHelper helper) {
        HaulRoad road = road(helper);
        LevelData.RespawnData spawn = BUILT_SPAWN.get();
        expect(helper, spawn != null, "the colony was not built when the server started");
        ColonySpawns.forgetPromises();
        List<Supplier<Optional<MockPlayer>>> arriving = new ArrayList<>();
        LevelData.RespawnData before = server(helper).getRespawnData();
        server(helper).setRespawnData(Objects.requireNonNull(spawn));
        try {
            for (int i = 0; i < 6; i++) {
                arriving.add(MockPlayers.arrive(helper, "road-" + i));
            }
        } finally {
            server(helper).setRespawnData(before);
        }
        List<ServerPlayer> joined = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    while (joined.size() < arriving.size()) {
                        Optional<MockPlayer> next = arriving.get(joined.size()).get();
                        expect(helper, next.isPresent(), "player %s is still loading", joined.size());
                        joined.add(next.orElseThrow().player());
                    }
                })
                .thenExecute(() -> {
                    List<BlockPos> spots =
                            road.spawnSpots().stream().map(HaulRoad.Spot::pos).toList();
                    expect(
                            helper,
                            joined.stream()
                                            .map(ServerPlayer::blockPosition)
                                            .distinct()
                                            .count()
                                    == joined.size(),
                            "no two players share a spot");
                    for (ServerPlayer player : joined) {
                        expect(
                                helper,
                                spots.contains(player.blockPosition()),
                                "%s should be on a road head spot, is at %s",
                                player.getScoreboardName(),
                                player.position());
                        expect(helper, player.level().noCollision(player), "%s is inside a block", player.position());
                        expect(
                                helper,
                                player.getYRot() == Direction.EAST.toYRot(),
                                "%s should face the town, faces %s",
                                player.getScoreboardName(),
                                player.getYRot());
                    }
                })
                .thenSucceed();
    }

    @GameTest(environment = "deepcharter-test:road_arrival", maxTicks = MAX_TICKS)
    public void theRoadHeadsTerminalSignsYouOnWhileTheTownsIsDark(GameTestHelper helper) {
        RoadLamps.darkenOnFinish(helper);
        HaulRoad road = road(helper);
        ServerLevel level = server(helper).overworld();
        BlockPos town = anchor(helper, ColonyAnchor.CONTRACT_TERMINAL);
        MockPlayer[] signed = new MockPlayer[1];
        FarChunks.awaitEntityTicking(helper, level, List.of(road.terminal().pos(), town), index -> {
            if (index != 1) {
                return;
            }
            WorldData.with(server(helper), TownPower.TYPE, new TownPower(), () -> {
                MockPlayer mock = MockPlayers.join(helper, "signs-on");
                RoadLamps.stepOffOnFinish(helper, mock);
                mock.player().setGameMode(GameType.SURVIVAL);
                before(helper, mock, town, level.getBlockState(town).getValue(BlockStateProperties.HORIZONTAL_FACING));
                CompoundTag args = new CompoundTag();
                args.putString(
                        ContractActions.NAME_KEY,
                        "dark " + mock.player().getUUID().toString().substring(0, 8));
                expect(
                        helper,
                        Terminals.act(mock.player(), town, ContractActions.FOUND, args)
                                .equals(Optional.of(TerminalRefusal.NO_POWER)),
                        "the town's contract terminal is dark until the gate has power");
                before(helper, mock, road.terminal().pos(), road.terminal().facing());
                mock.announceChannel(TerminalViewPayload.TYPE);
                expect(
                        helper,
                        Terminals.act(mock.player(), road.terminal().pos(), ContractActions.FOUND, args)
                                .isEmpty(),
                        "the road head's terminal is lit from the start");
                signed[0] = mock;
            });
            WorldData.with(
                    server(helper),
                    TownPower.TYPE,
                    TownPowers.on(),
                    () -> expect(
                            helper,
                            Terminals.canServe(server(helper), ContractTerminal.TYPE, town),
                            "with power the town's terminal serves"));
            helper.runAfterDelay(2, () -> {
                expect(
                        helper,
                        signed[0]
                                .payloadsOf(TerminalViewPayload.class)
                                .getLast()
                                .view()
                                .feature(ContractView.class)
                                .map(ContractView::road)
                                .orElse(false),
                        "the screen that signed them on offers the way to town at once");
                signed[0].leave();
                helper.succeed();
            });
        });
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void nineCrewMembersAtThePoolEachGetANearlyDryMoleOfTheirOwn(GameTestHelper helper) {
        HaulRoad road = road(helper);
        ServerLevel level = server(helper).overworld();
        boolean[] ticking = {false};
        boolean[] done = {false};
        FarChunks.awaitEntityTicking(helper, level, bays(road), index -> ticking[0] = true);
        TestTicks.each(helper, () -> {
            if (done[0]
                    || !ticking[0]
                    || !bays(road).stream()
                            .allMatch(bay -> level.isPositionEntityTicking(bay)
                                    && level.areEntitiesLoaded(ChunkPos.pack(bay)))) {
                return;
            }
            done[0] = true;
            WorldData.swap(server(helper))
                    .with(HangarData.TYPE, new HangarData())
                    .with(Serials.TYPE, new Serials())
                    .run(() -> issueNine(helper, road));
            helper.succeed();
        });
    }

    private static void issueNine(GameTestHelper helper, HaulRoad road) {
        List<PodEntity> pods = new ArrayList<>();
        try {
            for (int i = 0; i < 9; i++) {
                MockPlayer mock = member(
                        helper, "pool-" + i, Vec3.atBottomCenterOf(road.shaft()).add(0, 0, -8));
                expect(helper, MoleIssue.issue(server(helper), mock.player()), "player %s is issued a Mole", i);
                PodEntity pod = moleOf(helper, mock);
                pods.add(pod);
                expect(
                        helper,
                        pod.fuel() == HangarTuning.DEFAULT.motorPoolFuel(),
                        "the Mole is nearly dry, has %s",
                        pod.fuel());
                expect(helper, PodFuelSlot.container(pod).isEmpty(), "no spare to drink it at once");
                expect(
                        helper,
                        pod.hull() == HangarTuning.DEFAULT.motorPoolHull(),
                        "a pool Mole is dented, hull %s",
                        pod.hull());
                expect(helper, pod.level().noCollision(pod.getBoundingBox()), "Mole %s is clear of blocks", i);
                if (i < road.stalls().size()) {
                    BlockPos bay = road.stalls().get(i).pos();
                    expect(
                            helper,
                            pod.position().equals(Vec3.atBottomCenterOf(bay)),
                            "Mole %s is in bay %s at %s, is at %s",
                            i,
                            i + 1,
                            bay.toShortString(),
                            pod.position());
                }
                mock.leave();
            }
            for (int i = 0; i < pods.size(); i++) {
                for (int j = i + 1; j < pods.size(); j++) {
                    expect(
                            helper,
                            !pods.get(i).getBoundingBox().intersects(pods.get(j).getBoundingBox()),
                            "Moles %s and %s overlap",
                            i,
                            j);
                }
            }
        } finally {
            pods.forEach(PodEntity::discard);
        }
    }

    private static PodEntity moleOf(GameTestHelper helper, MockPlayer mock) {
        UUID id = HangarData.get(server(helper))
                .slotOf(mock.player().getUUID())
                .orElseThrow(() -> failure(helper, "the player holds no Mole"))
                .pod();
        // entity-query: the pod was added on this tick to a ticking chunk, so the lookup finds it
        if (server(helper).overworld().getEntity(id) instanceof PodEntity pod) {
            return pod;
        }
        throw failure(helper, "the Mole %s is not in the world", id);
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theSpareFuelOfAPoolMoleComesWhenItsMoleReachesTheLitTown(GameTestHelper helper) {
        HaulRoad road = road(helper);
        ServerLevel level = server(helper).overworld();
        BlockPos town = anchor(helper, ColonyAnchor.HANGAR);
        List<BlockPos> wanted = new ArrayList<>(bays(road));
        wanted.add(town);
        int[] ticking = {0};
        boolean[] done = {false};
        FarChunks.awaitEntityTicking(helper, level, wanted, index -> ticking[0]++);
        TestTicks.each(helper, () -> {
            if (done[0]
                    || ticking[0] < wanted.size()
                    || !level.areEntitiesLoaded(ChunkPos.pack(bays(road).getFirst()))) {
                return;
            }
            done[0] = true;
            WorldData.swap(server(helper))
                    .with(HangarData.TYPE, new HangarData())
                    .with(Serials.TYPE, new Serials())
                    .with(TownPower.TYPE, TownPowers.on())
                    .run(() -> {
                        MockPlayer mock = member(
                                helper,
                                "spare-owed",
                                Vec3.atBottomCenterOf(bays(road).getFirst()));
                        expect(helper, MoleIssue.issue(server(helper), mock.player()), "issued at the pool");
                        PodEntity pod = moleOf(helper, mock);
                        SpareFuel.hand(server(helper), mock.player());
                        expect(helper, PodFuelSlot.container(pod).isEmpty(), "no spare while it is in the bay");
                        pod.setPos(Vec3.atBottomCenterOf(town).add(0, 0, 12));
                        SpareFuel.hand(server(helper), mock.player());
                        expect(
                                helper,
                                pod.fuel() == HangarTuning.DEFAULT.motorPoolFuel(),
                                "nothing fills the tank, holds %s",
                                pod.fuel());
                        expect(helper, PodFuelSlot.container(pod).isEmpty(), "nor the fuel slot");
                        expect(
                                helper,
                                mock.player().getInventory().countItem(FuelRegistry.BIOFUEL)
                                        == HangarTuning.DEFAULT.spareBiofuel(),
                                "in the lit town the spare is in the pack");
                        mock.player().getInventory().clearContent();
                        SpareFuel.hand(server(helper), mock.player());
                        expect(
                                helper,
                                mock.player().getInventory().countItem(FuelRegistry.BIOFUEL) == 0,
                                "it comes once");
                        pod.discard();
                        mock.leave();
                    });
            helper.succeed();
        });
    }

    @GameTest(environment = "deepcharter-test:road_arrival", maxTicks = MAX_TICKS)
    public void reportingStraightPutsACrewMemberInTownByTheHangar(GameTestHelper helper) {
        RoadLamps.darkenOnFinish(helper);
        HaulRoad road = road(helper);
        ServerLevel level = server(helper).overworld();
        BlockPos hangar = anchor(helper, ColonyAnchor.HANGAR);
        MockPlayer[] sent = new MockPlayer[1];
        FarChunks.awaitEntityTicking(helper, level, List.of(road.terminal().pos(), hangar), index -> {
            if (index != 1) {
                return;
            }
            MockPlayer[] founder = new MockPlayer[1];
            // A real founding at the road, so the lot's line is held as it is in play.
            WorldData.with(
                    server(helper),
                    SalvageLotsData.TYPE,
                    new SalvageLotsData(),
                    () -> SalvageLots.inAYard(() -> founder[0] = member(
                            helper,
                            "straight",
                            Vec3.atBottomCenterOf(road.terminal()
                                    .pos()
                                    .relative(road.terminal().facing())))));
            MockPlayer mock = founder[0];
            expect(
                    helper,
                    Terminals.act(
                                    mock.player(),
                                    road.terminal().pos(),
                                    ContractActions.REPORT_STRAIGHT,
                                    new CompoundTag())
                            .isEmpty(),
                    "a crew member with no Mole may report straight to town");
            // Off the charter again at once, so no Mole is issued into the shared bay.
            Charters.leave(server(helper), mock.player().getUUID());
            sent[0] = mock;
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    expect(helper, sent[0] != null, "the road head's chunk is not ticking yet");
                    ServerPlayer player = sent[0].player();
                    expect(
                            helper,
                            player.blockPosition().closerThan(hangar, HangarTuning.DEFAULT.bayRadius() + 8),
                            "the player should be by the hangar at %s, is at %s",
                            hangar.toShortString(),
                            player.position());
                    expect(helper, player.level().noCollision(player), "inside a block at %s", player.position());
                })
                .thenWaitUntil(() -> expect(
                        helper,
                        level.areEntitiesLoaded(ChunkPos.pack(hangar)),
                        "the hangar's entities are not loaded yet"))
                // The town is dark, so the salvage lot's line has not come; with the fuse in it comes, once.
                .thenIdle(2)
                .thenExecute(() -> {
                    expect(helper, lotLines(sent[0]) == 0, "no lot line in a dark town, got %s", lotLines(sent[0]));
                    WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), () -> {
                        SpareFuel.hand(server(helper), sent[0].player());
                        SpareFuel.hand(server(helper), sent[0].player());
                    });
                })
                .thenIdle(2)
                .thenExecute(() -> expect(
                        helper, lotLines(sent[0]) == 1, "one lot line in the lit town, got %s", lotLines(sent[0])))
                .thenExecute(() -> WorldData.swap(server(helper))
                        .with(HangarData.TYPE, new HangarData())
                        .with(Serials.TYPE, new Serials())
                        .run(() -> issuedInTheHangar(helper, sent[0], hangar)))
                .thenSucceed();
    }

    /** A world built before the Haul Road keeps the old arrival: the hangar's Mole, and T06 to the charter. */
    @GameTest(environment = "deepcharter-test:road_arrival", maxTicks = MAX_TICKS)
    public void aWorldWithNoRoadStillSendsT06WithItsHangarMole(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos hangar = anchor(helper, ColonyAnchor.HANGAR);
        FarChunks.awaitEntityTicking(
                helper,
                level,
                hangar,
                () -> WorldData.swap(server(helper))
                        .with(HangarData.TYPE, new HangarData())
                        .with(Serials.TYPE, new Serials())
                        .with(HaulRoadData.TYPE, HaulRoadData.TYPE.constructor().get())
                        .run(() -> {
                            MockPlayer mock = MockPlayers.join(helper, "old-world");
                            RoadLamps.stepOffOnFinish(helper, mock);
                            mock.player().setGameMode(GameType.SURVIVAL);
                            mock.teleportTo(
                                    helper.getLevel().getServer().overworld(), Vec3.atBottomCenterOf(hangar), 0f, 0f);
                            issuedInTheHangar(helper, mock, hangar);
                            Charter charter = Charters.readableCharterOf(
                                            server(helper), mock.player().getUUID())
                                    .orElseThrow();
                            expect(
                                    helper,
                                    TransmissionData.get(server(helper))
                                            .progress(charter.id())
                                            .fired()
                                            .contains(Hangar.MOLE_TRANSMISSION),
                                    "T06 is sent");
                            helper.succeed();
                        }));
    }

    private static long lotLines(MockPlayer mock) {
        return mock.chatMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents words
                        && words.getKey().equals("message.deepcharter.surface.salvage_lot"))
                .count();
    }

    /** Signed on again in town, the player who reported straight is issued a full Mole in the hangar. */
    private static void issuedInTheHangar(GameTestHelper helper, MockPlayer mock, BlockPos hangar) {
        found(helper, mock);
        expect(helper, MoleIssue.issue(server(helper), mock.player()), "a Mole in town");
        PodEntity pod = moleOf(helper, mock);
        try {
            expect(
                    helper,
                    pod.blockPosition().closerThan(hangar, HangarTuning.DEFAULT.bayRadius() + 4),
                    "the Mole is in the hangar, at %s",
                    pod.position());
            expect(helper, pod.fuel() == PodTuning.DEFAULT.shell().fullFuel(), "full, holds %s", pod.fuel());
            expect(helper, pod.hull() == pod.maxHull(), "a hangar Mole is whole, hull %s", pod.hull());
            expect(helper, PodFuelSlot.container(pod).isEmpty(), "nothing goes in the fuel slot by itself");
            expect(
                    helper,
                    mock.player().getInventory().countItem(FuelRegistry.BIOFUEL) == HangarTuning.DEFAULT.spareBiofuel(),
                    "the spare is in the pilot's pack, which holds %s",
                    mock.player().getInventory().countItem(FuelRegistry.BIOFUEL));
        } finally {
            pod.discard();
            mock.leave();
        }
    }
}
