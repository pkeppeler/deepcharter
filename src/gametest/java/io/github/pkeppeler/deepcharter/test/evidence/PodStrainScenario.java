package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "pod-strain" (#1963, #1971): a pilot boards a Mole loaded past its brake limit (three einsteinium,
 * 60 against about 59) and is told, before any drop, that a fall would land hard; the plate says it while it holds.
 * The LOAD gauge is shot short of the brake limit (50) and just over it (60). Then two more einsteinium take the
 * engine's whole lift, and the pilot holds jump in the chase view: the rotor folds
 * out and labours while the pod stays down. It uses only what main has too, so the same scenario records the before.
 */
public class PodStrainScenario extends EvidenceScenario {
    private static final int X = 5700;
    private static final int Z = 5400;
    private static final int FLOOR_Y = LAYER_ROOM_Y;
    private static final int ROOM_HEIGHT = 10;
    /**
     * Frames of a state, one a tick, before its still: on boarding, past the second the no-brake line waits, and before
     * it fades.
     */
    private static final int BOARD_FRAMES = 30;
    /** Frames of held jump, one a tick: three seconds at the recording's 15 frames a second. */
    private static final int HOLD_FRAMES = 45;
    /** Frames of each gauge state before its still: half a second. */
    private static final int GAUGE_FRAMES = 8;

    @Override
    protected String name() {
        return "pod-strain";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every scenario waits
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 5, FLOOR_Y - 2, Z - 5),
                        new BlockPos(X + 5, FLOOR_Y, Z + 5),
                        Blocks.STONE.defaultBlockState());
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 4, FLOOR_Y + 1, Z - 4),
                        new BlockPos(X + 4, FLOOR_Y + ROOM_HEIGHT, Z + 4),
                        Blocks.AIR.defaultBlockState());
                one.setBlock(new BlockPos(X + 5, FLOOR_Y + 4, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                one.setBlock(new BlockPos(X - 5, FLOOR_Y + 4, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                one.setBlock(new BlockPos(X, FLOOR_Y + 4, Z + 5), Blocks.GLOWSTONE.defaultBlockState(), 3);
                one.setBlock(new BlockPos(X, FLOOR_Y + 4, Z - 5), Blocks.GLOWSTONE.defaultBlockState(), 3);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X + 0.5, FLOOR_Y + 1, Z + 0.5, Set.of(), 0, 0, true);
            });
            ClientWait.until(
                    context,
                    "the player in layer 1",
                    client -> client.player != null && TestLayers.clientIsIn(client, 1));
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 5);
            EvidencePins.handsHidden = true;
            try {
                // Loaded before boarding, so the first tick with a pilot is the one that tells them.
                singleplayer.getServer().runOnServer(server -> {
                    ServerLevel one = TestLayers.level(server, 1);
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                    pod.setPos(X + 0.5, FLOOR_Y + 1, Z + 0.5);
                    one.addFreshEntity(pod);
                    load(pod, 3, 0);
                    if (!player.startRiding(pod)) {
                        throw new AssertionError("the player could not mount the pod");
                    }
                });
                ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
                awaitLoad(context, 3, 0);
                context.runOnClient(client -> client.gui.toastManager().clear());
                tickFrames(context, BOARD_FRAMES);
                context.runOnClient(client -> client.gui.toastManager().clear());
                context.waitTicks(1); // tick-wait: a frame without the cleared toast
                screenshot(context, "pod-strain-boarded-over-brake");

                // The LOAD gauge short of the brake limit (50: an einsteinium, two platinium) and just over it (60).
                gaugeStill(context, singleplayer, 1, 2, "pod-strain-gauge-under-brake");
                gaugeStill(context, singleplayer, 3, 0, "pod-strain-gauge-over-brake");

                singleplayer.getServer().runOnServer(server -> load(pod(server), 5, 0));
                awaitLoad(context, 5, 0);
                context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
                ClientWait.until(
                        context,
                        "every section in view rendered",
                        client -> client.levelRenderer.hasRenderedAllSections());
                tickFrames(context, BOARD_FRAMES);
                screenshot(context, "pod-strain-before-jump");
                context.getInput().holdKey(options -> options.keyJump);
                try {
                    tickFrames(context, HOLD_FRAMES);
                    screenshot(context, "pod-strain-jump-held");
                } finally {
                    context.getInput().releaseKey(options -> options.keyJump);
                }
                tickFrames(context, BOARD_FRAMES);
            } finally {
                context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
                EvidencePins.reset();
            }
        }
    }

    /** Loads the bay as {@link #load} does, then takes a still of the screen and a zoom of the ribbon's left half. */
    private void gaugeStill(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            int einsteinium,
            int platinium,
            String name) {
        singleplayer.getServer().runOnServer(server -> load(pod(server), einsteinium, platinium));
        awaitLoad(context, einsteinium, platinium);
        tickFrames(context, GAUGE_FRAMES);
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.waitTicks(1); // tick-wait: a frame without the cleared toast
        screenshot(context, name);
        zoomStill(
                context,
                name,
                name + "-zoom",
                CockpitLook.current().ribbon().band().left(427),
                0,
                160,
                32);
    }

    /** Leaves exactly {@code einsteinium} and {@code platinium} in the bay. */
    private static void load(PodEntity pod, int einsteinium, int platinium) {
        set(pod, OreType.EINSTEINIUM, einsteinium);
        set(pod, OreType.PLATINIUM, platinium);
    }

    private static void set(PodEntity pod, OreType ore, int count) {
        int held = pod.cargo().count(ore);
        if (held > count) {
            pod.cargo().take(pod, HoldReason.DUMPED, ore, held - count);
        }
        for (int i = held; i < count; i++) {
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(ore));
        }
    }

    private static void awaitLoad(ClientGameTestContext context, int einsteinium, int platinium) {
        float expected = einsteinium * OreType.EINSTEINIUM.mass() + platinium * OreType.PLATINIUM.mass();
        ClientWait.until(
                context,
                "the client's load of " + einsteinium + " einsteinium and " + platinium + " platinium",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && PodLoad.of(pod).load() == expected);
    }

    private static PodEntity pod(MinecraftServer server) {
        return TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
    }
}
