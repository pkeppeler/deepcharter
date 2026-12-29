package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.warden.Warden;
import io.github.pkeppeler.deepcharter.creature.warden.WardenTuning;
import io.github.pkeppeler.deepcharter.layer.CheckpointSites;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "warden-hall" (#930): Checkpoint's own hall by its own light, from where a crew comes in. Somebody
 * on foot sees its four wardens at rest from {@value #FAR} blocks before its middle, goes on to {@value #NEAR}, is
 * refused, and is waved through.
 */
public class WardenHallScenario extends EvidenceScenario {
    private static final int LAYER = 6;
    private static final int FAR = 22;
    private static final int NEAR = 12;
    private static final int WARDENS = 4;
    private static final int CHAT_FADE_TICKS = 220;

    @Override
    protected String name() {
        return "warden-hall";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            TestServerContext server = world.getServer();
            BlockPos middle = server.computeOnServer(minecraftServer -> {
                ServerPlayer player = player(minecraftServer);
                player.setGameMode(GameType.CREATIVE);
                BlockPos at = CheckpointSites.middle(TestLayers.level(minecraftServer, LAYER))
                        .orElseThrow();
                stand(minecraftServer, at, FAR);
                return at;
            });
            ClientWait.arrived(context, server);
            // Nobody puts them there but the game.
            ClientWait.until(
                    context,
                    "all wardens at their posts",
                    client -> client.level != null
                            && client.level
                                            .getEntitiesOfClass(
                                                    Warden.class, AABB.ofSize(Vec3.atCenterOf(middle), 48, 24, 32))
                                            .size()
                                    == WARDENS);
            ClientWait.until(context, "the hall drawn", ClientWait::isWorldDrawn);
            context.runOnClient(client -> {
                client.options.showSubtitles().set(true);
                ObjectiveHud.toggle();
            });
            context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the clip
            try {
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    client.gui.toastManager().clear();
                });
                tickFrames(context, 20);
                screenshot(context, "warden-1-rests");
                server.runOnServer(minecraftServer -> stand(minecraftServer, middle, NEAR));
                framesWithinTicks(context, 30, 1);
                screenshot(context, "warden-2-refuses");
                smallStill(context, "warden-2-refuses-320");
                framesWithinTicks(context, 30, 1);
                screenshot(context, "warden-3-turns-to-the-gate");
                framesWithinTicks(context, 18, 1);
                screenshot(context, "warden-4-waves-through");
                framesWithinTicks(context, WardenTuning.DEFAULT.waveTicks(), 1);
                screenshot(context, "warden-5-rests-again");
            } finally {
                context.runOnClient(client -> client.options.showSubtitles().set(false));
            }
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    /** The player on the hall's floor, {@code before} blocks before its middle. The gate is to the east. */
    private static void stand(MinecraftServer server, BlockPos middle, int before) {
        Vec3 to = Vec3.atBottomCenterOf(middle).subtract(before, 0, 0);
        player(server).teleportTo(TestLayers.level(server, LAYER), to.x, to.y, to.z, Set.of(), -90f, -5f, true);
    }
}
