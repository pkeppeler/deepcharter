package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.CueLines.keyOf;
import static io.github.pkeppeler.deepcharter.test.support.CueLines.names;
import static io.github.pkeppeler.deepcharter.test.support.CueLines.told;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.BACK;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.SeatedTerminalPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTest for #1435 and #1908: on the colony the world built, a Mole at rest on the west road at the apron's
 * mouth is told it is short of the processor (#1880), drives north into the service apron, stops with its nose on the
 * stop line, opens the fuel pump, the ore processor and the repair station from the seat without moving, is told the
 * moment it comes to rest that all three are in reach (#1880), and backs out to the road, and never touches a block on
 * the way in or out. Driven with the pilot's keys, not flown: #1432 makes flight touchy.
 *
 * <p>The apron is not an anchor: its lane runs midway between the pump and the repair station, which face each other
 * across it, and its stop line is the row in front of the ore processor at its back (tools/colony/town.py, APRON).
 */
public class ServiceApronTest {
    /** Ticks the Mole must stand still before it counts as parked. */
    private static final int STILL_TICKS = 5;

    private static final double STILL = 1e-3;
    private static final float NORTH = 180f;
    private static final int EMPTY_SLOT = 8;
    private static final String IN_REACH = "message.deepcharter.terminal.in_reach";
    private static final String IN_REACH_CLOSER = "message.deepcharter.terminal.in_reach.closer";
    private static final String IN_REACH_HOW = "message.deepcharter.terminal.in_reach.how";
    private static final String PUMP = "deepcharter.terminal.short.fuel_pump";
    private static final String PROCESSOR = "deepcharter.terminal.short.ore_processor";
    private static final String STATION = "deepcharter.terminal.short.repair_station";
    private static final String UPGRADE = "deepcharter.terminal.short.upgrade_terminal";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;

    /** A service terminal of the apron and where the colony stands it. */
    private record Service(TerminalType type, BlockPos pos) {}

    /** A terminal opened for a player, as plain values: an event listener stays registered for the whole run. */
    private record Opened(UUID player, Identifier type, BlockPos pos) {}

    private static final List<Opened> OPENED = new CopyOnWriteArrayList<>();

    static {
        TerminalEvents.OPENED.register(
                (server, type, player, pos) -> OPENED.add(new Opened(player.getUUID(), type.id(), pos.immutable())));
    }

    private enum Phase {
        MOUTH,
        DRIVE_IN,
        SETTLE,
        CUED,
        BACK_OUT
    }

    @GameTest(environment = "deepcharter-test:service_apron", maxTicks = MAX_TICKS)
    public void aMoleParksOnTheApronUsesAllThreeServiceTerminalsAndBacksOut(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        BlockPos pump = TestColony.anchor(colony, ColonyAnchor.FUEL_PUMP);
        BlockPos processor = TestColony.anchor(colony, ColonyAnchor.ORE_PROCESSOR);
        BlockPos station = TestColony.anchor(colony, ColonyAnchor.REPAIR_STATION);
        // The near face of the stop line, the row in front of the processor.
        double stopLineZ = processor.getZ() + 2;
        // The Mole starts and ends in the middle of the west road, in front of the apron's mouth.
        Vec3 street =
                TestColony.roadMouth(colony, ColonyLayout.read(server).roads().getFirst());

        MockPlayer pilot = MockPlayers.join(helper, "apron-pilot");
        pilot.player().setGameMode(GameType.SURVIVAL);
        pilot.announceChannel(TerminalViewPayload.TYPE);
        pilot.player().getInventory().setSelectedSlot(EMPTY_SLOT);
        if (Charters.found(server, pilot.player().getUUID(), "Apron pilot").isPresent()) {
            throw failure(helper, "founding the pilot's charter should succeed");
        }
        Arrival<PodEntity> arrival = new Arrival<>("the Mole", "the west road's chunk ticks");
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(street), () -> {
            pilot.teleportTo(level, street, NORTH, 0f);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(street);
            pod.setYRot(NORTH);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod, true, false)) {
                throw failure(helper, "the pilot could not board the Mole");
            }
            arrival.set(pod);
        });

        // The cue reads the world's power from its end-of-tick listener, and this test has a batch of its own.
        TownPowers.forListeners(server, MAX_TICKS);
        Phase[] phase = {Phase.MOUTH};
        Vec3[] last = {street};
        int[] still = {0};
        TestTicks.each(helper, () -> {
            if (!arrival.isPresent()) {
                return;
            }
            PodEntity pod = arrival.get();
            expect(
                    helper,
                    pod.chassis() == Chassis.MOLE,
                    "the pod should be a Mole, is %s",
                    pod.chassis().id());
            Vec3 now = pod.position();
            if (pod.horizontalCollision) {
                throw failure(helper, "the Mole bumped a block at %s in %s", now, phase[0]);
            }
            expect(helper, !pod.flying(), "the Mole should drive, not fly, at %s in %s", now, phase[0]);
            AABB box = pod.getBoundingBox();
            switch (phase[0]) {
                case MOUTH -> {
                    if (atTheMouth(helper, pilot)) {
                        pilot.setInput(FORWARD);
                        phase[0] = Phase.DRIVE_IN;
                    }
                }
                case DRIVE_IN -> {
                    if (box.minZ <= stopLineZ) {
                        pilot.releaseInput();
                        phase[0] = Phase.SETTLE;
                    }
                }
                case SETTLE -> {
                    still[0] = now.distanceTo(last[0]) < STILL ? still[0] + 1 : 0;
                    if (still[0] >= STILL_TICKS) {
                        parked(
                                helper,
                                pilot,
                                pod,
                                processor,
                                List.of(
                                        new Service(TerminalTypes.FUEL_PUMP, pump),
                                        new Service(TerminalTypes.ORE_PROCESSOR, processor),
                                        new Service(
                                                TerminalTypes.UPGRADE_TERMINAL,
                                                TestColony.anchor(colony, ColonyAnchor.UPGRADE_TERMINAL)),
                                        new Service(TerminalTypes.REPAIR_STATION, station)));
                        phase[0] = Phase.CUED;
                    }
                }
                case CUED -> {
                    if (cued(helper, pilot)) {
                        pilot.setInput(BACK);
                        phase[0] = Phase.BACK_OUT;
                    }
                }
                case BACK_OUT -> {
                    if (now.z >= street.z) {
                        pilot.releaseInput();
                        expect(
                                helper,
                                told(pilot.actionBarMessages(), IN_REACH) == 1,
                                "the pilot should be told once what is in reach, was told %s",
                                pilot.actionBarMessages());
                        expect(
                                helper,
                                told(pilot.chatMessages(), IN_REACH_HOW) == 1,
                                "chat should say how to open a terminal once a join, said %s",
                                pilot.chatMessages());
                        pod.ejectPassengers();
                        pod.discard();
                        TownPowers.forListeners(server, 0);
                        // A chunk that loaded on a powered tick was drawn lit.
                        TownLights.draw(server, TownPower.get(server));
                        helper.succeed();
                    }
                }
            }
            last[0] = now;
        });
    }

    /**
     * The parked Mole stops short of the processor, inside the lane, counts as parked at each service terminal and is
     * within the seat's reach of each, and its pilot opens each one by facing it, on one tick.
     */
    private static void parked(
            GameTestHelper helper, MockPlayer pilot, PodEntity pod, BlockPos processor, List<Service> services) {
        AABB box = pod.getBoundingBox();
        expect(
                helper,
                box.minZ > processor.getZ() + 1,
                "the parked Mole's nose at %s should stop short of the processor at %s",
                box.minZ,
                processor.getZ());
        for (Service service : services) {
            TerminalType type = service.type();
            BlockPos pos = service.pos();
            expect(
                    helper,
                    Terminals.isParkedAt(pod, pos),
                    "the Mole on the apron should count as parked at the %s",
                    type.id());
            expect(
                    helper,
                    Terminals.inReach(pilot.player(), pos),
                    "the %s at %s should be in reach of the seat, the Mole's box is %s",
                    type.id(),
                    pos,
                    box);
        }
        WorldData.with(helper.getLevel().getServer(), TownPower.TYPE, TownPowers.on(), () -> {
            for (Service service : services) {
                TerminalType type = service.type();
                BlockPos pos = service.pos();
                pilot.player().lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(pos));
                int before = openedBy(pilot).size();
                pilot.send(SeatedTerminalPayload.INSTANCE);
                List<Opened> opened = openedBy(pilot);
                expect(
                        helper,
                        opened.size() == before + 1
                                && opened.getLast()
                                        .equals(new Opened(pilot.player().getUUID(), type.id(), pos)),
                        "facing the %s from the parked Mole should open it, opened %s",
                        type.id(),
                        opened.subList(before, opened.size()));
                pilot.player().closeContainer();
            }
        });
        pilot.player().setYRot(NORTH);
    }

    /**
     * Whether the cue of #1880 has come: the moment the Mole came to rest the action bar named the four
     * terminals left to right as the pilot sees them, the confirm tone played, and chat said how to open one. False
     * until the action bar line arrives; the chat and the tone lag it by a tick.
     */
    private static boolean cued(GameTestHelper helper, MockPlayer pilot) {
        List<Component> lines = pilot.actionBarMessages().stream()
                .filter(line -> keyOf(line).equals(IN_REACH))
                .toList();
        if (lines.isEmpty() || told(pilot.chatMessages(), IN_REACH_HOW) == 0) {
            return false;
        }
        List<List<String>> names = names(lines.getFirst());
        expect(
                helper,
                names.equals(List.of(List.of(PUMP, PROCESSOR, UPGRADE, STATION))),
                "the cue should name the apron's four terminals left to right, named %s",
                names);
        expect(
                helper,
                pilot.soundsHeard().contains(DeepSound.UI_CONFIRM.event().location()),
                "the cue should play the confirm tone, heard %s",
                pilot.soundsHeard());
        expectListed(helper, lines.getFirst());
        return true;
    }

    /**
     * Whether the Mole, at rest on the road at the apron's mouth, has been told it stopped short: the pump and the
     * repair station are in reach, the processor and the upgrade terminal at the
     * back are the ones to drive closer to, and no confirm tone played.
     * Chat says how to open a terminal, since this is the first cue. False until the line arrives.
     */
    private static boolean atTheMouth(GameTestHelper helper, MockPlayer pilot) {
        List<Component> lines = pilot.actionBarMessages().stream()
                .filter(line -> keyOf(line).equals(IN_REACH_CLOSER))
                .toList();
        if (lines.isEmpty() || told(pilot.chatMessages(), IN_REACH_HOW) == 0) {
            return false;
        }
        List<List<String>> names = names(lines.getFirst());
        expect(
                helper,
                names.equals(List.of(List.of(PUMP, STATION), List.of(PROCESSOR, UPGRADE))),
                "at the mouth the cue should name the pump and the station in reach and the two at the back closer, named %s",
                names);
        expect(
                helper,
                told(pilot.actionBarMessages(), IN_REACH) == 0
                        && !pilot.soundsHeard()
                                .contains(DeepSound.UI_CONFIRM.event().location()),
                "a stop short should not say all is in reach or play the confirm tone, said %s, heard %s",
                pilot.actionBarMessages(),
                pilot.soundsHeard());
        return true;
    }

    /**
     * The client's width check takes the widest arguments from action-bar-lines.txt, so the list must hold this cue,
     * the widest the game builds: every terminal of the apron.
     */
    private static void expectListed(GameTestHelper helper, Component cue) {
        String built = ((TranslatableContents) cue.getContents()).getArgs()[0] instanceof Component names
                ? names.getString()
                : "";
        String listed;
        try (InputStream lines = ServiceApronTest.class.getResourceAsStream("/action-bar-lines.txt")) {
            listed = new String(Objects.requireNonNull(lines).readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> line.startsWith(IN_REACH + " "))
                    .map(line -> line.substring(IN_REACH.length()).strip())
                    .findFirst()
                    .orElse("");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        expect(
                helper,
                Set.of(built.split(", ")).equals(Set.of(listed.split(", "))),
                "action-bar-lines.txt lists %s for %s, the apron's cue is %s",
                listed,
                IN_REACH,
                built);
    }

    private static List<Opened> openedBy(MockPlayer pilot) {
        return OPENED.stream()
                .filter(open -> open.player().equals(pilot.player().getUUID()))
                .toList();
    }
}
