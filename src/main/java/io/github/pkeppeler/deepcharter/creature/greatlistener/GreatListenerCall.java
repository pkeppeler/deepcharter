package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.boss.BossCrew;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * How a crew finds the Great Listener (#929): asleep in its roof it hums. It answers a ping in the Geode Fields or the
 * Singing Halls from its lair's side, with the metres and the way, and near its lair it is heard with no sonar. A
 * charter that has driven it off hears nothing of it any more.
 */
public final class GreatListenerCall {
    private static final Identifier FIRST_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_great_listener_call");
    /** Blocks from the pod, toward the lair, at which an answer is heard: near enough to be clear, and to one side. */
    private static final double ANSWER_AT = 8;

    private static final int SECOND_TICKS = 20;

    /** The server tick until which each player is left with the one they hear. */
    private static final Map<UUID, Integer> HEARD_UNTIL = new HashMap<>();

    private GreatListenerCall() {}

    static void init() {
        SonarEvents.PINGED.register(
                ping -> LairData.lair(ping.level().getServer()).ifPresent(lair -> answer(ping, lair)));
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getGameTime() % SECOND_TICKS == 0) {
                LairData.lair(level.getServer()).ifPresent(lair -> hum(level, lair));
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> HEARD_UNTIL.clear());
    }

    /** Answers {@code ping} from {@code lair}. Awake, it has other things to listen to. */
    // test-seam: a test has a lair of its own, which is no world's
    public static void answer(SonarPing ping, LairData.Lair lair) {
        ServerLevel level = ping.level();
        Vec3 from = ping.origin();
        if (!isAsleepIn(level, lair) || !isOverIt(level, (int) Math.floor(from.y))) {
            return;
        }
        Vec3 to = roof(lair).subtract(from);
        if (to.horizontalDistance() > GreatListenerTuning.DEFAULT.call().answers()) {
            return;
        }
        Vec3 at = to.length() < ANSWER_AT ? roof(lair) : from.add(to.normalize().scale(ANSWER_AT));
        for (Entity rider : ping.pod().getPassengers()) {
            if (rider instanceof ServerPlayer player && !isDriven(player)) {
                play(player, at, GreatListenerTuning.DEFAULT.call().soundTicks());
                if (ReadMarks.isReadable(player) && !ReadMarks.isRead(player, FIRST_MARK)) {
                    ReadMarks.mark(player, FIRST_MARK);
                    player.sendSystemMessage(way("call_first", BlockPos.containing(from), lair));
                } else {
                    GreatListenerFight.tell(player, way("call", BlockPos.containing(from), lair));
                }
            }
        }
    }

    /** One second of {@code lair}: whoever is near it hears it, and a charter with somebody in it has found it. */
    // test-seam: a test has a lair of its own, which is no world's
    public static void hum(ServerLevel level, LairData.Lair lair) {
        if (!level.dimension().equals(lair.middle().dimension())) {
            return;
        }
        MinecraftServer server = level.getServer();
        GreatListenerTuning tuning = GreatListenerTuning.DEFAULT;
        for (ServerPlayer player : level.players()) {
            if (BossCrew.fights(player) && Lairs.isIn(lair, player.position())) {
                Charters.readableCharterOf(server, player.getUUID())
                        .ifPresent(charter -> LairData.find(server, charter.id()));
            }
            if (isAsleepIn(level, lair)
                    && player.position().closerThan(roof(lair), tuning.call().near())
                    && !isDriven(player)) {
                play(
                        player,
                        roof(lair),
                        tuning.call().soundTicks() + tuning.call().restTicks());
            }
        }
    }

    private static boolean isAsleepIn(ServerLevel level, LairData.Lair lair) {
        return level.dimension().equals(lair.middle().dimension()) && !GreatListener.isAwake(level, lair);
    }

    /** Whether row {@code y} is of the Geode Fields or the Halls. It does not answer from over the wells under them. */
    private static boolean isOverIt(ServerLevel level, int y) {
        return LayerChain.layerAt(level, y)
                .filter(band -> band.layer() == Lairs.LAYER && Zones.index(band, y) <= Lairs.HALLS)
                .isPresent();
    }

    /** Whether the charter of {@code player} has driven it off. */
    static boolean isDriven(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        return Charters.readableCharterOf(server, player.getUUID())
                .map(Charter::id)
                .filter(charter -> GreatListenerData.of(server, charter).isBeaten())
                .isPresent();
    }

    private static Vec3 roof(LairData.Lair lair) {
        return Vec3.atCenterOf(lair.middle().pos())
                .add(0, GreatListenerTuning.DEFAULT.lair().height() / 2.0, 0);
    }

    /** Line {@code name} about {@code lair}, with how many metres across of {@code from} it is, and which way. */
    static Component way(String name, BlockPos from, LairData.Lair lair) {
        int dx = lair.middle().pos().getX() - from.getX();
        int dz = lair.middle().pos().getZ() - from.getZ();
        String point = WreckLocator.Reading.compassPoint(dx, dz).toLowerCase(Locale.ROOT);
        return Component.translatable(
                "creature.deepcharter.great_listener_" + name,
                Math.round(Math.hypot(dx, dz)),
                Component.translatable("hud.deepcharter.wreck_locator.point." + point));
    }

    /** Plays it at {@code at} for {@code player}, unless they hear one already or have just heard it. */
    private static void play(ServerPlayer player, Vec3 at, int gap) {
        int now = player.level().getServer().getTickCount();
        HEARD_UNTIL.values().removeIf(until -> now >= until);
        if (HEARD_UNTIL.putIfAbsent(player.getUUID(), now + gap) == null) {
            player.connection.send(new ClientboundSoundPacket(
                    BuiltInRegistries.SOUND_EVENT.wrapAsHolder(DeepSound.CREATURE_GREAT_LISTENER_CALL.event()),
                    SoundSource.HOSTILE,
                    at.x,
                    at.y,
                    at.z,
                    1f,
                    1f,
                    player.getRandom().nextLong()));
        }
    }
}
