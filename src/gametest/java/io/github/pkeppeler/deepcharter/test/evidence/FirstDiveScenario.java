package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "first-dive" for #2230: a new charter's issued Mole, moved to the dig yard, holds sprint and bores
 * down through the surface band into layer 1, with the cockpit's fuel gauge in view.
 */
public class FirstDiveScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 10;
    /** Blocks into layer 1 where the recording ends. */
    private static final int INTO_LAYER_1 = 12;

    private static final int MAX_FRAMES = 200;
    /** Ticks to wait for the hangar to issue the Mole. */
    private static final int ISSUE_TICKS = 600;

    @Override
    protected String name() {
        return "first-dive";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            EvidenceWorld.pin(context, singleplayer);
            singleplayer
                    .getServer()
                    .runOnServer(server -> Charters.found(server, player(server).getUUID(), "First Dive"));
            for (int i = 0;
                    i < ISSUE_TICKS
                            && !singleplayer
                                    .getServer()
                                    .computeOnServer(server -> mole(server).isPresent());
                    i++) {
                context.waitTick();
            }
            BlockPos yard = singleplayer.getServer().computeOnServer(server -> {
                ColonySite.Placed colony =
                        Colony.placed(server).orElseThrow(() -> new AssertionError("the colony was not built"));
                return colony.center().offset(-34, 1, -18);
            });
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(
                                    server.overworld(),
                                    yard.getX(),
                                    yard.getY(),
                                    yard.getZ(),
                                    Set.of(),
                                    -90f,
                                    35f,
                                    true));
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = mole(server).orElseThrow();
                pod.teleportTo(yard.getX(), yard.getY(), yard.getZ());
                if (!player(server).startRiding(pod, true, false)) {
                    throw new AssertionError("the player could not board the Mole");
                }
            });
            ClientWait.until(
                    context,
                    "the player riding the Mole",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            context.waitTicks(40);
            screenshot(context, "dig-yard-full-tank");
            context.getInput().holdKey(options -> options.keySprint);
            int layer1Top = CampaignBands.LAYER_1.maxY();
            double y = yard.getY();
            boolean halfway = false;
            boolean arrived = false;
            for (int i = 0; i < MAX_FRAMES && y > layer1Top - INTO_LAYER_1; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
                y = singleplayer
                        .getServer()
                        .computeOnServer(server -> mole(server).orElseThrow().getY());
                if (!halfway && y <= 0) {
                    halfway = true;
                    screenshot(context, "surface-band-halfway");
                }
                if (!arrived && y <= layer1Top) {
                    arrived = true;
                    screenshot(context, "layer-1-reached");
                }
            }
            context.getInput().releaseKey(options -> options.keySprint);
            if (!arrived) {
                throw new AssertionError("the Mole did not reach layer 1, it is at y " + y);
            }
            context.waitTicks(20);
            screenshot(context, "into-layer-1");
        }
    }

    /** The player's issued Mole, once it is loaded. */
    private static Optional<PodEntity> mole(MinecraftServer server) {
        return HangarData.readable(server)
                .flatMap(data -> data.slotOf(player(server).getUUID()))
                .map(slot -> server.overworld().getEntity(slot.pod()))
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
