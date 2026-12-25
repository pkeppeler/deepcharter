package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarWriteOffScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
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
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.ArrayList;
import java.util.List;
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
    /** Blocks east of the bay's middle where a pod stands that the bay has no room for: the game's own number. */
    private static final int BEFORE_BAY = 13;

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
                        level, floor.getX(), floor.getZ(), floor.getY(), floor.offset(-2, 5, 3), floor.offset(3, 5, 2));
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
            clear(context);
            // The Mole works, so the console lists its restore prices.
            HangarScreen working = open(context, console);
            context.runOnClient(client -> working.resize(SMALL_WIDTH, SMALL_HEIGHT));
            context.waitTicks(2);
            still(context, "the-restore-prices-at-320-wide");
            context.setScreen(() -> null);

            Vec3 stand = Vec3.atBottomCenterOf(floor.offset(-4, 0, 4));
            teleportLooking(singleplayer, stand, stand.add(0, 1.62, 0), Vec3.atCenterOf(floor.above()));
            ClientWait.arrived(context, singleplayer.getServer());
            UUID lost = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = TestLayers.level(server, ROOM_LAYER);
                PodEntity pod = lose(server, level, Chassis.PROSPECTOR, Vec3.atBottomCenterOf(floor));
                // A pod that fell out of the world: it leaves no wreck.
                lose(server, level, Chassis.BADGER, Vec3.atBottomCenterOf(floor.above(20)))
                        .discard();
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
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = Hangar.moleOf(server, player(server).getUUID()).orElseThrow();
                mole.damageHull(mole.maxHull());
                fill(server, 0);
                fill(server, BEFORE_BAY);
            });
            clear(context);
            HangarScreen hangar = open(context, console);
            still(context, "the-console-with-three-pods-lost");
            context.runOnClient(client -> hangar.resize(SMALL_WIDTH, SMALL_HEIGHT));
            context.waitTicks(2);
            still(context, "the-console-at-320-wide");
            context.runOnClient(client -> hangar.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));

            context.clickScreenButton("WRITE OFF A WRECK");
            ClientWait.screen(context, HangarWriteOffScreen.class);
            both(context, "one-of-three-the-pilots-own-mole");
            context.clickScreenButton(">");
            both(context, "two-of-three-in-pod-order");
            context.clickScreenButton(">");
            both(context, "three-of-three-in-pod-order");
            HangarWriteOffScreen question = question(context);
            for (int turn = 0;
                    turn < 3 && context.computeOnClient(client -> !shows(question, "WRITE OFF: $" + debt + " DEBT"));
                    turn++) {
                context.clickScreenButton(">");
            }
            context.clickScreenButton("WRITE OFF: $" + debt + " DEBT");
            // tick-wait: the confirm button stays off this long, so a double click writes nothing off
            context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
            both(context, "the-second-press-asked-for");
            context.clickScreenButton("CONFIRM: $" + debt + " DEBT");
            context.waitTicks(20); // tick-wait: the refusal reaches the client
            both(context, "refused-with-no-room-in-or-before-the-bay");
            singleplayer.getServer().runOnServer(server -> parked.removeLast().discard());
            context.clickScreenButton("CONFIRM: $" + debt + " DEBT");
            context.waitTicks(20); // tick-wait: the answer and the debt reach the client
            both(context, "written-off-and-what-stands-where");
            context.setScreen(() -> null);

            Vec3 bare = singleplayer.getServer().computeOnServer(server -> {
                Optional<PodEntity> made = HangarData.get(server).held(charter(server)).stream()
                        .filter(id -> !id.equals(lost))
                        .map(id -> server.overworld().getEntity(id))
                        .filter(PodEntity.class::isInstance)
                        .map(PodEntity.class::cast)
                        .filter(pod -> pod.chassis().equals(Chassis.PROSPECTOR))
                        .findFirst();
                return made.orElseThrow(() -> new AssertionError("no bare Prospector stands by the hangar"))
                        .position();
            });
            Vec3 street = bare.add(7, 0, 5);
            teleportLooking(singleplayer, street, street.add(0, 1.62, 0), bare.add(0, 1.5, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(40); // tick-wait: the street is drawn from the new look
            context.runOnClient(client -> TransmissionOverlay.reset());
            still(context, "the-bare-prospector-before-the-door-of-the-full-bay");
        }
    }

    /** What stands in the full bay and before it, in the order it was put there. */
    private final List<PodEntity> parked = new ArrayList<>();

    /** Parks a pod of nobody's on every free place of the bay, or of the ground {@code east} of it. */
    private void fill(MinecraftServer server, int east) {
        ServerLevel level = server.overworld();
        BlockPos middle =
                Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow().east(east);
        for (Optional<Vec3> free = Hangar.freeSlot(level, middle, Chassis.PROSPECTOR);
                free.isPresent();
                free = Hangar.freeSlot(level, middle, Chassis.PROSPECTOR)) {
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod.setPos(free.get());
            level.addFreshEntity(pod);
            parked.add(pod);
        }
    }

    private static PodEntity lose(MinecraftServer server, ServerLevel level, Chassis chassis, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
        pod.setPos(at);
        PodComponents.register(pod, charter(server));
        level.addFreshEntity(pod);
        pod.damageHull(pod.maxHull());
        return pod;
    }

    private HangarScreen open(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        typeOut(context, () -> screen.typewriter().done());
        return screen;
    }

    private static HangarWriteOffScreen question(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
    }

    private static boolean shows(HangarWriteOffScreen screen, String label) {
        return ClientChecks.buttons(screen).stream()
                .anyMatch(button -> button.getMessage().getString().equals(label));
    }

    /** The write-off's screen as it is, and as the smallest GUI shows it. */
    private void both(ClientGameTestContext context, String what) {
        HangarWriteOffScreen screen = question(context);
        context.waitTicks(2);
        still(context, what);
        context.runOnClient(client -> screen.resize(SMALL_WIDTH, SMALL_HEIGHT));
        context.waitTicks(2);
        still(context, what + "-at-320-wide");
        context.runOnClient(client -> screen.resize(
                client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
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
