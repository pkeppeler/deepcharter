package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.test.mixin.ClientLevelEntityStorageAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #1941: a pod loop ends when the client's level gives its pod's id to another pod object, though
 * the old object is never marked removed (as a copy left behind by a level swap or a re-add is), and the pod the level
 * now holds under that id gets a loop of its own.
 */
public class PodLoopStaleClientTest implements FabricClientGameTest {
    /** Blocks over the hangar bay the pod hovers, clear of the floor and of the bay's docking. */
    private static final int OVER_THE_BAY = 12;
    /** Client ticks the loops have to follow the swap: a loop's fade and the start grace, with margin. */
    private static final int SWAP_TICKS = 40;

    /** Every pod loop the client starts while the test listens. */
    private static final class Heard implements SoundEventListener {
        private final List<SoundInstance> loops = new ArrayList<>();

        @Override
        public void onPlaySound(SoundInstance sound, WeighedSoundEvents events, float range) {
            if (sound.getIdentifier().getNamespace().equals(DeepCharter.MOD_ID)
                    && sound.getIdentifier().getPath().startsWith("pod.")
                    && loops.stream().noneMatch(loop -> loop == sound)) {
                loops.add(sound);
            }
        }

        List<SoundInstance> playing(Minecraft client) {
            return loops.stream().filter(client.getSoundManager()::isActive).toList();
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        Heard heard = new Heard();
        context.runOnClient(client -> client.getSoundManager().addListener(heard));
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            Vec3 over = singleplayer
                    .getServer()
                    .computeOnServer(server -> Vec3.atBottomCenterOf(Colony.anchor(server, ColonyAnchor.HANGAR)
                                    .orElseThrow(() -> new AssertionError("the colony has no hangar")))
                            .add(0, OVER_THE_BAY, 0));
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(server.overworld(), over.x, over.y, over.z, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel level = server.overworld();
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(over);
                pod.setNoGravity(true);
                pod.setFuel(100f);
                level.addFreshEntity(pod);
                if (!player.startRiding(pod, true, false)) {
                    throw new AssertionError("the player could not board the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the pod's engine loop playing for its pilot",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                            && !heard.playing(client).isEmpty());
            List<SoundInstance> before = context.computeOnClient(heard::playing);
            // A second pod object under the same id, which the level now returns for it: the first stays where it
            // was, never removed, still with its pilot.
            context.runOnClient(client -> {
                ClientLevel level = ClientLight.clientLevel(client);
                LocalPlayer player = ClientSession.player(client);
                PodEntity old = TestEntities.vehicle(player, PodEntity.class);
                PodEntity copy = TestEntities.create(PodRegistry.POD, level);
                copy.setId(old.getId());
                copy.setPos(old.position());
                copy.setNoGravity(true);
                copy.setFuel(100f);
                copy.setAttached(PodSeats.STATE, Versioned.of(new PodSeats.State(List.of(player.getUUID()), true)));
                ((ClientLevelEntityStorageAccess) level)
                        .deepcharter$entityStorage()
                        .addEntity(copy);
                require(level.getEntity(old.getId()) == copy, "the level does not hold the copy under the pod's id");
            });
            context.waitTicks(SWAP_TICKS); // tick-wait: the loops follow the swap over the next client ticks
            List<SoundInstance> after = context.computeOnClient(heard::playing);
            List<String> stale = before.stream()
                    .filter(after::contains)
                    .map(loop -> loop.getIdentifier().getPath())
                    .toList();
            require(stale.isEmpty(), "loops of the pod object the level no longer holds still play: " + stale);
            require(
                    after.stream().anyMatch(loop -> !before.contains(loop)),
                    "no loop started for the pod the level now holds under the id; playing " + after);
        } finally {
            context.runOnClient(client -> client.getSoundManager().removeListener(heard));
        }
    }
}
