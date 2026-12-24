package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "part-effects" (#2267): the upgrade terminal says what the next cargo bay, engine and heat shield do
 * for a Prospector with tier 2 parts, the share of its weight that a tier 3 bay leaves on the rotor and the gas that a
 * tier 3 shield soaks among them.
 */
public class PartEffectsScenario extends EvidenceScenario {
    private static final List<ComponentTrack> TRACKS =
            List.of(ComponentTrack.CARGO_BAY, ComponentTrack.ENGINE, ComponentTrack.HEAT_SHIELD);

    @Override
    protected String name() {
        return "part-effects";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
                CharterId charter =
                        PodComponents.registration(mole).orElseThrow().owner();
                Vec3 parked = mole.position();
                mole.discard();
                PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, server.overworld());
                pod.setPos(parked);
                server.overworld().addFreshEntity(pod);
                PodComponents.register(pod, charter);
                for (ComponentTrack track : TRACKS) {
                    PodComponents.install(pod, ComponentItems.mint(server, track, 2, charter));
                }
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            ClientWait.until(
                    context,
                    "the upgrade screen finished typing",
                    client -> screen.typewriter().done(),
                    client -> "typewriter text '" + screen.typewriter().text() + "'");
            for (ComponentTrack track : TRACKS) {
                context.runOnClient(client -> UpgradeShown.reveal(screen, track));
                context.clickScreenButton(track.id().replace('_', ' ').toUpperCase(Locale.ROOT) + "  T2");
                ClientWait.until(context, track + " lit", client -> UpgradeShown.isChosen(screen, track));
                still(context, "part-effects-" + track.id().replace('_', '-'));
            }
        }
    }
}
