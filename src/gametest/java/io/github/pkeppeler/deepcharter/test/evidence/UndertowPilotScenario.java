package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.suit.SuitReserve;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "undertow-pilot" (#922): the fight of "undertow-seats" ({@link UndertowSeatsScenario}) from the
 * water and from the pilot's seat. A swimmer in first person, first across the silt's way and then facing where it
 * goes; the pilot's gauges at 320 x 240; the pilot behind rock, with the silt still going by; and the end. Set up by
 * hand: the pod and its parts, the seats, the rock, the last blow.
 */
public class UndertowPilotScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "undertow-pilot";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 place = UndertowSeatsScenario.stage(context, two);
            // "undertow-seats" shows the lesson: here it would only lie over the pictures.
            two.server()
                    .runOnServer(server -> ReadMarks.mark(
                            UndertowSeatsScenario.real(server, two),
                            Identifier.fromNamespaceAndPath("deepcharter", "hint/first_undertow")));
            PodChase.setAutomatic(true);
            try {
                asSwimmer(context, two, place);
                asPilot(context, two, place);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
    }

    private void asSwimmer(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        two.server().runOnServer(server -> {
            UndertowSeatsScenario.clear(server, two);
            // SHORTCUT: a full canister, so that the suit's own alarm does not lie over the swimmer's view.
            var _ = SuitReserve.topUp(UndertowSeatsScenario.real(server, two), SuitTuning.DEFAULT.canisterSeconds());
            UndertowSeatsScenario.real(server, two)
                    .teleportTo(
                            UndertowSeatsScenario.level(server),
                            place.x,
                            place.y,
                            place.z + 3,
                            Set.of(),
                            180f,
                            0f,
                            true);
            PodEntity pod = UndertowSeatsScenario.pod(server, place, two.mock().player());
            pod.setFuel(100f);
            Undertow.wake(UndertowSeatsScenario.level(server), BlockPos.containing(place));
        });
        ClientWait.until(
                context,
                "out in the water",
                client -> !ClientSession.player(client).isPassenger());
        awaitSwept(context);
        look(context, two, 90);
        UndertowSeatsScenario.film(this, context, 60);
        screenshot(context, "undertow-pilot-5-a-swimmer-sees-the-silt-cross");
        look(context, two, 0);
        UndertowSeatsScenario.film(this, context, 40);
        screenshot(context, "undertow-pilot-6-a-swimmer-faces-its-mouth");
    }

    private void asPilot(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        UndertowSeatsScenario.board(context, two, place, PodSeat.PILOT);
        context.waitTicks(20); // tick-wait: its first line is up
        UndertowSeatsScenario.small(this, context, "undertow-pilot-7-gauges-at-320-it-stirs");
        UndertowSeatsScenario.until(context, Does.DRIFTS);
        UndertowSeatsScenario.film(this, context, 24);
        two.server().runOnServer(server -> rock(server, two));
        UndertowSeatsScenario.until(context, Does.SHELTERED);
        UndertowSeatsScenario.film(this, context, 32);
        screenshot(context, "undertow-pilot-8-behind-rock");
        two.server().runOnServer(server -> {
            ServerPlayer pilot = UndertowSeatsScenario.real(server, two);
            UndertowData.update(
                    server,
                    Charters.charterOfOrThrow(server, pilot.getUUID())
                            .orElseThrow()
                            .id(),
                    was -> new BossData.Record(0.95f, was.heard()));
            Vec3 mouth = Undertow.mouth(UndertowSeatsScenario.level(server), pilot.position())
                    .orElseThrow();
            PodCharge.BLASTED
                    .invoker()
                    .onBlasted(UndertowSeatsScenario.level(server), AABB.ofSize(mouth, 1, 1, 1), false);
        });
        UndertowSeatsScenario.film(this, context, 24);
        screenshot(context, "undertow-pilot-9-it-goes-down");
        UndertowSeatsScenario.film(this, context, 40);
    }

    /** A wall of rock between the pod and its mouth, near the pod. */
    private static void rock(MinecraftServer server, TwoPlayerServer two) {
        ServerPlayer pilot = UndertowSeatsScenario.real(server, two);
        PodEntity pod = TestEntities.vehicle(pilot, PodEntity.class);
        Vec3 way = Undertow.mouth(UndertowSeatsScenario.level(server), pod.position())
                .orElseThrow()
                .subtract(pod.position());
        Vec3 to = new Vec3(way.x, 0, way.z).normalize();
        Vec3 side = new Vec3(-to.z, 0, to.x);
        for (double across = -3; across <= 3; across += 0.5) {
            for (int up = 0; up < 5; up++) {
                UndertowSeatsScenario.level(server)
                        .setBlockAndUpdate(
                                BlockPos.containing(pod.position()
                                        .add(to.scale(4))
                                        .add(side.scale(across))
                                        .add(0, up, 0)),
                                LayerBlocks.SILTSTONE.defaultBlockState());
            }
        }
    }

    /** First person, turned {@code off} degrees from where it lies. */
    private static void look(ClientGameTestContext context, TwoPlayerServer two, float off) {
        Vec3 mouth = two.server()
                .computeOnServer(server -> Undertow.mouth(
                                UndertowSeatsScenario.level(server),
                                UndertowSeatsScenario.real(server, two).position())
                        .orElseThrow());
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            LocalPlayer player = ClientSession.player(client);
            player.setYRot(Aim.from(player.getEyePosition(), mouth).yaw() + off);
            player.setXRot(0);
        });
    }

    private void awaitSwept(ClientGameTestContext context) {
        UndertowSeatsScenario.await(context, false, Does.DRIFTS);
    }
}
