package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Tally;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit.Act;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "recovery-seats" for #930: what each seat of a Badger is told as a Recovery unit comes and as it
 * holds the pod, the first text of each at the smallest window too, the operator's panel, and a Tally that watches the
 * pod, its eye red. Seats are boarding order: two crewmates board before or after the player.
 */
public class RecoverySeatsScenario extends EvidenceScenario {
    private static final List<String> SEATS = List.of("pilot", "navigator", "operator");

    @Override
    protected String name() {
        return "recovery-seats";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            TestServerContext server = world.getServer();
            server.runOnServer(RecoveryHullsScenario::stage);
            ClientWait.lightSettled(
                    context,
                    server,
                    RecoveryHullsScenario.LAYER,
                    RecoveryHullsScenario.X,
                    RecoveryHullsScenario.Z,
                    RecoveryHullsScenario.HALF);
            ClientWait.arrived(context, server);
            context.runOnClient(client -> ObjectiveHud.toggle());
            List<MockPlayer> crew = server.computeOnServer(RecoverySeatsScenario::crew);
            for (int seat = 0; seat < SEATS.size(); seat++) {
                visit(context, server, crew, seat);
            }
        }
    }

    private static List<MockPlayer> crew(MinecraftServer server) {
        ServerPlayer player = player(server);
        CharterId charter = Charters.readableCharterOf(server, player.getUUID())
                .orElseThrow()
                .id();
        List<MockPlayer> crew = new ArrayList<>();
        for (String name : List.of("MockOne", "MockTwo")) {
            MockPlayer mock = MockPlayers.join(server, name, player.level(), player.position());
            UUID id = mock.player().getUUID();
            if (Charters.apply(server, id, charter).isPresent()
                    || Charters.approve(server, player.getUUID(), id).isPresent()) {
                throw new AssertionError(name + " should join the charter");
            }
            crew.add(mock);
        }
        return crew;
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> !player.getScoreboardName().startsWith("Mock"))
                .findFirst()
                .orElseThrow();
    }

    private void visit(ClientGameTestContext context, TestServerContext server, List<MockPlayer> crew, int seat) {
        String name = "seats-" + SEATS.get(seat);
        int pod = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            int id = RecoveryHullsScenario.board(player, PodRegistry.BADGER, RecoveryHullsScenario.X);
            Entity badger = Objects.requireNonNull(player.level().getEntity(id), "the Badger");
            player.stopRiding();
            List<ServerPlayer> order =
                    new ArrayList<>(crew.stream().map(MockPlayer::player).toList());
            order.add(seat, player);
            for (ServerPlayer rider : order) {
                if (!rider.startRiding(badger)) {
                    throw new AssertionError(rider.getScoreboardName() + " should board the Badger");
                }
            }
            return id;
        });
        ClientWait.until(
                context,
                "the client aboard",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        for (int pass = 0; pass < 2; pass++) {
            clear(context);
            context.waitTicks(80); // tick-wait: the pod stands, the join lines and a message are gone
        }
        clear(context);
        if (seat == 0) {
            tally(context, server, pod);
        }
        int unit = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            return RecoveryUnits.send(player.level(), TestEntities.vehicle(player, PodEntity.class))
                    .orElseThrow()
                    .getId();
        });
        framesWithinTicks(context, 20, 1);
        screenshot(context, name + "-comes");
        framesWithinTicks(context, 70, 1);
        screenshot(context, name + "-first");
        smallStill(context, name + "-first-320");
        RecoveryHullsScenario.await(context, unit, Act.GRIPS);
        framesWithinTicks(context, 28, 1);
        screenshot(context, name + "-clamped");
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            Entity badger = Objects.requireNonNull(player.level().getEntity(pod), "the Badger");
            badger.ejectPassengers();
            badger.discard();
            Objects.requireNonNull(player.level().getEntity(unit), "the unit").discard();
        });
        context.waitTicks(100); // tick-wait: everybody stands on the floor again, and the lines have faded
    }

    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.toastManager().clear();
        });
    }

    /** A Tally before the windscreen, held still, as it begins to watch. */
    private void tally(ClientGameTestContext context, TestServerContext server, int pod) {
        int id = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            PodEntity badger = TestEntities.vehicle(player, PodEntity.class);
            Tally tally = TestEntities.create(CreatureRegistry.TALLY, player.level());
            tally.setNoAi(true);
            Vec3 ahead = player.getEyePosition()
                    .add(Vec3.directionFromRotation(0, badger.getYRot() - 14).scale(3.2));
            tally.setPos(ahead.subtract(0, 0.2, 0));
            // Beside it, so that its body is seen and not only its eye.
            player.level()
                    .setBlockAndUpdate(
                            BlockPos.containing(ahead).above(2),
                            Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15));
            tally.setYRot(badger.getYRot() + 180);
            tally.setYBodyRot(badger.getYRot() + 180);
            tally.setYHeadRot(badger.getYRot() + 180);
            player.level().addFreshEntity(tally);
            tally.watch(badger, badger.blockPosition());
            return tally.getId();
        });
        framesWithinTicks(context, 16, 1);
        screenshot(context, "seats-tally-watches");
        // The same from outside, a step before it, where somebody would strike it.
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            Entity tally = Objects.requireNonNull(player.level().getEntity(id), "the Tally");
            player.stopRiding();
            Vec3 front = tally.position().add(0.9, -tally.getY() + RecoveryHullsScenario.FLOOR_Y, -0.2);
            player.teleportTo(player.level(), front.x, front.y, front.z, Set.of(), 0f, 0f, true);
        });
        ClientWait.arrived(context, server);
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            Entity tally = Objects.requireNonNull(player.level().getEntity(id), "the Tally on the client");
            player.lookAt(EntityAnchorArgument.Anchor.EYES, tally.position().add(0, 0.25, 0));
        });
        framesWithinTicks(context, 10, 1);
        screenshot(context, "seats-tally-watches-close");
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = player(minecraftServer);
            if (!player.startRiding(Objects.requireNonNull(player.level().getEntity(pod), "the Badger"))) {
                throw new AssertionError("the player boards again");
            }
        });
        ClientWait.until(
                context,
                "the client aboard again",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        server.runOnServer(minecraftServer -> Objects.requireNonNull(
                        player(minecraftServer).level().getEntity(id), "the Tally")
                .discard());
        context.waitTicks(80); // tick-wait: its line fades
    }
}
