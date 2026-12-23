package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.rampup.RampUpData;
import io.github.pkeppeler.deepcharter.rampup.RampUpMark;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Hal on the pod radio (#2203). He talks to the player who is driving, in whatever pod, one line at each new thing,
 * each once for each player. A passenger hears nothing. A line is sent at the moment or never. Nothing here is per
 * charter, nothing is logged in the comms log, and no line pays anything.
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

    /** The pod each player last drove, not saved: what they stand beside when the lights come on. */
    private static final Map<UUID, UUID> LAST_DRIVEN = new HashMap<>();

    private Radio() {}

    static void register() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, Radio::onPodTick);
        PodEvents.BORED.register(pod -> toDriver(pod, RadioLine.DRILL));
        PodEvents.ORE_KEPT.register(pod -> toDriver(pod, RadioLine.FIRST_ORE));
        PodEvents.HARD_LANDED.register(pod -> {
            // A wreck has nothing to laugh off.
            if (pod.hull() > 0f) {
                toDriver(pod, RadioLine.HARD_LANDING);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(Radio::pollLights);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            wasLit = null;
            SAID.clear();
            LAST_DRIVEN.clear();
        });
    }

    /** Says {@code line} to the player driving {@code pod}. The climb out and the hard landing wait for a first dig. */
    private static void toDriver(PodEntity pod, RadioLine line) {
        if (pod.getControllingPassenger() instanceof ServerPlayer player) {
            state(player)
                    .filter(found -> line != RadioLine.HARD_LANDING || dug(found))
                    .ifPresent(found -> say(player, found, line));
        }
    }

    private static void onPodTick(PodEntity pod) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer player) || Wrecks.isWreck(pod)) {
            // The next driver's climb is their own.
            LOWEST.remove(pod);
            return;
        }
        if (pod.onGround()) {
            LOWEST.remove(pod);
        } else {
            LOWEST.merge(pod, pod.getY(), Math::min);
        }
        drive(pod, player);
    }

    /** At most one line a tick, the earliest moment first. */
    private static void drive(PodEntity pod, ServerPlayer player) {
        Optional<RadioState> read = state(player);
        if (read.isEmpty()) {
            return;
        }
        LAST_DRIVEN.put(player.getUUID(), pod.getUUID());
        RadioState state = read.get();
        if (state.over().size() == RadioLine.values().length) {
            return;
        }
        Vec3 motion = pod.getDeltaMovement();
        if (!state.over().contains(RadioLine.BOARD)) {
            say(player, state, RadioLine.BOARD);
        } else if (!state.over().contains(RadioLine.DRIVE)
                && !pod.flying()
                && motion.horizontalDistance() > RadioTuning.DEFAULT.drivingSpeed()) {
            say(player, state, RadioLine.DRIVE);
        } else if (!state.over().contains(RadioLine.FLY) && dug(state) && climbing(pod)) {
            say(player, state, RadioLine.FLY);
        } else if (!state.over().contains(RadioLine.DARK_TOWN) && quiet(player) && seesDarkTown(pod, player)) {
            say(player, state, RadioLine.DARK_TOWN);
        }
    }

    /** Whether this player has made their first dig. */
    private static boolean dug(RadioState state) {
        return state.over().contains(RadioLine.DRILL);
    }

    /** Flying up and well above where a flight from well down a bore got to: not a hop, nor a braked fall. */
    private static boolean climbing(PodEntity pod) {
        Double lowest = LOWEST.get(pod);
        return lowest != null
                && pod.flying()
                && pod.getDeltaMovement().y() > 0
                && pod.getY() - lowest >= RadioTuning.DEFAULT.climbBlocks()
                && lowest <= groundAround(pod) - RadioTuning.DEFAULT.boreBlocks();
    }

    /**
     * The ground's height by {@code pod}: the second lowest of the four columns round it, so that neither a bore beside
     * it nor a roof over one side counts.
     */
    private static int groundAround(PodEntity pod) {
        int reach = RadioTuning.DEFAULT.groundReach();
        BlockPos at = pod.blockPosition();
        return Stream.of(at.north(reach), at.south(reach), at.east(reach), at.west(reach))
                .mapToInt(column ->
                        pod.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()))
                .sorted()
                .skip(1)
                .findFirst()
                .orElseThrow();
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

    /**
     * The one moment heard on foot too: by a player driving, or standing beside the pod they last drove. A passenger
     * does not hear it, and nor does anyone in or beside a wreck.
     */
    // test-seam: RadioTest lights no town of its own, since the test world shares one
    public static void lightsOn(ServerPlayer player) {
        UUID id = LAST_DRIVEN.get(player.getUUID());
        if (id == null) {
            return;
        }
        // entity-query: the pod has to be beside the player to count, so a miss is out of earshot
        Entity found = player.getVehicle() == null ? player.level().getEntity(id) : player.getVehicle();
        if (found instanceof PodEntity pod
                && !Wrecks.isWreck(pod)
                && (player.getVehicle() == null
                        ? pod.closerThan(player, RadioTuning.DEFAULT.earshotBlocks())
                        : pod.getControllingPassenger() == player)) {
            state(player).ifPresent(state -> say(player, state, RadioLine.LIGHTS_ON));
        }
    }

    /**
     * The player's state, empty for one who neither hears nor spends a line: creative, spectator, or unreadable. A
     * player with none yet who dug before Hal had a voice has only the lights left.
     */
    private static Optional<RadioState> state(ServerPlayer player) {
        if (player.isCreative() || player.isSpectator()) {
            return Optional.empty();
        }
        if (!player.hasAttached(STATE) && veteran(player)) {
            EnumSet<RadioLine> spent = EnumSet.complementOf(EnumSet.of(RadioLine.LIGHTS_ON));
            player.setAttached(STATE, Versioned.of(new RadioState(spent)));
        }
        return Versioned.readable(player, STATE);
    }

    /**
     * Whether the player has dug already. The ramp-up times each player's own first dig; one from before it timed
     * anything has only their charter's handbook to go by.
     */
    private static boolean veteran(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        RampUpData data = RampUpData.get(server);
        if (!data.isReadable()) {
            return false;
        }
        return data.entry(player.getUUID())
                .map(entry -> entry.marks().containsKey(RampUpMark.DIG)
                        || (!entry.measured()
                                && HandbookProgress.completedFor(server, player.getUUID())
                                        .contains(HandbookTriggers.DRILL_DOWN)))
                .orElse(false);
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
