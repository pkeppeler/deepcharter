package io.github.pkeppeler.deepcharter.creature.undertow;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodHolds;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Undertow (#922, CREATURES.md section 6): the shape in the Basin's water, which guards the Lymphium. It has no
 * entity and no blocks: it is where {@link UndertowFight} says it is, a navigator's ping shows it, and its current and
 * its coils are all that touches a pod.
 *
 * <p>Two things wake it. A charter's first drilling of the Basin's crust does, once ever, so that crossing the breach
 * is no toll; and a hand on the Lymphium does, until that charter has driven it down ({@link #guards}). A lair that is
 * awake is saved ({@link UndertowData}), so a restart finds it awake.
 */
public final class Undertow {
    /** The layer and the zone it lies in: the Basin. */
    public static final int LAYER = 4;

    public static final int ZONE = 3;

    /** The lairs awake in each level. Server thread only. */
    private static final Map<ResourceKey<Level>, List<UndertowFight>> AWAKE = new HashMap<>();

    /** Ticks between two refusals in the same words. */
    private static final int REFUSAL_TICKS = 60;

    private record Refusal(Component why, long at) {}

    /** What each person was last told of what it guards. Server thread only. */
    private static final Map<ServerPlayer, Refusal> REFUSED =
            new MapMaker().weakKeys().makeMap();

    private Undertow() {}

    public static void init() {
        UndertowSigns.init();
        ServerLifecycleEvents.SERVER_STARTED.register(Undertow::wakeAgain);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> AWAKE.clear());
        ServerTickEvents.END_LEVEL_TICK.register(Undertow::tick);
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, Undertow::hearTheBreach);
        PodListening.VOICES.register(level ->
                awake(level).stream().flatMap(fight -> fight.voice().stream()).toList());
        PodCharge.BLASTED.register((level, volume, gas) -> blasted(level, volume));
        PodHolds.register("the Undertow's coils", pod -> coils(pod) > 0);
        SonarEvents.COLLECT.register(Undertow::echo);
        SonarEvents.PINGED.register(Undertow::picture);
    }

    /** Records that {@code charter} has driven it down, for a world started past that (#2624): it is done with it. */
    public static void alreadyDriven(MinecraftServer server, CharterId charter) {
        UndertowData.update(server, charter, was -> new UndertowData.Record(1, true));
    }

    /** Whether {@code y} of {@code level} is in the Basin. */
    static boolean inBasin(Level level, int y) {
        return Zones.of(level, y)
                .filter(zone -> zone.layer() == LAYER && zone.index() == ZONE)
                .isPresent();
    }

    private static List<UndertowFight> awake(ServerLevel level) {
        return AWAKE.getOrDefault(level.dimension(), List.of());
    }

    /** The lair whose waters {@code at} is in, the nearest where two meet. */
    static Optional<UndertowFight> near(ServerLevel level, Vec3 at) {
        return awake(level).stream()
                .filter(fight -> fight.covers(level, at))
                .min(Comparator.comparingDouble(fight -> fight.lair().distToCenterSqr(at)));
    }

    /** The lairs that were awake when the server stopped are awake again. */
    // test-seam: a test stops one lair as a server does and wakes it so again
    public static void wakeAgain(MinecraftServer server) {
        for (GlobalPos lair : UndertowData.awake(server)) {
            ServerLevel level = server.getLevel(lair.dimension());
            if (level != null && near(level, Vec3.atCenterOf(lair.pos())).isEmpty()) {
                rouse(level, lair.pos());
            }
        }
    }

    /**
     * Wakes it at {@code at}, unless it is awake so near that the two would share water: it is one creature, and a pod
     * between two lairs would be in both.
     */
    // test-seam: the tests of the fight wake it without a crew's hand on what it guards
    public static void wake(ServerLevel level, BlockPos at) {
        double apart = 2 * UndertowTuning.DEFAULT.lairBlocks();
        boolean taken = awake(level).stream()
                .anyMatch(fight -> Mth.square(fight.lair().getX() - at.getX())
                                + Mth.square(fight.lair().getZ() - at.getZ())
                        < apart * apart);
        if (!taken && rouse(level, at)) {
            UndertowData.setAwake(level.getServer(), GlobalPos.of(level.dimension(), at), true);
            DeepCharter.LOGGER.info(
                    "The Undertow wakes at {} in {}", at, level.dimension().identifier());
        }
    }

    private static boolean rouse(ServerLevel level, BlockPos at) {
        Optional<LayerChain.Band> band = LayerChain.layerAt(level, at.getY()).filter(layer -> layer.layer() == LAYER);
        if (band.isEmpty()) {
            return false;
        }
        UndertowFight fight = new UndertowFight(level, at.immutable(), Zones.span(band.get(), ZONE));
        AWAKE.computeIfAbsent(level.dimension(), key -> new ArrayList<>()).add(fight);
        UndertowSound.stir(level, Vec3.atCenterOf(at));
        return true;
    }

    /** One tick of every lair of {@code level}. */
    private static void tick(ServerLevel level) {
        for (UndertowFight fight : List.copyOf(awake(level))) {
            tick(level, fight);
        }
    }

    private static void tick(ServerLevel level, UndertowFight fight) {
        if (!fight.tick(level)) {
            end(level, fight);
        }
    }

    /** One tick of the lair near {@code at}, and of no other. */
    // test-seam: a test measures what it costs
    public static void tick(ServerLevel level, Vec3 at) {
        near(level, at).ifPresent(fight -> tick(level, fight));
    }

    /** Forgets the lair near {@code at} as a server that stops does: it stays saved as awake. */
    // test-seam: a server stops only once in a run
    public static void forget(ServerLevel level, Vec3 at) {
        near(level, at).ifPresent(fight -> drop(level, fight));
    }

    /**
     * A pod drills at the Basin's crust: that is loud enough to wake it, once for each charter. The bore keeps the pod
     * from all it does, so a crew always gets through.
     */
    private static void hearTheBreach(PodEntity pod) {
        if (!pod.drilling()
                || pod.drillDirection() != Direction.DOWN
                || !(pod.level() instanceof ServerLevel level)
                || !inBasin(level, pod.getBlockY())
                || !level.getBlockState(pod.blockPosition().below()).is(LayerBlocks.BREACH_CRUST)
                || !(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return;
        }
        MinecraftServer server = level.getServer();
        Charters.readableCharterOf(server, pilot.getUUID()).map(Charter::id).ifPresent(charter -> {
            UndertowData.Record record = UndertowData.of(server, charter);
            if (!record.heard() && !record.isBeaten()) {
                wake(level, pod.blockPosition());
                // Heard only where it came: awake a little way off, it has not heard this charter's drill.
                if (stirsRound(pod)) {
                    UndertowData.update(server, charter, was -> new UndertowData.Record(was.driven(), true));
                }
            }
        });
    }

    /**
     * Whether what lies at {@code at} is not yet {@code taker}'s to take: their charter has not driven the Undertow
     * down. Asking wakes it there and tells them why; where it is awake a little way off, that is where they must go,
     * and while one goes down it is said to, and the next to ask wakes it anew.
     * Nobody without a charter can take it, and it does not wake for them. What lies in the Basin and gates the upgrade
     * ladder asks this before it is broken or picked up.
     */
    public static boolean guards(ServerPlayer taker, BlockPos at) {
        ServerLevel level = taker.level();
        MinecraftServer server = level.getServer();
        Optional<CharterId> charter =
                Charters.readableCharterOf(server, taker.getUUID()).map(Charter::id);
        if (taker.isCreative()
                || !inBasin(level, at.getY())
                || charter.filter(id -> UndertowData.of(server, id).isBeaten()).isPresent()) {
            return false;
        }
        if (charter.isEmpty()) {
            refuse(taker, Component.translatable("creature.deepcharter.undertow_no_charter"));
            return true;
        }
        wake(level, at);
        UndertowFight fight = awake(level).stream()
                .min(Comparator.comparingDouble(one -> one.lair().distSqr(at)))
                .orElseThrow();
        if (fight.isSinking()) {
            refuse(taker, Component.translatable("creature.deepcharter.undertow_sinking"));
            return true;
        }
        if (near(level, Vec3.atCenterOf(at)).isEmpty()) {
            refuse(taker, elsewhere(at, fight.lair()));
            return true;
        }
        int pressure = DepthRatings.forLayer(LAYER).orElseThrow().of(RatingAxis.PRESSURE);
        refuse(
                taker,
                Component.translatable(
                        "creature.deepcharter.undertow_guards", PodWaterTuning.DEFAULT.tierSealing(pressure)));
        return true;
    }

    /**
     * Tells {@code taker} why in the chat, since the fight that this wakes writes its warning on the action bar a tick
     * later. Not the same again within {@link #REFUSAL_TICKS}: a held button asks often.
     */
    private static void refuse(ServerPlayer taker, Component why) {
        long now = taker.level().getGameTime();
        Refusal last = REFUSED.get(taker);
        if (last == null || !last.why().equals(why) || now - last.at() >= REFUSAL_TICKS) {
            REFUSED.put(taker, new Refusal(why, now));
            taker.sendSystemMessage(why);
        }
    }

    /** That it is awake at {@code lair}, as far and the way that is from {@code from}. */
    private static Component elsewhere(BlockPos from, BlockPos lair) {
        int dx = lair.getX() - from.getX();
        int dz = lair.getZ() - from.getZ();
        String point = WreckLocator.Reading.compassPoint(dx, dz).toLowerCase(Locale.ROOT);
        return Component.translatable(
                "creature.deepcharter.undertow_elsewhere",
                Math.round(Math.hypot(dx, dz)),
                Component.translatable("hud.deepcharter.wreck_locator.point." + point));
    }

    /** The coils it has round {@code pod}; 0 for a pod it does not hold. Either side. */
    public static int coils(PodEntity pod) {
        return UndertowSigns.of(pod).coils();
    }

    /** Server only: the operator's arm takes one coil off {@code pod}. False when there is none. */
    public static boolean pry(PodEntity pod) {
        return pod.level() instanceof ServerLevel level && awake(level).stream().anyMatch(fight -> fight.pry(pod));
    }

    /**
     * Whether {@code one} is in the waters of a lair that is awake. One danger at a time: nothing else of the layer's
     * comes to a drill there, which a crew in its coils has to use.
     */
    public static boolean stirsRound(Entity one) {
        return one.level() instanceof ServerLevel level
                && near(level, one.position()).isPresent();
    }

    /** A charge has gone off in {@code volume}: it hurts it where its body is near. */
    private static void blasted(ServerLevel level, AABB volume) {
        for (UndertowFight fight : List.copyOf(awake(level))) {
            if (fight.struckBy(level, volume)) {
                return;
            }
        }
    }

    /**
     * What a ping returns of it, and the navigator marks: one contact that moved, where its body is nearest, or the
     * floor under its mouth while it lies still. A charge that lands there does the most good, and a flat shot at the
     * mouth itself flies past.
     */
    private static void echo(SonarPing ping, SonarEvents.Sink sink) {
        for (UndertowFight fight : awake(ping.level())) {
            Vec3 from = ping.origin();
            Vec3 shown = fight.floorUnderMouth().orElseGet(() -> fight.body().nearest(from));
            if (shown.distanceTo(from) <= ping.rangeBlocks()) {
                sink.add(SonarKind.MOVED, BlockPos.containing(shown));
            }
        }
    }

    /** The scope draws the body itself: the parts of it in range, over those of the ping before. */
    private static void picture(SonarPing ping) {
        PodEntity pod = ping.pod();
        UndertowSigns.Picture before = UndertowSigns.picture(pod);
        List<UndertowSigns.Part> seen = new ArrayList<>();
        Optional<Vec3> mouth = Optional.empty();
        for (UndertowFight fight : awake(ping.level())) {
            List<UndertowSigns.Part> parts = fight.seenFrom(ping.origin(), ping.rangeBlocks());
            seen.addAll(parts);
            if (!parts.isEmpty() && mouth.isEmpty()) {
                mouth = fight.mouth();
            }
        }
        if (seen.isEmpty() && before.body().isEmpty() && before.before().isEmpty()) {
            return;
        }
        long now = ping.level().getGameTime();
        // A picture older than its echoes would last on the scope is no ghost of anything.
        boolean fresh = now - before.at() <= 2L * SonarTuning.DEFAULT.lifetimeTicks();
        pod.setAttached(
                UndertowSigns.PICTURE,
                Versioned.of(new UndertowSigns.Picture(now, seen, fresh ? before.body() : List.of(), mouth)));
    }

    /** Its middle line where it is awake near {@code at}, head first; empty where it sleeps. */
    // test-seam: nothing else shows where it is, and the tests hold what a ping shows to it
    public static List<Vec3> body(ServerLevel level, Vec3 at) {
        return near(level, at).map(fight -> fight.body().points()).orElse(List.of());
    }

    /** Where it draws from near {@code at}, while it lies still. */
    // test-seam: as for the body
    public static Optional<Vec3> mouth(ServerLevel level, Vec3 at) {
        return near(level, at).flatMap(UndertowFight::mouth);
    }

    /** Puts it to sleep near {@code at}. */
    // test-seam: a test leaves its hall to the next with the water still
    public static void sleep(ServerLevel level, Vec3 at) {
        near(level, at).ifPresent(fight -> end(level, fight));
    }

    private static void drop(ServerLevel level, UndertowFight fight) {
        fight.vanish();
        AWAKE.getOrDefault(level.dimension(), new ArrayList<>()).remove(fight);
    }

    private static void end(ServerLevel level, UndertowFight fight) {
        drop(level, fight);
        UndertowData.setAwake(level.getServer(), GlobalPos.of(level.dimension(), fight.lair()), false);
    }
}
