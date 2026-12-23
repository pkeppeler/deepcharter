package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-work-orders-repeat" for #188 and #2207: with the Founder's hands done and the Personnel Office
 * shut, the ore processor lists that one order. Then the office is awake and a pod of the charter parked at the
 * processor holds 10 Silverium: the processor lists two orders (the finished one greyed out, the Morale Initiative
 * active). One click on "DELIVER SILVERIUM" takes the ore from the pod's hold, pays the round, and the row reads
 * "0 / 10 SILVERIUM  DONE x1", ready for the next round. The pager is left out: two orders never need it.
 */
public class WorkOrdersRepeatScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 60;
    private static final int ORDER_LINES = 5;
    private static final int HOLD_SILVERIUM = 7;
    private static final int PODS = 2;
    /** Where the pod parks, on the service apron (tools/colony/town.py): inside the processor's parking radius (8). */
    private static final Vec3 PARK_OFFSET = new Vec3(-22, 1, -11);

    @Override
    protected String name() {
        return "m2-work-orders-repeat";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            ColonySite.Placed colony = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                // The Handbook in the hand would cover the view.
                player.getInventory().clearContent();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
                if (Charters.found(server, player.getUUID(), "Riggs and Sons").isPresent()) {
                    throw new AssertionError("founding should succeed");
                }
                TownPowers.switchOn(server);
                return Colony.placed(server)
                        .orElseThrow(() -> new AssertionError("the colony was not built when the world started"));
            });
            BlockPos processor = TestColony.anchor(colony, ColonyAnchor.ORE_PROCESSOR);
            Vec3 terminalViewpoint = Vec3.atBottomCenterOf(processor).add(0, 0, 2);
            stand(singleplayer, terminalViewpoint, Vec3.atCenterOf(processor));
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(SETTLE_TICKS);

            // The Founder's hands first, so the Morale Initiative will be the only order left to do.
            OreProcessorScreen screen = open(context, processor);
            give(singleplayer, OreType.BRONZIUM, 10);
            context.clickScreenButton("DELIVER BRONZIUM");
            ClientWait.until(
                    context,
                    "the last order line ending DONE",
                    client -> screen.orderLines().getLast().endsWith("DONE"),
                    client -> "the order lines " + screen.orderLines());
            still(context, "office-shut-one-order");
            context.setScreen(() -> null);

            // The Personnel Office wakes, and a pod of the charter parks at the processor with 10 Silverium in
            // its holds.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow()
                        .id();
                BuildingPower.get(server).wake(Building.PERSONNEL_OFFICE, 0);
                park(server, colony, charter, HOLD_SILVERIUM);
                park(server, colony, charter, 10 - HOLD_SILVERIUM);
                if (Terminals.parkedPods(
                                        server.overworld(),
                                        processor,
                                        Optional.of(Charters.charterOfOrThrow(server, player.getUUID())
                                                .orElseThrow()))
                                .size()
                        != PODS) {
                    throw new AssertionError("both pods should be parked at the processor");
                }
            });

            OreProcessorScreen second = open(context, processor);
            // Two parked pods add a notice line, which leaves no room for a row: the heading is a button to the orders.
            still(context, "office-awake-orders-button");
            context.clickScreenButton("WORK ORDERS");
            ClientWait.until(
                    context,
                    ORDER_LINES + " order lines on the second screen",
                    client -> second.orderLines().size() == ORDER_LINES,
                    client -> "the order lines " + second.orderLines());
            still(context, "two-orders-listed");

            context.clickScreenButton("DELIVER SILVERIUM");
            ClientWait.until(
                    context,
                    "the last order line 0 / 10 SILVERIUM  DONE x1",
                    client -> second.orderLines().getLast().equals("0 / 10 SILVERIUM  DONE x1"),
                    client -> "the order lines " + second.orderLines());
            singleplayer.getServer().runOnServer(server -> {
                if (Terminals.parkedPods(server.overworld(), processor).stream()
                        .anyMatch(pod -> pod.cargoUsed() != 0)) {
                    throw new AssertionError("the delivery should have emptied the holds");
                }
            });
            still(context, "morale-initiative-delivered-from-the-hold");
            context.setScreen(() -> null);
        }
    }

    /** Opens the ore processor's screen and lets its intro type out. */
    private OreProcessorScreen open(ClientGameTestContext context, BlockPos processor) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        ClientWait.screen(context, OreProcessorScreen.class);
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        typeOut(context, () -> screen.typewriter().done());
        return screen;
    }

    /** Spawns a pod of the charter beside the colony's ore processor holding {@code silverium} Silverium. */
    private static void park(MinecraftServer server, ColonySite.Placed colony, CharterId charter, int silverium) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(Vec3.atBottomCenterOf(colony.center())
                .add(PARK_OFFSET)
                .add(silverium == HOLD_SILVERIUM ? 0 : 1.5, 0, 0));
        server.overworld().addFreshEntity(pod);
        PodComponents.register(pod, charter);
        for (int i = 0; i < silverium; i++) {
            if (!HoldLoads.add(pod, OreRegistry.stack(OreType.SILVERIUM))) {
                throw new AssertionError("the pod should have room for " + silverium + " Silverium");
            }
        }
    }

    private static void give(TestSingleplayerContext singleplayer, OreType ore, int count) {
        singleplayer.getServer().runOnServer(server -> {
            for (int i = 0; i < count; i++) {
                server.getPlayerList().getPlayers().getFirst().getInventory().add(OreRegistry.stack(ore));
            }
        });
    }

    /** Puts the player on the ground at {@code at} in the overworld, looking at {@code target}. */
    private static void stand(TestSingleplayerContext singleplayer, Vec3 at, Vec3 target) {
        Vec3 eye = at.add(0, 1.62, 0);
        Aim aim = Aim.from(eye, target);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), aim.yaw(), aim.pitch(), true));
    }
}
