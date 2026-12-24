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
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.rampup.RampUpData;
import io.github.pkeppeler.deepcharter.start.LaterStart;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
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
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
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

    /** The trip is over well before this many ticks, or never. */
    private static final int TRIP_TICKS = 1_200;

    /** Rows of the shaft's end that a pilot goes down and up. */
    private static final int TRIP_ROWS = 40;

    private static final int TICKS_PER_SECOND = 20;

    /** Rows of plain rock laid under a pilot who bores on from the shaft's floor. */
    private static final int DIG_ROWS = 12;

    private final Stage stage;
    private final int crew;

    /** The starts of {@code stage} by {@code crew} players. */
    LaterStartCases(Stage stage, int crew) {
        this.stage = stage;
        this.crew = crew;
    }

    /** The one step of the handbook that is open next, or none once all are done. */
    abstract Optional<String> nextStep();

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        ClientTestWatchdog.shared().arm(getClass().getSimpleName(), LIMIT);
        HaulRoadPins.built = true;
        try {
            play(context);
        } finally {
            HaulRoadPins.built = false;
        }
    }

    private void play(ClientGameTestContext context) {
        TestWorldSave save;
        try (TestSingleplayerContext world = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(settings -> settings.setSeed("deepcharter-later-start"))
                .create()) {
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
            server.runCommand("deepcharter start " + stage.getSerializedName());
            settle(context, server, crew);
            server.runOnServer(running -> {
                everybodyHasTheirShare(running);
                theTownIsAwake(running);
                theWorldSaysSo(running);
                theShaftIsDug(running);
                require(LaterStart.begin(running, stage).isPresent(), "a world that was started late is started again");
                mocks.forEach(LaterStartCases::heardOneLine);
            });
            MockPlayer late = server.computeOnServer(running -> arrive(running, crew + 1));
            settle(context, server, crew + 1);
            server.runOnServer(running -> {
                everybodyHasTheirShare(running);
                heardOneLine(late);
            });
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

    /** A new player where the road begins, as anybody arrives. */
    private static MockPlayer arrive(MinecraftServer server, int number) {
        HaulRoad.Spot spot = HaulRoad.of(server).orElseThrow().spawnSpots().get(number - 1);
        MockPlayer mock =
                MockPlayers.join(server, "later-" + number, server.overworld(), Vec3.atBottomCenterOf(spot.pos()));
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

    private static Started started(MinecraftServer server) {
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
        int before = 0;
        for (UUID each : started.players()) {
            if (each.equals(player)) {
                break;
            }
            int number = started.players().indexOf(each) + 1;
            if (StageKits.rig(started.stage(), started.crew(), number).chassis().equals(chassis)) {
                before++;
            }
        }
        return bigger.get(before);
    }

    private void theTownIsAwake(MinecraftServer server) {
        require(TownLights.lit(server), "the town is not lit");
        for (Building building : Building.values()) {
            require(
                    Buildings.isAwake(server, building) == awake().contains(building),
                    building.id() + " should " + (awake().contains(building) ? "" : "not ") + "be awake");
        }
    }

    /** The buildings whose fuse a crew has put in by this stage. */
    abstract List<Building> awake();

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

    /** Open air from the dig ground to {@link #foot}, with the outposts of {@link #outposts} and no fluid in the way. */
    private void theShaftIsDug(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos mouth = started(server).shaft().orElseThrow();
        List<Integer> outposts = OutpostData.get(server).all().stream()
                .map(OutpostData.Outpost::layer)
                .toList();
        require(outposts.equals(outposts()), "the crew's outposts are in layers " + outposts);
        for (BlockPos pos :
                BlockPos.betweenClosed(divingFrom(mouth), divingFrom(mouth).atY(foot()))) {
            require(
                    level.getBlockState(pos).isAir(),
                    "the shaft is blocked at " + pos.toShortString() + " by " + level.getBlockState(pos));
        }
    }

    /** The column a pod goes down. */
    BlockPos divingFrom(BlockPos mouth) {
        return mouth;
    }

    /** The lowest row of air in that column. */
    abstract int foot();

    abstract List<Integer> outposts();

    /** Of what a later start says, a player reads one line, and no old message plays. */
    private static void heardOneLine(MockPlayer mock) {
        List<String> chat =
                mock.chatMessages().stream().map(line -> line.getString()).toList();
        LOGGER.info("[later-start] {} read {}", mock.player().getScoreboardName(), chat);
        require(
                chat.stream().filter(line -> line.startsWith("Later start:")).count() == 1,
                "a player should read the stage's line once: " + chat);
        require(
                mock.payloadsOf(TransmissionPayload.class).isEmpty(),
                "an old message plays: " + mock.payloadsOf(TransmissionPayload.class));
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
            BlockPos mouth = divingFrom(started(running).shaft().orElseThrow());
            PodEntity own = podOf(
                    running,
                    pilot.player().getUUID(),
                    StageKits.rig(stage, crew, crew + 1).chassis());
            int rows = mouth.getY() - foot();
            PodStats stats = PodStats.of(own);
            double litres = EarlyRunModel.driveDownLitres(stats, rows)
                    + rows
                            / (EarlyRunModel.climbSpeed(stats, 0) * TICKS_PER_SECOND)
                            * (stats.movingLitresPerSecond() + stats.idleLitresPerSecond());
            LOGGER.info(
                    "[later-start] {}: {} rows down and up take {} of {} L", stage, rows, litres, stats.tankLitres());
            require(litres < stats.tankLitres(), "one tank does not cover the shaft: " + litres + " L");
            double middle = own.chassis().boreWidth() % 2 == 0 ? 1 : 0.5;
            own.setPos(mouth.getX() + middle, foot() + TRIP_ROWS, mouth.getZ() + middle);
            // Plain rock with ore in it under the crust the pilot bores through: what they would find there is luck.
            BlockPos under = mouth.atY(foot() - 1);
            for (BlockPos pos : BlockPos.betweenClosed(under.offset(-2, -DIG_ROWS, -2), under.offset(3, 0, 3))) {
                if (!level.getBlockState(pos).is(LayerBlocks.BREACH_CRUST)) {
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
        boolean[] full = {false};
        for (int tick = 0; tick < TRIP_TICKS; tick++) {
            boolean home = server.computeOnServer(running -> {
                full[0] |= !pod.cargo().entries().isEmpty();
                boolean braking = !pod.onGround() && -pod.getDeltaMovement().y > EarlyRunModel.DRIVE_DOWN_SINK;
                pilot.setInput(full[0] ? Inputs.JUMP : braking ? BoreBot.withRotor(Inputs.SPRINT) : Inputs.SPRINT);
                return full[0] && pod.getY() >= foot() + TRIP_ROWS;
            });
            if (home) {
                break;
            }
            context.waitTick();
        }
        server.runOnServer(running -> {
            pilot.releaseInput();
            require(
                    full[0]
                            && pod.getY() >= foot() + TRIP_ROWS
                            && pilot.player().getVehicle() == pod,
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
        });
    }

    private static long account(MinecraftServer server) {
        return Charters.findOrThrow(server, started(server).charter().orElseThrow())
                .orElseThrow()
                .account();
    }
}
