package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.pod.OperatorHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "badger-chassis" for #2164. First the Badger's shrine in the Quiet, as the world generates it:
 * the overgrown wreck, the kneeling shapes round it, and the offering and prayer cards before its drill. Then a
 * charter restores a Badger wreck at the hangar console at its price in money and Fermium, and the restored pod is
 * shown from the front, the side and three quarters. Last, three players ride it: two mocks pilot and navigate and
 * the real client, third aboard, operates, with the operator's panel on its screen.
 */
public class BadgerChassisScenario extends EvidenceScenario {
    /** The first view of the shrine, whose chunks have just been generated and sent. */
    private static final int FIRST_SETTLE_TICKS = 80;

    private static final int SETTLE_TICKS = 40;
    private static final int TICKS_PER_FRAME = 3;
    private static final int ORBIT_FRAMES = 12;
    private static final double ORBIT_RADIUS = 7;
    private static final int X = 1700;
    private static final int Z = 1700;
    private static final int FLOOR_Y = SKY_SLAB_Y;
    private static final int ROOM_RADIUS = 10;
    private static final int ROOM_HEIGHT = 9;

    private static final long PRICE =
            HangarTuning.DEFAULT.restoreCost(Chassis.BADGER).money();
    private static final int TYPING_FRAMES = 30;
    /** Far off the window, so no tooltip covers a still. */
    private static final double OFF_SCREEN = -10_000;
    /** A standing player's eye over its feet. */
    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "badger-chassis";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        shrine(context);
        hangar(context);
        look(context);
        ride(context);
    }

    /** The shrine as the world grows it, orbited, then the kneeling shapes and the offering up close. */
    private void shrine(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            int floor = singleplayer.getServer().computeOnServer(server -> {
                prepare(server);
                ServerLevel level = TestLayers.level(server, BadgerShrine.LAYER);
                ChunkPos site = BadgerShrine.chunk(level.getSeed());
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        // The shrine's chunk and the ring round it, generated once, so the wreck is placed.
                        level.getChunk(site.x() + dx, site.z() + dz, ChunkStatus.FULL);
                    }
                }
                LevelChunk chunk = level.getChunk(site.x(), site.z());
                LayerChain.Band band = TestLayers.band(level, BadgerShrine.LAYER);
                return BadgerWreck.floor(chunk, band)
                        .orElseThrow(() -> new AssertionError("the shrine's chunk holds no offering"));
            });
            ChunkPos site = singleplayer
                    .getServer()
                    .computeOnServer(server -> BadgerShrine.chunk(
                            TestLayers.level(server, BadgerShrine.LAYER).getSeed()));
            Vec3 middle =
                    Vec3.atLowerCornerOf(BadgerShrine.at(site, 0, floor, 0)).add(0, 1.2, 0);
            for (int i = 0; i < ORBIT_FRAMES; i++) {
                double angle = 2 * Math.PI * i / ORBIT_FRAMES + Math.PI / 4;
                fly(
                        singleplayer,
                        middle.add(ORBIT_RADIUS * Math.cos(angle), 2.5, ORBIT_RADIUS * Math.sin(angle)),
                        middle);
                context.waitTicks(i == 0 ? FIRST_SETTLE_TICKS : TICKS_PER_FRAME);
                if (i == 0) {
                    screenshot(context, "badger-shrine-three-quarters");
                }
                frame(context);
            }
            // The front: the offering in the floor before the drill, the prayer cards and the two kneelers before them.
            fly(singleplayer, middle.add(0, 1.5, 6.5), middle.add(0, -1, 1.5));
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, "badger-shrine-offering-and-kneelers");
            frame(context);
            // Low, from behind a kneeling shape on the west side, toward the wreck.
            fly(singleplayer, middle.add(-6, 0.3, -1.5), middle.add(0, 0.2, 0));
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, "badger-shrine-a-kneeling-shape");
            frame(context);
        }
    }

    /**
     * At the colony's hangar console: a Badger wreck in reach, the restore button's tooltip naming what a Badger
     * is, a press refused for want of Fermium, and a press with one Fermium that restores it as BADGER-0001.
     * SHORTCUT: the founding Mole is repaired from the server, and the charter is granted its price and the
     * Fermium, as if earned. The founding's welcome transmission is put away before each still.
     */
    private void hangar(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(server -> {
                prepare(server);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
                TestMoney.deposit(
                        server,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id(),
                        PRICE);
                // SHORTCUT: the console is dead until the gate fuse is in.
                TownPowers.switchOn(server);
                return HangarConsole.find(server).orElseThrow(() -> new AssertionError("no hangar"));
            });
            Vec3 wreckAt = Vec3.atLowerCornerOf(console.west(7));
            standAtConsole(singleplayer, console, wreckAt.add(0, 1, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            UUID wreck = singleplayer.getServer().computeOnServer(server -> {
                PodEntity pod = TestEntities.create(PodRegistry.BADGER, server.overworld());
                pod.setPos(wreckAt);
                pod.setHull(0f);
                server.overworld().addFreshEntity(pod);
                return pod.getUUID();
            });
            standAtConsole(singleplayer, console, wreckAt.add(0, 1, 0));
            ClientWait.until(
                    context,
                    "the Badger wreck in the client's world",
                    client -> ClientLight.clientLevel(client).getEntity(wreck) != null);
            context.waitTicks(SETTLE_TICKS); // tick-wait: lets the wreck's model and the light settle
            dismissTransmission(context);
            screenshot(context, "badger-wreck-by-the-console");
            frame(context);

            openConsole(context, console);
            hover(
                    context,
                    "RESTORE: $"
                            + Money.format(HangarTuning.DEFAULT
                                    .restoreCost(Chassis.BADGER)
                                    .money()));
            context.waitTicks(SETTLE_TICKS); // tick-wait: the tooltip shows after the cursor rests
            screenshot(context, "badger-restore-tooltip");
            frame(context);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.clickScreenButton("RESTORE: $"
                    + Money.format(
                            HangarTuning.DEFAULT.restoreCost(Chassis.BADGER).money()));
            context.waitTicks(10); // tick-wait: the refusal's line reaches the action bar
            context.setScreen(() -> null);
            dismissTransmission(context);
            standAtConsole(singleplayer, console, wreckAt.add(0, 1, 0));
            context.waitTicks(10); // tick-wait: the view turns to the wreck
            screenshot(context, "badger-restore-refused-without-fermium");
            frame(context);

            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .add(OreRegistry.stack(BadgerShrine.OFFERING)));
            openConsole(context, console);
            context.clickScreenButton("RESTORE: $"
                    + Money.format(
                            HangarTuning.DEFAULT.restoreCost(Chassis.BADGER).money()));
            ClientWait.until(
                    context,
                    "the restored pod whole in the client's world",
                    client -> ClientLight.clientLevel(client).getEntity(wreck) instanceof PodEntity pod
                            && pod.hull() > 0);
            String serial = singleplayer
                    .getServer()
                    .computeOnServer(server -> PodComponents.registration(
                                    TestEntities.require(server.overworld(), wreck, PodEntity.class))
                            .orElseThrow()
                            .serial());
            if (!serial.equals("BADGER-0001")) {
                throw new AssertionError("the restored Badger should be BADGER-0001, it is " + serial);
            }
            context.setScreen(() -> null);
            dismissTransmission(context);
            standAtConsole(singleplayer, console, wreckAt.add(0, 1, 0));
            context.waitTicks(10); // tick-wait: the view turns to the pod
            screenshot(context, "badger-restored-badger-0001");
            frame(context);

            // The console's pod switch names the restored pod, the nearest of the two: BADGER-0001, in its paint.
            openConsole(context, console);
            boolean names = context.computeOnClient(
                    client -> ClientChecks.visibleWidgets(ClientSession.screen(client, HangarScreen.class)).stream()
                            .map(widget -> widget.getMessage().getString())
                            .anyMatch(label -> label.startsWith("BADGER-0001") && label.contains("1/2")));
            ClientChecks.require(names, "the console's pod switch names another pod than BADGER-0001");
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            screenshot(context, "badger-0001-on-the-console");
            frame(context);
            context.setScreen(() -> null);
            secondFound(context, singleplayer, console, wreckAt, wreck);
        }
    }

    /** Another found Badger in the first one's place: a crew that has had its own is refused it (#2551). */
    private void secondFound(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            BlockPos console,
            Vec3 at,
            UUID restored) {
        UUID second = singleplayer.getServer().computeOnServer(server -> {
            TestEntities.require(server.overworld(), restored, PodEntity.class).discard();
            PodEntity pod = TestEntities.create(PodRegistry.BADGER, server.overworld());
            pod.setPos(at);
            pod.setHull(0f);
            server.overworld().addFreshEntity(pod);
            return pod.getUUID();
        });
        ClientWait.until(
                context,
                "the second wreck in the client's world",
                client -> ClientLight.clientLevel(client).getEntity(second) != null);
        openConsole(context, console);
        context.clickScreenButton("RESTORE: $" + Money.format(PRICE));
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        context.waitTicks(10); // tick-wait: the refusal reaches the page
        screenshot(context, "badger-second-found-refused");
        frame(context);
        context.setScreen(() -> null);
    }

    /**
     * A restored Badger from the front, the side and three quarters, registered to a charter so it wears its paint, in
     * a room with the HUD hidden.
     */
    private void look(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel level = server.overworld();
                RoomCarver.carve(
                        level,
                        X - ROOM_RADIUS,
                        X + ROOM_RADIUS,
                        FLOOR_Y - 3,
                        FLOOR_Y - 1,
                        Z - ROOM_RADIUS,
                        Z + ROOM_RADIUS,
                        Blocks.STONE);
                RoomCarver.carve(
                        level,
                        X - ROOM_RADIUS,
                        X + ROOM_RADIUS,
                        FLOOR_Y,
                        FLOOR_Y + ROOM_HEIGHT,
                        Z - ROOM_RADIUS,
                        Z + ROOM_RADIUS,
                        Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), TestLayers.SURFACE, X, Z, ROOM_RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                prepare(server);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(server.overworld(), X + 4.5, FLOOR_Y, Z + 4.5, Set.of(), 135f, 20f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            UUID badger = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
                PodEntity pod = TestEntities.create(PodRegistry.BADGER, server.overworld());
                pod.setPos(X, FLOOR_Y, Z);
                pod.setYRot(0f);
                server.overworld().addFreshEntity(pod);
                PodComponents.register(
                        pod,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id());
                return pod.getUUID();
            });
            ClientWait.until(
                    context,
                    "the Badger in the client's world",
                    client -> ClientLight.clientLevel(client).getEntity(badger) != null);
            ClientChecks.withHudHidden(context, () -> {
                Vec3 pod = new Vec3(X, FLOOR_Y + 1.2, Z);
                look(context, singleplayer, pod.add(0, 0.4, 5.5), pod, "badger-front");
                look(context, singleplayer, pod.add(6, 0.4, 0), pod, "badger-side");
                look(context, singleplayer, pod.add(4.2, 1.8, 4.2), pod, "badger-three-quarters");
            });
        }
    }

    /** Opens the hangar console and waits until its text has typed out. */
    private void openConsole(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    /** Rests the cursor on the open screen's button labelled {@code label}, so its tooltip shows. */
    private static void hover(ClientGameTestContext context, String label) {
        double[] at = context.computeOnClient(client -> {
            Box box = Box.of(ClientChecks.button(ClientSession.screen(client, HangarScreen.class), label));
            double scale = client.getWindow().getGuiScale();
            return new double[] {(box.x() + box.width() / 2.0) * scale, (box.y() + box.height() / 2.0) * scale};
        });
        context.getInput().setCursorPos(at[0], at[1]);
    }

    /** Every transmission, the founding's welcome first, and the chat's hints, put away so none covers a still. */
    private static void dismissTransmission(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    /** Stands the player two blocks in front of the console (west of it), looking at {@code target}. */
    private static void standAtConsole(TestSingleplayerContext singleplayer, BlockPos console, Vec3 target) {
        Vec3 at = Vec3.atBottomCenterOf(console.west(2));
        teleportLooking(singleplayer, at, at.add(0, EYE, 0), target);
    }

    /** One still of the pod from {@code eye}, looking at {@code target}. */
    private void look(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target, String still) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
        context.waitTicks(SETTLE_TICKS);
        screenshot(context, still);
        frame(context);
    }

    /** Three players on one Badger: two mocks pilot and navigate, and the real client, third aboard, operates. */
    private void ride(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            MockPlayer[] navigator = {null};
            try {
                two.server().runOnServer(server -> {
                    ServerLevel level = server.overworld();
                    RoomCarver.carve(
                            level,
                            X - ROOM_RADIUS,
                            X + ROOM_RADIUS,
                            FLOOR_Y - 3,
                            FLOOR_Y - 1,
                            Z - ROOM_RADIUS,
                            Z + ROOM_RADIUS,
                            Blocks.STONE);
                    RoomCarver.carve(
                            level,
                            X - ROOM_RADIUS,
                            X + ROOM_RADIUS,
                            FLOOR_Y,
                            FLOOR_Y + ROOM_HEIGHT,
                            Z - ROOM_RADIUS,
                            Z + ROOM_RADIUS,
                            Blocks.AIR);
                    real(server, two, null).teleportTo(level, X + 0.5, FLOOR_Y, Z - 4.5, Set.of(), 0f, 0f, true);
                    two.mock().teleportTo(level, new Vec3(X - 0.5, FLOOR_Y, Z - 4.5), 0f, 0f);
                });
                ClientWait.lightSettled(context, two.server(), TestLayers.SURFACE, X, Z, ROOM_RADIUS);
                ClientWait.arrived(context, two.server());
                int podId = two.server().computeOnServer(server -> {
                    ServerLevel level = server.overworld();
                    prepare(server);
                    navigator[0] = MockPlayers.join(server, "MockNavigator", level, new Vec3(X, FLOOR_Y, Z - 4.5));
                    ServerPlayer real = real(server, two, navigator[0]);
                    PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
                    pod.setPos(X, FLOOR_Y, Z);
                    pod.setYRot(0f);
                    pod.setFuel(100f);
                    level.addFreshEntity(pod);
                    if (!two.mock().player().startRiding(pod)
                            || !navigator[0].player().startRiding(pod)
                            || !real.startRiding(pod)) {
                        throw new AssertionError("all three players should board the Badger");
                    }
                    return pod.getId();
                });
                ClientWait.until(
                        context,
                        "the client riding the Badger as its operator",
                        client -> client.player != null
                                && client.player.getVehicle() instanceof PodEntity pod
                                && pod.getId() == podId
                                && PodSeat.isOperator(pod, client.player));
                ClientWait.until(context, "the operator's panel", OperatorHud::shown);
                context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
                EvidencePins.handsHidden = true;
                dismissTransmission(context); // the join lines are in chat
                context.waitTicks(70); // tick-wait: the dismount hint fades before the still
                context.runOnClient(client -> client.gui.toastManager().clear());
                screenshot(context, "three-abreast-the-operators-panel");
                frame(context);
            } finally {
                EvidencePins.reset();
                two.server().runOnServer(server -> {
                    if (navigator[0] != null) {
                        navigator[0].leave();
                    }
                });
            }
        }
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two, @Nullable MockPlayer other) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player() && (other == null || player != other.player()))
                .findFirst()
                .orElseThrow();
    }

    /** The real player can see in the dark and takes no harm. */
    private static void prepare(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.setPermanentlyInvulnerable(true);
        player.getInventory().clearContent();
        player.addEffect(
                new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
    }

    /** Puts the player, flying, at {@code at} in the shrine's layer, looking at {@code target}. */
    private static void fly(TestSingleplayerContext singleplayer, Vec3 at, Vec3 target) {
        Vec3 d = target.subtract(at);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z)));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(
                    TestLayers.level(server, BadgerShrine.LAYER), at.x, at.y, at.z, Set.of(), yaw, pitch, true);
        });
    }
}
