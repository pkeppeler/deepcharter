package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.warden.Warden;
import io.github.pkeppeler.deepcharter.creature.warden.WardenTuning;
import io.github.pkeppeler.deepcharter.creature.warden.Wardens;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "warden-hall" (#930): two wardens beside a gate in a hall as wide as Checkpoint's, a lamp on each
 * side of it. Somebody on foot comes from 26 blocks off to 15, is refused, and is waved through.
 */
public class WardenHallScenario extends EvidenceScenario {
    private static final int LAYER = 5;
    private static final int X = 3700;
    private static final int Z = 3600;
    private static final int FLOOR_Y = TestLayers.worldY(LAYER, 205);
    private static final int HALF = 14;
    private static final int LONG = 34;
    private static final int RISE = 12;
    private static final int GATE_HALF = 4;
    private static final int GATE_RISE = 7;
    private static final int CHAT_FADE_TICKS = 220;

    @Override
    protected String name() {
        return "warden-hall";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, LAYER);
                build(level);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.CREATIVE);
                stand(level, player, 26);
            });
            ClientWait.lightSettled(context, world.getServer(), LAYER, X, Z + LONG / 2, HALF);
            ClientWait.arrived(context, world.getServer());
            world.getServer()
                    .runOnServer(server -> Wardens.place(
                            TestLayers.level(server, LAYER),
                            List.of(
                                    new Wardens.Post(at(GATE_HALF + 2, 2), 120, false),
                                    new Wardens.Post(at(-GATE_HALF - 2, 2), -120, true))));
            ClientWait.until(
                    context,
                    "both wardens on the client",
                    client -> client.level != null
                            && client.level
                                            .getEntitiesOfClass(Warden.class, AABB.ofSize(at(0, 2), 2 * HALF, RISE, 8))
                                            .size()
                                    == 2);
            context.runOnClient(client -> {
                client.options.showSubtitles().set(true);
                ObjectiveHud.toggle();
            });
            context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the clip
            try {
                clear(context);
                tickFrames(context, 20);
                screenshot(context, "warden-1-rests");
                world.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    stand(TestLayers.level(server, LAYER), player, 15);
                });
                framesWithinTicks(context, 30, 1);
                screenshot(context, "warden-2-refuses-at-15-blocks");
                smallStill(context, "warden-2-refuses-320");
                framesWithinTicks(context, 30, 1);
                screenshot(context, "warden-3-turns-to-the-gate");
                framesWithinTicks(context, 18, 1);
                screenshot(context, "warden-4-waves-through");
                framesWithinTicks(context, WardenTuning.DEFAULT.waveTicks(), 1);
                screenshot(context, "warden-5-rests-again");
            } finally {
                PodChase.setAutomatic(false);
                context.runOnClient(client -> client.options.showSubtitles().set(false));
            }
        }
    }

    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    private static Vec3 at(double x, double z) {
        return new Vec3(X + 0.5 + x, FLOOR_Y, Z + 0.5 + z);
    }

    /** The player {@code blocks} before the gate, turned to it. */
    private static void stand(ServerLevel level, ServerPlayer player, int blocks) {
        Vec3 to = at(0, blocks);
        player.teleportTo(level, to.x, to.y, to.z, Set.of(), 180f, 0f, true);
    }

    private static void build(ServerLevel level) {
        RoomCarver.carve(
                level,
                X - HALF - 2,
                X + HALF + 2,
                FLOOR_Y - 2,
                FLOOR_Y + RISE + 2,
                Z - 12,
                Z + LONG + 2,
                LayerBlocks.HORNFELS);
        RoomCarver.carve(level, X - HALF, X + HALF, FLOOR_Y, FLOOR_Y + RISE, Z, Z + LONG, Blocks.AIR);
        RoomCarver.carve(level, X - GATE_HALF, X + GATE_HALF, FLOOR_Y, FLOOR_Y + GATE_RISE, Z - 10, Z - 1, Blocks.AIR);
        for (BlockPos cell : BlockPos.betweenClosed(
                X - GATE_HALF - 1, FLOOR_Y, Z - 1, X + GATE_HALF + 1, FLOOR_Y + GATE_RISE + 1, Z - 1)) {
            boolean frame = Math.abs(cell.getX() - X) == GATE_HALF + 1 || cell.getY() == FLOOR_Y + GATE_RISE + 1;
            if (frame) {
                level.setBlock(cell, LayerBlocks.WRECK_PLATE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        for (int side : new int[] {-1, 1}) {
            level.setBlock(
                    new BlockPos(X + side * (GATE_HALF + 1), FLOOR_Y + GATE_RISE - 1, Z - 1),
                    Blocks.LANTERN.defaultBlockState(),
                    Block.UPDATE_CLIENTS);
        }
    }
}
