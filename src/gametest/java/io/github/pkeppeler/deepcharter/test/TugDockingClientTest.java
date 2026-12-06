package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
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
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #1941: a rescue tug that comes back to the hangar bay tells its pilot it is over the bay before it
 * docks, and once it has docked and left the world no loop of its engine or rotor is still playing on the client.
 */
public class TugDockingClientTest implements FabricClientGameTest {
    /** Blocks over the bay's floor the tug hovers at: out of the bay, so the hangar marks it launched. */
    private static final int OVER_THE_BAY = 6;
    /** Client ticks after the tug left the client's world in which every loop of it must have stopped. */
    private static final int STOP_TICKS = 10;

    private static final int DOCK_SECONDS = 30;
    private static final String OVER_BAY = "deepcharter.hangar.tug_over_bay";
    private static final List<String> DOCKED =
            List.of("deepcharter.hangar.tug_docked", "deepcharter.hangar.tug_docked_empty");

    /** Every pod loop the client starts while the test listens. */
    private static final class Heard implements SoundEventListener {
        private final List<SoundInstance> loops = new ArrayList<>();

        @Override
        public void onPlaySound(SoundInstance sound, WeighedSoundEvents events, float range) {
            String path = sound.getIdentifier().getPath();
            if (sound.getIdentifier().getNamespace().equals(DeepCharter.MOD_ID)
                    && (path.startsWith("pod.engine") || path.equals("pod.rotor"))
                    && loops.stream().noneMatch(loop -> loop == sound)) {
                loops.add(sound);
            }
        }

        List<String> playing(Minecraft client) {
            return loops.stream()
                    .filter(client.getSoundManager()::isActive)
                    .map(loop -> loop.getIdentifier().getPath() + " at volume " + loop.getVolume())
                    .toList();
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
            Vec3 bay = singleplayer.getServer().computeOnServer(TugDockingClientTest::bayFloor);
            Vec3 over = bay.add(0, OVER_THE_BAY, 0);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(server.overworld(), over.x, over.y, over.z, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            int tugId = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
                tug.setPos(over);
                tug.setNoGravity(true);
                tug.setFuel(100f);
                level.addFreshEntity(tug);
                if (!player.startRiding(tug, true, false)) {
                    throw new AssertionError("the player could not board the tug");
                }
                return tug.getId();
            });
            ClientWait.until(
                    context,
                    "the tug's engine loop playing for its pilot",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                            && !heard.playing(client).isEmpty());
            // Let go: it sinks into the bay, lands and docks.
            singleplayer.getServer().runOnServer(server -> tug(server, tugId).setNoGravity(false));
            int tick = 0;
            int overBayAt = -1;
            int dockedAt = -1;
            while (tick < DOCK_SECONDS * 20) {
                context.waitTick();
                tick++;
                String bar = context.computeOnClient(TugDockingClientTest::actionBarKey);
                if (overBayAt < 0 && OVER_BAY.equals(bar)) {
                    overBayAt = tick;
                }
                boolean gone = context.computeOnClient(client -> {
                    Entity entity = ClientLight.clientLevel(client).getEntity(tugId);
                    return entity == null || entity.isRemoved();
                });
                if (gone) {
                    dockedAt = tick;
                    break;
                }
            }
            require(dockedAt > 0, "the tug did not dock within " + DOCK_SECONDS + " s of sinking into the bay");
            String docked = context.computeOnClient(TugDockingClientTest::actionBarKey);
            context.waitTicks(STOP_TICKS); // tick-wait: a stopped loop's channel is freed over the next sound ticks
            List<String> left = context.computeOnClient(heard::playing);
            require(left.isEmpty(), "loops of the docked tug still play after it left the world: " + left);
            require(
                    overBayAt > 0 && overBayAt < dockedAt,
                    "the pilot was not told the tug was over the bay before it docked: the line came at tick "
                            + overBayAt + ", the dock at " + dockedAt);
            require(DOCKED.contains(docked), "the action bar should say the tug docked, it says " + docked);
        } finally {
            context.runOnClient(client -> client.getSoundManager().removeListener(heard));
        }
    }

    /** The centre of the hangar bay's floor. */
    private static Vec3 bayFloor(MinecraftServer server) {
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR)
                .orElseThrow(() -> new AssertionError("the colony has no hangar"));
        return Vec3.atBottomCenterOf(anchor);
    }

    private static PodEntity tug(MinecraftServer server, int id) {
        return TestEntities.require(server.overworld(), id, PodEntity.class);
    }

    /** The translation key of the line on the action bar, or what it says when it has none. */
    private static String actionBarKey(Minecraft client) {
        Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
        return line != null && line.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey()
                : String.valueOf(line);
    }
}
