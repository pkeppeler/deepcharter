package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence for #2279 and #2253: the gate's breaker and fuse box from the road in a dark town, on foot and from a pod's
 * seat; the hangar roof's hatch from above in the dark and from a pilot's seat; the bay dark, lit and with pods parked;
 * and a pilot lowering a wreck in tow through the hatch onto the floor.
 */
public class ColonyHatchScenario extends EvidenceScenario {
    /** Blocks west of the breaker the player stands to see it from the road. */
    private static final int ON_THE_ROAD = 12;
    /** Blocks west of the breaker the pod drives up to. */
    private static final int NEAR_THE_GATE = 7;
    /** Rows north of the breaker to the road's middle. */
    private static final int TO_ROAD_MIDDLE = 4;
    /** Blocks over the bay's floor the tower starts at. */
    private static final int START_UP = 17;
    /** The pilot holds the rotor while the pod sinks faster than this, in blocks per tick. */
    private static final double SINK = 0.2;

    private static final int MAX_TICKS = 700;
    private static final int FRAMES_PER_TICK = 2;
    /** The yaw of a pod that faces the town. */
    private static final float FACING_EAST = -90f;
    /** The pitch a pilot looks down at, past their own pod. */
    private static final float LOOK_DOWN = 60f;
    /** The pitch of a pilot driving. */
    private static final float LOOK_AHEAD = 10f;
    /** Pods parked in the bay for the still of it, and left there as the tow comes down. */
    private static final int PARKED = 4;

