package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.TowJobSite;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "first-tow" for #2204: the hangar console offers the job, the player takes it, takes the free tug,
 * flies it down a Mole's bore under the dig yard to the wrecked Mole in the lamplit chamber, gets out, hooks tug then
 * wreck, climbs out, and docks in the bay for the bounty and the Pay Office's fuse.
 *
 * <p>SHORTCUT: the Mole's drilling is not shown (the bore is cut), the tug is carried between the bay and the bore's
 * mouth, and the player is put beside the pods on foot.
 */
public class FirstTowScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 4;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    private static final int WAIT_TICKS = 600;
    /** A sink faster than this, in blocks a tick, and the pilot taps the rotor. */
    private static final double SOFT_SINK = 0.4;

    private static final int MAX_FLIGHT_TICKS = 2400;
    /** Blocks over the ground the tug is put at over the bore, and climbs to with the wreck. */
    private static final int OVER_THE_BORE = 4;

    private static final int OVER_THE_BAY = 3;
    /** The smallest GUI. */
    private static final int SMALLEST_WIDTH = 320;

    private static final int SMALLEST_HEIGHT = 240;
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "first-tow";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(FirstTowScenario::setUp);
            // The Company issues the player's Mole once they stand in town.
            context.waitTicks(80);
            context.runOnClient(client -> TransmissionOverlay.reset());
            openConsole(context, console);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            still(context, "the-job-offered");
            HangarScreen offered = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            context.runOnClient(client -> offered.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            still(context, "the-job-offered-at-320");
            context.runOnClient(client -> offered.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            context.clickScreenButton("TAKE THE JOB");
            await(context, singleplayer, server -> !wreck(server).isEmpty());
            context.waitTicks(10);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            still(context, "the-job-taken-the-tug-is-free");
            HangarScreen taken = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            context.runOnClient(client -> taken.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            still(context, "the-job-taken-at-320");
            context.runOnClient(client -> taken.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            UUID wreckId = singleplayer
                    .getServer()
                    .computeOnServer(server -> wreck(server).getFirst().getUUID());
            context.clickScreenButton("TUG: FREE");
            await(context, singleplayer, server -> !tugs(server).isEmpty());
            context.setScreen(() -> null);
            context.runOnClient(client -> TransmissionOverlay.reset());
            UUID tugId = singleplayer
                    .getServer()
                    .computeOnServer(server -> tugs(server).getFirst().getUUID());

            // The bore a Mole would leave, and the tug over its mouth with the pilot aboard.
            Vec3 mouth = singleplayer.getServer().computeOnServer(FirstTowScenario::cutBore);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity tug = pod(server, tugId);
                tug.setPos(mouth.add(0, OVER_THE_BORE, 0));
                player.teleportTo(
                        server.overworld(), mouth.x, mouth.y + OVER_THE_BORE, mouth.z, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                if (!server.getPlayerList().getPlayers().getFirst().startRiding(pod(server, tugId))) {
                    throw new AssertionError("the player could not board the tug");
                }
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            ClientWait.arrived(context, singleplayer.getServer());
            still(context, "over-the-bore-in-the-dig-yard");

            double floor = singleplayer.getServer().computeOnServer(server ->
                    (double) TowJobSite.of(server).orElseThrow().floor().getY());
            for (int ticks = 0; ticks < MAX_FLIGHT_TICKS; ticks++) {
                boolean landed = singleplayer.getServer().computeOnServer(server -> {
                    PodEntity tug = pod(server, tugId);
                    return tug.getY() <= floor + 0.05 && tug.onGround();
                });
                if (landed) {
                    break;
                }
                double sink = singleplayer
                        .getServer()
                        .computeOnServer(server -> pod(server, tugId).getDeltaMovement().y);
                if (sink < -SOFT_SINK) {
                    context.getInput().holdKey(options -> options.keyJump);
                } else {
                    context.getInput().releaseKey(options -> options.keyJump);
                }
                context.waitTicks(1); // tick-wait: the rotor is tapped each tick, so the drop lands soft
                if (ticks % (2 * TICKS_PER_FRAME) == 0) {
                    frame(context);
                }
            }
            context.getInput().releaseKey(options -> options.keyJump);
            await(context, singleplayer, server -> pod(server, tugId).onGround());

            // On foot in the chamber: the tug first, then the wreck.
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.stopRiding();
            });
            Vec3 wreckAt = singleplayer
                    .getServer()
                    .computeOnServer(server -> pod(server, wreckId).position());
            Vec3 stand = new Vec3(wreckAt.x + 5.5, wreckAt.y, wreckAt.z - 0.5);
            teleportLooking(singleplayer, stand, stand.add(0, 1.62, 0), wreckAt.add(0, 1.2, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(20);
            context.runOnClient(client -> TransmissionOverlay.reset());
            still(context, "the-wreck-in-its-chamber");
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod(server, tugId));
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod(server, wreckId));
                if (!PodTowing.isTowed(pod(server, wreckId))) {
                    throw new AssertionError("the tug did not hook the wreck");
                }
            });
            context.waitTicks(20);
            context.runOnClient(client -> TransmissionOverlay.reset());
            still(context, "hooked-on-foot");
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                if (!player.startRiding(pod(server, tugId))) {
                    throw new AssertionError("the player could not board the tug again");
                }
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));

            context.getInput().holdKey(options -> options.keyJump);
            boolean shot = false;
            double out = mouth.y + OVER_THE_BORE;
            for (int ticks = 0; ticks < MAX_FLIGHT_TICKS; ticks += TICKS_PER_FRAME) {
                double y = singleplayer
                        .getServer()
                        .computeOnServer(server -> pod(server, tugId).getY());
                if (y >= out) {
                    break;
                }
                context.waitTicks(TICKS_PER_FRAME);
                if (ticks % (2 * TICKS_PER_FRAME) == 0) {
                    frame(context);
                }
                if (!shot && y > mouth.y + 2) {
                    context.runOnClient(client -> {
                        TransmissionOverlay.reset();
                        Objects.requireNonNull(client.player).setXRot(45f);
                    });
                    context.waitTicks(1); // tick-wait: one frame for the camera to tilt
                    screenshot(context, "climbing-out-with-the-wreck-in-tow");
                    shot = true;
                }
            }
            context.getInput().releaseKey(options -> options.keyJump);
            if (singleplayer
                            .getServer()
                            .computeOnServer(server -> pod(server, tugId).getY())
                    < out - 1) {
                throw new AssertionError("the tug did not climb out of the bore");
            }

            // Home: carried over the bay with the wreck on its line, it sinks onto the floor and docks.
            singleplayer.getServer().runOnServer(server -> {
                Vec3 bay = Vec3.atBottomCenterOf(
                        Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow());
                pod(server, tugId).setPos(bay.add(0, OVER_THE_BAY, 0));
                pod(server, wreckId).setPos(bay.add(2, OVER_THE_BAY, 2));
            });
            await(context, singleplayer, server -> server.overworld().getEntity(wreckId) == null);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            // Outside the hangar's door, looking back at the bay, so the lines are read against the town.
            Vec3 door = singleplayer
                    .getServer()
                    .computeOnServer(server -> Vec3.atBottomCenterOf(
                            Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
            teleportLooking(singleplayer, door.add(4, 0, -2), door.add(4, 1.62, -2), door.add(-2, 1.5, -2));
            ClientWait.arrived(context, singleplayer.getServer());
            for (int i = 0; i < 3; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "home-the-bounty-and-the-fuse");
        }
    }

    private static BlockPos setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        TownPowers.switchOn(server);
        if (Charters.found(server, player.getUUID(), "Night Shift").isPresent()) {
            throw new AssertionError("founding should succeed");
        }
        player.setPermanentlyInvulnerable(true);
        player.getInventory().clearContent();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamerule advance_time false");
        BlockPos console = HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar"));
        Vec3 at = Vec3.atBottomCenterOf(console.west(2));
        player.teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), -90f, 0f, true);
        return console;
    }

    /** Cuts the 2 x 2 bore from the pad's ground to the chamber's roof, over its middle. Returns its mouth. */
    private static Vec3 cutBore(MinecraftServer server) {
        TowJobSite site = TowJobSite.of(server).orElseThrow();
        ServerLevel level = site.level();
        BlockPos floor = site.floor();
        int ground = Colony.placed(server).orElseThrow().center().getY();
        for (BlockPos pos : BlockPos.betweenClosed(
                floor.getX() - 1,
                floor.getY() + TowJobSite.HEIGHT,
                floor.getZ() - 1,
                floor.getX(),
                ground + 4,
                floor.getZ())) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        return new Vec3(floor.getX(), ground + 1, floor.getZ());
    }

    private static List<PodEntity> wreck(MinecraftServer server) {
        TowJobSite site = TowJobSite.of(server).orElseThrow();
        // entity-query: the chamber is round the player at the console, so its chunks tick
        return site.level().getEntitiesOfClass(PodEntity.class, new AABB(site.floor()).inflate(8), Wrecks::isWreck);
    }

    private static List<PodEntity> tugs(MinecraftServer server) {
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
        // entity-query: the bay is round the player at the console, so its chunks tick
        return server.overworld()
                .getEntitiesOfClass(
                        PodEntity.class,
                        new AABB(anchor).inflate(HangarTuning.DEFAULT.bayRadius() + 2),
                        pod -> pod.getType() == PodRegistry.TUG);
    }

    private static PodEntity pod(MinecraftServer server, UUID id) {
        return (PodEntity) Objects.requireNonNull(server.overworld().getEntity(id), () -> "no pod " + id);
    }

    private void openConsole(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        typeOut(context, () -> screen.typewriter().done());
    }

    private static void await(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Predicate<MinecraftServer> condition) {
        for (int tick = 0; tick < WAIT_TICKS; tick++) {
            if (singleplayer.getServer().computeOnServer(condition::test)) {
                return;
            }
            context.waitTicks(1); // tick-wait: polls the server once a tick
        }
        throw new AssertionError("the server did not reach the awaited state in " + WAIT_TICKS + " ticks");
    }
}
