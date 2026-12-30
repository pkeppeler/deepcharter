package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveState;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.rampup.RampUpData;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.start.LaterStart;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
import io.github.pkeppeler.deepcharter.start.TestArrivalLines;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitTracks;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.BoreBot;
import io.github.pkeppeler.deepcharter.test.support.ClientTestWatchdog;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One later start (#2345) in the real world of a new game: the command, what every player finds, somebody who joins
 * afterwards, a dive down the shaft and home with a haul that sells, and the world saved and opened again. The mocks
 * have no client, so what a client draws is the evidence scenario's.
 */
abstract class LaterStartCases implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("LaterStart");
    private static final Duration LIMIT = Duration.ofMinutes(4);

    /** Ticks a leg of the Badger's drive onto the mouth may take: several times what each needs. */
    private static final int LEG_TICKS = 200;

    /** The trip is over well before this many ticks, or never. */
    private static final int TRIP_TICKS = 1_200;

    /** Rows of the shaft's end that a pilot goes down and up. */
    private static final int TRIP_ROWS = 24;

    private static final int TICKS_PER_SECOND = 20;

    /** Rows of plain rock laid under a pilot who bores on from the shaft's floor. */
    private static final int DIG_ROWS = 12;

    /** The chat's width, in GUI pixels, as a new player has it. */
    private static final int CHAT_WIDTH = 320;

    private final Stage stage;
    private final int crew;

    LaterStartCases(Stage stage, int crew) {
        this.stage = stage;
        this.crew = crew;
    }

    /** The one step of the handbook that is open next, or none once all are done. */
    private Optional<String> nextStep() {
        return switch (stage) {
            case LAYER_2 -> Optional.of("handbook/first_breach/breach_workings");
            case WRECK_FOUND -> Optional.of("handbook/company_property/find_prospector");
            case LAYER_3, LAYER_4, LAYER_4_BOTTOM, LAYER_5, LAYER_6, LAYER_7 -> Optional.empty();
        };
    }

    /** The whole test, for the concrete class's {@code runTest}. */
    final void playTheStage(ClientGameTestContext context) {
        ClientTestWatchdog.shared().arm(getClass().getSimpleName(), LIMIT);
        // The road takes as long to make as the rest of the world, and matters to where a new player stands: one stage.
        HaulRoadPins.built = stage == Stage.LAYER_2;
        try {
            play(context);
        } finally {
            HaulRoadPins.built = false;
        }
    }

    private void play(ClientGameTestContext context) {
        TestWorldSave save;
        // The longest dig, out to a wreck far from everybody, is cut short once.
        boolean restarts = stage == Stage.WRECK_FOUND && crew == 1;
        try (TestSingleplayerContext world = restarts ? stoppedInTheDig(context).open() : newWorld(context)) {
            TestServerContext server = world.getServer();
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            List<MockPlayer> mocks = new ArrayList<>();
            server.runOnServer(running -> {
                running.getPlayerList().getPlayers().forEach(player -> player.setGameMode(GameType.SURVIVAL));
                for (int i = 2; i <= crew; i++) {
                    mocks.add(arrive(running, i));
                }
            });
            if (!restarts) {
                server.runCommand("deepcharter start " + stage.getSerializedName());
            }
            settle(context, server, crew);
            server.runOnServer(running -> {
                everybodyHasTheirShare(running);
                theTownIsAwake(running);
                theWorldSaysSo(running);
                theShaftIsDug(running);
                everyHallShelters(running);
                theUndertowIsAsTheyLeftIt(running);
                require(LaterStart.begin(running, stage).isPresent(), "a world that was started late is started again");
            });
            if (stage.layer() >= PodSeals.FLOODED_LAYER) {
                theWaterStaysOut(context, server);
            }
            mocks.forEach(mock -> readTheirLines(context, server, mock));
            if (stage == Stage.LAYER_5) {
                theFirstPlayerIsToldOfTheDrill(context, server);
            }
            MockPlayer late = server.computeOnServer(running -> arrive(running, crew + 1));
            settle(context, server, crew + 1);
            server.runOnServer(this::everybodyHasTheirShare);
            readTheirLines(context, server, late);
            if (stage == Stage.WRECK_FOUND) {
                theDigLetsItsChunksGo(context, server);
                aMoleCanTowHer(context, server);
            }
            if (stage.layer() >= 3) {
                theShrineHasTheWreck(context, server, stage == Stage.LAYER_3);
            }
            server.runOnServer(running -> theirGoal(running, late, true));
            if (stage.layer() >= 4 && crew == 1) {
                aWidePodDrivesOntoTheMouthAndDropsOnSprint(context, server, late);
            }
            if (stage == Stage.LAYER_4 && crew == 1) {
                aWreckOnACableStays(context, server);
            }
            if (stage == Stage.LAYER_3 && crew == StageKits.CREW) {
                onlyDrivingAProspectorIsTheirGoal(context, server, mocks);
            }
            // A pod dives, and the world is saved and opened again, once for each stage: the crew's.
            if (crew == 1) {
                server.runOnServer(running -> late.leave());
                return;
            }
            dive(context, server, late);
            server.runOnServer(running -> {
                late.leave();
                mocks.forEach(MockPlayer::leave);
            });
            save = world.getWorldSave();
        }
        try (TestSingleplayerContext world = save.open()) {
            ClientWait.until(
                    context,
                    "the player in the reopened world",
                    client -> client.player != null && client.level != null);
            world.getServer().runOnServer(running -> {
                Started started = started(running);
                require(
                        started.players().size() == crew + 1
                                && started.unfitted().isEmpty()
                                && started.isDug(),
                        "the start is not done in the reopened world: " + started);
                theTownIsAwake(running);
                theShaftIsDug(running);
                require(
                        HangarData.get(running).state().moles().size() == crew + 1,
                        "the reopened world lost somebody's Mole");
            });
        }
    }

    private static TestSingleplayerContext newWorld(ClientGameTestContext context) {
        return context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(settings -> settings.setSeed("deepcharter-later-start"))
                .create();
    }

    /** A world of one player whose server stopped with the shaft half dug: the rest is dug once it is open again. */
    private TestWorldSave stoppedInTheDig(ClientGameTestContext context) {
        try (TestSingleplayerContext world = newWorld(context)) {
            TestServerContext server = world.getServer();
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            server.runOnServer(
                    running -> running.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL));
            server.runCommand("deepcharter start " + stage.getSerializedName());
            ClientWait.until(
                    context,
                    "a hundred slabs dug",
                    () -> server.computeOnServer(running -> started(running).dug() > 100),
                    () -> server.computeOnServer(running -> started(running).toString()));
            require(!server.computeOnServer(running -> started(running).isDug()), "the shaft is dug already");
            return world.getWorldSave();
        }
    }

    /** A new player where the road begins, or on the square of a town without one. */
    private static MockPlayer arrive(MinecraftServer server, int number) {
        BlockPos at = HaulRoad.of(server)
                .map(road -> road.spawnSpots().get(number - 1).pos())
                .orElseGet(() -> Colony.placed(server).orElseThrow().center().offset(number, 1, 0));
        MockPlayer mock = MockPlayers.join(server, "later-" + number, server.overworld(), Vec3.atBottomCenterOf(at));
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.announceChannel(TransmissionPayload.TYPE);
        return mock;
    }

    /** Waits until {@code players} have their pods and the shafts are dug, and logs the slowest tick of it. */
    private void settle(ClientGameTestContext context, TestServerContext server, int players) {
        long[] worst = {0};
        ClientWait.until(
                context,
                players + " players fitted out and the shafts dug",
                () -> server.computeOnServer(running -> {
                    for (long tick : running.getTickTimesNanos()) {
                        worst[0] = Math.max(worst[0], tick);
                    }
                    Started started = started(running);
                    return started.players().size() == players
                            && started.unfitted().isEmpty()
                            && started.isDug();
                }),
                () -> server.computeOnServer(running -> started(running).toString()));
        LOGGER.info("[later-start] {} for {}: slowest tick {} ms", stage, players, worst[0] / 1_000_000);
    }

    static Started started(MinecraftServer server) {
        return StartData.get(server).started().orElseThrow();
    }

    private void everybodyHasTheirShare(MinecraftServer server) {
        Started started = started(server);
        StageKits.Kit kit = StageKits.of(stage, crew);
        CharterId id = started.charter().orElseThrow();
        Charter charter = Charters.findOrThrow(server, id).orElseThrow();
        require(
                charter.account() == kit.dollars() && charter.debt() == kit.debt(),
                "the account has $" + charter.account() + " and owes $" + charter.debt());
        require(charter.roster().size() == started.players().size(), "not everybody is on the one charter");
        for (int number = 1; number <= started.players().size(); number++) {
            UUID player = started.players().get(number - 1);
            StageKits.Rig rig = StageKits.rig(stage, crew, number);
            PodEntity pod = podOf(server, player, rig.chassis());
            for (ComponentTrack track : ComponentTrack.values()) {
                require(
                        PodComponents.effectiveTier(pod, track) == rig.parts().getOrDefault(track, 0),
                        "player " + number + "'s " + track.id() + " works at tier "
                                + PodComponents.effectiveTier(pod, track));
            }
            require(
                    pod.hull() == pod.maxHull()
                            && pod.fuel() == PodTuning.DEFAULT.shell().fullFuel(),
                    "player " + number + "'s pod is not whole and full");
            require(pod.level().noCollision(pod), "player " + number + "'s pod stands in something");
            ServerPlayer online = Objects.requireNonNull(server.getPlayerList().getPlayer(player), "a player is gone");
            SuitTracks suit = Versioned.orThrow(online, SuitRegistry.TRACKS);
            require(suit.equals(rig.suit()), "player " + number + " wears " + suit);
            for (Consumable tool : rig.tools()) {
                require(
                        online.getInventory().contains(stack -> stack.is(RepairRegistry.item(tool))),
                        "player " + number + " has no " + tool);
            }
            String line = ObjectiveLine.of(server, online)
                    .map(found -> found.text().getString())
                    .orElse("none");
            LOGGER.info(
                    "[later-start] {} player {}: {} {}, objective: {}",
                    stage,
                    number,
                    PodComponents.registration(pod).orElseThrow().serial(),
                    rig.parts(),
                    line);
        }
        List<String> open = HandbookChapters.directives(server).stream()
                .filter(step -> !HandbookProgress.completedFor(
                                server, started.players().getFirst())
                        .contains(step))
                .map(step -> step.getPath())
                .toList();
        require(
                nextStep().map(open::contains).orElseGet(open::isEmpty)
                        && nextStep().map(next -> open.getFirst().equals(next)).orElse(true),
                "the open handbook steps are " + open);
    }

    private PodEntity theFirstPlayersPod(MinecraftServer server) {
        return podOf(
                server,
                started(server).players().getFirst(),
                StageKits.rig(stage, crew, 1).chassis());
    }

    /** The pod that carries {@code player}'s kit: their Mole, or the bigger pod registered with it. */
    private static PodEntity podOf(MinecraftServer server, UUID player, Chassis chassis) {
        PodEntity mole = Hangar.moleOf(server, player).orElseThrow();
        if (chassis.equals(Chassis.MOLE)) {
            return mole;
        }
        // The bay holds one bigger pod for each such player, handed out in their order.
        Started started = started(server);
        List<PodEntity> bigger = new ArrayList<>();
        for (UUID held : HangarData.get(server).held(started.charter().orElseThrow())) {
            Hangar.podOf(server, held)
                    .filter(pod -> pod.chassis().equals(chassis))
                    .ifPresent(bigger::add);
        }
        bigger.sort(Comparator.comparing(
                pod -> PodComponents.registration(pod).orElseThrow().serial()));
        long before = IntStream.range(1, started.players().indexOf(player) + 1)
                .filter(number -> StageKits.rig(started.stage(), started.crew(), number)
                        .chassis()
                        .equals(chassis))
                .count();
        return bigger.get((int) before);
    }

    private void theTownIsAwake(MinecraftServer server) {
        require(TownLights.lit(server), "the town is not lit");
        // The saved state is not the sight: what stood in view as the command ran has to change too.
        ServerLevel level = server.overworld();
        require(shows(level, TownLights.breaker(server).orElseThrow()), "the gate's breaker hangs open");
        require(!shows(level, TownLights.fuseRack(server).orElseThrow()), "the town's fuse is still in its box");
        for (Building building : Building.values()) {
            require(
                    shows(level, TownLights.breaker(server, building).orElseThrow()) == awake().contains(building),
                    building.id() + "'s breaker does not show whether it is awake");
            require(
                    Buildings.isAwake(server, building) == awake().contains(building),
                    building.id() + " should " + (awake().contains(building) ? "" : "not ") + "be awake");
        }
        BlockPos centre = Colony.placed(server).orElseThrow().center();
        List<BlockState> lamps = ColonyLayout.read(server).power().orElseThrow().lights().stream()
                .filter(light -> light.building().isEmpty())
                .map(light -> centre.offset(light.at()))
                .filter(level::isLoaded)
                .map(level::getBlockState)
                .filter(state -> state.hasProperty(TextureProperties.ACTIVE))
                .toList();
        long dark = lamps.stream()
                .filter(state -> !state.getValue(TextureProperties.ACTIVE))
                .count();
        require(!lamps.isEmpty() && dark == 0, dark + " of the town's " + lamps.size() + " lamps are out");
    }

    private static boolean shows(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getValue(TextureProperties.ACTIVE);
    }

    /** The buildings whose fuse a crew has put in by this stage. */
    private List<Building> awake() {
        return switch (stage) {
            case LAYER_2 -> List.of(Building.PAY_OFFICE, Building.BRICKWORKS);
            case WRECK_FOUND, LAYER_3 -> List.of(Building.PAY_OFFICE, Building.BRICKWORKS, Building.PERSONNEL_OFFICE);
            case LAYER_4, LAYER_4_BOTTOM, LAYER_5, LAYER_6, LAYER_7 -> List.of(Building.values());
        };
    }

    /** The play log says where the world began and names nobody, and nobody's opening is timed. */
    private void theWorldSaysSo(MinecraftServer server) {
        require(
                RampUpData.get(server).entries().stream().noneMatch(RampUpData.Entry::measured),
                "the ramp-up figures count a world that was started late");
        String log;
        try {
            log = Files.readString(PlayLog.path(server));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        require(
                log.contains("\"type\":\"start\",\"stage\":\"" + stage.getSerializedName() + "\",\"crew\":" + crew),
                "the play log does not say where the world began: " + log);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            require(
                    !log.contains(player.getScoreboardName())
                            && !log.contains(player.getUUID().toString()),
                    "the play log names a player");
        }
    }

    /**
     * The Badger's wreck: on its shrine while nobody has had one, and gone once a stage has handed one out to the only
     * charter there is, which counts as having had it (#2551).
     */
    private static void theShrineHasTheWreck(ClientGameTestContext context, TestServerContext server, boolean stands) {
        server.runOnServer(running -> Charters.allOrThrow(running)
                .forEach(charter -> require(
                        ShrineWreck.hasHadItsBadger(running, charter.id()) != stands,
                        "the charter " + charter.name() + " should " + (stands ? "not " : "")
                                + "have had its Badger")));
        int[] looks = {0};
        ClientWait.until(
                context,
                "the Badger's shrine " + (stands ? "with" : "without") + " its wreck",
                () -> server.computeOnServer(running -> {
                    ServerLevel level = running.overworld();
                    ChunkPos at = BadgerShrine.chunk(level.getSeed());
                    LayerChain.Band band = TestLayers.band(level, BadgerShrine.LAYER);
                    require(BadgerWreck.floor(shrineChunk(level), band).isPresent(), "the shrine is not in its chunk");
                    boolean there = level
                            .getEntitiesOfClass(
                                    PodEntity.class,
                                    AABB.encapsulatingFullBlocks(
                                            at.getBlockAt(0, band.minY(), 0),
                                            at.getBlockAt(15, band.minY() + band.height(), 15)))
                            .stream()
                            .anyMatch(pod -> pod.chassis().equals(Chassis.BADGER)
                                    && PodComponents.registration(pod).isEmpty());
                    // Two looks of the start's own pass, so that a wreck it must leave has been looked at.
                    return ++looks[0] > 50 && there == stands;
                }),
                () -> "it is not so after " + looks[0] + " looks");
    }

    /** A wreck of a Badger on somebody's cable is left alone, and taken once it is off it. */
    private static void aWreckOnACableStays(ClientGameTestContext context, TestServerContext server) {
        List<PodEntity> pods = new ArrayList<>();
        server.runOnServer(running -> {
            ServerLevel level = running.overworld();
            ChunkPos at = BadgerShrine.chunk(level.getSeed());
            int floor = BadgerWreck.floor(shrineChunk(level), TestLayers.band(level, BadgerShrine.LAYER))
                    .orElseThrow();
            for (EntityType<PodEntity> type : List.of(PodRegistry.BADGER, PodRegistry.POD)) {
                PodEntity pod = Objects.requireNonNull(type.create(level, EntitySpawnReason.COMMAND), "no pod");
                pod.setPos(Vec3.atLowerCornerOf(BadgerShrine.at(at, 0, floor, 0)));
                require(level.addFreshEntity(pod), "the world refused a pod");
                pods.add(pod);
            }
            pods.getFirst().setHull(0f);
            PodTowing.attach(pods.getLast(), pods.getFirst());
        });
        int[] looks = {0};
        ClientWait.until(
                context,
                "two looks of the start at the shrine",
                () -> server.computeOnServer(running -> {
                    shrineChunk(running.overworld());
                    return ++looks[0] > 50;
                }),
                () -> looks[0] + " looks");
        server.runOnServer(running -> {
            require(!pods.getFirst().isRemoved(), "a Badger's wreck was taken off somebody's cable");
            PodTowing.detach(pods.getFirst());
        });
        ClientWait.until(
                context,
                "the wreck taken once it is off the cable",
                () -> server.computeOnServer(running -> {
                    shrineChunk(running.overworld());
                    return pods.getFirst().isRemoved();
                }),
                () -> "still there");
        server.runOnServer(running -> pods.getLast().discard());
    }

    /** Loads the shrine's chunk, and keeps it loaded for a tick more. */
    private static LevelChunk shrineChunk(ServerLevel level) {
        ChunkPos at = BadgerShrine.chunk(level.getSeed());
        return level.getChunk(at.x(), at.z());
    }

    /** The dig asked for the chunks out to the wreck, far from everybody: none stays loaded for it. */
    private static void theDigLetsItsChunksGo(ClientGameTestContext context, TestServerContext server) {
        ClientWait.until(
                context,
                "the wreck's chunk unloaded",
                () -> server.computeOnServer(running -> {
                    ServerLevel level = running.overworld();
                    ChunkPos wreck = ChunkPos.containing(
                            LayerStructures.prospector(level).orElseThrow().origin());
                    return !level.getChunkSource().hasChunk(wreck.x(), wreck.z());
                }),
                () -> "still loaded");
    }

    /** A pod's way, three high, from the foot of the shaft to the Prospector: a flood of open blocks reaches her. */
    private static void theWayToTheWreckIsOpen(ServerLevel level, BlockPos foot) {
        BlockPos wreck = LayerStructures.prospector(level).orElseThrow().origin();
        Deque<BlockPos> open = new ArrayDeque<>(List.of(foot));
        Set<BlockPos> seen = new HashSet<>(open);
        int most = 2 * (Math.abs(wreck.getX() - foot.getX()) + Math.abs(wreck.getZ() - foot.getZ()) + 60);
        while (!open.isEmpty()) {
            BlockPos at = open.remove();
            if (at.closerThan(wreck, 14)) {
                LOGGER.info("[later-start] the wreck lies {} blocks from the shaft", foot.distManhattan(wreck));
                return;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = at.relative(side);
                if (next.distManhattan(foot) < most
                        && IntStream.range(0, 3)
                                .allMatch(up ->
                                        level.getBlockState(next.above(up)).isAir())
                        && seen.add(next)) {
                    open.add(next);
                }
            }
        }
        throw new AssertionError("no way leads from " + foot.toShortString() + " to the wreck at "
                + wreck.toShortString() + ", " + seen.size() + " blocks seen");
    }

    /** Past layer 2 the objective line says what the stage was started for, until {@code mock} has done it. */
    private void theirGoal(MinecraftServer server, MockPlayer mock, boolean open) {
        if (stage.layer() < 3) {
            return;
        }
        int number = started(server).players().indexOf(mock.player().getUUID()) + 1;
        String goal = StageKits.rig(stage, crew, number).chassis().equals(Chassis.MOLE)
                ? "in_a_mole"
                : stage.getSerializedName();
        String line = ObjectiveLine.decide(server, mock.player())
                .filter(verdict -> verdict.state() == ObjectiveState.LATE_START)
                .flatMap(ObjectiveLine.Verdict::line)
                .map(found -> ((TranslatableContents) found.text().getContents()).getKey())
                .orElse("none");
        require(
                line.equals(open ? "deepcharter.objective.late_start." + goal : "none"),
                "player " + number + "'s goal at " + stage + " should be " + (open ? goal : "reached") + ": " + line);
    }

    /**
     * The ring round the mouth lies flush in the pad, so a Badger or a Hauler drives over it and onto the mouth. The
     * shaft is just as wide as its bore, so its treads span it (#2694): it stays level there, its pilot reads how to go
     * down, and sprint alone drops it.
     */
    private void aWidePodDrivesOntoTheMouthAndDropsOnSprint(
            ClientGameTestContext context, TestServerContext server, MockPlayer pilot) {
        PodEntity pod = server.computeOnServer(running -> {
            ServerLevel level = running.overworld();
            BlockPos mouth = started(running).shaft().orElseThrow();
            Map<Block, Integer> ring = new HashMap<>();
            for (BlockPos pos : BlockPos.betweenClosed(mouth.offset(-2, 0, -2), mouth.offset(3, 0, 3))) {
                BlockState state = level.getBlockState(pos);
                if (!state.isAir()) {
                    ring.merge(state.getBlock(), 1, Integer::sum);
                    require(
                            level.getBlockState(pos.above())
                                    .getCollisionShape(level, pos.above())
                                    .isEmpty(),
                            "something stands on the edge at " + pos.toShortString());
                }
            }
            require(
                    ring.equals(Map.of(ColonyKit.HAZARD_BAND, 16, ColonyKit.LUME_BAND, 4)),
                    "the edge of the mouth is " + ring);
            PodEntity wide = theFirstPlayersPod(running);
            wide.setPos(mouth.getX() - 4.5, mouth.getY() + 1, mouth.getZ() + 1);
            require(level.noCollision(wide), "there is no room beside the mouth");
            // arrived-ok: they are in town already, over the same chunks
            pilot.teleportTo(level, wide.position(), -90f, 0f);
            require(pilot.player().startRiding(wide), "the pilot cannot board the pod");
            wide.setYRot(-90f);
            pilot.setInput(Inputs.FORWARD);
            return wide;
        });
        BlockPos mouth =
                server.computeOnServer(running -> started(running).shaft().orElseThrow());
        double level = mouth.getY() + 1.0;
        // The mouth is 4 wide, from one column west of its block. On past its middle and slowly back onto it: a tick of
        // the reverse is shorter than the room a pod has in its bore, so one always finds it in the clear.
        double middle = mouth.getX() + 1.0;
        everyTickUntil(context, server, pod, "drive onto the mouth", () -> {
            require(pod.getY() == level, "the pod should stay level on its way: it is at " + pod.position());
            if (pod.getX() <= middle + 0.1) {
                return false;
            }
            pilot.setInput(Inputs.BACK);
            return true;
        });
        everyTickUntil(context, server, pod, "back onto the middle of the mouth", () -> {
            require(pod.getY() == level, "the pod should stay level in reverse: it is at " + pod.position());
            if (Math.abs(pod.getX() - middle) >= 0.05) {
                return false;
            }
            pilot.releaseInput();
            return true;
        });
        everyTickUntil(context, server, pod, "be told at rest how to go down", () -> {
            require(
                    pod.getY() == level && Math.abs(pod.getX() - middle) < 0.05,
                    "the pod should rest over the hole, level and clear of its rim: it is at " + pod.position());
            // An equal line names the same two keys.
            return pilot.actionBarMessages()
                    .contains(Component.translatable(
                            "deepcharter.pod.over_shaft",
                            Component.keybind("key.sprint"),
                            Component.keybind("key.jump")));
        });
        server.runOnServer(running -> pilot.setInput(Inputs.SPRINT));
        everyTickUntil(context, server, pod, "drop down the shaft on sprint", () -> pod.getY() < mouth.getY() - 6);
        server.runOnServer(running -> pilot.releaseInput());
    }

    /** Asks {@code done} on the server once a tick, and fails with where {@code pod} is after {@link #LEG_TICKS}. */
    private static void everyTickUntil(
            ClientGameTestContext context, TestServerContext server, PodEntity pod, String what, BooleanSupplier done) {
        for (int tick = 0; tick < LEG_TICKS; tick++) {
            if (server.computeOnServer(running -> done.getAsBoolean())) {
                return;
            }
            context.waitTick();
        }
        throw new AssertionError("the pod did not " + what + " in " + LEG_TICKS + " ticks: it is at "
                + server.computeOnServer(running -> pod.position()));
    }

    /** A suit rests in every hall the crew has: no block of its shell is short of what its depth asks. */
    private void everyHallShelters(MinecraftServer server) {
        ServerLevel level = server.overworld();
        for (OutpostData.Outpost hall : OutpostData.get(server).all()) {
            OutpostHabitability.Status status =
                    OutpostHabitability.of(level, hall, OutpostHabitability.requiredAt(level, hall));
            require(status.habitable(), "the hall in layer " + hall.layer() + " leaks: " + status);
        }
    }

    /** A crew with a Hauler has driven the Undertow down for the Lymphium in it; no crew before that has met it. */
    private void theUndertowIsAsTheyLeftIt(MinecraftServer server) {
        BossData.Record record =
                UndertowData.of(server, started(server).charter().orElseThrow());
        require(
                stage.layer() >= 5 ? record.isBeaten() : record.equals(BossData.Record.NONE),
                "the Undertow should " + (stage.layer() >= 5 ? "be driven down" : "not have been met") + ": " + record);
    }

    /** Open air all the way down the shaft, and the {@link #outposts} on it. */
    private void theShaftIsDug(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos mouth = started(server).shaft().orElseThrow();
        List<Integer> outposts = OutpostData.get(server).all().stream()
                .map(OutpostData.Outpost::layer)
                .toList();
        require(outposts.equals(outposts()), "the crew's outposts are in layers " + outposts);
        if (stage == Stage.WRECK_FOUND) {
            theWayToTheWreckIsOpen(level, mouth.atY(foot(level)));
        }
        // As wide as the widest pod of the crew, so through an outpost's hazard band where that is the Badger.
        int width = StageKits.of(stage, crew).pods().stream()
                .mapToInt(rig -> rig.chassis().boreWidth())
                .max()
                .orElseThrow();
        BlockPos corner = mouth.offset(-(width - 1) / 2, 0, -(width - 1) / 2);
        for (BlockPos pos : BlockPos.betweenClosed(corner.atY(foot(level)), corner.offset(width - 1, 0, width - 1))) {
            require(
                    level.getBlockState(pos).isAir(),
                    "the shaft is blocked at " + pos.toShortString() + " by " + level.getBlockState(pos));
        }
    }

    /**
     * Layer 4 is under water, and the shaft and its hall are cut through that (#2624). Worldgen's water lies still
     * until something wakes it, so all of it near them is woken here, and has time to find a hole.
     */
    private void theWaterStaysOut(ClientGameTestContext context, TestServerContext server) {
        int woken = server.computeOnServer(running -> {
            ServerLevel level = running.overworld();
            int count = 0;
            for (BlockPos pos : nearTheWayDown(running, level, 3)) {
                FluidState fluid = level.getFluidState(pos);
                if (!fluid.isEmpty()) {
                    level.scheduleTick(pos.immutable(), fluid.getType(), 1);
                    count++;
                }
            }
            return count;
        });
        LOGGER.info("[later-start] {}: {} blocks of fluid by the shaft are woken", stage, woken);
        require(stage == Stage.LAYER_4 || woken > 500, "the Basin is dry round the shaft: " + woken + " wet blocks");
        context.waitTicks(200); // tick-wait: water that has a way in runs some 40 blocks down it in this time
        server.runOnServer(running -> {
            ServerLevel level = running.overworld();
            for (BlockPos pos : nearTheWayDown(running, level, 0)) {
                require(
                        level.getFluidState(pos).isEmpty(),
                        "the way down is wet at " + pos.toShortString() + ": " + level.getBlockState(pos));
            }
        });
    }

    /** The shaft and the insides of its halls, and {@code round} blocks round them. */
    private List<BlockPos> nearTheWayDown(MinecraftServer server, ServerLevel level, int round) {
        BlockPos mouth = started(server).shaft().orElseThrow();
        List<BlockPos> near = new ArrayList<>();
        // The dig is 4 wide in layer 4 whoever is in the crew, a column more to the south and east.
        BlockPos.betweenClosed(
                        mouth.offset(-1 - round, 0, -1 - round).atY(foot(level) - 1),
                        mouth.offset(2 + round, 0, 2 + round))
                .forEach(pos -> near.add(pos.immutable()));
        for (OutpostData.Outpost hall : OutpostData.get(server).all()) {
            BlockPos floor = hall.centre();
            BlockPos.betweenClosed(
                            floor.offset(-4 - round, 1, -4 - round), floor.offset(4 + round, 5 + round, 4 + round))
                    .forEach(pos -> near.add(pos.immutable()));
        }
        return near;
    }

    /** The lowest open row of the shaft. */
    private int foot(ServerLevel level) {
        return switch (stage) {
            case LAYER_2, LAYER_3, LAYER_4, LAYER_5, LAYER_6, LAYER_7 -> over(stage.layer() - 1);
            case WRECK_FOUND ->
                LayerStructures.prospector(level).orElseThrow().origin().getY();
            // The top row of the Basin.
            case LAYER_4_BOTTOM ->
                TestLayers.band(level, 4).minY() + TestLayers.band(level, 4).height() / 4 - 1;
        };
    }

    /** The first row over the crust in the floor of {@code layer}. */
    private static int over(int layer) {
        return CampaignBands.layer(layer).minY() + CampaignBands.crustRows();
    }

    private List<Integer> outposts() {
        return stage.layer() < 4
                ? List.of(1)
                : stage.layer() < 5 ? List.of(1, 3) : stage.layer() < 6 ? List.of(1, 3, 4) : List.of(1, 3, 4, 5);
    }

    /**
     * Three lines for each player, or four with something to get or rock to read of: true for their own pod, and two
     * rows of chat at most. No old message plays.
     */
    private void readTheirLines(ClientGameTestContext context, TestServerContext server, MockPlayer mock) {
        List<Component> ours = server.computeOnServer(running -> {
            List<Component> chat = List.copyOf(mock.chatMessages());
            LOGGER.info(
                    "[later-start] {} read {}",
                    mock.player().getScoreboardName(),
                    chat.stream().map(Component::getString).toList());
            int number = started(running).players().indexOf(mock.player().getUUID()) + 1;
            Chassis chassis = StageKits.rig(stage, crew, number).chassis();
            PodEntity pod = podOf(running, mock.player().getUUID(), chassis);
            List<Component> said = chat.stream()
                    .filter(line -> !line.getString().contains("signed on with")
                            && !line.getString().contains("joined the game")
                            && !line.getString().startsWith("Signed on with"))
                    .toList();
            boolean rock = theRockIsHardFor(pod);
            boolean lacksProspector = stage.layer() > 2 && chassis.equals(Chassis.MOLE);
            int lines = rock || lacksProspector || stage == Stage.WRECK_FOUND ? 4 : 3;
            require(said.size() == lines, "a player should read " + lines + " lines: " + said);
            require(!rock || saysWhatTheRockAsks(said.getLast().getString(), pod), "of the rock they read: " + said);
            boolean inBay = pod.getX()
                    < Colony.anchor(running, ColonyAnchor.HANGAR).orElseThrow().getX() + 8;
            String own = said.getFirst().getString();
            require(
                    own.startsWith(PodTowing.nameOf(pod).getString() + ", "
                            + (inBay ? "in the HANGAR, has your parts." : "by the HANGAR door, has your parts.")),
                    "the pod with the parts is " + PodTowing.nameOf(pod).getString() + " and they read: " + own);
            require(
                    own.contains("is a spare") == !chassis.equals(Chassis.MOLE),
                    "a spare Mole is told of wrongly: " + own);
            require(said.get(1).getString().startsWith("Later start, "), "no line on the stage: " + said);
            require(
                    said.get(1).getString().contains("find a Prospector") == lacksProspector,
                    "the next step is not this player's: " + said);
            // As the pod's own landing counts it, over the shaft that is there.
            int fall = Math.round(HardLanding.freeFallDamage(
                    pod, started(running).shaft().orElseThrow().getY() + 1 - foot(running.overworld())));
            String brake = "Over the shaft, hold Left Control to drop and Space to brake: a free fall costs " + fall
                    + " of " + Math.round(pod.maxHull()) + " hull.";
            require(
                    fall > 0
                            && said.stream()
                                            .filter(line -> line.getString().contains(brake))
                                            .count()
                                    == 1,
                    "nobody is told to brake as \"" + brake + "\": " + said);
            String more = said.getLast().getString();
            require(
                    more.contains("restore it") == lacksProspector
                            && more.contains("the passage's end") == (stage == Stage.WRECK_FOUND),
                    "the last line is not this player's: " + more);
            require(
                    mock.payloadsOf(TransmissionPayload.class).isEmpty(),
                    "an old message plays: " + mock.payloadsOf(TransmissionPayload.class));
            return said;
        });
        List<String> tooLong = context.computeOnClient(client -> ours.stream()
                .filter(line -> client.font.split(line, CHAT_WIDTH).size() > 2)
                .map(line -> client.font.width(line) + " px: " + line.getString())
                .toList());
        require(tooLong.isEmpty(), "over two rows of chat: " + tooLong);
    }

    /** Whether {@code pod}'s drill is short of what the stage's layer asks: tier 5 in layer 5 and tier 4 in layer 6. */
    private boolean theRockIsHardFor(PodEntity pod) {
        int held = PodComponents.effectiveTier(pod, ComponentTrack.DRILL);
        return stage == Stage.LAYER_5 || (stage == Stage.LAYER_6 && held < 4);
    }

    /** The drill that the layer's rock takes, with what the terminal asks {@code pod} for it, or whose it is. */
    private boolean saysWhatTheRockAsks(String line, PodEntity pod) {
        int held = PodComponents.effectiveTier(pod, ComponentTrack.DRILL);
        int asked = stage == Stage.LAYER_5 ? 5 : 4;
        String price = "$" + Money.format(UpgradeTuning.DEFAULT.priceOver(ComponentTrack.DRILL, asked, held));
        boolean takesIt = pod.chassis().tierCap() >= asked;
        return line.startsWith(stage == Stage.LAYER_5 ? "Hornfels, layer 5's rock" : "Scoria, layer 6's rock")
                && line.contains(" tier " + asked + " drill")
                && line.contains(price) == takesIt
                && line.contains("Your crew's Hauler can take a") != takesIt;
    }

    /** The first player has the pod that takes the drill, and is no mock: their line as it is made, and its rows. */
    private void theFirstPlayerIsToldOfTheDrill(ClientGameTestContext context, TestServerContext server) {
        Component line = server.computeOnServer(running -> {
            PodEntity pod = theFirstPlayersPod(running);
            Component said =
                    TestArrivalLines.rock(started(running), pod).orElseThrow(() -> new AssertionError("no line"));
            require(pod.chassis().equals(Chassis.HAULER), "the first player has no Hauler");
            require(saysWhatTheRockAsks(said.getString(), pod), "of the rock they read: " + said.getString());
            return said;
        });
        int rows = context.computeOnClient(
                client -> client.font.split(line, CHAT_WIDTH).size());
        require(rows <= 2, "over two rows of chat: " + line.getString());
        LOGGER.info("[later-start] the first player reads: {}", line.getString());
    }

    /** The wreck lies where the line says, and a Mole of the crew can lift it. */
    private static void aMoleCanTowHer(ClientGameTestContext context, TestServerContext server) {
        ClientWait.until(
                context,
                "the wreck at the passage's end",
                () -> server.computeOnServer(running -> theWreck(running).isPresent()),
                () -> "no Prospector there");
        server.runOnServer(running -> {
            PodEntity wreck = theWreck(running).orElseThrow();
            // Their line sends them to it for what the restore takes: the dig has to leave it standing.
            require(
                    BlockPos.betweenClosedStream(wreck.getBoundingBox().inflate(12, 4, 12))
                            .anyMatch(pos -> running.overworld().getBlockEntity(pos)
                                            instanceof RandomizableContainerBlockEntity locker
                                    && locker.getLootTable() != null
                                    && locker.getLootTable()
                                            .identifier()
                                            .getPath()
                                            .equals("chests/wreck_locker")),
                    "her locker is gone");
            PodEntity mole =
                    Hangar.moleOf(running, started(running).players().getLast()).orElseThrow();
            Vec3 stood = mole.position();
            mole.setPos(wreck.position().add(3, 0, 0));
            PodTowing.attach(mole, wreck);
            require(!PodLoad.of(mole).cannotClimb(), "a Mole cannot climb with her");
            PodTowing.detach(wreck);
            mole.setPos(stood);
        });
    }

    /** The wreck, once her chunk and what stands in it are loaded: this asks for them. */
    private static Optional<PodEntity> theWreck(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos at = LayerStructures.prospector(level).orElseThrow().origin();
        level.getChunkAt(at);
        List<PodEntity> wrecks = level.getEntitiesOfClass(
                PodEntity.class, new AABB(at).inflate(4), pod -> pod.chassis().equals(Chassis.PROSPECTOR));
        if (wrecks.size() != 1) {
            require(wrecks.isEmpty(), "one Prospector wreck lies there, found " + wrecks.size());
            return Optional.empty();
        }
        return Optional.of(wrecks.getFirst());
    }

    /**
     * Down the end of the shaft, on through its floor to a block of ore, and up again, in the pilot's own inputs; then
     * the haul sold in town. The whole way takes minutes, so the rest of it is only counted: it is open air, and one
     * tank covers it.
     */
    private void dive(ClientGameTestContext context, TestServerContext server, MockPlayer pilot) {
        long before = server.computeOnServer(LaterStartCases::account);
        PodEntity pod = server.computeOnServer(running -> {
            ServerLevel level = running.overworld();
            int foot = foot(level);
            BlockPos mouth = started(running).shaft().orElseThrow();
            // The Badger is the first pilot's, and anybody of the crew may drive it.
            int whose = stage.layer() >= 3 ? 1 : crew + 1;
            PodEntity own = podOf(
                    running,
                    started(running).players().get(whose - 1),
                    StageKits.rig(stage, crew, whose).chassis());
            int rows = mouth.getY() - foot;
            PodStats stats = PodStats.of(own);
            double litres = EarlyRunModel.driveDownLitres(stats, rows)
                    + rows
                            / (EarlyRunModel.climbSpeed(stats, 0) * TICKS_PER_SECOND)
                            * (stats.movingLitresPerSecond() + stats.idleLitresPerSecond());
            LOGGER.info(
                    "[later-start] {}: {} rows down and up take {} of {} L", stage, rows, litres, stats.tankLitres());
            require(litres < stats.tankLitres(), "one tank does not cover the shaft: " + litres + " L");
            double middle = own.chassis().boreWidth() % 2 == 0 ? 1 : 0.5;
            own.setPos(mouth.getX() + middle, foot + TRIP_ROWS, mouth.getZ() + middle);
            require(level.noCollision(own), "the pilot would start in rock at " + own.position());
            // Plain rock with ore in it under the crust the pilot bores through: what they would find there is luck.
            BlockPos under = mouth.atY(foot - 1);
            for (BlockPos pos : BlockPos.betweenClosed(under.offset(-2, -DIG_ROWS, -2), under.offset(3, 0, 3))) {
                BlockState there = level.getBlockState(pos);
                // The crust and an outpost's own floor are what the pilot has to get past: they stay.
                if (!there.is(LayerBlocks.BREACH_CRUST) && !there.is(SlagBrick.BLOCK) && !isKit(level, pos, there)) {
                    level.setBlockAndUpdate(
                            pos, LayerBlocks.groundOf(level, pos.getY()).defaultBlockState());
                }
            }
            level.setBlockAndUpdate(
                    under.below(CampaignBands.crustRows()),
                    OreRegistry.block(OreType.IRONIUM).defaultBlockState());
            // arrived-ok: they are in town already, over the same chunks
            pilot.teleportTo(level, own.position(), 0f, 0f);
            require(pilot.player().startRiding(own), "the pilot cannot board their pod");
            return own;
        });
        aBrakedRideLandsUnhurt(context, server, pilot, pod);
        int back = server.computeOnServer(running -> foot(running.overworld()) + TRIP_ROWS);
        boolean[] full = {false};
        for (int tick = 0; tick < TRIP_TICKS; tick++) {
            boolean home = server.computeOnServer(running -> {
                full[0] |= !pod.cargo().entries().isEmpty();
                boolean braking = !pod.onGround() && -pod.getDeltaMovement().y > EarlyRunModel.DRIVE_DOWN_SINK;
                pilot.setInput(full[0] ? Inputs.JUMP : braking ? BoreBot.withRotor(Inputs.SPRINT) : Inputs.SPRINT);
                return full[0] && pod.getY() >= back;
            });
            if (home) {
                break;
            }
            context.waitTick();
        }
        server.runOnServer(running -> {
            pilot.releaseInput();
            require(
                    full[0] && pod.getY() >= back && pilot.player().getVehicle() == pod,
                    "the pilot did not come home with ore: they are at "
                            + pilot.player().position() + ", their pod at " + pod.position() + " with "
                            + pod.cargo().entries());
            LOGGER.info("[later-start] {}: hull {} of {} after the dive", stage, pod.hull(), pod.maxHull());
            BlockPos processor =
                    Colony.anchor(running, ColonyAnchor.ORE_PROCESSOR).orElseThrow();
            pod.setPos(Vec3.atBottomCenterOf(processor.offset(3, 0, 3)));
            pod.setDeltaMovement(Vec3.ZERO);
        });
        context.waitTicks(5);
        server.runOnServer(running -> {
            BlockPos processor =
                    Colony.anchor(running, ColonyAnchor.ORE_PROCESSOR).orElseThrow();
            Optional<?> refusal = Terminals.act(pilot.player(), processor, OreProcessor.SELL_CARGO, new CompoundTag());
            require(refusal.isEmpty(), "the haul does not sell: " + refusal);
            require(account(running) > before, "the haul brought nothing");
            theirGoal(running, pilot, false);
        });
    }

    /** Down to the shaft's foot on the rotor alone: no hull is lost, and being there is not yet the goal. */
    private void aBrakedRideLandsUnhurt(
            ClientGameTestContext context, TestServerContext server, MockPlayer pilot, PodEntity pod) {
        for (int tick = 0; tick < TRIP_TICKS; tick++) {
            boolean down = server.computeOnServer(running -> {
                boolean braking = -pod.getDeltaMovement().y > EarlyRunModel.DRIVE_DOWN_SINK;
                pilot.setInput(braking ? Inputs.JUMP : Input.EMPTY);
                // Its last landing, in town, still counts on the first tick.
                return pod.onGround() && pod.getBlockY() == foot(running.overworld());
            });
            if (down) {
                break;
            }
            context.waitTick();
        }
        context.waitTicks(5); // tick-wait: a goal met here would be noted on the next tick
        server.runOnServer(running -> {
            int foot = foot(running.overworld());
            require(
                    pod.onGround() && pod.getBlockY() == foot,
                    "the pod should stand at the foot, y " + foot + ", and is at " + pod.position());
            require(pod.hull() == pod.maxHull(), "a braked ride costs hull: " + pod.hull() + " of " + pod.maxHull());
            // One whose own pod is a Mole has met theirs by driving this one.
            boolean lacksProspector =
                    StageKits.rig(stage, crew, crew + 1).chassis().equals(Chassis.MOLE);
            theirGoal(running, pilot, !lacksProspector);
        });
    }

    /**
     * A Mole's pilot who rides along in a crewmate's Prospector has none yet; one who drives it has. The kits say who
     * has which, and they move with the balance: whoever has a Prospector, any other mock may drive it.
     */
    private void onlyDrivingAProspectorIsTheirGoal(
            ClientGameTestContext context, TestServerContext server, List<MockPlayer> mocks) {
        MockPlayer moles = server.computeOnServer(running -> mocks.stream()
                .filter(mock -> chassisOf(running, mock.player().getUUID()).equals(Chassis.MOLE))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no mock of the crew has a Mole at " + stage)));
        MockPlayer driver =
                mocks.stream().filter(mock -> mock != moles).findFirst().orElseThrow();
        PodEntity prospector = server.computeOnServer(running -> {
            theirGoal(running, moles, true);
            UUID owner = started(running).players().stream()
                    .filter(player -> chassisOf(running, player).equals(Chassis.PROSPECTOR))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no kit of the crew has a Prospector at " + stage));
            PodEntity pod = podOf(running, owner, Chassis.PROSPECTOR);
            for (MockPlayer mock : List.of(driver, moles)) {
                // arrived-ok: they are in town already, over the same chunks
                mock.teleportTo(running.overworld(), pod.position(), 0f, 0f);
                require(mock.player().startRiding(pod), "somebody cannot board the Prospector");
            }
            return pod;
        });
        context.waitTicks(5); // tick-wait: a goal met here would be noted on the next tick
        server.runOnServer(running -> {
            require(
                    prospector.getControllingPassenger() == driver.player()
                            && moles.player().getVehicle() == prospector,
                    "the Mole's pilot should ride along");
            // Not on their line, which says nothing to a passenger.
            require(
                    LaterStart.goal(running, moles.player().getUUID()).isPresent(),
                    "the Mole's pilot has their goal for riding along");
            // A driver who came in a Mole has theirs by now; one with a Prospector of their own has further to go.
            boolean cameInAMole = chassisOf(running, driver.player().getUUID()).equals(Chassis.MOLE);
            require(
                    LaterStart.goal(running, driver.player().getUUID()).isEmpty() == cameInAMole,
                    "the driver, who came in a " + (cameInAMole ? "Mole, has not" : "Prospector, has")
                            + " their goal for driving");
            driver.player().stopRiding();
        });
        context.waitTicks(5); // tick-wait: a goal met is noted on the next tick
        server.runOnServer(running -> {
            theirGoal(running, moles, false);
            moles.player().stopRiding();
        });
    }

    /** The chassis that {@code player}'s kit came on. */
    static Chassis chassisOf(MinecraftServer server, UUID player) {
        Started started = started(server);
        return StageKits.rig(started.stage(), started.crew(), started.players().indexOf(player) + 1)
                .chassis();
    }

    /** A block no drill breaks that a player's kit or the Company has set there. */
    private static boolean isKit(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getDestroySpeed(level, pos) < 0 && !state.is(HazardBlocks.COMPANY_ROCK);
    }

    private static long account(MinecraftServer server) {
        return Charters.findOrThrow(server, started(server).charter().orElseThrow())
                .orElseThrow()
                .account();
    }
}
