package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hauler-convoy" for #2550. Convoy Nine on the Drowned Road as the world generates it, with no night
 * vision: down the line of drowned pods, one of them up close, and the Hauler's wreck at the head. Then the Lymphium
 * node in the Basin under it. Then the hangar's price for a Hauler and the restored pod at the console, and last the
 * pod by itself, beside a Badger, and with a crew of three aboard.
 */
public class HaulerConvoyScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 40;
    private static final int TICKS_PER_FRAME = 3;
    private static final int LINE_FRAMES = 40;
    private static final int X = 1700;
    private static final int Z = 1700;
    private static final int FLOOR_Y = SKY_SLAB_Y;
    private static final int ROOM_RADIUS = 14;
    private static final int ROOM_HEIGHT = 10;
    /** The middle of a pod over its floor. */
    private static final double MIDDLE = 1.7;

    private static final String RESTORE = "RESTORE: $"
            + Money.format(HangarTuning.DEFAULT.restoreCost(Chassis.HAULER).money());
    /** A standing player's eye over its feet. */
    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "hauler-convoy";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        convoy(context);
        hangar(context);
        look(context);
    }

    /** What the scene is shot from: the middle of each pod of the line, the head first, and the node. */
    private record Places(List<Vec3> pods, Vec3 behind, Vec3 node) {}

    private void convoy(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            Places places = singleplayer.getServer().computeOnServer(HaulerConvoyScenario::places);
            // In creative first: no wreck is set for a spectator.
            fly(singleplayer, GameType.CREATIVE, places.behind(), places.pods().getFirst());
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.until(
                    context,
                    "the Hauler at the head of the line in the client's world",
                    client -> hauler(client).isPresent());
            Vec3 head = context.computeOnClient(client -> hauler(client).orElseThrow())
                    .position()
                    .add(0, MIDDLE, 0);
            ClientChecks.withHudHidden(context, () -> {
                List<Vec3> pods = places.pods();
                Vec3 last = pods.getLast();
                fly(singleplayer, GameType.SPECTATOR, last.add(0, 3, 0), pods.get(pods.size() - 2));
                ClientWait.worldDrawn(context);
                // Over the line from its last pod to its first, always looking at the pod two ahead.
                for (int i = 0; i < LINE_FRAMES; i++) {
                    double along = (pods.size() - 1) * (1 - i / (double) LINE_FRAMES);
                    fly(
                            singleplayer,
                            GameType.SPECTATOR,
                            on(pods, along).add(0, 3, 0),
                            on(pods, Math.max(0, along - 2)));
                    context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's pace
                    frame(context);
                }
                Vec3 third = pods.get(3);
                shot(context, singleplayer, on(pods, 5).add(0, 3.5, 0), third, "convoy-the-line");
                shot(context, singleplayer, on(pods, 9).add(0, 5, 0), on(pods, 6), "convoy-the-tail");
                Vec3 along = pods.get(2).subtract(pods.get(4)).normalize();
                Vec3 across = new Vec3(-along.z, 0, along.x);
                shot(context, singleplayer, third.add(across.scale(4)).add(0, 0.8, 0), third, "convoy-pod-side");
                shot(
                        context,
                        singleplayer,
                        third.add(along.scale(3.2)).add(across.scale(1.8)).add(0, 0.6, 0),
                        third,
                        "convoy-pod-front");
                Vec3 ahead = head.subtract(pods.get(1)).multiply(1, 0, 1).normalize();
                Vec3 beside = new Vec3(-ahead.z, 0, ahead.x);
                shot(context, singleplayer, head.add(ahead.scale(-10)).add(0, 4, 0), head, "convoy-the-head");
                shot(
                        context,
                        singleplayer,
                        head.add(ahead.scale(5)).add(beside.scale(5)).add(0, 1.5, 0),
                        head,
                        "convoy-the-hauler");
                shot(context, singleplayer, places.node().add(7, 4, 7), places.node(), "lymphium-node-in-the-basin");
                shot(context, singleplayer, places.node().add(2, 1.4, 2), places.node(), "lymphium-node-close");
            });
        }
    }

    private static Optional<Entity> hauler(Minecraft client) {
        return StreamSupport.stream(
                        ClientLight.clientLevel(client).entitiesForRendering().spliterator(), false)
                .filter(entity -> entity.getType() == PodRegistry.HAULER)
                .findFirst();
    }

    /** A place between two pods of the line, {@code along} counted in pods from the head. */
    private static Vec3 on(List<Vec3> pods, double along) {
        int from = Math.min((int) along, pods.size() - 2);
        return pods.get(from).lerp(pods.get(from + 1), along - from);
    }

    private static Places places(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.setPermanentlyInvulnerable(true);
        ServerLevel level = TestLayers.level(server, ConvoyNine.LAYER);
        Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
        Zones.Span basin = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.BASIN_ZONE);
        List<ConvoyNine.Stop> stops = ConvoyNine.line(level).stops();
        List<Vec3> pods = new ArrayList<>();
        for (ConvoyNine.Stop stop : stops.subList(1, stops.size())) {
            pods.add(Vec3.atCenterOf(drownedPod(level, road, stop)));
        }
        ConvoyNine.Stop head = stops.getFirst();
        Vec3 first = pods.getFirst();
        pods.addFirst(new Vec3(head.x(), first.y + 0.5, head.z()));
        Vec3 back = first.subtract(pods.getFirst()).multiply(1, 0, 1).normalize();
        return new Places(
                pods,
                pods.getFirst().add(back.scale(9)).add(0, 3.5, 0),
                Vec3.atCenterOf(find(level, basin, head.x(), head.z(), LayerBlocks.LYMPHIUM_NODE)));
    }

    /** The middle block of the drowned pod at {@code stop}, which is three high. */
    private static BlockPos drownedPod(ServerLevel level, Zones.Span road, ConvoyNine.Stop stop) {
        return find(level, road, stop.x(), stop.z(), LayerBlocks.DROWNED_POD).below();
    }

    /** The highest {@code block} in the span's rows at a column. Generates the chunk. */
    private static BlockPos find(ServerLevel level, Zones.Span span, int x, int z, Block block) {
        for (int y = span.high(); y >= span.low(); y--) {
            BlockPos at = new BlockPos(x, y, z);
            if (level.getBlockState(at).is(block)) {
                return at;
            }
        }
        throw new AssertionError("no " + block + " in the column " + x + " " + z);
    }

    /**
     * The restore at the colony's hangar console: a Hauler's wreck in reach, the button's tooltip, and the restored
     * pod. SHORTCUT: the charter is granted the price and the Lymphium, and the town its power, as if earned.
     */
    private void hangar(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                prepare(player);
                Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
                TestMoney.deposit(
                        server,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id(),
                        HangarTuning.DEFAULT.restoreCost(Chassis.HAULER).money());
                TownPowers.switchOn(server);
                return HangarConsole.find(server).orElseThrow(() -> new AssertionError("no hangar"));
            });
            Vec3 wreckAt = Vec3.atLowerCornerOf(console.west(8));
            standAtConsole(singleplayer, console, wreckAt);
            ClientWait.arrived(context, singleplayer.getServer());
            UUID wreck = singleplayer.getServer().computeOnServer(server -> {
                server.getPlayerList().getPlayers().getFirst().getInventory().add(new ItemStack(LayerItems.LYMPHIUM));
                PodEntity pod = TestEntities.create(PodRegistry.HAULER, server.overworld());
                pod.setPos(wreckAt);
                pod.setHull(0f);
                server.overworld().addFreshEntity(pod);
                return pod.getUUID();
            });
            ClientWait.until(
                    context,
                    "the Hauler's wreck in the client's world",
                    client -> ClientLight.clientLevel(client).getEntity(wreck) != null);
            clear(context);
            still(context, "hauler-wreck-by-the-console");

            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            typeOut(context);
            hover(context, RESTORE);
            still(context, "hauler-restore-tooltip");
            context.getInput().resizeWindow(640, 480);
            context.waitTicks(SETTLE_TICKS); // tick-wait: the window takes its size and the screen lays itself out
            hover(context, RESTORE);
            context.waitTicks(5); // tick-wait: the row under the pointer is drawn
            resizedStill(context, "hauler-restore-tooltip-320x240");
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(SETTLE_TICKS); // tick-wait: as above
            context.clickScreenButton(RESTORE);
            ClientWait.until(
                    context,
                    "the restored pod whole in the client's world",
                    client -> ClientLight.clientLevel(client).getEntity(wreck) instanceof PodEntity pod
                            && pod.hull() > 0);
            context.setScreen(() -> null);
            clear(context);
            still(context, "hauler-restored");
        }
    }

    /** The registered pod from the front, the side and three quarters, then beside a Badger, then with its crew. */
    private void look(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                // Walls round it, so the pod stands before rock and not the sky.
                room(server.overworld(), ROOM_RADIUS, FLOOR_Y - 3, FLOOR_Y + ROOM_HEIGHT + 2, Blocks.STONE);
                room(server.overworld(), ROOM_RADIUS - 2, FLOOR_Y, FLOOR_Y + ROOM_HEIGHT, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), TestLayers.SURFACE, X, Z, ROOM_RADIUS);
            Vec3 middle = new Vec3(X, FLOOR_Y + MIDDLE, Z);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                prepare(player);
                player.setGameMode(GameType.SPECTATOR);
            });
            teleportLooking(singleplayer, middle.add(6, 0, 6), middle.add(6, EYE, 6), middle);
            ClientWait.arrived(context, singleplayer.getServer());
            int hauler = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
                PodEntity pod = stand(server.overworld(), PodRegistry.HAULER, X);
                return pod.getId();
            });
            clientEntity(context, hauler, PodEntity.class);
            clear(context);
            ClientChecks.withHudHidden(context, () -> {
                // While it is nobody's: a charter's pod takes only its own crew.
                List<MockPlayer> crew = new ArrayList<>();
                try {
                    singleplayer.getServer().runOnServer(server -> {
                        ServerLevel level = server.overworld();
                        for (String name : List.of("MockPilot", "MockNavigator", "MockOperator")) {
                            MockPlayer mock = MockPlayers.join(server, name, level, new Vec3(X, FLOOR_Y, Z - 6));
                            crew.add(mock);
                            if (!mock.player().startRiding(podOnServer(server, hauler))) {
                                throw new AssertionError(name + " should board the Hauler");
                            }
                        }
                    });
                    // Through each window: the drill hides the cab from the front, so one still cannot show all three.
                    Vec3 seats = middle.add(0, -0.2, 0.5);
                    view(context, singleplayer, middle.add(3.6, 0.3, 1.5), seats, "hauler-three-aboard");
                    view(context, singleplayer, middle.add(-3.6, 0.3, 1.5), seats, "hauler-three-aboard-far-side");
                    view(context, singleplayer, middle.add(-3.5, 4.5, -5), middle, "hauler-three-aboard-behind");
                } finally {
                    // Out first: a player who leaves the game takes the pod they ride with them.
                    singleplayer
                            .getServer()
                            .runOnServer(server -> crew.forEach(mock -> {
                                mock.player().stopRiding();
                                mock.leave();
                            }));
                }
                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    PodComponents.register(
                            podOnServer(server, hauler),
                            Charters.charterOfOrThrow(server, player.getUUID())
                                    .orElseThrow()
                                    .id());
                });
                view(context, singleplayer, middle.add(0, 0.4, 6.5), middle, "hauler-front");
                view(context, singleplayer, middle.add(7, 0.4, 0), middle, "hauler-side");
                view(context, singleplayer, middle.add(4.6, 2, 4.6), middle, "hauler-three-quarters");
                singleplayer.getServer().runOnServer(server -> stand(server.overworld(), PodRegistry.BADGER, X - 5));
                Vec3 between = middle.add(-2.5, 0, 0);
                view(context, singleplayer, between.add(2.5, 1.5, 7.5), between, "hauler-beside-a-badger");
            });
        }
    }

    private static PodEntity stand(ServerLevel level, EntityType<? extends PodEntity> type, double x) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(x, FLOOR_Y, Z);
        pod.setYRot(0f);
        level.addFreshEntity(pod);
        return pod;
    }

    private static void room(ServerLevel level, int radius, int from, int to, Block fill) {
        RoomCarver.carve(level, X - radius, X + radius, from, to, Z - radius, Z + radius, fill);
    }

    /** One still under water from {@code eye}, once the world round it is drawn. */
    private void shot(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target, String still) {
        fly(singleplayer, GameType.SPECTATOR, eye, target);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the teleport's chunks are sent, then drawn
        ClientWait.worldDrawn(context);
        screenshot(context, still);
        frame(context);
    }

    /** One still of the room from {@code eye}. */
    private void view(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target, String still) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the view settles
        screenshot(context, still);
        frame(context);
    }

    /** Puts the first player's eye at {@code eye} in the convoy's layer. */
    private static void fly(TestSingleplayerContext singleplayer, GameType mode, Vec3 eye, Vec3 target) {
        Aim aim = Aim.from(eye, target);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(mode);
            player.teleportTo(
                    TestLayers.level(server, ConvoyNine.LAYER),
                    eye.x,
                    eye.y - EYE,
                    eye.z,
                    Set.of(),
                    aim.yaw(),
                    aim.pitch(),
                    true);
        });
    }

    /** Stands the player two blocks in front of the console (west of it), looking at the pod at {@code pod}. */
    private static void standAtConsole(TestSingleplayerContext singleplayer, BlockPos console, Vec3 pod) {
        Vec3 at = Vec3.atBottomCenterOf(console.relative(Direction.WEST, 2));
        teleportLooking(singleplayer, at, at.add(0, EYE, 0), pod.add(0, MIDDLE, 0));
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

    /** Every transmission, the chat's hints and the objective, put away so none covers a still. */
    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
            // The objective here is a step of the test mod's sample chapter, which has no words.
            if (ObjectiveHud.shown(client).isPresent()) {
                ObjectiveHud.toggle();
            }
        });
    }

    /** The player can see in the dark and takes no harm. */
    private static void prepare(ServerPlayer player) {
        player.setPermanentlyInvulnerable(true);
        player.getInventory().clearContent();
        player.addEffect(
                new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
    }
}
