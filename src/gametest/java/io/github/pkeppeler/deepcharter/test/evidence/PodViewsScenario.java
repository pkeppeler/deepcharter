package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.PodLegs;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.ShaftViews;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "pod-views" for #2726: every pod the game draws, from its pilot's seat and from outside. In a
 * bore of its own size in layer 1, lit by its own lamps, it drives forward ({@code <id>-seat-driving}, and {@code
 * -driving-hud} with the HUD) and, if it has a drill, cuts the end wall ({@code -seat-drilling}). On a pad in the
 * open, the chase camera follows it as it drives, and the one before it shows it bore down ({@code -chase-driving},
 * {@code -front-drilling}, and {@code -seat-boring-down} from the seat), then it stands in front of the camera, whole
 * and, but for the tug, as a wreck ({@code -front}, {@code -side}, {@code -wreck}), and all of them stand in a row
 * ({@code row}, {@code row-wrecks}). The wide pods are also shown with their other cutters ({@code
 * <id>-<cutter>-seat-driving}, {@code -side}). A new chassis is in it by itself.
 */
public class PodViewsScenario extends EvidenceScenario {
    private static final int X = 4200;
    private static final int Z = 4200;
    private static final int FLOOR_Y = LIVE_GAUGES_FLOOR_Y + 20;
    /** Blocks between the middles of two bores, side by side. */
    private static final int BORE_APART = 12;
    /** Blocks of open bore ahead of a pod's start, and behind it. */
    private static final int AHEAD = 14;

    private static final int BEHIND = 4;
    /** How thick the stone round a bore is, in blocks. */
    private static final int WALL = 3;
    /** How far a pod has driven down its bore, or along the pad, when its still is taken. */
    private static final double LEG = 6;
    /** Ticks that a cutter turns in the rock before its still. */
    private static final int BITE_TICKS = 6;
    /** The drill whose cutter stands widest, the stacked rings, which hides the most of a view. */
    private static final int DRILL_TIER = 1;

    /** The other cutters, by the drill tier that shows each: the wide pods are shown with every one. */
    private static final SortedMap<Integer, String> OTHER_CUTTERS =
            new TreeMap<>(Map.of(0, "tricone", 2, "fluted", 3, "cluster"));

    private static final float CHASE_PITCH = 15f;
    /**
     * Where on the pad, south of its start, the pods stand for their portraits, and the camera's distance from them.
     */
    private static final int STAGE_SOUTH = 40;

    private static final double PER_WIDTH = 0.9;
    private static final double ROW_DISTANCE = 10;
    /** Blocks between two pods of the row. */
    private static final double ROW_GAP = 1;

    private static final float FACING_CAMERA = 180f;
    private static final float THREE_QUARTER = FACING_CAMERA + 35f;
    private static final float SIDE = FACING_CAMERA + 90f;
    private static final double EYE = 1.62;

    /** The drill that the next pod gets. */
    private int drillTier = DRILL_TIER;

    @Override
    protected String name() {
        return "pod-views";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        ClientChecks.withHudHidden(context, () -> runHidden(context));
    }

