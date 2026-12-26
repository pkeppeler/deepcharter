package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;

/** Pods with every part their chassis takes, for what the pod screen looks like at its fullest (#2361). */
public final class FittedPods {
    /** Each pod a player opens the pod screen of. */
    public static final List<EntityType<PodEntity>> TYPES =
            List.of(PodRegistry.POD, PodRegistry.PROSPECTOR, PodRegistry.BADGER, PodRegistry.HAULER, PodRegistry.TUG);

    private static final int SPOIL = 30;
    private static final int BRICKS = 13;

    private FittedPods() {}

    /** What a failure or a still calls {@code type}: the Mole's own id is plain "pod". */
    public static String nameOf(EntityType<PodEntity> type) {
        return type == PodRegistry.POD ? "mole" : EntityType.getKey(type).getPath();
    }

    /**
     * Puts a pod of {@code type} beside the player, owned by their charter, with each part the chassis takes at the
     * best tier it works at, and spoil and brick in its stores if it has a hopper. Returns its entity id once the
     * client has it.
     */
    // seats-pod: places a pod on the open ground beside the player, for a world where nothing is carved
    public static int stage(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, EntityType<PodEntity> type) {
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            return beside(server, player, type).getId();
        });
        ClientWait.until(
                context,
                "the " + nameOf(type) + " on the client",
                client -> ClientSession.player(client).level().getEntity(id) instanceof PodEntity);
        return id;
    }

    /** Opens the pod screen of the pod {@code id} and returns it once it shows the pod's parts and fuel. */
    public static PodScreen openScreen(ClientGameTestContext context, TestSingleplayerContext singleplayer, int id) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (!(player.level().getEntity(id) instanceof PodEntity pod)) {
                throw new AssertionError("no pod " + id + " on the server");
            }
            PodMenu.open(player, pod).ifPresent(refusal -> {
                throw new AssertionError("the pod screen should open: " + refusal.getString());
            });
        });
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(
                context,
                "the pod's numbers on its screen",
                client -> screen.getMenu().tankTenths() > 0
                        && screen.getMenu().partSlot(ComponentTrack.FUEL_TANK).hasItem());
        return screen;
    }

    // seats-pod: places a pod on the open ground beside the player, for a world where nothing is carved
    private static PodEntity beside(MinecraftServer server, ServerPlayer player, EntityType<PodEntity> type) {
        PodEntity pod = TestEntities.create(type, player.level());
        pod.setPos(player.position().add(3, 0, 0));
        player.level().addFreshEntity(pod);
        for (ComponentTrack track : ComponentTrack.values()) {
            if (pod.chassis().takes(track)) {
                ScannerPods.fit(
                        server,
                        player,
                        pod,
                        track,
                        Math.min(track.maxTier(), pod.chassis().tierCap()));
            }
        }
        pod.setFuel(100f);
        if (PodLining.hasHopper(pod)) {
            PodLining.modify(pod, state -> LiningStocks.state(SPOIL, BRICKS, 0, false, false));
        }
        return pod;
    }
}
