package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarWriteOffScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "write-off-by-depth" for #2419: a charter with no money loses its Prospector in layer 3. The hangar
 * console says how deep it was lost, the debt and what goes with it, asks again, and a bare Prospector stands in the
 * bay at once.
 */
public class WriteOffScenario extends EvidenceScenario {
    private static final int ROOM_LAYER = 3;
    private static final int ROOM_EAST = 400;
    private static final int ISSUE_TICKS = 400;
    private static final int SMALL_WIDTH = 320;
    private static final int SMALL_HEIGHT = 240;
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "write-off-by-depth";
    }

    @Override
    protected Pacing pacing() {
        return TERMINAL_PACING;
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            BlockPos floor = new BlockPos(ROOM_EAST, TestLayers.worldY(ROOM_LAYER, LAYER_ROOM_LOCAL_Y), 0);
            BlockPos console = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = player(server);
                if (Charters.found(server, player.getUUID(), "Deep Hires").isPresent()) {
                    throw new AssertionError("founding should succeed");
                }
                markBonusesFired(server, charter(server));
                TownPowers.switchOn(server);
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                ServerLevel level = TestLayers.level(server, ROOM_LAYER);
                stoneChamber(
                        level,
                        floor.getX(),
                        floor.getZ(),
                        floor.getY(),
                        floor.offset(-2, 5, 3), floor.offset(3, 5, 2));
                return HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar"));
            });
            // In town first, where the Company issues the pilot's own Mole.
            Vec3 before = Vec3.atBottomCenterOf(console.west(2));
            teleportLooking(singleplayer, before, before.add(0, 1.62, 0), Vec3.atCenterOf(console));
            ClientWait.arrived(context, singleplayer.getServer());
            for (int tick = 0;
                    tick < ISSUE_TICKS
                            && !singleplayer
                                    .getServer()
                                    .computeOnServer(server -> Hangar.holdsMole(
                                            server, player(server).getUUID()));
                    tick++) {
                context.waitTicks(1);
            }
            Vec3 stand = Vec3.atBottomCenterOf(floor.offset(-4, 0, 4));
            teleportLooking(singleplayer, stand, stand.add(0, 1.62, 0), Vec3.atCenterOf(floor.above()));
            ClientWait.arrived(context, singleplayer.getServer());
            UUID lost = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = TestLayers.level(server, ROOM_LAYER);
                PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
                pod.setPos(Vec3.atBottomCenterOf(floor));
                PodComponents.register(pod, charter(server));
                level.addFreshEntity(pod);
                pod.damageHull(pod.maxHull());
                return pod.getUUID();
            });
            context.waitTicks(20); // tick-wait: the wreck settles on the floor and its smoke starts
            clear(context);
            still(context, "the-prospector-is-a-wreck-in-layer-3");
            int depth = singleplayer
                    .getServer()
                    .computeOnServer(server -> Depth.of(TestLayers.level(server, ROOM_LAYER), floor.getY()));
            String debt = Money.format(HangarPrices.writeOff(depth));

            teleportLooking(singleplayer, before, before.add(0, 1.62, 0), Vec3.atCenterOf(console));
            ClientWait.arrived(context, singleplayer.getServer());
            clear(context);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen hangar = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            typeOut(context, () -> hangar.typewriter().done());
            still(context, "the-console-names-the-debt");
            context.runOnClient(client -> hangar.resize(SMALL_WIDTH, SMALL_HEIGHT));
            context.waitTicks(2);
            still(context, "the-console-at-320-wide");
            context.runOnClient(client -> hangar.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));

            context.clickScreenButton("WRITE OFF: $" + debt + " DEBT");
            ClientWait.screen(context, HangarWriteOffScreen.class);
            context.waitTicks(2);
            still(context, "the-question-and-what-is-lost");
            HangarWriteOffScreen question =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
            context.runOnClient(client -> question.resize(SMALL_WIDTH, SMALL_HEIGHT));
            context.waitTicks(2);
            still(context, "the-question-at-320-wide");
            context.runOnClient(client -> question.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            context.clickScreenButton("WRITE OFF: $" + debt + " DEBT");
            // tick-wait: the confirm button stays off this long, so a double click writes nothing off
            context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
            still(context, "the-second-press-asked-for");
            context.clickScreenButton("CONFIRM: $" + debt + " DEBT");
            context.waitTicks(20); // tick-wait: the answer and the debt reach the client
            still(context, "the-debt-and-nothing-left-to-write-off");
            context.setScreen(() -> null);

            Vec3 bare = singleplayer.getServer().computeOnServer(server -> {
                CharterId charter = charter(server);
                Optional<PodEntity> made = HangarData.get(server).held(charter).stream()
                        .filter(id -> !id.equals(lost))
                        .map(id -> server.overworld().getEntity(id))
                        .filter(PodEntity.class::isInstance)
                        .map(PodEntity.class::cast)
                        .filter(pod -> pod.chassis().equals(Chassis.PROSPECTOR))
                        .findFirst();
                return made.orElseThrow(() -> new AssertionError("no bare Prospector stands in the hangar"))
                        .position();
            });
            teleportLooking(singleplayer, before, before.add(0, 1.62, 0), bare.add(0, 1.5, 0));
            context.waitTicks(20); // tick-wait: the bay is drawn from the new look
            context.runOnClient(client -> TransmissionOverlay.reset());
            still(context, "a-bare-prospector-in-the-bay");
        }
    }

    /** The founding's transmission and toasts would stand over the picture. */
    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            // An empty slot in hand, so the handbook is not in the view.
            ClientSession.player(client).getInventory().setSelectedSlot(8);
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static CharterId charter(MinecraftServer server) {
        return Charters.charterOfOrThrow(server, player(server).getUUID())
                .orElseThrow()
                .id();
    }
}
