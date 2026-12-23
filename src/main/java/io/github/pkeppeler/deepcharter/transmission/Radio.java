package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Hal on the pod radio (#2203). Each player has their own Hal: he is on the radio of the first pod they board, and he
 * speaks while they ride it, one line at each new thing. A line is sent at the moment or never; the client drops one it
 * cannot show in time. Nothing here is per charter, nothing is logged in the comms log, and no line pays anything.
 *
 * <p>Every callback is on a gameplay path, so none of them throws: a player whose state is of another version hears
 * nothing (logged once).
 */
public final class Radio {
    public static final AttachmentType<Versioned<RadioState>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "radio"),
            builder -> builder.persistent(RadioState.CODEC)
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(RadioState.NONE)));

    /** Whether the town was lit at the last tick; null before the first, so that a restart says nothing. */
    private static @Nullable Boolean wasLit;

    /** Each flying pod's lowest height since it last stood on the ground. Weak-keyed; the value holds no entity. */
    private static final Map<PodEntity, Double> LOWEST = new WeakHashMap<>();

    /** The game time of each player's last line, not saved: after a restart he has been quiet. */
    private static final Map<UUID, Long> SAID = new HashMap<>();

    private Radio() {}

    static void register() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, Radio::onPodTick);
        PodEvents.BORED.register(pod -> riding(pod, RadioLine.DRILL));
        PodEvents.HARD_LANDED.register(pod -> {
            // A wreck has nothing to laugh off.
            if (pod.hull() > 0f) {
                riding(pod, RadioLine.HARD_LANDING);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(Radio::pollLights);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            wasLit = null;
            SAID.clear();
        });
    }

    /** Says {@code line} to everyone riding {@code pod} whose first pod it is. */
    private static void riding(PodEntity pod, RadioLine line) {
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof ServerPlayer player) {
                state(player)
                        .filter(found -> found.pod().equals(Optional.of(pod.getUUID())))
                        .filter(found -> line == RadioLine.DRILL || dug(found))
                        .ifPresent(found -> say(player, found, line));
            }
        }
    }

    private static void onPodTick(PodEntity pod) {
        if (pod.getPassengers().isEmpty() || Wrecks.isWreck(pod)) {
            return;
        }
        if (pod.onGround()) {
            LOWEST.remove(pod);
        } else {
            LOWEST.merge(pod, pod.getY(), Math::min);
        }
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof ServerPlayer player) {
                aboard(pod, player);
            }
        }
    }

    /** At most one line a tick, the earliest moment first. */
    private static void aboard(PodEntity pod, ServerPlayer player) {
        Optional<RadioState> read = state(player);
        if (read.isEmpty()) {
            return;
        }
        RadioState state = read.get();
        if (state.pod().isEmpty()) {
            say(player, state.on(pod.getUUID()), RadioLine.BOARD);
            return;
        }
        if (!state.pod().get().equals(pod.getUUID())) {
            return;
        }
        Vec3 motion = pod.getDeltaMovement();
        if (!state.over().contains(RadioLine.DRIVE)
                && !pod.flying()
                && motion.horizontalDistance() > RadioTuning.DEFAULT.drivingSpeed()) {
            say(player, state, RadioLine.DRIVE);
        } else if (!state.over().contains(RadioLine.FIRST_ORE)
                && !pod.cargo().entries().isEmpty()) {
            say(player, state, RadioLine.FIRST_ORE);
        } else if (dug(state) && climbing(pod) && !state.over().contains(RadioLine.FLY)) {
            // The way out of a bore, not a hop before the first dig.
            say(player, state, RadioLine.FLY);
        } else if (!state.over().contains(RadioLine.DARK_TOWN) && quiet(player) && seesDarkTown(pod, player)) {
            say(player, state, RadioLine.DARK_TOWN);
        }
    }

    /**
     * Whether this player has made their first dig. The climb out and the first hard landing wait for it, so that
     * what Hal says before the dig stays short (#2193's words before the first dive).
     */
    private static boolean dug(RadioState state) {
        return state.over().contains(RadioLine.DRILL);
    }

    /** Flying up and already well above where the flight got to: a rotor braking a fall is not the way out. */
    private static boolean climbing(PodEntity pod) {
        Double lowest = LOWEST.get(pod);
        return pod.flying()
                && pod.getDeltaMovement().y() > 0
                && lowest != null
                && pod.getY() - lowest >= RadioTuning.DEFAULT.climbBlocks();
    }

    /**
     * Whether Hal has said nothing to this player for a while. The dark town is in sight from the first drive, so it
     * waits for him to finish rather than queue behind the drive line and be dropped.
     */
    private static boolean quiet(ServerPlayer player) {
        Long last = SAID.get(player.getUUID());
        return last == null || player.level().getGameTime() - last >= RadioTuning.DEFAULT.quietTicks();
    }

    /**
     * Driving up to it: on the ground at the town's own height and near enough to see it, not from the air or a bore.
     */
    private static boolean seesDarkTown(PodEntity pod, ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        TownPower power = TownPower.get(server);
        if (player.level().dimension() != Level.OVERWORLD
                || pod.flying()
                || !pod.onGround()
                || pod.getDeltaMovement().horizontalDistance() <= RadioTuning.DEFAULT.drivingSpeed()
                || !power.isReadable()
                || power.powered()) {
            return false;
        }
        Optional<ColonySite.Placed> colony = Colony.placed(server);
        return colony.filter(placed -> pod.getY() >= placed.groundY()
                        && Math.hypot(
                                        pod.getX() - placed.center().getX(),
                                        pod.getZ() - placed.center().getZ())
                                <= RadioTuning.DEFAULT.sightBlocks())
                .isPresent();
    }

    private static void pollLights(MinecraftServer server) {
        boolean lit = TownLights.lit(server);
        if (Boolean.FALSE.equals(wasLit) && lit) {
            server.getPlayerList().getPlayers().forEach(Radio::lightsOn);
        }
        wasLit = lit;
    }

    /** For a player who has met Hal and is aboard their first pod or beside it: the one moment heard on foot too. */
    // test-seam: RadioTest lights no town of its own, since the test world shares one
    public static void lightsOn(ServerPlayer player) {
        state(player)
                .ifPresent(found -> found.pod().ifPresent(id -> {
                    // entity-query: the pod has to be beside the player to count, so a miss is out of earshot
                    Entity pod = player.level().getEntity(id);
                    if (pod != null && pod.closerThan(player, RadioTuning.DEFAULT.earshotBlocks())) {
                        say(player, found, RadioLine.LIGHTS_ON);
                    }
                }));
    }

    private static Optional<RadioState> state(ServerPlayer player) {
        // A spectator riding along is looking, not playing.
        return player.isSpectator() ? Optional.empty() : Versioned.readable(player, STATE);
    }

    private static void say(ServerPlayer player, RadioState state, RadioLine line) {
        if (state.over().contains(line)) {
            return;
        }
        player.setAttached(STATE, Versioned.of(state.said(line)));
        SAID.put(player.getUUID(), player.level().getGameTime());
        if (ServerPlayNetworking.canSend(player, RadioPayload.TYPE)) {
            ServerPlayNetworking.send(player, new RadioPayload(line));
        }
    }
}
