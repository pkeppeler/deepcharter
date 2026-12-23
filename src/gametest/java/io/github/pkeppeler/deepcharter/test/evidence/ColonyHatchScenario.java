package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence for #2279 and #2253: the gate's breaker and fuse box from the road in a dark town, at night, and a
 * pilot lowering a wreck in tow through the hangar roof's hatch onto the bay's floor.
 */
public class ColonyHatchScenario extends EvidenceScenario {
    /** Blocks west of the breaker the player stands to see it from the road. */
    private static final int ON_THE_ROAD = 12;
    /** Rows north of the breaker to the road's middle. */
    private static final int TO_ROAD_MIDDLE = 4;
    /** Blocks over the bay's floor the tower starts at. */
    private static final int START_UP = 17;
    /** The pilot holds the rotor while the pod sinks faster than this, in blocks per tick. */
    private static final double SINK = 0.2;

    private static final int MAX_TICKS = 700;
    /** Ticks between two frames of the descent. */
    private static final int TICKS_PER_FRAME = 3;

    @Override
    protected String name() {
        return "colony-hatch";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            context.waitTicks(40);
            breakerFromTheRoad(context, singleplayer);
            lowerThroughTheHatch(context, singleplayer);
        }
    }

    private void breakerFromTheRoad(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos breaker = singleplayer
                .getServer()
                .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
        Vec3 feet = new Vec3(breaker.getX() - ON_THE_ROAD + 0.5, breaker.getY(), breaker.getZ() - TO_ROAD_MIDDLE + 0.5);
        Vec3 target = Vec3.atCenterOf(breaker.south(1)).add(0, 0.5, -1);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.CREATIVE);
            time(server, "midnight");
        });
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), target);
        context.waitTicks(40);
        screenshot(context, "the-breaker-from-the-road-in-the-dark");
    }

    private void lowerThroughTheHatch(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos anchor = singleplayer
                .getServer()
                .computeOnServer(
                        server -> Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow());
        Vec3 floor = Vec3.atBottomCenterOf(anchor);
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        singleplayer.getServer().runOnServer(server -> {
            TownPowers.switchOn(server);
            TownLights.draw(server, TownPowers.on());
            time(server, "noon");
            player(server).setGameMode(GameType.SPECTATOR);
            // The hangar is a dark building by design: the camera sees in it, so the descent can be followed.
            player(server)
                    .addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION));
        });
        // From the bay's north-east corner, looking up and across at the hatch.
        Vec3 eye = floor.add(5.6, 4.5, -5.6);
        Aim aim = Aim.from(eye, floor.add(0, 4.5, 0));
        singleplayer
                .getServer()
                .runOnServer(server -> player(server)
                        .teleportTo(
                                server.overworld(),
                                eye.x,
                                eye.y - 1.62,
                                eye.z,
                                Set.of(),
                                aim.yaw(),
                                aim.pitch(),
                                true));
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(40);
        setHudHidden(context, true);
        still(context, "the-hatch-from-inside-the-bay");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity tower = TestEntities.create(PodRegistry.POD, server.overworld());
            tower.setPos(floor.add(0, START_UP, 0));
            server.overworld().addFreshEntity(tower);
            PodEntity wreck = TestEntities.create(PodRegistry.POD, server.overworld());
            double below = (tower.getBbWidth() + wreck.getBbWidth()) / 2 + 5;
            wreck.setPos(floor.add(0, START_UP - below, 0));
            server.overworld().addFreshEntity(wreck);
            wreck.damageHull(wreck.maxHull());
            PodTowing.attach(tower, wreck);
            pilot[0] = MockPlayers.join(server, "hatch-pilot", server.overworld(), floor.add(0, START_UP, 0));
            pilot[0].player().startRiding(tower, true, false);
            pods[0] = tower;
            pods[1] = wreck;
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
            context.waitTick();
            if (tick % TICKS_PER_FRAME == 0) {
                frame(context);
            }
        }
        if (!landed[0]) {
            throw new AssertionError("the tower did not land beside the wreck");
        }
        still(context, "a-wreck-lowered-through-the-hatch");
        // The roof from above, to show the frame and its lamps read as a hatch.
        Vec3 above = floor.add(7, 19, -7);
        Aim down = Aim.from(above, floor.add(0, 8, 0));
        singleplayer
                .getServer()
                .runOnServer(server -> player(server)
                        .teleportTo(
                                server.overworld(),
                                above.x,
                                above.y - 1.62,
                                above.z,
                                Set.of(),
                                down.yaw(),
                                down.pitch(),
                                true));
        context.waitTicks(40);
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