    private void runHidden(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            EvidenceWorld.pin(context, singleplayer);
            for (int i = 0; i < Chassis.drawn().size(); i++) {
                bore(context, singleplayer, Chassis.drawn().get(i), X + i * BORE_APART);
            }
            OpenGround.prepare(context, singleplayer.getServer());
            // The sky is dark by day too, and a pod's paint and plates are what the stills from outside are for.
            ShaftViews.nightVision(singleplayer.getServer(), true);
            BlockPos pad = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            player(server.getPlayerList().getPlayers()).blockPosition());
            for (Chassis chassis : Chassis.drawn()) {
                chase(context, singleplayer, chassis, Vec3.atBottomCenterOf(pad).add(4, 0, 2));
            }
            portraits(context, singleplayer, Vec3.atBottomCenterOf(pad).add(6, 0, STAGE_SOUTH));
        } finally {
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        }
    }

    private static ServerPlayer player(List<ServerPlayer> players) {
        return players.getFirst();
    }

    /**
     * Drives {@code chassis} down a bore of its own size whose middle is at {@code x}, and into the rock at its end.
     */
    private void bore(ClientGameTestContext context, TestSingleplayerContext singleplayer, Chassis chassis, int x) {
        int width = chassis.boreWidth();
        double middle = x - width / 2 + width / 2.0;
        Vec3 start = new Vec3(middle, FLOOR_Y, Z);
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            // Plain stone all round, so that no cave opens into the bore and no lump of harder rock stops a drill.
            RoomCarver.carve(
                    one,
                    x - width / 2 - WALL,
                    x - width / 2 + width - 1 + WALL,
                    FLOOR_Y - WALL,
                    FLOOR_Y + chassis.boreHeight() - 1 + WALL,
                    Z - BEHIND - WALL,
                    Z + AHEAD + WALL,
                    Blocks.STONE);
            RoomCarver.carve(
                    one,
                    x - width / 2,
                    x - width / 2 + width - 1,
                    FLOOR_Y,
                    FLOOR_Y + chassis.boreHeight() - 1,
                    Z - BEHIND,
                    Z + AHEAD,
                    Blocks.AIR);
            player(server.getPlayerList().getPlayers())
                    .teleportTo(one, start.x, start.y, start.z, Set.of(), 0f, 0f, true);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, x, Z, AHEAD);
        ClientWait.arrived(context, singleplayer.getServer());
        int id = board(context, singleplayer, chassis, start);
        view(context, CameraType.FIRST_PERSON, 0f);
        ClientWait.worldDrawn(context);
        context.getInput().holdKey(options -> options.keyUp);
        context.waitTicks(PodLegs.ticks(LEG / 2)); // tick-wait: the pod is on its way
        frame(context);
        screenshot(context, chassis.id() + "-seat-driving");
        ClientChecks.withHudShown(context, () -> screenshot(context, chassis.id() + "-driving-hud"));
        if (!chassis.isTug()) {
            drilling(context, chassis, "-seat-drilling");
        }
        context.getInput().releaseKey(options -> options.keyUp);
        remove(context, singleplayer, id);
        withOtherCutters(chassis, cutter -> {
            int other = board(context, singleplayer, chassis, start);
            view(context, CameraType.FIRST_PERSON, 0f);
            context.getInput().holdKey(options -> options.keyUp);
            context.waitTicks(PodLegs.ticks(LEG / 2)); // tick-wait: the pod is on its way
            frame(context);
            screenshot(context, chassis.id() + "-" + cutter + "-seat-driving");
            context.getInput().releaseKey(options -> options.keyUp);
            remove(context, singleplayer, other);
        });
    }

    /** Runs {@code shoot} with each cutter but the widest on the pods whose pilot sits beside the drill. */
    private void withOtherCutters(Chassis chassis, Consumer<String> shoot) {
        if (!chassis.hasNavigatorSeat()) {
            return;
        }
        OTHER_CUTTERS.forEach((tier, cutter) -> {
            drillTier = tier;
            shoot.accept(cutter);
        });
        drillTier = DRILL_TIER;
    }

    /** The chase camera behind {@code chassis} as it drives over open ground, then as it bores down. */
    private void chase(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Chassis chassis, Vec3 start) {
        int id = board(context, singleplayer, chassis, start);
        view(context, CameraType.THIRD_PERSON_BACK, CHASE_PITCH);
        ClientWait.worldDrawn(context);
        context.getInput().holdKey(options -> options.keyUp);
        context.waitTicks(PodLegs.ticks(LEG)); // tick-wait: the pod is on its way
        frame(context);
        screenshot(context, chassis.id() + "-chase-driving");
        context.getInput().releaseKey(options -> options.keyUp);
        if (!chassis.isTug()) {
            context.getInput().holdKey(options -> options.keySprint);
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
            drilling(context, chassis, "-front-drilling");
            view(context, CameraType.FIRST_PERSON, 0f);
            drilling(context, chassis, "-seat-boring-down");
            context.getInput().releaseKey(options -> options.keySprint);
        }
        remove(context, singleplayer, id);
        context.waitTick();
    }

    private void drilling(ClientGameTestContext context, Chassis chassis, String still) {
        ClientWait.until(
                context,
                "the " + chassis.id() + " drilling",
                client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                        .drilling());
        context.waitTicks(BITE_TICKS); // tick-wait: the mount has swung and the cutter turns
        frame(context);
        screenshot(context, chassis.id() + still);
    }

    /** Each pod by itself, then all of them in a row, whole and as wrecks, in front of a camera at {@code stage}. */
    private void portraits(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 stage) {
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        singleplayer
                .getServer()
                .runOnServer(
                        server -> player(server.getPlayerList().getPlayers()).setGameMode(GameType.SPECTATOR));
        for (Chassis chassis : Chassis.drawn()) {
            look(context, singleplayer, stage, 2 + PER_WIDTH * chassis.width(), chassis.height() / 2);
            int id = spawn(context, singleplayer, chassis, stage, THREE_QUARTER);
            still(context, singleplayer, chassis.id() + "-front");
            turn(context, singleplayer, id, SIDE);
            still(context, singleplayer, chassis.id() + "-side");
            // A tug with no hull left is gone: it leaves no wreck.
            if (!chassis.isTug()) {
                turn(context, singleplayer, id, THREE_QUARTER);
                wreck(singleplayer, id);
                still(context, singleplayer, chassis.id() + "-wreck");
            }
            remove(context, singleplayer, id);
            withOtherCutters(chassis, cutter -> {
                int other = spawn(context, singleplayer, chassis, stage, SIDE);
                still(context, singleplayer, chassis.id() + "-" + cutter + "-side");
                remove(context, singleplayer, other);
            });
        }
        double across = Chassis.drawn().stream().mapToDouble(Chassis::width).sum()
                + ROW_GAP * (Chassis.drawn().size() - 1);
        look(context, singleplayer, stage, ROW_DISTANCE, 1.5);
        List<Integer> row = new ArrayList<>();
        double x = -across / 2;
        for (Chassis chassis : Chassis.drawn()) {
            int id = spawn(
                    context, singleplayer, chassis, stage.add(x + chassis.width() / 2, 0, 0), FACING_CAMERA + 20f);
            if (!chassis.isTug()) {
                row.add(id);
            }
            x += chassis.width() + ROW_GAP;
        }
        // The tug stands whole in both stills of the row.
        still(context, singleplayer, "row");
        row.forEach(id -> wreck(singleplayer, id));
        still(context, singleplayer, "row-wrecks");
    }

    private void still(ClientGameTestContext context, TestSingleplayerContext singleplayer, String name) {
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(4); // tick-wait: the turn and the wreck's look are drawn
        ClientWait.worldDrawn(context);
        frame(context);
        screenshot(context, name);
    }

    /**
     * Puts the camera {@code distance} blocks north of {@code at} and a little above it, looking {@code middle}
     * blocks up.
     */
    private static void look(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            Vec3 at,
            double distance,
            double middle) {
        Vec3 eye = at.add(0, middle + 0.6, -distance);
        Aim aim = Aim.from(eye, at.add(0, middle, 0));
        singleplayer
                .getServer()
                .runOnServer(server -> player(server.getPlayerList().getPlayers())
                        .teleportTo(
                                server.overworld(), eye.x, eye.y - EYE, eye.z, Set.of(), aim.yaw(), aim.pitch(), true));
        ClientWait.arrived(context, singleplayer.getServer());
    }

    private int spawn(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Chassis chassis, Vec3 at, float yaw) {
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server.getPlayerList().getPlayers());
            PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), player.level());
            pod.setPos(at);
            pod.setYRot(yaw);
            player.level().addFreshEntity(pod);
            if (!chassis.isTug()) {
                if (drillTier > 0) {
                    ScannerPods.fit(server, player, pod, ComponentTrack.DRILL, drillTier);
                }
                ScannerPods.fit(server, player, pod, ComponentTrack.LIGHTS, 2);
            }
            pod.setFuel(100f);
            return pod.getId();
        });
        clientEntity(context, id, PodEntity.class);
        return id;
    }

    private int board(ClientGameTestContext context, TestSingleplayerContext singleplayer, Chassis chassis, Vec3 at) {
        int id = spawn(context, singleplayer, chassis, at, 0f);
        singleplayer
                .getServer()
                .runOnServer(server -> ClientChecks.require(
                        player(server.getPlayerList().getPlayers()).startRiding(podOnServer(server, id)),
                        "the player boards the " + chassis.id()));
        ClientWait.until(
                context,
                "the player aboard the " + chassis.id(),
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && pod.getId() == id);
        return id;
    }

    private static void view(ClientGameTestContext context, CameraType view, float pitch) {
        context.runOnClient(client -> {
            client.options.setCameraType(view);
            var player = ClientSession.player(client);
            player.setYRot(0f);
            player.yRotO = 0f;
            player.setXRot(pitch);
            player.xRotO = pitch;
        });
    }

    private static void turn(ClientGameTestContext context, TestSingleplayerContext singleplayer, int id, float yaw) {
        singleplayer.getServer().runOnServer(server -> podOnServer(server, id).setYRot(yaw));
        PodEntity shown = clientEntity(context, id, PodEntity.class);
        context.runOnClient(client -> {
            shown.setYRot(yaw);
            shown.yRotO = yaw;
        });
    }

    private static void wreck(TestSingleplayerContext singleplayer, int id) {
        singleplayer.getServer().runOnServer(server -> podOnServer(server, id).setHull(0f));
    }

    private static void remove(ClientGameTestContext context, TestSingleplayerContext singleplayer, int id) {
        singleplayer.getServer().runOnServer(server -> {
            Entity pod = podOnServer(server, id);
            pod.ejectPassengers();
            pod.discard();
        });
        ClientWait.until(
                context,
                "the player on foot",
                client -> ClientSession.player(client).getVehicle() == null);
    }
}
