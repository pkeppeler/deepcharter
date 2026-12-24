package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What the three arrival scenarios (#2201) share: walking and driving on the player's own keys with a frame now and
 * then, and reads of the road.
 *
 * @param frame records one frame of the scenario that owns this
 */
record ArrivalShots(ClientGameTestContext context, TestSingleplayerContext singleplayer, Runnable frame) {
    static final float EAST = -90f;
    /** Ticks between two frames of a walk or a drive, and of a moment worth watching. */
    static final int TRAVEL = 10;

    static final int WATCH = 3;
    static final int LEG_LIMIT = 3_000;

    private static final Logger LOGGER = LoggerFactory.getLogger(ArrivalShots.class);

    HaulRoad road() {
        return singleplayer
                .getServer()
                .computeOnServer(
                        server -> HaulRoad.of(server).orElseThrow(() -> new AssertionError("there is no Haul Road")));
    }

    long gameTime() {
        return singleplayer
                .getServer()
                .computeOnServer(server -> server.overworld().getGameTime());
    }

    /** Logs the seconds of play since {@code began}, which the recording's time limit is set against. */
    void logPlay(String scenario, long began) {
        LOGGER.info("[{}] {} s of play", scenario, (gameTime() - began) / 20);
    }

    void watch(int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(WATCH); // tick-wait: the recording's frame rate
            frame.run();
        }
    }

    Vec3 playerAt() {
        return context.computeOnClient(client -> ClientSession.player(client).position());
    }

    /** Holds {@code key}, facing {@code yaw} on foot, and records until {@code there}. */
    void walkUntil(Function<Options, KeyMapping> key, float yaw, BooleanSupplier there) {
        context.runOnClient(client -> {
            var player = ClientSession.player(client);
            if (player.getVehicle() == null) {
                player.setYRot(yaw);
                player.setXRot(5f);
            }
        });
        context.getInput().holdKey(key);
        int ticks = 0;
        while (!there.getAsBoolean()) {
            context.waitTicks(1); // tick-wait: a walk is checked every tick so it stops on the spot
            if (++ticks % TRAVEL == 0) {
                frame.run();
            }
            if (ticks > LEG_LIMIT) {
                throw new AssertionError("a leg did not end, the player is at " + playerAt());
            }
        }
        context.getInput().releaseKey(key);
    }

    /** Puts {@code item} from the hotbar in the player's hand, or an empty hand when it is null. */
    void hold(@Nullable Item item) {
        context.runOnClient(client -> {
            var inventory = ClientSession.player(client).getInventory();
            for (int slot = 0; slot < 9; slot++) {
                if (item == null
                        ? inventory.getItem(slot).isEmpty()
                        : inventory.getItem(slot).is(item)) {
                    inventory.setSelectedSlot(slot);
                    return;
                }
            }
            throw new AssertionError("no " + item + " in the hotbar");
        });
    }

    /**
     * The state the later scenarios start from: a survival player in front of the bays, signed on, so that the Company
     * parks their Mole. Answers once their chunks have arrived.
     */
    void signOnByTheBays(HaulRoad road) {
        Vec3 before = Vec3.atBottomCenterOf(road.stalls().getFirst().pos().south(4));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(server.overworld(), before.x, before.y, before.z, Set.of(), 180f, 0f, true);
            Charters.found(server, player.getUUID(), "Night Shift");
        });
        finishTheTestChapter();
        ClientWait.arrived(context, singleplayer.getServer());
    }

    /**
     * Ticks off the test pack's sample chapter for the first player's charter, which no one can finish in play: the
     * objective line and the popups then run over the shipped chapters only.
     */
    void finishTheTestChapter() {
        singleplayer.getServer().runOnServer(ArrivalShots::finishTheTestChapter);
    }

    static void finishTheTestChapter(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        Charter charter = Charters.readableCharterOf(server, player.getUUID()).orElseThrow();
        HandbookChapters.all(server).stream()
                .filter(chapter -> chapter.key().identifier().getPath().equals("sample"))
                .flatMap(chapter -> chapter.value().directives().stream())
                .forEach(entry -> HandbookProgressData.get(server).complete(charter.id(), entry.id()));
    }

    /** The first player's pool Mole, once the Company has parked it. */
    int moleId() {
        for (int tick = 0; tick < LEG_LIMIT; tick += WATCH) {
            Optional<Integer> id = singleplayer
                    .getServer()
                    .computeOnServer(server -> Optional.ofNullable(mole(server)).map(PodEntity::getId));
            if (id.isPresent()) {
                return id.get();
            }
            context.waitTicks(WATCH); // tick-wait: the bays load and the Company's tick parks it
        }
        throw new AssertionError("no Mole was parked for the player");
    }

    private static @Nullable PodEntity mole(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        Entity entity = HangarData.get(server)
                .slotOf(player.getUUID())
                // entity-query: a miss means the bays are not loaded yet, and the caller waits
                .map(slot -> server.overworld().getEntity(slot.pod()))
                .orElse(null);
        return entity instanceof PodEntity pod ? pod : null;
    }

    /** A leg left out of the recording: the pod, its pilot aboard, is moved. */
    void cutPod(PodEntity mole, double x, double y, double z, float yaw) {
        int id = mole.getId();
        singleplayer
                .getServer()
                .runOnServer(server -> EvidenceScenario.podOnServer(server, id).snapTo(x, y, z, yaw, 0f));
        ClientWait.until(
                context, "the pod where it was moved", client -> mole.distanceToSqr(new Vec3(x, mole.getY(), z)) < 4);
    }
}
