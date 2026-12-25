package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "part-effects" (#2267): the upgrade terminal says what the next cargo bay, engine and heat shield
 * do for a Prospector with tier 2 parts, the share of its weight that a tier 3 bay leaves on the rotor and the gas that
 * a tier 3 shield soaks among them. Then the pod screen of the same pod, with more in its hold than the bay takes, as
 * in a world from before the bays got smaller, says why a stack does not go in.
 */
public class PartEffectsScenario extends EvidenceScenario {
    private static final List<ComponentTrack> TRACKS =
            List.of(ComponentTrack.CARGO_BAY, ComponentTrack.ENGINE, ComponentTrack.HEAT_SHIELD);

    /** What the hold holds: as many as the issue's example, over the 14 a tier 2 bay takes now. */
    private static final int HELD = 22;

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
                context.runOnClient(client -> client.gui.toastManager().clear());
                still(context, "part-effects-" + track.id().replace('_', '-'));
            }
            holdOverItsSize(context, singleplayer);
        }
    }

    private void holdOverItsSize(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.runOnClient(client -> ClientSession.player(client).closeContainer());
        ClientWait.until(context, "the terminal closed", client -> client.gui.screen() == null);
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod =
                    player
                            .level()
                            .getEntitiesOfClass(
                                    PodEntity.class, player.getBoundingBox().inflate(16))
                            .stream()
                            .filter(near -> near.getType() == PodRegistry.PROSPECTOR)
                            .findFirst()
                            .orElseThrow();
            CharterId owner = PodComponents.registration(pod).orElseThrow().owner();
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.FUEL_TANK, 2, owner));
            pod.setFuel(100f);
            for (int slot = 0; slot < HELD; slot++) {
                pod.cargo().setAt(pod, HoldReason.MINED, slot, OreRegistry.stack(OreType.IRONIUM));
            }
            player.getInventory().clearContent();
            player.getInventory().add(new ItemStack(Items.TORCH, 5));
            return pod.getId();
        });
        PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
        ClientWait.until(
                context, "the stacks in the hold", client -> screen.getMenu().occupied() == HELD);
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.TORCH));
        SlotClicks.click(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().holdSlot(0)));
        context.runOnClient(client -> screen.typewriter().advance(3600));
        context.runOnClient(client -> client.gui.toastManager().clear());
        still(context, "part-effects-hold-over-its-size");
    }
}
