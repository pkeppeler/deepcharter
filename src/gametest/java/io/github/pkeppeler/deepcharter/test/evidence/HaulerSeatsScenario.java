package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hauler-seats" for #2550: what the pilot, the navigator and the operator of a Hauler see in first
 * person with the HUD on, while it drives and while it drills, so that a reviewer can tell whether the drill or the
 * frame hides what each has to see, and the same from a Badger, whose cab players know. Seats are boarding order: two
 * crewmates board before or after the player.
 */
public class HaulerSeatsScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "hauler-seats";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            OpenGround.prepare(context, singleplayer.getServer());
            Vec3 start = singleplayer
                    .getServer()
                    .computeOnServer(server -> SeatTakes.player(server).position());
            List<MockPlayer> crew =
                    singleplayer.getServer().computeOnServer(server -> SeatTakes.crew(server, "MockOne", "MockTwo"));
            SeatTakes takes = new SeatTakes(this::frame, this::screenshot, false);
            for (int seat = 0; seat < Chassis.HAULER.seats(); seat++) {
                takes.take(
                        context,
                        singleplayer,
                        crew,
                        PodRegistry.HAULER,
                        seat,
                        start.add(3, 0, 4 + SeatTakes.APART * seat));
                takes.take(
                        context,
                        singleplayer,
                        crew,
                        PodRegistry.BADGER,
                        seat,
                        start.add(11, 0, 4 + SeatTakes.APART * seat));
            }
        }
    }
}
