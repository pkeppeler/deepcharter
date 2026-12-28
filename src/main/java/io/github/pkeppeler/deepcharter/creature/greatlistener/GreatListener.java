package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.boss.BossCrew;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.boss.BossRefusals;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.repair.LooseCharges;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The Great Listener (#929, CREATURES.md section 6): a Listener the size of a cathedral, hung from the roof of the
 * Singing Halls over the floor it has grown, which guards the Nervium.
 */
public final class GreatListener {
    private static final BossRefusals REFUSALS = new BossRefusals();

    /** Where it is awake: a world has one lair, but a test has its own. Server thread only. */
    private static final Map<ResourceKey<Level>, List<GreatListenerFight>> AWAKE = new HashMap<>();

    private GreatListener() {}

    public static void init() {
        Lairs.init();
        GreatListenerCall.init();
        GreatListenerSigns.init();
        ServerLifecycleEvents.SERVER_STARTED.register(GreatListener::wakeAgain);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> AWAKE.clear());
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            for (GreatListenerFight fight : List.copyOf(awake(level))) {
                if (!fight.tick(level)) {
                    end(level, fight);
                }
            }
        });
        PodDrill.CUTTING.register((pod, level, crystal) -> {
            if (crystal) {
                hears(level, pod.position());
            }
        });
        PodCharge.BLASTED.register((level, volume, gas) -> {
            if (!gas) {
                Vec3 at = volume.getCenter();
                near(level, at).ifPresent(fight -> fight.blasted(level, at));
                hears(level, at);
            }
        });
        // Asleep too: what looks like solid ground lies over a well.
        PodCharge.SPARES.register((level, at) -> Stream.concat(
                        LairData.lair(level.getServer()).stream(),
                        awake(level).stream().map(GreatListenerFight::lair))
                .anyMatch(lair -> lair.middle().dimension().equals(level.dimension()) && Lairs.isFloor(lair, at)));
        ServerLifecycleEvents.SERVER_STOPPING.register(GreatListener::settle);
        Listeners.keepAsleep((level, at) -> near(level, at).isPresent());
        DrawSources.BANG.register((level, at) -> near(level, at).ifPresent(GreatListenerFight::report));
        ThrownKitEntity.LANDED.register(
                (level, at, by, explosive) -> awake(level).forEach(fight -> fight.landed(at, by, explosive)));
        LooseCharges.IN_HAND.register(GreatListener::plant);
        PodSonarBurst.VAIN.register(pod -> pod.level() instanceof ServerLevel level
                ? near(level, pod.position()).flatMap(GreatListenerFight::whyNoBurst)
                : Optional.empty());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> tellOver(handler.getPlayer()));
        PodSonarBurst.BURST.register(burst -> near(burst.level(), burst.origin())
                .filter(GreatListenerFight::stun)
                .map(fight -> 1)
                .orElse(0));
        SonarEvents.COLLECT.register((ping, sink) -> awake(ping.level()).stream()
                .flatMap(fight -> fight.nodes().stream())
                .filter(node -> node.closerThan(ping.origin(), ping.rangeBlocks()))
                .forEach(node -> sink.add(SonarKind.ORE, BlockPos.containing(node))));
    }

    /** Tells {@code player}, who comes into the game, that their charter has driven it off, unless they know. */
    // test-seam: a test has nobody log in three times over
    public static void tellOver(ServerPlayer player) {
        GreatListenerFight.tellOver(player, "gone");
    }

    private static List<GreatListenerFight> awake(ServerLevel level) {
        return AWAKE.getOrDefault(level.dimension(), List.of());
    }

    private static Optional<GreatListenerFight> near(ServerLevel level, Vec3 at) {
        return awake(level).stream().filter(fight -> fight.covers(at)).findFirst();
    }

    /** The server stops: a charge that burns on a node counts. */
    // test-seam: a server stops only once in a run
    public static void settle(MinecraftServer server) {
        AWAKE.values().forEach(fights -> fights.forEach(fight -> fight.settle(server)));
    }

    /** Where it was awake when the server stopped it is awake again. */
    // test-seam: a server starts only once in a run
    public static void wakeAgain(MinecraftServer server) {
        LairData.lair(server)
                .filter(lair -> GreatListenerData.awake(server).contains(lair.middle()))
                .ifPresent(lair -> {
                    ServerLevel level = server.getLevel(lair.middle().dimension());
                    if (level != null) {
                        rouse(level, lair);
                    }
                });
    }

    /** Wakes it in {@code lair}, unless it is awake there. */
    // test-seam: a test wakes it in a lair of its own, which is no world's
    public static boolean wake(ServerLevel level, LairData.Lair lair) {
        boolean wakes = rouse(level, lair);
        if (wakes) {
            GreatListenerData.setAwake(level.getServer(), lair.middle(), true);
            DeepCharter.LOGGER.info(
                    "The Great Listener wakes at {}", lair.middle().pos().toShortString());
        }
        return wakes;
    }

    /** As a server that starts finds it: awake, with nothing yet done. */
    // test-seam: a server starts only once in a run
    public static boolean rouse(ServerLevel level, LairData.Lair lair) {
        List<GreatListenerFight> fights = AWAKE.computeIfAbsent(level.dimension(), key -> new ArrayList<>());
        if (fights.stream().anyMatch(fight -> fight.lair().equals(lair))) {
            return false;
        }
        fights.add(new GreatListenerFight(lair));
        return true;
    }

    /** Forgets it in {@code lair} as a server that stops does: it stays saved as awake. */
    // test-seam: a server stops only once in a run
    public static void forget(ServerLevel level, LairData.Lair lair) {
        AWAKE.getOrDefault(level.dimension(), new ArrayList<>())
                .removeIf(fight -> fight.lair().equals(lair));
    }

    private static void end(ServerLevel level, GreatListenerFight fight) {
        forget(level, fight.lair());
        GreatListenerData.setAwake(level.getServer(), fight.lair().middle(), false);
    }

    /** The nodes of {@code lair} that would take a charge now. */
    // test-seam: the tests play by what a crew sees, the lit nodes
    public static List<Vec3> openNodes(ServerLevel level, LairData.Lair lair) {
        return of(level, lair).map(GreatListenerFight::openNodes).orElse(List.of());
    }

    /** The places in {@code lair} over which a leg hangs. */
    // test-seam: as the nodes: a crew sees the dust fall there
    public static List<Vec3> struckNext(ServerLevel level, LairData.Lair lair) {
        return of(level, lair).map(GreatListenerFight::struckNext).orElse(List.of());
    }

    /** How many of its legs in {@code lair} are folded. */
    // test-seam: as the nodes
    public static int folded(ServerLevel level, LairData.Lair lair) {
        return of(level, lair).map(GreatListenerFight::folded).orElse(0);
    }

    static boolean isAwake(ServerLevel level, LairData.Lair lair) {
        return of(level, lair).isPresent();
    }

    private static Optional<GreatListenerFight> of(ServerLevel level, LairData.Lair lair) {
        return awake(level).stream().filter(fight -> fight.lair().equals(lair)).findFirst();
    }

    /** A drill in crystal or a charge at {@code at} is loud enough to wake it, once for each charter. */
    private static void hears(ServerLevel level, Vec3 at) {
        MinecraftServer server = level.getServer();
        LairData.lair(server)
                .filter(lair -> lair.middle().dimension().equals(level.dimension())
                        && Vec3.atCenterOf(lair.middle().pos())
                                .closerThan(
                                        at, GreatListenerTuning.DEFAULT.legs().wakeBlocks()))
                .ifPresent(lair -> hears(level, lair, at));
    }

    /** As {@link #hears(ServerLevel, Vec3)}, in {@code lair}: the charters of those round the noise have made it. */
    // test-seam: a test has a lair of its own, which is no world's
    public static void hears(ServerLevel level, LairData.Lair lair, Vec3 at) {
        MinecraftServer server = level.getServer();
        for (ServerPlayer player : level.players()) {
            if (!BossCrew.fights(player)
                    || !player.position()
                            .closerThan(at, GreatListenerTuning.DEFAULT.legs().arenaBlocks())) {
                continue;
            }
            Charters.readableCharterOf(server, player.getUUID())
                    .map(Charter::id)
                    .ifPresent(charter -> {
                        BossData.Record record = GreatListenerData.of(server, charter);
                        // Heard only where it woke: awake already, it has not come for this charter's noise.
                        if (!record.heard() && !record.isBeaten() && wake(level, lair)) {
                            GreatListenerData.update(server, charter, was -> new BossData.Record(was.driven(), true));
                            level.players().stream()
                                    .filter(other -> BossCrew.fights(other)
                                            && !GreatListenerCall.isDriven(other)
                                            && other.position()
                                                    .closerThan(
                                                            at,
                                                            GreatListenerTuning.DEFAULT
                                                                    .legs()
                                                                    .arenaBlocks()))
                                    .filter(other ->
                                            near(level, other.position()).isEmpty())
                                    .forEach(other -> other.sendSystemMessage(
                                            GreatListenerCall.way("heard", other.blockPosition(), lair)));
                        }
                    });
        }
    }

    /** A charge in the hand of {@code player}, who may be before a node. */
    private static LooseCharges.InHand.Does plant(ServerPlayer player) {
        for (GreatListenerFight fight : awake(player.level())) {
            GreatListenerFight.Planted planted = fight.plant(player);
            if (planted != GreatListenerFight.Planted.NONE) {
                return planted == GreatListenerFight.Planted.SET
                        ? LooseCharges.InHand.Does.TAKES
                        : LooseCharges.InHand.Does.REFUSES;
            }
        }
        return LooseCharges.InHand.Does.NOTHING;
    }

    /**
     * Whether the Nervium is not yet {@code taker}'s to take: their charter has not driven it off. Asking wakes it, and
     * tells them why. Nobody without a charter can take it, and it does not wake for them.
     */
    public static boolean guards(ServerPlayer taker) {
        ServerLevel level = taker.level();
        MinecraftServer server = level.getServer();
        Optional<CharterId> charter =
                Charters.readableCharterOf(server, taker.getUUID()).map(Charter::id);
        if (taker.isCreative()
                || charter.filter(id -> GreatListenerData.of(server, id).isBeaten())
                        .isPresent()) {
            return false;
        }
        if (charter.isEmpty()) {
            REFUSALS.tell(taker, Component.translatable("creature.deepcharter.great_listener_no_charter"));
            return true;
        }
        LairData.lair(server)
                .filter(lair -> lair.middle().dimension().equals(level.dimension())
                        && Vec3.atCenterOf(lair.middle().pos())
                                .closerThan(
                                        taker.position(),
                                        GreatListenerTuning.DEFAULT.legs().arenaBlocks()))
                .ifPresent(lair -> wake(level, lair));
        boolean leaves = near(level, taker.position())
                .filter(GreatListenerFight::isLeaving)
                .isPresent();
        REFUSALS.tell(
                taker,
                Component.translatable(
                        leaves
                                ? "creature.deepcharter.great_listener_leaving"
                                : "creature.deepcharter.great_listener_guards"));
        return true;
    }
}
