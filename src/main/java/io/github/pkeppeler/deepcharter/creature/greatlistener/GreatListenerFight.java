package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.boss.BossBlows;
import io.github.pkeppeler.deepcharter.creature.boss.BossCrew;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.listener.Rings;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.suit.OnFoot;
import io.github.pkeppeler.deepcharter.suit.SuitTicker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Great Listener awake in its lair (#929). Noise brings its four legs down, and quiet lifts them. It strikes the
 * place that rang and never a person: it cannot hear feet. So a pod is loud bait while whoever is on foot sets charges
 * by hand on the lit nodes at its feet, and every blast rings too.
 *
 * <p>How far each charter has driven it off is the world's ({@link GreatListenerData}). What it is doing is in memory:
 * a lair that is loaded again starts with the warning.
 */
final class GreatListenerFight {
    private static final int TICKS_PER_SECOND = 20;
    /** Ticks for which what rang once is gone to, so that one that ends between two strikes is not missed. */
    private static final int REMEMBERED_TICKS = 100;

    private static final Identifier FIRST_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_great_listener");
    private static final Identifier OVER_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/great_listener_over");
    private static final ResourceKey<DamageType> STRIKES = ResourceKey.create(
            Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "great_listener"));

    private enum Phase {
        /** It has woken, and does nothing yet. */
        WARNS,
        LISTENS,
        /** It is driven off, and draws up into the roof. */
        LEAVES
    }

    /** What came of a hand with a charge on a node. */
    enum Planted {
        /** There is no node before the hand. */
        NONE,
        SET,
        REFUSED
    }

    /** One of its legs, by where its foot stands. */
    private static final class Leg {
        final BlockPos stand;
        final Vec3 foot;
        /** Where it hangs over, about to strike; null while it does not. */
        @Nullable
        Vec3 over;

        /** Ticks until it strikes there. */
        int lifts;
        /** Ticks until its foot is home after a strike. */
        int away;
        /** Ticks until it stands again: folded, and for the last {@code riseTicks} of them on its way up. */
        int folded;
        /** Ticks that its node stays shut. */
        int shut;
        /** Whether it is a working pod that shuts it, for as long as it works there. */
        boolean pod;
        /** Ticks until the charge on its node goes off; 0 for none. */
        int fuse;
        /** Whose charge that is. */
        Optional<CharterId> setter = Optional.empty();

        Leg(BlockPos foot) {
            this.stand = foot;
            this.foot = Vec3.atBottomCenterOf(foot);
        }

        Vec3 node() {
            return foot.add(0, GreatListenerTuning.DEFAULT.legs().nodeUp(), 0);
        }

        boolean stands() {
            return folded == 0 && over == null && away == 0;
        }
    }

    private record Noise(Vec3 at, long until) {}

    /** A pod that a strike throws aside, and for how many more ticks. */
    private record Shoved(PodEntity pod, Vec3 by, int ticks) {}

    private final LairData.Lair lair;
    private final Vec3 middle;
    private final List<Leg> legs;
    private Phase phase = Phase.WARNS;
    /** Ticks since this phase began. */
    private int since;
    /** How far its legs are down, in ticks of {@code downTicks}. */
    private int down;
    /** Ticks since it heard anything. */
    private int quiet;
    /** Ticks until a leg may lift to strike. */
    private int rest;
    /** Ticks that a sonar burst still holds it. */
    private int stunned;
    /** Ticks with nobody there. */
    private int empty;
    /** Rounds of strikes since it woke, so that of several noises none is left out. */
    private int rounds;
    /** Whether the last thing that rang was a decoy, which it has broken. */
    private boolean broken;
    /** Rounds until its nodes open again: a blow shuts them all. */
    private int tight;

    /** What rang once, for a little longer than it did. */
    private final List<Noise> rang = new ArrayList<>();
    /** Strikes that each decoy has had. */
    private final Map<Vec3, Integer> decoys = new HashMap<>();

    /** The game time at which each pod with someone aboard, and each person on foot, was last there. */
    private final Map<UUID, Long> pods = new HashMap<>();

    private final Map<UUID, Long> people = new HashMap<>();
    private final Map<UUID, Vec3> before = new HashMap<>();
    private List<Shoved> shoved = List.of();
    private final BossBlows blows = new BossBlows(GreatListenerData::in);
    /** What its body shows of all this. */
    private GreatListenerPose pose;

    GreatListenerFight(LairData.Lair lair) {
        this.lair = lair;
        this.middle = Vec3.atBottomCenterOf(lair.middle().pos());
        this.legs = lair.feet().stream().map(Leg::new).toList();
        this.pose = GreatListenerPose.asleep(lair);
    }

    LairData.Lair lair() {
        return lair;
    }

    boolean isLeaving() {
        return phase == Phase.LEAVES;
    }

    /** Whether {@code at} is where it hears and strikes. */
    boolean covers(Vec3 at) {
        GreatListenerTuning tuning = GreatListenerTuning.DEFAULT;
        return Math.hypot(at.x - middle.x, at.z - middle.z) <= tuning.legs().arenaBlocks()
                && at.y >= middle.y - tuning.legs().shutBlocks()
                && at.y <= middle.y + tuning.lair().height();
    }

    private List<ServerPlayer> crew(ServerLevel level) {
        return level.players().stream()
                .filter(player -> BossCrew.fights(player) && covers(player.position()))
                .toList();
    }

    /** One tick. False once it is over: it is driven off, or has slept. */
    boolean tick(ServerLevel level) {
        boolean goesOn = goOn(level);
        // With nobody there its legs stand still, and so does what it shows.
        if (empty < GreatListenerTuning.DEFAULT.legs().emptyTicks()) {
            pose = shown(level);
        }
        return goesOn;
    }

    private boolean goOn(ServerLevel level) {
        GreatListenerTuning tuning = GreatListenerTuning.DEFAULT;
        if (phase == Phase.LEAVES) {
            return ++since < tuning.will().leaveTicks();
        }
        List<ServerPlayer> crew = crew(level);
        if (!burn(level)) {
            return true;
        }
        if (crew.isEmpty()) {
            if (++empty >= tuning.will().sleepTicks()) {
                return false;
            }
            // Whoever is out for a moment finds it as it was. What rings meanwhile it still strikes.
            if (phase == Phase.LISTENS && empty < tuning.legs().emptyTicks()) {
                listen(level, crew);
                since++;
            }
            return true;
        }
        if (empty >= tuning.legs().emptyTicks()) {
            // They have come back, or the server has: it warns again before it does anything.
            begin(Phase.WARNS);
        }
        empty = 0;
        count(level, crew);
        teach(level, crew);
        if (phase == Phase.WARNS) {
            if (since == 0) {
                GreatListenerSound.wake(level, middle.add(0, tuning.lair().height() / 2.0, 0));
            }
            if (since % TICKS_PER_SECOND == 0) {
                Component line = Component.translatable(
                        "creature.deepcharter.great_listener_warns",
                        Math.ceilDiv(tuning.legs().warnTicks() - since, TICKS_PER_SECOND));
                // In the chat a countdown is once enough.
                int left = since;
                crew.stream()
                        .filter(player -> left == 0 || !isOverruled(player))
                        .forEach(player -> tell(player, line));
            }
            if (++since >= tuning.legs().warnTicks()) {
                begin(Phase.LISTENS);
            }
            return true;
        }
        listen(level, crew);
        since++;
        return true;
    }

    private void begin(Phase next) {
        phase = next;
        since = 0;
        down = 0;
        // It has heard nothing yet, or its legs would come down on a crew that keeps still.
        quiet = GreatListenerTuning.DEFAULT.legs().quietTicks();
        rest = 0;
        stunned = 0;
        rang.clear();
        for (Leg leg : legs) {
            leg.over = null;
            leg.lifts = 0;
            leg.away = 0;
            leg.shut = 0;
            leg.pod = false;
        }
    }

    private void listen(ServerLevel level, List<ServerPlayer> crew) {
        List<PodEntity> working = BossCrew.aboard(crew)
                .filter(pod -> BossCrew.isMinded(pod) && isWorking(pod))
                .toList();
        BossCrew.aboard(crew).forEach(pod -> before.put(pod.getUUID(), pod.position()));
        List<Vec3> noises = noises(level, working);
        quiet = noises.isEmpty() ? quiet + 1 : 0;
        tendLegs(level, working);
        carry(level);
        if (stunned == GreatListenerTuning.DEFAULT.will().stunTicks()) {
            // A tick after the burst: its navigator reads at once how far it reaches, and this in place of that.
            Component held = Component.translatable(
                    "creature.deepcharter.great_listener_held", Math.ceilDiv(stunned, TICKS_PER_SECOND));
            crew.forEach(player -> tell(player, held));
        }
        if (stunned > 0) {
            stunned--;
        } else {
            // A decoy that broke has brought the quiet, unless something rang since.
            broken &= noises.isEmpty();
            lowerOrLift(level, crew);
            strikes(level, crew, noises);
        }
    }

    /** One tick of each leg's fold and of its shut node, which a pod of {@code working} near it shuts again. */
    private void tendLegs(ServerLevel level, List<PodEntity> working) {
        GreatListenerTuning.Legs tuning = GreatListenerTuning.DEFAULT.legs();
        for (Leg leg : legs) {
            leg.away = Math.max(0, leg.away - 1);
            leg.folded = Math.max(0, leg.folded - 1);
            if (leg.folded == tuning.riseTicks()) {
                GreatListenerSound.rise(level, leg.foot);
            }
            leg.shut = Math.max(0, leg.shut - 1);
            leg.pod &= leg.shut > 0;
            if (working.stream().anyMatch(pod -> leg.foot.closerThan(pod.position(), tuning.shutBlocks()))) {
                leg.shut = tuning.shutTicks();
                leg.pod = true;
            }
        }
    }

    /** Noise brings its legs down a tick further, and quiet lifts them. */
    private void lowerOrLift(ServerLevel level, List<ServerPlayer> crew) {
        GreatListenerTuning.Legs tuning = GreatListenerTuning.DEFAULT.legs();
        boolean wasDown = isDown();
        down = quiet < tuning.quietTicks() ? Math.min(tuning.downTicks(), down + 1) : Math.max(0, down - 1);
        if (isDown() && !wasDown) {
            GreatListenerSound.stand(level, middle);
        }
        if (wasDown && !isDown()) {
            GreatListenerSound.draw(level, middle);
            Component why = broken
                    ? Component.translatable(
                            "creature.deepcharter.great_listener_quiet_decoy",
                            GreatListenerTuning.DEFAULT.strike().decoy())
                    : line("quiet");
            crew.forEach(player -> tell(player, why));
        }
    }

    /** Burns the charges on its nodes, whoever is there: they were told to walk away. False once it is driven off. */
    private boolean burn(ServerLevel level) {
        for (Leg leg : legs) {
            if (leg.fuse > 0 && --leg.fuse == 0) {
                blown(level, leg);
            }
        }
        return phase != Phase.LEAVES;
    }

    /** The server stops: what burns on its nodes counts now, or a blow that was paid for would be lost. */
    void settle(MinecraftServer server) {
        for (Leg leg : legs) {
            if (leg.fuse > 0 && leg.setter.isPresent()) {
                leg.fuse = 0;
                if (blows.strike(server, List.of(), leg.setter, whole()).over()) {
                    GreatListenerData.sleeps(server, lair.middle());
                }
            }
        }
    }

    private boolean isDown() {
        return down == GreatListenerTuning.DEFAULT.legs().downTicks();
    }

    /** A pod whose engine or drill works: one that flies, drives or drills. One that idles on the ground is silent. */
    private boolean isWorking(PodEntity pod) {
        Vec3 was = before.getOrDefault(pod.getUUID(), pod.position());
        return pod.drilling()
                || !pod.onGround()
                || pod.position().distanceTo(was)
                        > GreatListenerTuning.DEFAULT.legs().engineSpeed();
    }

    /**
     * What rings in the lair. While a decoy sounds there it hears nothing else, as the small ones; one that lies
     * outside, or down a well, is none to it.
     */
    private List<Vec3> noises(ServerLevel level, List<PodEntity> working) {
        Optional<Vec3> decoy = DrawSources.sounding(level).stream()
                .filter(this::covers)
                .min(Comparator.comparingDouble(middle::distanceToSqr));
        if (decoy.isPresent()) {
            return List.of(decoy.get());
        }
        long now = level.getGameTime();
        List<Vec3> noises = new ArrayList<>();
        working.forEach(pod -> noises.add(pod.position()));
        Rings.live(level).stream().map(Rings.Ring::at).filter(this::covers).forEach(at -> remember(at, now));
        rang.removeIf(noise -> noise.until() <= now);
        for (Noise noise : rang) {
            double apart = GreatListenerTuning.DEFAULT.strike().radius();
            if (noises.stream().noneMatch(other -> other.closerThan(noise.at(), apart))) {
                noises.add(noise.at());
            }
        }
        return noises;
    }

    private void remember(Vec3 at, long now) {
        rang.removeIf(noise -> noise.at().closerThan(at, 1));
        rang.add(new Noise(at, now + REMEMBERED_TICKS));
    }

    /** The legs that hang over a place come down on it, all in one round, and when none does the next lift. */
    private void strikes(ServerLevel level, List<ServerPlayer> crew, List<Vec3> noises) {
        GreatListenerTuning.Strike tuning = GreatListenerTuning.DEFAULT.strike();
        List<Leg> lifted = legs.stream().filter(leg -> leg.over != null).toList();
        if (!lifted.isEmpty()) {
            List<Vec3> places = new ArrayList<>();
            for (Leg leg : lifted) {
                if (--leg.lifts <= 0 && leg.over != null) {
                    places.add(leg.over);
                    leg.over = null;
                    leg.away = GreatListenerPose.AWAY_TICKS;
                }
            }
            if (!places.isEmpty()) {
                // Whom it hits is told of that last, and reads it, but that the nodes open is worth more to them.
                boolean opens = tight == 1;
                if (!opens) {
                    loosen(crew);
                }
                strike(level, crew, places);
                if (opens) {
                    loosen(crew);
                }
                rest = tuning.restTicks();
            }
            return;
        }
        if (rest > 0) {
            rest--;
            return;
        }
        if (!isDown() || noises.isEmpty()) {
            return;
        }
        int most = Math.clamp(BossCrew.aboard(crew).count(), 1, tuning.most());
        List<Vec3> places = new ArrayList<>();
        for (int i = 0; i < noises.size() && places.size() < most; i++) {
            Vec3 at = noises.get(Math.floorMod(rounds + i, noises.size()));
            // Two pods side by side ring at one place: neither is struck twice in a round.
            if (places.stream().noneMatch(other -> other.closerThan(at, 2 * tuning.radius()))) {
                places.add(at);
            }
        }
        for (Vec3 at : places) {
            // One with a charge on it stays: a crew's work is not carried off.
            legs.stream()
                    .filter(leg -> leg.stands() && leg.fuse == 0)
                    .min(Comparator.comparingDouble(leg -> leg.foot.distanceToSqr(at)))
                    .ifPresent(leg -> {
                        leg.over = at;
                        leg.lifts = tuning.liftTicks();
                        GreatListenerSound.lift(level, at);
                        crew.stream()
                                .filter(player -> player.position().closerThan(at, tuning.radius() + 2))
                                .forEach(player -> tell(player, line("lifts")));
                    });
        }
        rounds++;
    }

    /** A round of strikes has fallen: after enough of them its nodes open again. */
    private void loosen(List<ServerPlayer> crew) {
        if (tight > 0) {
            tight--;
            crew.forEach(player -> tell(player, tight > 0 ? tightLine() : line("opens")));
        }
    }

    private Component tightLine() {
        return tight == 1
                ? line("tight_once")
                : Component.translatable("creature.deepcharter.great_listener_tight", tight);
    }

    private void strike(ServerLevel level, List<ServerPlayer> crew, List<Vec3> places) {
        GreatListenerTuning.Strike tuning = GreatListenerTuning.DEFAULT.strike();
        for (Vec3 at : places) {
            GreatListenerSound.strike(level, at);
            double wide = tuning.radius() / 2;
            level.sendParticles(crystal(), at.x, at.y + 0.5, at.z, 80, wide, 0.5, wide, 0.2);
            rang.removeIf(noise -> noise.at().closerThan(at, tuning.radius()));
            if (DrawSources.isSounding(level, at) && decoys.merge(at, 1, Integer::sum) >= tuning.decoy()) {
                DrawSources.removeDecoy(level, at);
                decoys.remove(at);
                broken = true;
            }
        }
        List<Shoved> thrown = new ArrayList<>(shoved);
        for (PodEntity pod : BossCrew.aboard(crew).toList()) {
            under(places, pod.getBoundingBox()).ifPresent(at -> {
                thrown.add(new Shoved(pod, aside(at, pod.position()).scale(tuning.shove()), tuning.shoveTicks()));
                HullLosses.take(pod, HullCause.GREAT_LISTENER, pod.maxHull() * tuning.hullShare());
            });
        }
        shoved = thrown;
        for (ServerPlayer player : crew.stream().filter(OnFoot::is).toList()) {
            under(places, player.getBoundingBox()).ifPresent(at -> {
                DamageSource source = new DamageSource(
                        level.registryAccess()
                                .lookupOrThrow(Registries.DAMAGE_TYPE)
                                .getOrThrow(STRIKES),
                        at);
                player.hurtServer(level, source, tuning.damage());
                Vec3 by = aside(at, player.position()).scale(tuning.shove());
                player.setDeltaMovement(by.x, by.equals(Vec3.ZERO) ? 0 : 0.2, by.z);
                player.connection.send(new ClientboundSetEntityMotionPacket(player));
                if (player.isAlive()) {
                    tell(player, line("strikes_foot"));
                }
            });
        }
    }

    /** Which of {@code places} a body stands under, the first of them. */
    private static Optional<Vec3> under(List<Vec3> places, AABB body) {
        return places.stream().filter(at -> GreatListenerRing.isUnder(at, body)).findFirst();
    }

    /**
     * The way that a strike at {@code at} throws what stands at {@code from}: off the place, but towards the middle for
     * one near the edge of the floor, and nowhere for one beyond it. Past the edge are wells that nobody lives through.
     */
    Vec3 aside(Vec3 at, Vec3 from) {
        GreatListenerTuning tuning = GreatListenerTuning.DEFAULT;
        Vec3 out = new Vec3(from.x - middle.x, 0, from.z - middle.z);
        double off = out.length();
        if (off > tuning.lair().radius()) {
            return Vec3.ZERO;
        }
        if (off > tuning.lair().radius() - tuning.strike().rimBlocks()) {
            return out.scale(-1 / off);
        }
        Vec3 away = new Vec3(from.x - at.x, 0, from.z - at.z);
        return away.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : away.normalize();
    }

    /** Carries on the pods that a strike has thrown, until rock stops them. */
    private void carry(ServerLevel level) {
        List<Shoved> left = new ArrayList<>();
        for (Shoved one : shoved) {
            Vec3 to = one.pod().position().add(one.by());
            // It never ends over the edge: near that it was thrown towards the middle.
            if (!one.pod().isRemoved()
                    && level.noCollision(one.pod(), one.pod().getBoundingBox().move(one.by()))) {
                one.pod().setPos(to);
                // Its own way does not ring: the crew did not make it.
                before.put(one.pod().getUUID(), to);
                if (one.ticks() > 1) {
                    left.add(new Shoved(one.pod(), one.by(), one.ticks() - 1));
                }
            }
        }
        shoved = left;
    }

    /**
     * Whoever holds a charge before a node that stands sets it there, if the node is open. Beside one it is refused on
     * the whole floor: a click that misses would cut it, and under that are the wells.
     */
    Planted plant(ServerPlayer player) {
        if (phase == Phase.LEAVES || !BossCrew.fights(player) || !covers(player.position())) {
            return Planted.NONE;
        }
        Optional<Leg> aimed = aimed(player);
        if (phase == Phase.WARNS || aimed.isEmpty()) {
            if (!isOnFloor(player.position())) {
                // At the wall, on a ledge or in a tunnel under it a charge is what it is anywhere.
                return Planted.NONE;
            }
            tell(player, line(openNodes().isEmpty() ? "not_yet" : "not_here"));
            return Planted.REFUSED;
        }
        Leg leg = aimed.get();
        Component why = whyNot(leg);
        if (why != null) {
            tell(player, why);
            return Planted.REFUSED;
        }
        leg.fuse = GreatListenerTuning.DEFAULT.legs().fuseTicks();
        leg.setter = Charters.readableCharterOf(player.level().getServer(), player.getUUID())
                .map(Charter::id);
        GreatListenerSound.set(player.level(), leg.node());
        tell(
                player,
                Component.translatable(
                        "creature.deepcharter.great_listener_set", Math.ceilDiv(leg.fuse, TICKS_PER_SECOND)));
        return Planted.SET;
    }

    /** Whether {@code at} is where somebody stands who walks on its floor, on a mound on it or in a jump. */
    private boolean isOnFloor(Vec3 at) {
        GreatListenerTuning.Lair tuning = GreatListenerTuning.DEFAULT.lair();
        return Math.hypot(at.x - middle.x, at.z - middle.z) <= tuning.radius() + 1
                && at.y > middle.y - 1
                && at.y <= middle.y + tuning.mound() + 2;
    }

    /** Why {@code leg}'s node takes no charge now, and what opens it; null when it does. */
    private @Nullable Component whyNot(Leg leg) {
        if (leg.over != null || leg.away > 0) {
            return line("node_up");
        }
        if (leg.folded > 0) {
            return line("node_folded");
        }
        if (!isDown()) {
            return line("no_node");
        }
        if (leg.fuse > 0) {
            return line("node_taken");
        }
        if (isBurning()) {
            return line("node_other");
        }
        if (tight > 0) {
            return tightLine();
        }
        if (leg.shut > 0 && stunned == 0) {
            return line(leg.pod ? "node_pod" : "node_shut");
        }
        return null;
    }

    /** Whether a charge burns on a node: the others are shut until it has gone off, so that a round has one blow. */
    private boolean isBurning() {
        return legs.stream().anyMatch(leg -> leg.fuse > 0);
    }

    private Optional<Leg> aimed(ServerPlayer player) {
        int found =
                GreatListenerNodes.aimed(player, legs.stream().map(Leg::node).toList());
        return found < 0 ? Optional.empty() : Optional.of(legs.get(found));
    }

    /** The charge on {@code leg}'s node goes off: a blow for whoever is there and whoever set it, and it rings. */
    private void blown(ServerLevel level, Leg leg) {
        Vec3 node = leg.node();
        // Seen from across the hall: sparks and shards that fly, and smoke that stays for a while.
        level.sendParticles(ParticleTypes.EXPLOSION, true, true, node.x, node.y, node.z, 6, 0.6, 0.6, 0.6, 0);
        level.sendParticles(ParticleTypes.LAVA, true, true, node.x, node.y, node.z, 40, 0.8, 0.8, 0.8, 0);
        level.sendParticles(crystal(), true, true, node.x, node.y, node.z, 60, 0.7, 0.7, 0.7, 0.4);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, true, true, node.x, node.y, node.z, 24, 0.8, 0.8, 0.8, 0.03);
        GreatListenerSound.blast(level, node);
        GreatListenerSound.fold(level, node);
        leg.over = null;
        leg.folded = GreatListenerTuning.DEFAULT.legs().foldTicks();
        if (folded() == legs.size()) {
            // One always stands: with none it could not strike, and its nodes would never open.
            legs.stream()
                    .min(Comparator.comparingInt(other -> other.folded))
                    .ifPresent(other -> other.folded = Math.min(
                            other.folded, GreatListenerTuning.DEFAULT.legs().riseTicks() + 1));
        }
        remember(leg.foot, level.getGameTime());
        List<ServerPlayer> crew = crew(level);
        int whole = whole();
        BossBlows.Struck struck = blows.strike(level.getServer(), crew, leg.setter, whole);
        if (struck.over() || struck.overForCharters()) {
            finish(level, crew);
            return;
        }
        tight = GreatListenerTuning.DEFAULT.will().shutFor(whole);
        for (ServerPlayer player : crew) {
            int left = struck.leftFor(level.getServer(), player);
            // Not a stranger, whose blows count together: theirs may be enough while a charter's are not.
            if (isSignedOn(player) && blows.driven(level.getServer(), player) >= 1) {
                player.sendSystemMessage(Component.translatable("creature.deepcharter.great_listener_done", left));
            } else {
                tell(player, Component.translatable("creature.deepcharter.great_listener_struck", left, tight));
            }
        }
    }

    private void finish(ServerLevel level, List<ServerPlayer> crew) {
        begin(Phase.LEAVES);
        // Not only once it is gone: a server that stops meanwhile must not find it awake.
        GreatListenerData.sleeps(level.getServer(), lair.middle());
        GreatListenerSound.leave(level, middle);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            // Whoever of the charter is elsewhere hears of it too, whoever joins it or comes back later as they do.
            if (!tellOver(player, "over") && crew.contains(player)) {
                player.sendSystemMessage(line(isSignedOn(player) ? "over" : "over_no_charter"));
            }
        }
    }

    private static boolean isSignedOn(ServerPlayer player) {
        return Charters.readableCharterOf(player.level().getServer(), player.getUUID())
                .isPresent();
    }

    /** Tells {@code player} by line {@code name} that their charter has driven it off, once for each. Did it? */
    static boolean tellOver(ServerPlayer player, String name) {
        MinecraftServer server = player.level().getServer();
        Optional<Identifier> news = Charters.readableCharterOf(server, player.getUUID())
                .map(Charter::id)
                .filter(charter -> GreatListenerData.of(server, charter).isBeaten())
                .map(charter -> OVER_MARK.withSuffix("/" + charter.value()))
                .filter(mark -> ReadMarks.isReadable(player) && !ReadMarks.isRead(player, mark));
        news.ifPresent(mark -> {
            ReadMarks.mark(player, mark);
            player.sendSystemMessage(line(name));
        });
        return news.isPresent();
    }

    /** A shot has been heard: every node shuts. */
    void report() {
        legs.forEach(leg -> leg.shut = GreatListenerTuning.DEFAULT.legs().shutTicks());
    }

    /**
     * What was thrown has landed at {@code at}: the nodes near it shut. Whoever meant an explosive for one of them is
     * told that it takes a hand.
     */
    void landed(Vec3 at, @Nullable ServerPlayer by, boolean explosive) {
        GreatListenerTuning.Legs tuning = GreatListenerTuning.DEFAULT.legs();
        if (!covers(at)) {
            return;
        }
        legs.stream()
                .filter(leg -> leg.foot.closerThan(at, tuning.shutBlocks()))
                .forEach(leg -> leg.shut = tuning.shutTicks());
        double near = GreatListenerTuning.DEFAULT.strike().radius();
        if (explosive
                && by != null
                && phase == Phase.LISTENS
                && legs.stream().anyMatch(leg -> leg.node().closerThan(at, near))) {
            tell(by, line("by_hand"));
        }
    }

    /** A charge has gone off in {@code volume}, whoever set it: beside a node it does nothing, and all are told so. */
    void blasted(ServerLevel level, AABB volume) {
        double near = GreatListenerTuning.DEFAULT.strike().radius();
        if (phase == Phase.LISTENS && legs.stream().anyMatch(leg -> volume.distanceToSqr(leg.node()) <= near * near)) {
            crew(level).forEach(player -> tell(player, line("by_hand")));
        }
    }

    /** Why a sonar burst does nothing to it now: a blow has shut it. */
    Optional<Component> whyNoBurst() {
        return phase == Phase.LISTENS && tight > 0 ? Optional.of(line("burst_tight")) : Optional.empty();
    }

    /** A sonar burst: it holds still with its nodes open. True when there was something to hold. */
    boolean stun() {
        if (phase != Phase.LISTENS || down == 0 || tight > 0) {
            return false;
        }
        stunned = GreatListenerTuning.DEFAULT.will().stunTicks();
        for (Leg leg : legs) {
            if (!isDown() || leg.away > 0) {
                leg.away = GreatListenerPose.EASE_TICKS;
            }
        }
        // Its legs come down whole, or it would be held with no node to reach.
        down = GreatListenerTuning.DEFAULT.legs().downTicks();
        quiet = 0;
        return true;
    }

    /** The nodes that stand, for a ping to mark. */
    List<Vec3> nodes() {
        return isDown() ? legs.stream().filter(Leg::stands).map(Leg::node).toList() : List.of();
    }

    /** The nodes that would take a charge now. */
    List<Vec3> openNodes() {
        return isDown()
                ? legs.stream()
                        .filter(leg -> whyNot(leg) == null)
                        .map(Leg::node)
                        .toList()
                : List.of();
    }

    /** How many legs lie folded: one that is on its way up again is none of them. */
    int folded() {
        int rise = GreatListenerTuning.DEFAULT.legs().riseTicks();
        return (int) legs.stream().filter(leg -> leg.folded > rise + 1).count();
    }

    /** The places over which a leg hangs now. */
    List<Vec3> struckNext() {
        List<Vec3> places = new ArrayList<>();
        legs.forEach(leg -> {
            if (leg.over != null) {
                places.add(leg.over);
            }
        });
        return places;
    }

    /** Takes note of who is there: how much it takes goes by who fought in the last minute. */
    private void count(ServerLevel level, List<ServerPlayer> crew) {
        long now = level.getGameTime();
        BossCrew.aboard(crew).forEach(pod -> pods.put(pod.getUUID(), now));
        crew.stream().filter(OnFoot::is).forEach(player -> people.put(player.getUUID(), now));
        long since = now - GreatListenerTuning.DEFAULT.will().countTicks();
        pods.values().removeIf(last -> last < since);
        people.values().removeIf(last -> last < since);
    }

    private int whole() {
        return GreatListenerTuning.DEFAULT.will().whole(pods.size(), people.size());
    }

    /**
     * Whoever meets it for the first time is told once what it is and what to do, whoever woke it; the others hear, as
     * it wakes, how many blows are left.
     */
    private void teach(ServerLevel level, List<ServerPlayer> crew) {
        for (ServerPlayer player : crew) {
            boolean lesson = ReadMarks.isReadable(player) && !ReadMarks.isRead(player, FIRST_MARK);
            boolean wakes = phase == Phase.WARNS && since == 0;
            float driven = blows.driven(level.getServer(), player);
            if ((!lesson && !wakes) || driven >= 1) {
                continue;
            }
            if (lesson) {
                ReadMarks.mark(player, FIRST_MARK);
            }
            player.sendSystemMessage(Component.translatable(
                    lesson ? "creature.deepcharter.great_listener_first" : "creature.deepcharter.great_listener_back",
                    BossBlows.left(driven, whole())));
        }
    }

    /** What its body shows. */
    GreatListenerPose pose() {
        return pose;
    }

    /** How far over {@code at} the roof of a pod is that stands or flies there, to half a block; 0 without one. */
    private static float roof(ServerLevel level, Vec3 at) {
        AABB under = AABB.ofSize(at, 1, 0, 1).expandTowards(0, GreatListenerPose.ANKLE, 0);
        // entity-query: only what is drawn asks this: with no pod found the foot is shown on the ground
        double roof = level.getEntitiesOfClass(PodEntity.class, under).stream()
                .mapToDouble(pod -> pod.getBoundingBox().maxY - at.y)
                .max()
                .orElse(0);
        return Math.round(2 * roof) / 2f;
    }

    /** What its body shows now, which goes on from what it showed last. */
    private GreatListenerPose shown(ServerLevel level) {
        long now = level.getGameTime();
        if (phase != Phase.LISTENS) {
            return new GreatListenerPose(
                    phase == Phase.WARNS ? GreatListenerPose.Phase.WARNS : GreatListenerPose.Phase.LEAVES,
                    pose.drop().up(now),
                    0,
                    // Driven off, it takes its broken legs with it as they hang.
                    phase == Phase.WARNS
                            ? lair.feet().stream()
                                    .map(GreatListenerPose.Leg::new)
                                    .toList()
                            : pose.legs().stream()
                                    .map(GreatListenerPose.Leg::broken)
                                    .toList());
        }
        long held = stunned > 0 ? now + stunned : 0;
        List<GreatListenerPose.Leg> shown = new ArrayList<>();
        for (int i = 0; i < legs.size(); i++) {
            shown.add(shown(level, legs.get(i), pose.legs().get(i), Math.max(now, held)));
        }
        return new GreatListenerPose(
                GreatListenerPose.Phase.LISTENS, pose.drop().at(down, now), held, shown);
    }

    private GreatListenerPose.Leg shown(ServerLevel level, Leg leg, GreatListenerPose.Leg last, long from) {
        long now = level.getGameTime();
        Optional<GreatListenerPose.Strike> strike = leg.over == null
                // One that has fallen is shown on its way back; one that was called off is not shown at all.
                ? last.strike().filter(was -> was.falls() <= now)
                : Optional.of(new GreatListenerPose.Strike(leg.over, roof(level, leg.over), from + leg.lifts));
        Optional<GreatListenerPose.Fold> fold = leg.folded == 0
                ? Optional.empty()
                : Optional.of(new GreatListenerPose.Fold(
                        last.fold().map(GreatListenerPose.Fold::since).orElse(now),
                        leg.folded <= GreatListenerTuning.DEFAULT.legs().riseTicks()
                                ? now + leg.folded
                                : GreatListenerPose.Fold.LATER));
        GreatListenerPose.Node node = leg.fuse > 0
                ? GreatListenerPose.Node.BURNS
                : !isDown() || !leg.stands()
                        ? GreatListenerPose.Node.AWAY
                        : whyNot(leg) == null ? GreatListenerPose.Node.LIT : GreatListenerPose.Node.SHUT;
        return new GreatListenerPose.Leg(leg.stand, strike, fold, node, leg.fuse > 0 ? now + leg.fuse : 0);
    }

    private static ParticleOptions crystal() {
        return new BlockParticleOption(ParticleTypes.BLOCK, LayerBlocks.LATTICE_CRYSTAL.defaultBlockState());
    }

    private static Component line(String name) {
        return Component.translatable("creature.deepcharter.great_listener_" + name);
    }

    /** Whether a line on the action bar of {@code player} is about their life: the Hush's, or their suit's. */
    private static boolean isOverruled(ServerPlayer player) {
        return Hush.isHeld(player) || SuitTicker.isWarned(player);
    }

    /** On the action bar; in the chat while a line there is about their life. */
    static void tell(ServerPlayer player, Component line) {
        if (isOverruled(player)) {
            player.sendSystemMessage(line);
            return;
        }
        // action-bar: creature.deepcharter.great_listener_warns creature.deepcharter.great_listener_lifts
        // action-bar: creature.deepcharter.great_listener_strikes_foot creature.deepcharter.great_listener_no_node
        // action-bar: creature.deepcharter.great_listener_node_taken creature.deepcharter.great_listener_node_shut
        // action-bar: creature.deepcharter.great_listener_set creature.deepcharter.great_listener_struck
        // action-bar: creature.deepcharter.great_listener_by_hand creature.deepcharter.great_listener_not_here
        // action-bar: creature.deepcharter.great_listener_node_up creature.deepcharter.great_listener_node_folded
        // action-bar: creature.deepcharter.great_listener_node_other creature.deepcharter.great_listener_node_pod
        // action-bar: creature.deepcharter.great_listener_tight creature.deepcharter.great_listener_opens
        // action-bar: creature.deepcharter.great_listener_tight_once creature.deepcharter.great_listener_not_yet
        // action-bar: creature.deepcharter.great_listener_call creature.deepcharter.great_listener_held
        // action-bar: creature.deepcharter.great_listener_quiet creature.deepcharter.great_listener_quiet_decoy
        player.sendOverlayMessage(line);
    }
}