    @Override
    protected String name() {
        return "colony-hatch";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            // The chase view a pilot gets on taking a seat, which scenarios start without.
            PodChase.setAutomatic(true);
            context.waitTicks(40);
            breakerFromTheRoad(context, singleplayer);
            BlockPos anchor = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow());
            Vec3 floor = Vec3.atBottomCenterOf(anchor);
            hatchInTheDark(context, singleplayer, floor);
            theBay(context, singleplayer, anchor);
            overTheHatchFromTheSeat(context, singleplayer, floor);
            lowerThroughTheHatch(context, singleplayer, floor);
        }
    }

    private void breakerFromTheRoad(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos breaker = singleplayer
                .getServer()
                .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
        Vec3 feet = new Vec3(breaker.getX() - ON_THE_ROAD + 0.5, breaker.getY(), breaker.getZ() - TO_ROAD_MIDDLE + 0.5);
        Vec3 target = Vec3.atCenterOf(breaker.south(1)).add(0, 0.5, -1);
        singleplayer.getServer().runOnServer(server -> {
            player(server).setGameMode(GameType.CREATIVE);
            time(server, "midnight");
        });
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), target);
        context.waitTicks(40);
        screenshot(context, "the-breaker-from-the-road-in-the-dark");
        // The same road from a Mole's seat, with the gate's fuse in hand, as a new player arrives.
        PodEntity[] mole = {null};
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
            pod.snapTo(feet.x, feet.y, feet.z, FACING_EAST, 0f);
            server.overworld().addFreshEntity(pod);
            ServerPlayer player = player(server);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TownFuse.ITEM));
            player.startRiding(pod, true, false);
            mole[0] = pod;
        });
        context.waitTicks(5);
        // Looking straight down the road, as somebody driving in does.
        context.runOnClient(client -> {
            ClientSession.player(client).setYRot(FACING_EAST);
            ClientSession.player(client).setXRot(LOOK_AHEAD);
        });
        context.waitTicks(40);
        screenshot(context, "the-road-from-a-pod-seat-with-the-fuse");
        // Nearer the gate, where the pod no longer stands between the camera and the breaker.
        singleplayer.getServer().runOnServer(server -> mole[0].setPos(feet.add(ON_THE_ROAD - NEAR_THE_GATE, 0, 0)));
        context.waitTicks(40);
        screenshot(context, "the-road-from-a-pod-seat-near-the-gate");
        singleplayer.getServer().runOnServer(server -> {
            player(server).stopRiding();
            mole[0].discard();
        });
    }

    /** The roof from above at midnight with no power: the frame has to read by its own paint. */
    private void hatchInTheDark(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 floor) {
        singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.SPECTATOR));
        look(context, singleplayer, floor.add(7, 19, -7), floor.add(0, 8, 0));
        setHudHidden(context, true);
        screenshot(context, "the-roof-at-midnight-with-no-power");
    }

    private void theBay(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos anchor) {
        Vec3 floor = Vec3.atBottomCenterOf(anchor);
        // From the bay's north-east corner, looking across it and up at the hatch.
        look(context, singleplayer, floor.add(5.6, 4.5, -5.6), floor.add(0, 3.5, 0));
        screenshot(context, "the-bay-in-the-dark");
        singleplayer.getServer().runOnServer(server -> {
            TownPowers.switchOn(server);
            TownLights.draw(server, TownPowers.on());
            time(server, "noon");
        });
        context.waitTicks(40);
        screenshot(context, "the-bay-lit");
        singleplayer.getServer().runOnServer(server -> {
            for (int i = 0; i < PARKED; i++) {
                PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
                pod.setPos(Hangar.freeSlot(server.overworld(), anchor, Chassis.MOLE)
                        .orElseThrow());
                server.overworld().addFreshEntity(pod);
            }
        });
        look(context, singleplayer, floor.add(5.6, 6, -5.6), floor);
        screenshot(context, "the-bay-with-parked-pods");
    }

    /** What a pilot sees holding a wreck over the hatch, looking down past their own pod. */
    private void overTheHatchFromTheSeat(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 floor) {
        PodEntity[] pods = {null, null};
        setHudHidden(context, false);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.CREATIVE);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
        look(context, singleplayer, floor.add(0, START_UP, 0), floor.add(8, START_UP - 10, 0));
        singleplayer.getServer().runOnServer(server -> {
            spawnTow(server, floor, pods);
            pods[0].setNoGravity(true);
            player(server).startRiding(pods[0], true, false);
        });
        context.waitTicks(10);
        context.runOnClient(client -> {
            ClientSession.player(client).setXRot(LOOK_DOWN);
        });
        context.waitTicks(60);
        screenshot(context, "the-hatch-from-the-pilot-seat-with-a-wreck-hanging");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.stopRiding();
            player.setGameMode(GameType.SPECTATOR);
            pods[1].discard();
            pods[0].discard();
        });
    }

    /** A Mole over the hatch with a Mole wreck on its cable under it, over the roof. */
    private static void spawnTow(MinecraftServer server, Vec3 floor, PodEntity[] pods) {
        PodEntity tower = TestEntities.create(PodRegistry.POD, server.overworld());
        tower.snapTo(floor.x, floor.y + START_UP, floor.z, FACING_EAST, 0f);
        server.overworld().addFreshEntity(tower);
        PodEntity wreck = TestEntities.create(PodRegistry.POD, server.overworld());
        double below = (tower.getBbWidth() + wreck.getBbWidth()) / 2 + 5;
        wreck.setPos(floor.add(0, START_UP - below, 0));
        server.overworld().addFreshEntity(wreck);
        wreck.damageHull(wreck.maxHull());
        PodTowing.attach(tower, wreck);
        pods[0] = tower;
        pods[1] = wreck;
    }

    /** Puts the camera, the player as a spectator or on foot, at {@code eye} looking at {@code target}. */
    private static void look(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target) {
        teleportLooking(singleplayer, eye.subtract(0, 1.62, 0), eye, target);
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(40);
    }

    private void lowerThroughTheHatch(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 floor) {
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        // The hangar is a dark building by design: the camera sees in it, so the descent can be followed.
        singleplayer
                .getServer()
                .runOnServer(server -> player(server)
                        .addEffect(
                                new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION)));
        setHudHidden(context, true);
        look(context, singleplayer, floor.add(5.6, 4.5, -5.6), floor.add(0, 4.5, 0));
        singleplayer.getServer().runOnServer(server -> {
            spawnTow(server, floor, pods);
            pilot[0] = MockPlayers.join(server, "hatch-pilot", server.overworld(), floor.add(0, START_UP, 0));
            pilot[0].player().startRiding(pods[0], true, false);
        });
        boolean[] aside = {false};
        boolean[] landed = {false};
        for (int tick = 0; tick < MAX_TICKS && !landed[0]; tick++) {
            singleplayer.getServer().runOnServer(server -> {
                PodEntity tower = pods[0];
                PodEntity wreck = pods[1];
                double height = tower.getY() - floor.y;
                double sink = -tower.getDeltaMovement().y;
                boolean rotor = sink > SINK;
                boolean forward = false;
                boolean down = wreck.getY() - floor.y < 0.05;
                if (down && height < 4.6) {
                    aside[0] = true;
                }
                if (aside[0] && tower.getX() > floor.x - 3.5) {
                    // Hover while driving west, out from over the wreck.
                    rotor = tower.getDeltaMovement().y < 0;
                    tower.setYRot(90);
                    forward = true;
                }
                pilot[0].setInput(new Input(forward, false, false, false, rotor, false, false));
                landed[0] = aside[0] && !forward && tower.onGround();
            });
            // Two frames a tick, played slower than the game runs, so the descent and the release can be followed.
            framesWithinTicks(context, 1, FRAMES_PER_TICK);
        }
        if (!landed[0]) {
            throw new AssertionError("the tower did not land beside the wreck");
        }
        still(context, "a-wreck-lowered-through-the-hatch");
        look(context, singleplayer, floor.add(7, 19, -7), floor.add(0, 8, 0));
        still(context, "the-hatch-from-above");
        setHudHidden(context, false);
        singleplayer.getServer().runOnServer(server -> pilot[0].leave());
    }

    /** Keeps the HUD and the chat out of the hatch shots. */
    private static void setHudHidden(ClientGameTestContext context, boolean hidden) {
        context.runOnClient(client -> {
            if (client.gui.hud.isHidden() != hidden) {
                client.gui.hud.toggle(); // hud-toggle: hides it for the recording and puts it back after
            }
        });
    }

    private static void time(MinecraftServer server, String when) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set " + when);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
